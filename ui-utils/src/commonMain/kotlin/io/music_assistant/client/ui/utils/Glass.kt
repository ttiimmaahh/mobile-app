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
import androidx.compose.ui.graphics.Shape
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
    CompositionLocalProvider(LocalGlassState provides state.takeIf { enabled }, content = content)
}

/**
 * Marks the content that a [glassBackground] blurs. It must not be an ancestor of that capsule, so
 * put it on a sibling of the capsule. A no-op outside [ProvideGlass].
 */
@Composable
fun Modifier.glassSource(): Modifier = LocalGlassState.current?.let { hazeSource(it) } ?: this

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
    val outline = colors.outline.copy(alpha = GLASS_OUTLINE_ALPHA)
    val fill = if (state != null) {
        Modifier.hazeBlur(
            input = HazeInput.Sources(state),
            style = HazeBlurStyle {
                blurRadius(GLASS_BLUR_RADIUS)
                noiseFactor(0f)
                // The second tint keeps text readable over light artwork. Both come from the theme, so it holds in light and
                // dark.
                colorEffects(listOf(HazeColorEffect.tint(tint), HazeColorEffect.tint(scrim)))
                // Where blur is not available the tint alone must keep the content readable.
                fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = GLASS_FALLBACK_ALPHA)))
            },
        )
    } else {
        Modifier.background(tint.copy(alpha = GLASS_FALLBACK_ALPHA))
    }
    return clip(shape).then(fill).border(0.5.dp, outline, shape)
}

private val GLASS_BLUR_RADIUS = 28.dp
private const val GLASS_TINT_ALPHA = 0.35f
private const val GLASS_FALLBACK_ALPHA = 0.9f
private const val GLASS_SCRIM_ALPHA = 0.25f
private const val GLASS_OUTLINE_ALPHA = 0.35f
