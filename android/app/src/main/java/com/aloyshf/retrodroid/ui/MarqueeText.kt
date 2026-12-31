package com.aloyshf.retrodroid.ui

import android.os.SystemClock
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Delay before a held entry starts scrolling, in milliseconds. */
private const val MarqueeStartDelayMillis = 400

/** How long after a release its click still belongs to that press. */
private const val ClickAfterReleaseMillis = 500

/** Whether the entry around a [MarqueeText] is currently being held. */
private val LocalMarqueePressed = staticCompositionLocalOf { false }

/**
 * Press state of one clickable entry. The entry applies [marqueePress] to its
 * container and wraps its click action in [onClick], so a hold long enough to
 * scroll the text reveals it without also activating the entry on release.
 */
@Stable
class MarqueePressState internal constructor() {
    internal var pressed by mutableStateOf(false)
        private set

    private var pressStartedAt = 0L
    private var pressEndedAt = 0L
    private var lastPressDuration = 0L

    internal fun pressStarted() {
        pressStartedAt = SystemClock.uptimeMillis()
        lastPressDuration = 0L
        pressed = true
    }

    internal fun pressEnded(cancelled: Boolean) {
        val now = SystemClock.uptimeMillis()
        lastPressDuration = if (cancelled) 0L else now - pressStartedAt
        pressEndedAt = now
        pressed = false
    }

    /** Runs [action] unless the finished press was a hold that scrolled. */
    fun onClick(action: () -> Unit) {
        val now = SystemClock.uptimeMillis()
        val held = if (pressed) {
            now - pressStartedAt >= MarqueeStartDelayMillis
        } else {
            lastPressDuration >= MarqueeStartDelayMillis && now - pressEndedAt <= ClickAfterReleaseMillis
        }
        if (held) {
            lastPressDuration = 0L
        } else {
            action()
        }
    }
}

@Composable
fun rememberMarqueePressState(): MarqueePressState = remember { MarqueePressState() }

/**
 * Tracks presses on the entry that owns this modifier without consuming the
 * pointer, so the entry's own click still works. Observing the initial pass
 * records the press before the click handler runs on release.
 */
fun Modifier.marqueePress(state: MarqueePressState): Modifier = pointerInput(state) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        state.pressStarted()
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.none { it.pressed }) break
            }
            state.pressEnded(cancelled = false)
        } finally {
            if (state.pressed) state.pressEnded(cancelled = true)
        }
    }
}

/** Lets [MarqueeText] children scroll while the entry's [state] is held. */
@Composable
fun MarqueePressScope(state: MarqueePressState, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMarqueePressed provides state.pressed, content = content)
}

/**
 * Press area for text that has no click action of its own (top bar titles and
 * paths): holding the area scrolls its [MarqueeText] children.
 */
@Composable
fun MarqueePressArea(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val press = rememberMarqueePressState()
    MarqueePressScope(press) {
        Box(modifier.marqueePress(press)) {
            content()
        }
    }
}

/**
 * Single-line text that shows an ellipsis at rest and scrolls sideways while
 * its entry is held, revealing the full string. Text that fits never moves.
 */
@Composable
fun MarqueeText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null,
) {
    val pressed = LocalMarqueePressed.current
    Text(
        text = text,
        modifier = if (pressed) {
            modifier.basicMarquee(
                initialDelayMillis = MarqueeStartDelayMillis,
                repeatDelayMillis = 800,
                velocity = 40.dp,
            )
        } else {
            modifier
        },
        style = style,
        color = color,
        fontFamily = fontFamily,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
        overflow = if (pressed) TextOverflow.Clip else TextOverflow.Ellipsis,
    )
}
