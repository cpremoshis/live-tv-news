package com.livenews.phone.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Same colors as the TV app: solid panels, no transparency. */
object Palette {
    val Background = Color(0xFF0B0F17)
    val Panel = Color(0xFF151B26)
    val Block = Color(0xFF1C2433)
    val Highlight = Color(0xFFE8ECF2)
    val OnHighlight = Color(0xFF0B0F17)
    val Text = Color(0xFFE8ECF2)
    val TextDim = Color(0xFF9AA4B5)
    val Live = Color(0xFFE53935)
    val LogoTile = Color(0xFFF2F4F7)
    val Hint = Color(0xFF6E7787)
    val Star = Color(0xFFFFC94D)
    /** Swipe actions on guide rows: Pin, and Favorite in a deeper shade beside it. */
    val Action = Color(0xFF2F6BDB)
    val ActionDeep = Color(0xFF24519F)
}

@Composable
fun LiveNewsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Live,
            background = Palette.Background,
            surface = Palette.Panel,
            surfaceVariant = Palette.Block,
            onSurface = Palette.Text,
            onBackground = Palette.Text,
        ),
        content = content,
    )
}
