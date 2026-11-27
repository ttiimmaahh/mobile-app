package io.music_assistant.client.ui.utils

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The width of the strip that [DeviceChrome.verticalBarArea] reserves at the trailing edge, or 0 without
 * one. Content runs under the strip, so scrolling rows bleed into it and everything else stays clear of it.
 */
@Composable
fun verticalBarTrailingInset(): Dp = LocalDeviceChrome.current.verticalBarArea?.trailingInset ?: 0.dp

/** Keeps a fixed element, such as a header or a button, out of the strip. */
@Composable
fun Modifier.clearOfVerticalBar(): Modifier = padding(end = verticalBarTrailingInset())

/**
 * The scaffold padding without the strip, for a vertical list whose horizontal rows bleed under it. Each
 * element of that list then clears the strip itself ([clearOfVerticalBar]), and a scrolling row takes the
 * strip as its own content padding. Equal to the receiver where there is no strip.
 */
@Composable
fun PaddingValues.bleedingUnderVerticalBar(): PaddingValues {
    val inset = verticalBarTrailingInset()
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        top = calculateTopPadding(),
        end = (calculateEndPadding(direction) - inset).coerceAtLeast(0.dp),
        bottom = calculateBottomPadding(),
    )
}
