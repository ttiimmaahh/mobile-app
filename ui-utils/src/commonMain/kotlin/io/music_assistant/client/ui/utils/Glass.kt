package io.music_assistant.client.ui.utils

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource

/**
 * The backdrop of the glass capsules (see [glassBackground]). Null where there is no glass, so a
 * capsule then falls back to a plain translucent fill.
 */
private val LocalGlassState: ProvidableCompositionLocal<HazeState?> = compositionLocalOf { null }

/**
 * Makes the content that carries [glassSource] visible to every [glassBackground] below. With
 * [enabled] false the local stays null, so the layout and the composition stay as they were.
 */
@Composable
fun ProvideGlass(enabled: Boolean, content: @Composable () -> Unit) {
    // The state is kept while [enabled] changes, so the content below does not leave the composition.
    val state = remember { HazeState() }
    val edge = remember { ScrollEdgeState() }
    CompositionLocalProvider(
        LocalGlassState provides state.takeIf { enabled },
        // The scroll edge effect belongs to the glass layouts and nowhere else.
        LocalScrollEdge provides edge.takeIf { enabled },
        content = content,
    )
}

/**
 * Marks the content that a [glassBackground] blurs. It must not be an ancestor of that capsule, so
 * put it on a sibling of the capsule. A source with a higher [zIndex] draws over the sources below it, so give it to
 * the one that covers the others, whatever order they were composed in. A no-op outside [ProvideGlass].
 */
@Composable
fun Modifier.glassSource(zIndex: Float = 0f): Modifier =
    LocalGlassState.current?.let { hazeSource(it, zIndex = zIndex) } ?: this

/**
 * The glass material of the floating capsules: the blurred backdrop, a tint from the theme, and a
 * hairline outline. Clips to [shape]. Pair it with the content color of the surface.
 */
@Composable
fun Modifier.glassBackground(shape: Shape): Modifier {
    val state = LocalGlassState.current
    val colors = MaterialTheme.colorScheme
    val tint = colors.surfaceContainerHigh.copy(alpha = GLASS_TINT_ALPHA)
    val scrim = colors.surface.copy(alpha = GLASS_SCRIM_ALPHA)
    val backdrop = backdropDamping(light = colors.surface.luminance() > 0.5f)
    val outline = colors.outline.copy(alpha = GLASS_OUTLINE_ALPHA)
    val fill = if (state != null) {
        Modifier.hazeBlur(
            input = HazeInput.Sources(state),
            style = HazeBlurStyle {
                blurRadius(GLASS_BLUR_RADIUS)
                noiseFactor(0f)
                colorEffects(listOf(backdrop, HazeColorEffect.tint(tint), HazeColorEffect.tint(scrim)))
                // Where blur is not available the tint alone must keep the content readable.
                fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = GLASS_FALLBACK_ALPHA)))
            },
        )
    } else {
        Modifier.background(tint.copy(alpha = GLASS_FALLBACK_ALPHA))
    }
    return clip(shape).then(fill).border(0.5.dp, outline, shape)
}

/**
 * Pulls the backdrop towards black (dark theme) or white (light theme), keeping [GLASS_BACKDROP_KEEP] of its
 * contrast and its hue. Without it, a white backdrop under a light-on-dark capsule leaves the text at 2.6:1.
 */
private fun backdropDamping(light: Boolean): HazeColorEffect {
    val keep = GLASS_BACKDROP_KEEP
    // Compose takes the offset in 0..255, like the Android color matrix.
    val offset = if (light) (1f - keep) * COLOR_MAX else 0f
    return HazeColorEffect.colorFilter(
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    keep, 0f, 0f, 0f, offset,
                    0f, keep, 0f, 0f, offset,
                    0f, 0f, keep, 0f, offset,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        ),
    )
}

private val GLASS_BLUR_RADIUS = 28.dp

// Contrast of the title (on surface) and of the subtitle (on surface variant) with the default theme colors, from the
// blend backdrop -> damping -> tint -> scrim, over a white, a black and a saturated red backdrop, in light and dark:
// at least 6.7:1 and 4.9:1. Without the damping, and with a 25% scrim, a white backdrop under the dark theme gave 2.6:1.
// Icons in the content color have the same contrast as the title.
private const val GLASS_BACKDROP_KEEP = 0.4f
private const val GLASS_TINT_ALPHA = 0.35f
private const val GLASS_FALLBACK_ALPHA = 0.9f
private const val GLASS_SCRIM_ALPHA = 0.1f
private const val COLOR_MAX = 255f
private const val GLASS_OUTLINE_ALPHA = 0.35f
