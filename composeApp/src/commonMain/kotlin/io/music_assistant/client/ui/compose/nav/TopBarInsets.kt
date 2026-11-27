package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.union
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.music_assistant.client.ui.utils.verticalBarTrailingInset

/**
 * The window insets of a top app bar. Beside a vertical bar area they also keep the actions out of the strip, while
 * the background of the bar still runs under it. [base] can already hold the horizontal safe area that the strip
 * comes from, so the two are united, not added: the actions then end one strip from the edge. Equal to [base] without
 * a strip.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun topBarWindowInsets(base: WindowInsets = TopAppBarDefaults.windowInsets): WindowInsets {
    val inset = verticalBarTrailingInset()
    if (inset <= 0.dp) return base
    return when (LocalLayoutDirection.current) {
        LayoutDirection.Ltr -> base.union(WindowInsets(right = inset))
        LayoutDirection.Rtl -> base.union(WindowInsets(left = inset))
    }
}
