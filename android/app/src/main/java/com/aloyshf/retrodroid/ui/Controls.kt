package com.aloyshf.retrodroid.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aloyshf.retrodroid.R
import com.aloyshf.retrodroid.core.NativeCore
import com.aloyshf.retrodroid.core.RetroButton
import com.aloyshf.retrodroid.data.ControlGroupLayout
import com.aloyshf.retrodroid.data.ControlLayout
import kotlin.math.max
import kotlin.math.roundToInt

private val overlayText = Color.White.copy(alpha = 0.88f)
private val overlayFill = Color.White.copy(alpha = 0.10f)
private val overlayStroke = Color.White.copy(alpha = 0.16f)

private const val minControlScale = 0.6f
private const val maxControlScale = 1.6f
private const val controlScaleStep = 0.1f
private val dpadBaseSize = 128.dp

/** Tracks the joypad mask and forwards every change to the native input queue. */
class PadState {
    var mask by mutableIntStateOf(0)
        private set

    fun set(bit: Int, down: Boolean) {
        val next = if (down) mask or bit else mask and bit.inv()
        if (next == mask) return
        mask = next
        NativeCore.nativeSetButtons(next)
    }

    fun clear() {
        if (mask == 0) return
        mask = 0
        NativeCore.nativeSetButtons(0)
    }
}

@Composable
fun ControlOverlay(
    preset: String,
    state: PadState,
    layout: ControlLayout,
    editing: Boolean,
    onLayoutChange: (ControlLayout) -> Unit,
    onResetLayout: () -> Unit,
    onDoneEditing: () -> Unit,
    onToggleKeyboard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (preset == "qwerty") {
        Box(modifier) {
            SmallButton(
                stringResource(R.string.keyboard),
                { pressed -> if (pressed) onToggleKeyboard() },
                scale = 1f,
                interactive = !editing,
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
        return
    }

    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var dpadSize by remember { mutableStateOf(IntSize.Zero) }
    var faceSize by remember { mutableStateOf(IntSize.Zero) }

    val dpadScale = (layout.dpad?.scale ?: 1f).coerceIn(minControlScale, maxControlScale)
    val faceScale = (layout.face?.scale ?: 1f).coerceIn(minControlScale, maxControlScale)

    // Default placement anchors each group to its bottom corner; once the
    // player moves or resizes a group its normalized center is remembered.
    val dpadResolved = layout.dpad?.copy(scale = dpadScale) ?: ControlGroupLayout(
        centerX = if (boxSize.width > 0) dpadSize.width / 2f / boxSize.width else 0f,
        centerY = if (boxSize.height > 0) (boxSize.height - dpadSize.height / 2f) / boxSize.height else 1f,
        scale = 1f,
    )
    val faceResolved = layout.face?.copy(scale = faceScale) ?: ControlGroupLayout(
        centerX = if (boxSize.width > 0) (boxSize.width - faceSize.width / 2f) / boxSize.width else 1f,
        centerY = if (boxSize.height > 0) (boxSize.height - faceSize.height / 2f) / boxSize.height else 1f,
        scale = 1f,
    )

    fun updateGroup(isDpad: Boolean, next: ControlGroupLayout) {
        val current = if (isDpad) dpadResolved else faceResolved
        val size = if (isDpad) dpadSize else faceSize
        val ratio = if (current.scale > 0f) next.scale / current.scale else 1f
        val minX = if (boxSize.width > 0) (size.width * ratio / 2f / boxSize.width).coerceAtMost(0.5f) else 0f
        val minY = if (boxSize.height > 0) (size.height * ratio / 2f / boxSize.height).coerceAtMost(0.5f) else 0f
        val normalized = next.copy(
            centerX = next.centerX.coerceIn(minX, 1f - minX),
            centerY = next.centerY.coerceIn(minY, 1f - minY),
            scale = next.scale.coerceIn(minControlScale, maxControlScale),
        )
        onLayoutChange(if (isDpad) layout.copy(dpad = normalized) else layout.copy(face = normalized))
    }

    Box(modifier.onSizeChanged { boxSize = it }) {
        val dpadModifier = if (layout.dpad == null) {
            Modifier.align(Alignment.BottomStart)
        } else {
            Modifier.offset { groupOffset(dpadResolved, dpadSize, boxSize) }
        }
        ControlGroup(
            modifier = dpadModifier.onSizeChanged { dpadSize = it },
            editing = editing,
            onTransform = { pan, zoom ->
                updateGroup(
                    true,
                    dpadResolved.copy(
                        centerX = dpadResolved.centerX + pan.x / max(1, boxSize.width),
                        centerY = dpadResolved.centerY + pan.y / max(1, boxSize.height),
                        scale = dpadResolved.scale * zoom,
                    ),
                )
            },
        ) {
            DPad(state, scale = dpadScale, interactive = !editing)
        }

        val faceModifier = if (layout.face == null) {
            Modifier.align(Alignment.BottomEnd)
        } else {
            Modifier.offset { groupOffset(faceResolved, faceSize, boxSize) }
        }
        ControlGroup(
            modifier = faceModifier.onSizeChanged { faceSize = it },
            editing = editing,
            onTransform = { pan, zoom ->
                updateGroup(
                    false,
                    faceResolved.copy(
                        centerX = faceResolved.centerX + pan.x / max(1, boxSize.width),
                        centerY = faceResolved.centerY + pan.y / max(1, boxSize.height),
                        scale = faceResolved.scale * zoom,
                    ),
                )
            },
        ) {
            FaceCluster(preset, state, scale = faceScale, interactive = !editing)
        }

        if (editing) {
            ControlLayoutBar(
                dpadScale = dpadResolved.scale,
                faceScale = faceResolved.scale,
                onAdjustDpad = { delta -> updateGroup(true, dpadResolved.copy(scale = dpadResolved.scale + delta)) },
                onAdjustFace = { delta -> updateGroup(false, faceResolved.copy(scale = faceResolved.scale + delta)) },
                onReset = onResetLayout,
                onDone = onDoneEditing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

private fun groupOffset(group: ControlGroupLayout, size: IntSize, box: IntSize): IntOffset {
    if (box.width <= 0 || box.height <= 0) return IntOffset.Zero
    val x = if (size.width > 0) {
        (group.centerX * box.width - size.width / 2f).roundToInt().coerceIn(0, max(0, box.width - size.width))
    } else {
        0
    }
    val y = if (size.height > 0) {
        (group.centerY * box.height - size.height / 2f).roundToInt().coerceIn(0, max(0, box.height - size.height))
    } else {
        0
    }
    return IntOffset(x, y)
}

@Composable
private fun ControlGroup(
    editing: Boolean,
    onTransform: (pan: Offset, zoom: Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val currentOnTransform by rememberUpdatedState(onTransform)
    val editor = if (editing) {
        Modifier
            .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
            .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(4.dp)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    currentOnTransform(pan, zoom)
                }
            }
    } else {
        Modifier
    }
    Box(modifier.then(editor)) { content() }
}

@Composable
private fun ControlLayoutBar(
    dpadScale: Float,
    faceScale: Float,
    onAdjustDpad: (Float) -> Unit,
    onAdjustFace: (Float) -> Unit,
    onReset: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.Black.copy(alpha = 0.82f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                stringResource(R.string.controls_layout_hint),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScaleStepper(
                    label = stringResource(R.string.controls_layout_dpad),
                    scale = dpadScale,
                    onAdjust = onAdjustDpad,
                )
                Spacer(Modifier.width(10.dp))
                ScaleStepper(
                    label = stringResource(R.string.controls_layout_buttons),
                    scale = faceScale,
                    onAdjust = onAdjustFace,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onReset) {
                    Text(stringResource(R.string.controls_layout_reset), color = Color.White)
                }
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.controls_layout_done), color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun ScaleStepper(label: String, scale: Float, onAdjust: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(4.dp))
        StepperButton("−", enabled = scale > minControlScale + 0.001f) { onAdjust(-controlScaleStep) }
        Text(
            "${(scale * 100).roundToInt()}%",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(44.dp),
        )
        StepperButton("+", enabled = scale < maxControlScale - 0.001f) { onAdjust(controlScaleStep) }
    }
}

@Composable
private fun StepperButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.14f else 0.04f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = Color.White.copy(alpha = if (enabled) 0.95f else 0.35f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun DPad(state: PadState, scale: Float, interactive: Boolean, modifier: Modifier = Modifier) {
    val size = dpadBaseSize * scale
    val gesture = if (interactive) {
        Modifier.pointerInput(Unit) {
            val width = this.size.width
            val height = this.size.height
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                updateDpad(state, down.position, width, height)
                var active = true
                while (active) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null) break
                    if (change.pressed) {
                        updateDpad(state, change.position, width, height)
                        change.consume()
                    } else {
                        active = false
                        change.consume()
                    }
                }
                clearDpad(state)
            }
        }
    } else {
        Modifier
    }
    val fontSize = (18 * scale).sp
    Box(
        modifier = modifier
            .size(size)
            .background(overlayFill, CircleShape)
            .border(1.dp, overlayStroke, CircleShape)
            .then(gesture),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "▲",
            color = overlayText,
            fontSize = fontSize,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp * scale),
        )
        Text(
            "▼",
            color = overlayText,
            fontSize = fontSize,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp * scale),
        )
        Text(
            "◀",
            color = overlayText,
            fontSize = fontSize,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp * scale),
        )
        Text(
            "▶",
            color = overlayText,
            fontSize = fontSize,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp * scale),
        )
        Box(
            modifier = Modifier
                .size(38.dp * scale)
                .background(Color.White.copy(alpha = 0.06f), CircleShape),
        )
    }
}

private fun updateDpad(state: PadState, position: Offset, width: Int, height: Int) {
    if (width <= 0 || height <= 0) return
    val dx = (position.x - width / 2f) / (width / 2f)
    val dy = (position.y - height / 2f) / (height / 2f)
    val threshold = 0.22f
    state.set(RetroButton.UP, dy < -threshold)
    state.set(RetroButton.DOWN, dy > threshold)
    state.set(RetroButton.LEFT, dx < -threshold)
    state.set(RetroButton.RIGHT, dx > threshold)
}

private fun clearDpad(state: PadState) {
    state.set(RetroButton.UP, false)
    state.set(RetroButton.DOWN, false)
    state.set(RetroButton.LEFT, false)
    state.set(RetroButton.RIGHT, false)
}

@Composable
private fun FaceCluster(
    preset: String,
    state: PadState,
    scale: Float,
    interactive: Boolean,
    modifier: Modifier = Modifier,
) {
    val withLr = preset == "dpad-ab-lr-select"
    val withExtra = preset == "dpad-abcd-select"

    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp * scale),
    ) {
        if (withLr) {
            Row(horizontalArrangement = Arrangement.spacedBy(64.dp * scale)) {
                SmallButton("L", { state.set(RetroButton.L, it) }, scale, interactive)
                SmallButton("R", { state.set(RetroButton.R, it) }, scale, interactive)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp * scale)) {
            SmallButton(stringResource(R.string.select), { state.set(RetroButton.SELECT, it) }, scale, interactive)
            SmallButton(stringResource(R.string.start), { state.set(RetroButton.START, it) }, scale, interactive)
        }
        if (withExtra) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp * scale)) {
                PadButton("Y", RetroButton.Y, state, size = 50.dp * scale, scale = scale, interactive = interactive)
                PadButton("X", RetroButton.X, state, size = 50.dp * scale, scale = scale, interactive = interactive)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp * scale)) {
            PadButton("B", RetroButton.B, state, size = 58.dp * scale, scale = scale, interactive = interactive)
            PadButton("A", RetroButton.A, state, size = 58.dp * scale, scale = scale, interactive = interactive)
        }
    }
}

@Composable
private fun PadButton(label: String, bit: Int, state: PadState, size: Dp, scale: Float, interactive: Boolean) {
    val gesture = if (interactive) {
        Modifier.pointerInput(bit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false).consume()
                state.set(bit, true)
                waitForUpOrCancellation()?.consume()
                state.set(bit, false)
            }
        }
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .size(size)
            .background(Color.White.copy(alpha = 0.14f), CircleShape)
            .border(1.dp, overlayStroke, CircleShape)
            .then(gesture),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = overlayText, fontSize = (18 * scale).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SmallButton(
    label: String,
    onPressed: (Boolean) -> Unit,
    scale: Float,
    interactive: Boolean,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(17.dp * scale)
    val gesture = if (interactive) {
        Modifier.pointerInput(onPressed) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false).consume()
                onPressed(true)
                waitForUpOrCancellation()?.consume()
                onPressed(false)
            }
        }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .height(34.dp * scale)
            .background(overlayFill, shape)
            .border(1.dp, overlayStroke, shape)
            .then(gesture)
            .padding(horizontal = 14.dp * scale),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = overlayText, fontSize = (12 * scale).sp, maxLines = 1)
    }
}

@Composable
fun KeyboardPanel(modifier: Modifier = Modifier) {
    val rows = listOf("1234567890", "QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { char ->
                    KeyButton(char.toString(), androidKeyCode(char), Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            KeyButton("Shift", KeyEvent.KEYCODE_SHIFT_LEFT, Modifier.weight(1.4f))
            KeyButton("Space", KeyEvent.KEYCODE_SPACE, Modifier.weight(3f))
            KeyButton("⌫", KeyEvent.KEYCODE_DEL, Modifier.weight(1.2f))
            KeyButton("↵", KeyEvent.KEYCODE_ENTER, Modifier.weight(1.2f))
        }
    }
}

@Composable
private fun KeyButton(label: String, code: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(34.dp)
            .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .pointerInput(code) {
                if (code == 0) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    NativeCore.nativeSetKey(code, true)
                    waitForUpOrCancellation()?.consume()
                    NativeCore.nativeSetKey(code, false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = overlayText, fontSize = 12.sp, maxLines = 1)
    }
}

private fun androidKeyCode(char: Char): Int = when {
    char in 'A'..'Z' -> KeyEvent.KEYCODE_A + (char - 'A')
    char in '0'..'9' -> KeyEvent.KEYCODE_0 + (char - '0')
    else -> 0
}
