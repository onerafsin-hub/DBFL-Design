package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.core.model.ThemeMode

private val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun DbdflTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentColor: Color = StudioCyan,
    useDynamicColor: Boolean = false,
    fontScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.SYSTEM -> systemDark
    }
    val isAmoled = themeMode == ThemeMode.AMOLED

    val context = LocalContext.current
    val baseScheme: ColorScheme = if (useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dyn = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        if (isAmoled) {
            dyn.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainer = Color(0xFF0A0A0D),
                surfaceContainerLow = Color(0xFF050507),
                surfaceContainerHigh = Color(0xFF121218)
            )
        } else dyn
    } else if (isDark) {
        val bg = if (isAmoled) Color.Black else StudioObsidian
        val surface = if (isAmoled) Color(0xFF070709) else StudioSlate
        val surfaceHigh = if (isAmoled) Color(0xFF121318) else StudioElevated
        darkColorScheme(
            primary = accentColor,
            onPrimary = Color(0xFF071318),
            primaryContainer = lerp(bg, accentColor, 0.24f),
            onPrimaryContainer = Color.White,
            secondary = StudioCoral,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFF3A1D24),
            onSecondaryContainer = Color(0xFFFFDAD9),
            tertiary = StudioEmerald,
            background = bg,
            onBackground = Color(0xFFF2F4F8),
            surface = surface,
            onSurface = Color(0xFFF2F4F8),
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = Color(0xFFB4BCD0),
            surfaceContainer = surface,
            surfaceContainerLow = bg,
            surfaceContainerHigh = surfaceHigh,
            outline = if (isAmoled) Color(0xFF222530) else StudioBorder,
            error = Color(0xFFFF5C5C),
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = accentColor,
            onPrimary = Color.White,
            primaryContainer = lerp(Color.White, accentColor, 0.16f),
            onPrimaryContainer = Color(0xFF0F172A),
            secondary = StudioCoral,
            onSecondary = Color.White,
            secondaryContainer = Color(0xFFFFE4E6),
            onSecondaryContainer = Color(0xFF4C0519),
            tertiary = StudioEmerald,
            background = StudioPaper,
            onBackground = Color(0xFF111827),
            surface = StudioPaperCard,
            onSurface = Color(0xFF111827),
            surfaceVariant = StudioPaperElevated,
            onSurfaceVariant = Color(0xFF4B5563),
            surfaceContainer = StudioPaperCard,
            surfaceContainerLow = StudioPaper,
            surfaceContainerHigh = StudioPaperElevated,
            outline = Color(0xFFD1D5DB),
            error = Color(0xFFDC2626),
            onError = Color.White
        )
    }

    MaterialTheme(
        colorScheme = baseScheme,
        typography = buildStudioTypography(fontScale),
        shapes = StudioShapes,
        content = content
    )
}
