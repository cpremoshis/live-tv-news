package com.livenews.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.livenews.core.data.Channel

/** Bottom "now watching" banner shown after a channel change or on OK. */
@Composable
fun InfoBanner(
    channel: Channel,
    logo: String?,
    place: String,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
) {
    val now = rememberNow()
    Row(
        modifier
            .fillMaxWidth()
            .background(Palette.Background)
            .padding(start = SafeH, end = SafeH, bottom = SafeV, top = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChannelLogo(
            model = logo,
            name = channel.name,
            modifier = Modifier.size(width = 128.dp, height = 72.dp),
            padding = 10.dp,
        )
        Spacer(Modifier.width(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${channel.number}", color = Palette.TextDim, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(channel.name, color = Palette.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                LiveBadge()
                if (isFavorite) Text("★", color = Color(0xFFFFC94D), fontSize = 18.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BroadcastIcon(color = Palette.TextDim, size = 15.dp, modifier = Modifier.offset(y = (-2).dp))
                Spacer(Modifier.width(6.dp))
                Text(place, color = Palette.TextDim, fontSize = 14.sp)
                channel.language?.let { language ->
                    Text("  ·  ", color = Palette.TextDim, fontSize = 14.sp)
                    LanguageIcon(color = Palette.TextDim, size = 15.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(language, color = Palette.TextDim, fontSize = 14.sp)
                }
            }
            Row(
                Modifier.padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                KeyHint(setOf(DPad.Up, DPad.Down), "Change channel")
                KeyHint(setOf(DPad.Left), "Channel list")
                KeyHint(setOf(DPad.Right), "Multi-view")
                Text("BACK  Guide", color = Palette.Hint, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.weight(1f))
        Text(formatTime(now), color = Palette.Text, fontSize = 22.sp)
    }
}
