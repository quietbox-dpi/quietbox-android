package org.quietbox.android.ui.theme

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.max
import org.quietbox.android.data.ThemeMode
import org.quietbox.android.ui.components.AppMotion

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

/** Material's type scale without the wide letter spacing, as on iOS. */
private val Typography = Typography().run {
    copy(
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(letterSpacing = 0.sp),
    )
}

private data class ThemeChoice(val dark: Boolean, val dynamic: Boolean, val accentHex: String)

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

    Reveal(ThemeChoice(darkTheme, dynamicColor, accentHex)) { choice ->
        val colorScheme = when {
            choice.dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val context = LocalContext.current
                if (choice.dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            choice.dark -> QuietboxPalette.darkScheme(QuietboxPalette.parseOrDefault(choice.accentHex))
            else -> QuietboxPalette.lightScheme(QuietboxPalette.parseOrDefault(choice.accentHex))
        }

        val semantic = QuietboxSemanticColors(
            warn = if (choice.dark) QuietboxPalette.WarnDark else QuietboxPalette.WarnLight,
            errorText = colorScheme.error,
        )

        CompositionLocalProvider(LocalQuietboxColors provides semantic) {
            MaterialExpressiveTheme(
                colorScheme = colorScheme,
                // the outer corners of the tiles, as on iOS
                shapes = Shapes(large = RoundedCornerShape(20.dp)),
                typography = Typography,
                content = content,
            )
        }
    }
}

/**
 * Shows a new [wanted] theme in a circle that grows from the last touch. Around it stays one picture of the old theme,
 * so the screen is composed once and not for every frame.
 */
@Composable
private fun Reveal(wanted: ThemeChoice, content: @Composable (ThemeChoice) -> Unit) {
    var shown by remember { mutableStateOf(wanted) }
    var old by remember { mutableStateOf<ImageBitmap?>(null) }
    var touch by remember { mutableStateOf(Offset.Zero) }
    val grown = remember { Animatable(1f) }
    val screen = rememberGraphicsLayer()

    LaunchedEffect(wanted) {
        if (wanted != shown) {
            // without a picture the theme just changes
            old = if (AppMotion.isOn) runCatching { screen.toImageBitmap() }.getOrNull() else null
            grown.snapTo(0f)
            shown = wanted
        }
        grown.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        old = null
    }

    Box(
        modifier = Modifier
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { touch = it.position }
                    }
                }
            }
            .drawWithContent {
                screen.record { this@drawWithContent.drawContent() }
                drawLayer(screen)
                old?.let { picture ->
                    val reach = hypot(max(touch.x, size.width - touch.x), max(touch.y, size.height - touch.y))
                    val hole = Path().apply { addOval(Rect(touch, reach * grown.value)) }
                    clipPath(hole, ClipOp.Difference) { drawImage(picture) }
                }
            },
    ) {
        content(shown)
    }
}
