package com.derbal.magicremote.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object RemoteColors {
    val Background = Color(0xFFF2F3F5)
    val PadRing = Color(0xFFE3E5E9)
    val PadRingActive = Color(0xFFDCE8FF)
    val Center = Color(0xFF111111)
    val CenterMouse = Color(0xFF1F4FD8)
    val Icon = Color(0xFF2A2A2A)
    val ButtonBg = Color(0xFFFFFFFF)
    val Accent = Color(0xFF1F4FD8)
    val Ok = Color(0xFF1E9E5A)
    val Warn = Color(0xFFC77700)
    val Error = Color(0xFFC62828)
}

@Composable
fun MagicRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = RemoteColors.Accent,
            background = RemoteColors.Background,
            surface = Color.White
        ),
        content = content
    )
}
