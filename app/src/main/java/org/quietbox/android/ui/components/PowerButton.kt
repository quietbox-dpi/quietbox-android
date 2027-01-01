package org.quietbox.android.ui.components

import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.vpn.LinkState

/**
 * The button from the website (Hero.astro), with its sizes, colours and timings. Its wavy outline also makes what the
 * site does not have: it hurries while connecting, bursts over the screen once connected, and falls back when it is
 * turned off.
 */
@Composable
fun PowerButton(
    linkState: LinkState,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isOn = linkState == LinkState.CONNECTED

    val state = updateTransition(isOn, label = "power")
    val awake = linkState != LinkState.DISCONNECTED
    val haloColor by animateColorAsState(if (awake) colors.primary else colors.outline, tween(320, easing = Standard), label = "halo")
    val haloAlpha by animateFloatAsState(if (awake) 0.34f else 0.14f, tween(420, easing = Emphasized), label = "haloAlpha")
    val ringColor by state.animateColor({ tween(320, easing = Standard) }, "ring") { if (it) colors.primary else colors.outlineVariant }
    val coreColor by state.animateColor({ tween(340, easing = Emphasized) }, "core") { if (it) colors.primary else colors.surfaceContainerHigh }
    val iconColor by state.animateColor({ tween(340, easing = Emphasized) }, "icon") { if (it) colors.onPrimary else colors.onSurfaceVariant }
    val coreScale by state.animateFloat({ tween(420, easing = Overshoot) }, "coreScale") { if (it) 1f else 0.93f }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ringScale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(340, easing = Overshoot), label = "ringScale")
    val ringCorner by animateIntAsState(if (pressed) 40 else 50, tween(300, easing = Overshoot), label = "ringCorner")
    val coreCorner by animateIntAsState(if (pressed) 36 else 50, tween(320, easing = Overshoot), label = "coreCorner")

    // turns while on, faster while connecting, and keeps its angle while off
    val spin = remember { Animatable(0f) }
    LaunchedEffect(linkState, AppMotion.isOn) {
        if (linkState == LinkState.DISCONNECTED || !AppMotion.isOn) return@LaunchedEffect
        val turn = if (isOn) 26_000 else 2_600
        spin.animateTo(spin.value % 360f + 360f, infiniteRepeatable(tween(turn, easing = LinearEasing)))
    }
    val breath = remember { Animatable(0f) }
    LaunchedEffect(linkState, AppMotion.isOn) {
        if (linkState == LinkState.CONNECTING && AppMotion.isOn) {
            breath.animateTo(1f, infiniteRepeatable(tween(620, easing = FastOutSlowInEasing), RepeatMode.Reverse))
        } else {
            breath.animateTo(0f, tween(200))
        }
    }

    val haptics = LocalHapticFeedback.current
    val burst = remember { Animatable(1f) }
    val fallBack = remember { Animatable(1f) }
    val kick = remember { Animatable(1f) }
    val echo = remember { Animatable(1f) }
    var before by remember { mutableStateOf(linkState) }
    LaunchedEffect(linkState, AppMotion.isOn) {
        val was = before
        before = linkState
        if (was != linkState && linkState != LinkState.CONNECTING) {
            haptics.performHapticFeedback(if (isOn) HapticFeedbackType.Confirm else HapticFeedbackType.ToggleOff)
        }
        if (!AppMotion.isOn) return@LaunchedEffect
        coroutineScope {
            if (isOn && was != linkState) {
                launch { kick.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 320f), initialVelocity = 5f) }
                burst.snapTo(0f)
                burst.animateTo(1f, tween(1_500, easing = LinearEasing))
            }
            if (was == LinkState.CONNECTED && !isOn) {
                burst.snapTo(1f)
                echo.snapTo(1f)
                fallBack.snapTo(0f)
                fallBack.animateTo(1f, tween(620, easing = LinearEasing))
            }
            if (isOn) {
                echo.snapTo(0f)
                echo.animateTo(1f, infiniteRepeatable(tween(4_800, easing = LinearEasing)))
            }
        }
    }

    val haloData = stringResource(R.string.path_halo)
    val halo = remember(haloData) { PathParser().parsePathString(haloData).toPath() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size((172 * Scale).dp)
            .drawBehind {
                val b = burst.value
                if (b < 1f) {
                    val glow = LinearOutSlowInEasing.transform((b * 1.6f).coerceAtMost(1f))
                    val radius = size.minDimension * (0.4f + 1.5f * glow)
                    drawCircle(
                        brush = Brush.radialGradient(listOf(colors.primary, Color.Transparent), center, radius),
                        radius = radius,
                        alpha = 0.5f * (1f - glow),
                    )
                    repeat(3) { ring ->
                        // each starts a little after the one before it
                        val t = ((b - ring * 0.14f) / 0.72f).coerceIn(0f, 1f)
                        val out = LinearOutSlowInEasing.transform(t)
                        if (t > 0f) wave(halo, colors.primary, 0.75f * (1f - t), 0.9f + (3.6f - ring * 0.6f) * out, spin.value + 70f * out + 20f * ring, 5f)
                    }
                }
                val f = fallBack.value
                if (f < 1f) {
                    repeat(2) { ring ->
                        val t = ((f - ring * 0.2f) / 0.8f).coerceIn(0f, 1f)
                        wave(halo, colors.outline, 0.6f * t * (1f - t) * 4f, 2.1f - 1.4f * FastOutSlowInEasing.transform(t), spin.value - 60f * t, 4f)
                    }
                }
                // one quiet wave, then nothing for a while
                val e = (echo.value * 2.2f).coerceAtMost(1f)
                if (e < 1f) wave(halo, colors.primary, 0.3f * (1f - e), 1f + 0.75f * e, spin.value, 3f)

                wave(halo, haloColor, haloAlpha, 1f, spin.value, 3f)
            },
    ) {
        val ringShape = RoundedCornerShape(ringCorner)
        val ringMotion = Modifier.graphicsLayer {
            scaleX = ringScale * kick.value * (1f - 0.03f * breath.value)
            scaleY = scaleX
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size((132 * Scale).dp)
                .then(ringMotion)
                .clip(ringShape)
                .border(RingStroke, ringColor, ringShape)
                .clickable(interaction, ripple(), role = Role.Button, onClick = onClick)
                .semantics { contentDescription = contentDesc },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size((102 * Scale).dp)
                    .graphicsLayer {
                        scaleX = coreScale * (1f + 0.09f * breath.value)
                        scaleY = scaleX
                    }
                    .background(coreColor, RoundedCornerShape(coreCorner)),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_power),
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size((34 * Scale).dp),
                )
            }
        }
        if (linkState == LinkState.CONNECTING) {
            CircularProgressIndicator(
                strokeWidth = RingStroke,
                trackColor = Color.Transparent,
                // the button says what it does, so the ring stays silent for screen readers
                modifier = Modifier
                    .size((132 * Scale).dp)
                    .then(ringMotion)
                    .clearAndSetSemantics {},
            )
        }
    }
}

/** The wavy outline, which is drawn on a 200 grid, at [scale] times its size on the button. */
private fun DrawScope.wave(path: Path, color: Color, alpha: Float, scale: Float, turn: Float, width: Float) {
    withTransform({
        rotate(turn)
        scale(size.width / 200f * scale, size.height / 200f * scale, Offset.Zero)
        translate(center.x / (size.width / 200f * scale) - 100f, center.y / (size.height / 200f * scale) - 100f)
    }) {
        drawPath(path, color, alpha.coerceIn(0f, 1f), Stroke(width / scale))
    }
}

// website pixels, a quarter larger because here it is the main thing on the screen
private const val Scale = 1.25f
private val RingStroke = (3.5f * Scale).dp

private val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val Emphasized = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
