package io.music_assistant.client.ui.compose.nav

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import io.music_assistant.client.ui.utils.LocalScrollEntryKey
import io.music_assistant.client.ui.utils.trackFloatingBars
import io.music_assistant.client.ui.utils.trackScrollEdge

/**
 * The content of one navigation entry. While it is [observed] (the entry on top), the floating bars and the edge
 * effect follow its scrolling. The call site of [content] is the same in both cases, so the screen is not composed
 * again when this changes. The box passes the minimum constraints on, so a short screen still fills the scene, as it
 * does without this box.
 */
@Composable
fun ScrollObservedEntry(entryKey: Any?, observed: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalScrollEntryKey provides entryKey) {
        Box(
            modifier = Modifier.then(if (observed) Modifier.trackFloatingBars().trackScrollEdge() else Modifier),
            propagateMinConstraints = true,
        ) {
            content()
        }
    }
}
