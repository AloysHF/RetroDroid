package com.aloyshf.retrodroid.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.aloyshf.retrodroid.AppLocale
import com.aloyshf.retrodroid.R
import com.aloyshf.retrodroid.data.Library
import com.aloyshf.retrodroid.data.Prefs
import com.aloyshf.retrodroid.data.SessionFiles
import com.aloyshf.retrodroid.model.FirmwareFile
import com.aloyshf.retrodroid.model.ModelOption
import com.aloyshf.retrodroid.model.SystemInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Missing dumps of one model, split by whether the core needs them to boot. */
internal data class ModelFirmwareState(
    val missingRequired: List<FirmwareFile> = emptyList(),
    val missingOptional: List<FirmwareFile> = emptyList(),
) {
    val ready: Boolean get() = missingRequired.isEmpty()
}

/**
 * Page for systems whose models are chosen before boot (WQX, BBK). Every model
 * is listed with its firmware status; models that can also load games carry a
 * "Select game" entry on the right that opens the game picker.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemScreen(
    system: SystemInfo,
    onOpenGames: () -> Unit,
    onStartFirmware: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val language = AppLocale.language(context)
    val prefs = remember { Prefs(context) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var firmwareVersion by remember { mutableIntStateOf(0) }
    val models = remember(system) { system.models() }
    val bootOption = remember(system) { system.bootOptions.firstOrNull() }
    val offersGames = remember(system) { system.extensions.isNotEmpty() }
    var model by remember(system.id) {
        mutableStateOf(
            // Ignore a stored value the profile no longer offers so the panel
            // never starts with nothing selected.
            system.defaultBootValue(prefs).takeIf { value -> models.any { it.value == value } }
                ?: models.firstOrNull()?.value
                ?: "",
        )
    }
    val importFirmware = rememberFirmwareImporter(system) { firmwareVersion++ }

    OnResume { refreshKey++ }
    BackHandler(onBack = onBack)

    LaunchedEffect(refreshKey) {
        withContext(Dispatchers.IO) {
            if (Library.hasAccess(context)) Library.syncFirmware(context, system)
        }
        firmwareVersion++
    }

    val missingByModel = remember(firmwareVersion, models) {
        val systemDir = SessionFiles.systemDir(context)
        models.associate { option ->
            val absent = option.firmware.filter { requirement -> !File(systemDir, requirement.file).exists() }
            option.value to ModelFirmwareState(
                missingRequired = absent.filterNot { it.optional },
                missingOptional = absent.filter { it.optional },
            )
        }
    }
    val missingFirmware = missingByModel[model]?.missingRequired.orEmpty()

    fun supportsGames(option: ModelOption): Boolean =
        offersGames && (bootOption?.supportsGames(option.value) ?: true)

    fun select(value: String) {
        bootOption?.key?.let { key -> prefs.setOption(system.core, key, value) }
        model = value
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            if (offersGames) {
                                stringResource(R.string.games_title, system.name(language))
                            } else {
                                system.name(language)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (offersGames) "ROMS/${system.id}" else "BIOS/${system.id}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("←", style = MaterialTheme.typography.titleLarge)
                    }
                },
                actions = {
                    TextButton(onClick = { refreshKey++ }) {
                        Text(stringResource(R.string.refresh))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        content = { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (system.firmware.any { it.required } || missingFirmware.isNotEmpty()) {
                    FirmwareBanner(
                        names = missingFirmware.map { Library.biosRelativePath(system, it.file) },
                        hints = missingFirmware.map { it.hint(language) }.filter { it.isNotBlank() },
                        ready = missingFirmware.isEmpty(),
                        folderHint = stringResource(R.string.bios_hint, Library.biosDir(system.id).absolutePath),
                        onImport = importFirmware,
                    )
                }
                // Several model rows can exceed a short screen, so the panel
                // scrolls on its own instead of being clipped.
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    BootPanel(
                        system = system,
                        language = language,
                        models = models,
                        selected = model,
                        missingByModel = missingByModel,
                        offersGames = offersGames,
                        gamesSupported = ::supportsGames,
                        onSelect = ::select,
                        onOpenGames = { value ->
                            select(value)
                            onOpenGames()
                        },
                        onStart = onStartFirmware,
                    )
                }
            }
        },
    )
}

@Composable
private fun BootPanel(
    system: SystemInfo,
    language: String,
    models: List<ModelOption>,
    selected: String,
    missingByModel: Map<String, ModelFirmwareState>,
    offersGames: Boolean,
    gamesSupported: (ModelOption) -> Boolean,
    onSelect: (String) -> Unit,
    onOpenGames: (String) -> Unit,
    onStart: () -> Unit,
) {
    val label = system.bootOptions.firstOrNull()?.label(language).orEmpty()
    val missing = missingByModel[selected] ?: ModelFirmwareState()
    val bootOption = system.bootOptions.firstOrNull()
    val selectedOption = models.firstOrNull { it.value == selected }
    val selectedGames = selectedOption != null && gamesSupported(selectedOption)
    val modelHint = if (offersGames && selectedOption != null && !selectedGames) {
        stringResource(
            R.string.boot_games_model_hint,
            bootOption?.gameValues.orEmpty().joinToString(" / "),
        )
    } else {
        null
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (label.isNotBlank()) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            models.forEach { option ->
                ModelRow(
                    system = system,
                    option = option,
                    selected = option.value == selected,
                    state = missingByModel[option.value] ?: ModelFirmwareState(),
                    showGameEntry = offersGames && gamesSupported(option),
                    onSelect = { onSelect(option.value) },
                    onOpenGames = { onOpenGames(option.value) },
                )
            }
            if (modelHint != null) {
                Text(
                    modelHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = onStart,
                enabled = missing.ready,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.boot_firmware))
            }
            if (!missing.ready) {
                Text(
                    stringResource(R.string.boot_firmware_waiting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * One machine model row: the radio button selects it, and game-capable models
 * carry a "Select game" entry on the right that opens the game picker.
 */
@Composable
private fun ModelRow(
    system: SystemInfo,
    option: ModelOption,
    selected: Boolean,
    state: ModelFirmwareState,
    showGameEntry: Boolean,
    onSelect: () -> Unit,
    onOpenGames: () -> Unit,
) {
    val ready = state.ready
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent,
            )
            .clickable(onClick = onSelect)
            .padding(end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(Modifier.weight(1f)) {
            Text(option.label, style = MaterialTheme.typography.bodyMedium)
            Text(
                "BIOS/${system.id}/${option.folder}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (ready) {
                    stringResource(R.string.model_firmware_ready)
                } else {
                    stringResource(
                        R.string.model_firmware_missing,
                        state.missingRequired.joinToString(", ") { File(it.file).name },
                    )
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.missingOptional.isNotEmpty()) {
                // Optional dumps never block the boot, so they are listed apart
                // from the required ones and do not colour the row as an error.
                Text(
                    stringResource(
                        R.string.model_firmware_optional,
                        state.missingOptional.joinToString(", ") { File(it.file).name },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showGameEntry) {
            TextButton(onClick = onOpenGames, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text("${stringResource(R.string.pick_game)} ›", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private fun SystemInfo.defaultBootValue(prefs: Prefs): String {
    val option = bootOptions.firstOrNull() ?: return ""
    return prefs.option(core, option.key, option.values.first())
}

/**
 * Launcher that copies picked firmware files into the shared system directory
 * for every model folder that declares the same file name.
 */
@Composable
internal fun rememberFirmwareImporter(system: SystemInfo, onImported: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val importedMessage = stringResource(R.string.firmware_imported)
    val failedMessage = stringResource(R.string.firmware_failed)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        val target = SessionFiles.systemDir(context)
        val expectedByName = system.firmware.groupBy { File(it.file).name }
        var copied = 0
        for (uri in uris) {
            val name = (DocumentFile.fromSingleUri(context, uri)?.name ?: uri.lastPathSegment)?.takeIf { it.isNotBlank() } ?: continue
            val fileName = File(name).name
            // Firmware names are case-sensitive; one basename may exist for
            // several model folders (BBK A4980/A4988), so copy to each match.
            val destinations = expectedByName[fileName] ?: continue
            val ok = runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("unreadable")
                destinations.forEach { requirement ->
                    val out = File(target, requirement.file)
                    out.parentFile?.mkdirs()
                    out.writeBytes(bytes)
                }
            }.isSuccess
            if (ok) copied++
        }
        onImported()
        Toast.makeText(context, if (copied > 0) importedMessage else failedMessage, Toast.LENGTH_SHORT).show()
    }
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
internal fun FirmwareBanner(
    names: List<String>,
    hints: List<String>,
    ready: Boolean,
    folderHint: String,
    onImport: () -> Unit,
) {
    val colors = if (ready) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = colors,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (ready) stringResource(R.string.firmware_ready) else stringResource(R.string.firmware_missing, names.joinToString(", ")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            hints.forEach { hint ->
                Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!ready) {
                Text(
                    folderHint,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onImport, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.import_firmware))
                }
            }
        }
    }
}
