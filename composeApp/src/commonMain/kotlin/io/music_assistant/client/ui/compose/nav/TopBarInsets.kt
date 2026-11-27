package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import io.music_assistant.client.ui.utils.verticalBarTrailingInset

/**
 * The window insets of a top app bar. Beside a vertical bar area they also keep the actions out of the strip, while
 * the background of the bar still runs under it. Equal to [base] without one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun topBarWindowInsets(base: WindowInsets = TopAppBarDefaults.windowInsets): WindowInsets {
    val inset = verticalBarTrailingInset()
    return when (LocalLayoutDirection.current) {
        LayoutDirection.Ltr -> base.add(WindowInsets(right = inset))
        LayoutDirection.Rtl -> base.add(WindowInsets(left = inset))
    }
}
