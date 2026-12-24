package org.quietbox.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import org.quietbox.android.data.ThemeMode

@Immutable
data class QuietboxSemanticColors(
    val warn: Color,
    val errorText: Color,
)

val LocalQuietboxColors = staticCompositionLocalOf {
    QuietboxSemanticColors(
        warn = QuietboxPalette.WarnDark,
        errorText = QuietboxPalette.ErrorDark,
    )
}

@Composable
fun QuietboxTheme(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    accentHex: String,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> QuietboxPalette.darkScheme(QuietboxPalette.parseOrDefault(accentHex))
        else -> QuietboxPalette.lightScheme(QuietboxPalette.parseOrDefault(accentHex))
    }

    val semantic = if (darkTheme) {
        QuietboxSemanticColors(warn = QuietboxPalette.WarnDark, errorText = colorScheme.error)
    } else {
        QuietboxSemanticColors(warn = QuietboxPalette.WarnLight, errorText = colorScheme.error)
    }

    CompositionLocalProvider(LocalQuietboxColors provides semantic) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
