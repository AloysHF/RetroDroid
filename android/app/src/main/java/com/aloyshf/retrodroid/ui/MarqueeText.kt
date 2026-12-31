package com.aloyshf.retrodroid.ui

import androidx.compose.foundation.basicMarquee
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Single-line text that scrolls sideways when it is wider than the space
 * available. Text that fits stays still, so it can be used unconditionally on
 * names, paths and other strings whose length is not known in advance.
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
    Text(
        text = text,
        modifier = modifier.basicMarquee(
            initialDelayMillis = 1200,
            repeatDelayMillis = 1500,
            velocity = 40.dp,
        ),
        style = style,
        color = color,
        fontFamily = fontFamily,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
    )
}
