package com.aloyshf.retrodroid.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aloyshf.retrodroid.R

object CommunityLinks {
    const val QQ_GROUP_URL = "https://qm.qq.com/q/LAO7DKAWUC"
    const val QQ_GROUP_NUMBER = "751626861"
    const val BILIBILI_URL = "https://space.bilibili.com/522112685"

    val QqBlue = Color(0xFF12B7F5)
    val BilibiliPink = Color(0xFFFB7299)

    fun copyQqGroupNumber(context: Context) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(QQ_GROUP_NUMBER, QQ_GROUP_NUMBER))
        Toast.makeText(context, R.string.community_group_copied, Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun CommunityIcon(
    @DrawableRes icon: Int,
    background: Color,
    size: Dp = 44.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(size * 0.76f),
        )
    }
}
