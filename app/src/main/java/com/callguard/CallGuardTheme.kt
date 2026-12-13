package com.callguard

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat

internal enum class AppTheme(val label: String) {
    AMOLED("AMOLED"), LIGHT("Claro"), DARK("Oscuro"), SYSTEM("Sistema")
}

@Composable
internal fun CallGuardTheme(theme: AppTheme, accent: Int = 0, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val light = theme == AppTheme.LIGHT || (theme == AppTheme.SYSTEM && !isSystemInDarkTheme())
    val colors = when {
        theme == AppTheme.SYSTEM && Build.VERSION.SDK_INT >= 31 ->
            if (light) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
        light -> lightColorScheme(primary = Color(0xFF125CA6), background = Color(0xFFF1F4FA), surface = Color.White)
        else -> darkColorScheme(primary = Color(0xFF97C7FF), onPrimary = Color(0xFF092E55),
            background = if (theme == AppTheme.AMOLED) Color.Black else Color(0xFF101521),
            surface = if (theme == AppTheme.AMOLED) Color(0xFF15171C) else Color(0xFF1C2331))
    }
    SideEffect {
        (context as? MainActivity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
    }
    val palette = if (light) listOf(colors.primary, Color(0xFF006B53), Color(0xFF7343AB), Color(0xFF944500))
        else listOf(colors.primary, Color(0xFF70E5BA), Color(0xFFD3ADFF), Color(0xFFFFB477))
    val selected = palette.getOrElse(accent) { colors.primary }
    MaterialTheme(colorScheme = if (accent == 0) colors else colors.copy(primary = selected,
        onPrimary = if (light) Color.White else Color.Black, secondaryContainer = selected.copy(alpha = 0.22f),
        onSecondaryContainer = selected), content = content)
}
