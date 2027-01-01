package org.quietbox.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The speed of every animation in the app, Material's own included: MainActivity gives it to Compose. */
object AppMotion : MotionDurationScale {
    /** The switch in the settings. */
    var enabled by mutableStateOf(true)

    /** The animator scale of Android, 0 when the user removed animations there. */
    var systemScale by mutableFloatStateOf(1f)

    /** True while the splash screen still hides the first screen. */
    var contentCovered by mutableStateOf(false)

    override val scaleFactor: Float get() = if (enabled) systemScale else 0f
    val isOn: Boolean get() = scaleFactor > 0f
}

/** Past the target and back, as on the website. */
val Overshoot = CubicBezierEasing(0.34f, 1.48f, 0.64f, 1f)

/** Rises into place when it is first shown. What is lower on the screen comes later. */
@Composable
fun Modifier.appear(): Modifier {
    val shown = remember { Animatable(if (AppMotion.isOn) 0f else 1f) }
    val density = LocalDensity.current.density
    var top by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        if (shown.value == 1f) return@LaunchedEffect
        // the limit is for launches where Android shows no splash screen and so never uncovers it
        withTimeoutOrNull(1_000) { snapshotFlow { AppMotion.contentCovered }.first { !it } }
        withFrameNanos {} // laid out by now, so the position is known
        shown.animateTo(1f, tween(460, delayMillis = top.toInt().coerceIn(0, 800) / 4, easing = Overshoot))
    }
    return onPlaced { if (shown.value == 0f) top = it.positionInRoot().y / density }
        .graphicsLayer {
            val p = shown.value
            // otherwise every tile that fades in gets a buffer of its own
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = p.coerceIn(0f, 1f)
            translationY = (1f - p) * 36.dp.toPx()
            scaleX = 0.94f + 0.06f * p
            scaleY = scaleX
        }
}

/** Jumps out of nothing when it is first shown, for marks and labels. */
@Composable
fun Modifier.popIn(turn: Float = 0f): Modifier {
    val shown = remember { Animatable(if (AppMotion.isOn) 0f else 1f) }
    LaunchedEffect(Unit) {
        shown.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    return graphicsLayer {
        scaleX = shown.value
        scaleY = shown.value
        rotationZ = (shown.value - 1f) * turn
    }
}

/** Sinks a little while it is held. */
@Composable
fun Modifier.pressScale(interaction: InteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "press",
    )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Points down, and turns over when what it belongs to is open. */
@Composable
fun ExpandArrow(expanded: Boolean, tint: Color = LocalContentColor.current) {
    val turn = animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "arrow",
    )
    Icon(
        imageVector = Icons.Rounded.KeyboardArrowDown,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.graphicsLayer { rotationZ = turn.value },
    )
}

private class AnimatedRow<T>(val key: Any, var item: T, var index: Int, shown: Boolean) {
    val state = MutableTransitionState(shown)
}

/**
 * The rows of a column. New ones open and removed ones close. With [moves] the others glide to a new place; not for
 * rows that change their own height, those never settle.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun <T> AnimatedRows(items: List<T>, key: (T) -> Any, moves: Boolean = false, content: @Composable (index: Int, item: T) -> Unit) {
    val rows = remember { mutableStateListOf<AnimatedRow<T>>() }
    remember(items) {
        val old = rows.toList()
        val next = items.mapIndexedTo(mutableListOf()) { index, item ->
            old.find { it.key == key(item) }?.also { it.item = item; it.index = index }
                ?: AnimatedRow(key(item), item, index, shown = old.isEmpty())
        }
        next.forEach { it.state.targetState = true }
        // removed rows stay where they were until they have closed
        old.forEachIndexed { index, row ->
            if (row !in next) {
                row.state.targetState = false
                next.add(index.coerceAtMost(next.size), row)
            }
        }
        rows.clear()
        rows.addAll(next)
    }
    LookaheadScope {
        rows.forEach { row ->
            key(row.key) {
                AnimatedVisibility(
                    visibleState = row.state,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
                    modifier = if (moves) Modifier.animateBounds(this) else Modifier,
                ) {
                    content(row.index, row.item)
                }
            }
        }
    }
    val gone = rows.filter { it.state.isIdle && !it.state.currentState }
    LaunchedEffect(gone) { rows.removeAll(gone) }
}
