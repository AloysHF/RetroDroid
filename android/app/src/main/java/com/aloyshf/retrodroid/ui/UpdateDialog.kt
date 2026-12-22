package com.aloyshf.retrodroid.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.aloyshf.retrodroid.R
import com.aloyshf.retrodroid.data.ApkInstaller
import com.aloyshf.retrodroid.data.UpdateDownloader
import com.aloyshf.retrodroid.data.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun UpdateAvailableDialog(
    info: UpdateInfo,
    currentVersion: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var state by remember { mutableStateOf<UpdateDialogState>(UpdateDialogState.Idle) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var pendingInstall by remember { mutableStateOf<File?>(null) }

    val openReleasePage: () -> Unit = {
        try {
            uriHandler.openUri(info.pageUrl)
        } catch (_: Exception) {
        }
        onDismiss()
    }

    val startInstall: (File) -> Unit = { file ->
        pendingInstall = null
        if (ApkInstaller.canInstall(context)) {
            ApkInstaller.install(context, file).fold(
                onSuccess = {
                    state = UpdateDialogState.Idle
                    onDismiss()
                },
                onFailure = {
                    state = UpdateDialogState.Failed(
                        R.string.update_install_failed_title,
                        R.string.update_install_failed_body,
                    )
                },
            )
        } else {
            pendingInstall = file
            state = UpdateDialogState.PermissionNeeded
            ApkInstaller.openPermissionSettings(context)
        }
    }

    val startDownload: () -> Unit = {
        if (info.apkUrl == null) {
            openReleasePage()
        } else {
            state = UpdateDialogState.Downloading(0)
            var lastPercent = -1
            downloadJob = scope.launch {
                val result = UpdateDownloader.download(context, info) { percent ->
                    if (percent != lastPercent) {
                        lastPercent = percent
                        mainHandler.post {
                            if (state is UpdateDialogState.Downloading) {
                                state = UpdateDialogState.Downloading(percent)
                            }
                        }
                    }
                }
                downloadJob = null
                result.fold(
                    onSuccess = { file -> startInstall(file) },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        state = UpdateDialogState.Failed(
                            R.string.update_download_failed_title,
                            R.string.update_download_failed_body,
                        )
                    },
                )
            }
        }
    }

    val beginUpdate: () -> Unit = {
        if (info.apkUrl == null) {
            openReleasePage()
        } else if (ApkInstaller.canInstall(context)) {
            startDownload()
        } else {
            pendingInstall = null
            state = UpdateDialogState.PermissionNeeded
            ApkInstaller.openPermissionSettings(context)
        }
    }

    val cancelDownload: () -> Unit = {
        downloadJob?.cancel()
        downloadJob = null
        state = UpdateDialogState.Idle
        onDismiss()
    }

    OnResume {
        when {
            state !is UpdateDialogState.PermissionNeeded -> Unit
            !ApkInstaller.canInstall(context) -> Unit
            pendingInstall != null -> startInstall(pendingInstall!!)
            else -> startDownload()
        }
    }

    when (val current = state) {
        UpdateDialogState.Idle -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.update_available_title)) },
            text = { Text(stringResource(R.string.update_available_body, info.version, currentVersion)) },
            confirmButton = {
                TextButton(onClick = beginUpdate) {
                    Text(
                        stringResource(
                            if (info.apkUrl != null) R.string.update_download_install else R.string.update_view,
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.update_later))
                }
            },
        )

        is UpdateDialogState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.update_downloading, current.percent))
                    LinearProgressIndicator(
                        progress = { current.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = cancelDownload) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )

        UpdateDialogState.PermissionNeeded -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.update_available_title)) },
            text = { Text(stringResource(R.string.update_install_permission_body)) },
            confirmButton = {
                TextButton(onClick = { ApkInstaller.openPermissionSettings(context) }) {
                    Text(stringResource(R.string.update_install_permission_action))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.update_later))
                }
            },
        )

        is UpdateDialogState.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(current.titleRes)) },
            text = { Text(stringResource(current.bodyRes)) },
            confirmButton = {
                TextButton(onClick = beginUpdate) {
                    Text(stringResource(R.string.update_retry))
                }
            },
            dismissButton = {
                TextButton(onClick = openReleasePage) {
                    Text(stringResource(R.string.update_view))
                }
            },
        )
    }
}

private sealed interface UpdateDialogState {
    data object Idle : UpdateDialogState
    data class Downloading(val percent: Int) : UpdateDialogState
    data object PermissionNeeded : UpdateDialogState
    data class Failed(val titleRes: Int, val bodyRes: Int) : UpdateDialogState
}
