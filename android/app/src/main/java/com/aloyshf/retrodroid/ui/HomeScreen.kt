package com.aloyshf.retrodroid.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.aloyshf.retrodroid.AppLocale
import com.aloyshf.retrodroid.R
import com.aloyshf.retrodroid.data.Library
import com.aloyshf.retrodroid.data.Prefs
import com.aloyshf.retrodroid.data.SessionFiles
import com.aloyshf.retrodroid.model.SystemInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

private data class SystemRowState(
    val count: Int?,
    val firmwareMissing: Boolean,
)

private val systemLogos = mapOf(
    "native32" to R.drawable.logo_native32,
    "coolbar" to R.drawable.logo_coolbar,
    "dingoo" to R.drawable.logo_dingoo,
    "hyperscan" to R.drawable.logo_hyperscan,
    "lavax" to R.drawable.logo_lavax,
    "playdia" to R.drawable.logo_playdia,
    "spmp8000" to R.drawable.logo_spmp8000,
    "wqx" to R.drawable.logo_wqx,
    "bbk" to R.drawable.logo_bbk,
    "mrp" to R.drawable.logo_mrp,
    "snowfish" to R.drawable.logo_snowfish,
    "vxp" to R.drawable.logo_vxp,
    "zmaee" to R.drawable.logo_zmaee,
    "jra" to R.drawable.logo_jra,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    systems: List<SystemInfo>,
    access: Boolean,
    listState: LazyListState,
    onRequestAccess: () -> Unit,
    onOpenSystem: (SystemInfo) -> Unit,
    onOpenHelp: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val language = AppLocale.language(context)
    val prefs = remember { Prefs(context) }
    var ordered by remember(systems) {
        mutableStateOf(orderSystems(systems, prefs.systemOrder()))
    }
    var rows by remember { mutableStateOf<Map<String, SystemRowState>>(emptyMap()) }
    var refreshKey by remember { mutableIntStateOf(0) }

    val listState = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val gapPx = with(density) { 12.dp.toPx() }
    val edgePx = with(density) { 96.dp.toPx() }
    val scrollStepPx = with(density) { 6.dp.toPx() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    OnResume { refreshKey++ }

    LaunchedEffect(systems, access, refreshKey) {
        rows = withContext(Dispatchers.IO) {
            if (access) {
                Library.ensureLayout(systems)
                systems.forEach { Library.syncFirmware(context, it) }
            }
            systems.associate { system ->
                val count = if (access && !system.noGame) {
                    Library.countGames(system.id, system.extensions)
                } else {
                    null
                }
                val missing = system.firmware.any { requirement ->
                    requirement.required &&
                        !File(SessionFiles.systemDir(context), requirement.file).exists()
                }
                system.id to SystemRowState(count, missing)
            }
        }
    }

    fun updateDrag(systemId: String, deltaY: Float) {
        if (draggingId != systemId) return
        dragOffset += deltaY
        val visible = listState.layoutInfo.visibleItemsInfo
        val dragged = visible.firstOrNull { it.key == systemId } ?: return
        val center = dragged.offset + dragged.size / 2f + dragOffset
        val target = visible.firstOrNull { item ->
            item.key is String && item.key != systemId &&
                center > item.offset && center < item.offset + item.size
        } ?: return
        val targetCenter = target.offset + target.size / 2f
        val movingDown = center > targetCenter
        val updated = moveSystem(ordered, systemId, target.key as String, before = !movingDown)
        if (updated == ordered) return
        // The dragged card jumps to the target's old slot; offset it back so
        // it stays under the finger instead of snapping.
        dragOffset += if (movingDown) -(target.size + gapPx) else target.size + gapPx
        ordered = updated
        prefs.setSystemOrder(updated.map { it.id })
    }

    // Scroll the list when dragging near an edge, and keep reordering as items
    // slide past the held card.
    LaunchedEffect(draggingId) {
        val id = draggingId ?: return@LaunchedEffect
        while (isActive) {
            withFrameNanos { }
            val visible = listState.layoutInfo.visibleItemsInfo
            val dragged = visible.firstOrNull { it.key == id } ?: continue
            val center = dragged.offset + dragged.size / 2f + dragOffset
            val viewport = listState.layoutInfo
            val nearTop = viewport.viewportStartOffset + edgePx
            val nearBottom = viewport.viewportEndOffset - edgePx
            val step = when {
                center < nearTop -> {
                    val depth = ((nearTop - center) / edgePx).coerceIn(0f, 1f)
                    -scrollStepPx * (1f + depth * 2f)
                }
                center > nearBottom -> {
                    val depth = ((center - nearBottom) / edgePx).coerceIn(0f, 1f)
                    scrollStepPx * (1f + depth * 2f)
                }
                else -> 0f
            }
            if (step != 0f) {
                val scrolled = listState.scrollBy(step)
                if (scrolled != 0f) {
                    dragOffset += scrolled
                    updateDrag(id, 0f)
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                        Text(
                            stringResource(R.string.tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                actions = {
                    TextButton(onClick = onOpenSettings) {
                        Text(stringResource(R.string.settings_title))
                    }
                },
            )
        },
    ) { padding ->
        if (systems.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.systems_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                LibraryCard(access = access, onRequestAccess = onRequestAccess, onOpenHelp = onOpenHelp)
            }
            item {
                Text(
                    stringResource(R.string.home_reorder_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            items(ordered, key = { it.id }) { system ->
                val row = rows[system.id]
                val isDragging = draggingId == system.id
                SystemCard(
                    modifier = Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffset else 0f
                            scaleX = if (isDragging) 1.03f else 1f
                            scaleY = if (isDragging) 1.03f else 1f
                        }
                        .pointerInput(system.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingId = system.id
                                    dragOffset = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    updateDrag(system.id, dragAmount.y)
                                },
                                onDragEnd = {
                                    draggingId = null
                                    dragOffset = 0f
                                },
                                onDragCancel = {
                                    draggingId = null
                                    dragOffset = 0f
                                },
                            )
                        },
                    system = system,
                    language = language,
                    label = "ROMS/${system.id}",
                    count = row?.count,
                    firmwareMissing = row?.firmwareMissing == true,
                    models = remember(system) { system.models().map { it.label } },
                    onClick = { onOpenSystem(system) },
                )
            }
            item {
                Text(
                    stringResource(R.string.rom_legal_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun LibraryCard(access: Boolean, onRequestAccess: () -> Unit, onOpenHelp: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (access) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        } else {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f))
        },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.library_root, Library.root().absolutePath),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                if (access) {
                    stringResource(R.string.library_authorized)
                } else {
                    stringResource(R.string.library_denied, Library.root().absolutePath)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!access) {
                    TextButton(onClick = onRequestAccess, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.library_grant))
                    }
                }
                TextButton(onClick = onOpenHelp, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.help_summary))
                }
            }
        }
    }
}

private fun orderSystems(systems: List<SystemInfo>, savedOrder: List<String>): List<SystemInfo> {
    val byId = systems.associateBy { it.id }
    val saved = savedOrder.mapNotNull { byId[it] }.distinctBy { it.id }
    val savedIds = saved.mapTo(HashSet()) { it.id }
    return saved + systems.filter { it.id !in savedIds }
}

private fun moveSystem(
    systems: List<SystemInfo>,
    draggingId: String,
    targetId: String,
    before: Boolean,
): List<SystemInfo> {
    val from = systems.indexOfFirst { it.id == draggingId }
    if (from < 0) return systems
    val without = systems.filterNot { it.id == draggingId }
    val targetAt = without.indexOfFirst { it.id == targetId }
    if (targetAt < 0) return systems
    val insertAt = if (before) targetAt else targetAt + 1
    return without.toMutableList().apply { add(insertAt, systems[from]) }
}

@Composable
private fun SystemCard(
    modifier: Modifier = Modifier,
    system: SystemInfo,
    language: String,
    label: String,
    count: Int?,
    firmwareMissing: Boolean,
    models: List<String>,
    onClick: () -> Unit,
) {
    val press = rememberMarqueePressState()
    MarqueePressScope(press) {
        Card(
            modifier = modifier.marqueePress(press),
            onClick = { press.onClick(onClick) },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(54.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    )
                    val logo = systemLogos[system.id]
                    if (logo != null) {
                        Image(
                            painter = painterResource(logo),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Text(
                            system.shortName.take(2).uppercase(),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    MarqueeText(
                        system.name(language),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val details = listOfNotNull(
                        system.manufacturer.takeIf { it.isNotBlank() },
                        // Firmware-only systems have no extensions; skip the
                        // separator instead of leaving a dangling one.
                        system.extensions.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                    ).joinToString("  ·  ")
                    if (details.isNotBlank()) {
                        MarqueeText(
                            details,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (models.isNotEmpty()) {
                        // Systems whose firmware comes in per-model dumps (WQX)
                        // list every supported model, not just the booted one.
                        MarqueeText(
                            models.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    MarqueeText(
                        when {
                            system.noGame -> stringResource(R.string.boot_firmware)
                            count != null -> pluralStringResource(R.plurals.folder_and_count, count, label, count)
                            else -> label
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (firmwareMissing) {
                        Text(
                            stringResource(R.string.firmware_not_ready),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}
