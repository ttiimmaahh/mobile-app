package io.music_assistant.client.ui.utils

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

/**
 * Whether the bottom bars of the compact layout float over the content as glass, as in Apple Music: a tab
 * capsule, a round Search button and the mini player. `App` provides it, and only iOS passes true. A window
 * with a vertical bar area (iPhone Duo) has its own floating bars and ignores it, and so does a window that
 * shows the navigation rail.
 */
val LocalFloatingGlassBars = compositionLocalOf { false }

/**
 * The state of the floating bars while the navigation layout shows them, and null everywhere else. The layout
 * provides it, so the mini player and the screens find out that they float over the content.
 */
val LocalFloatingBarsState = compositionLocalOf<FloatingBarsState?> { null }

/**
 * Whether the platform asks for reduced motion. The floating bars then switch instantly instead of animating.
 * `App` provides it. Android animations already follow the system animation scale.
 */
val LocalReduceMotion = compositionLocalOf<() -> Boolean> { { false } }

/** The sizes of the floating bars. The row is the tab capsule and the Search button. */
object FloatingBarsMetrics {
    val RowHeight = 64.dp
    val SideMargin = 16.dp

    /** Between two bars. */
    val Gap = 8.dp

    /** The width of the tab capsule while it shows one icon only. */
    val CollapsedTabWidth = 72.dp
    val MinBottomMargin = 12.dp

    const val COLLAPSE_MILLIS = 300

    private const val TAB_END = 1f / 3f
    private const val PLAYER_WIDTH_END = 2f / 3f

    // One progress value (0 expanded, 1 collapsed) drives all three bars in three stages, so that their bounds never
    // overlap, in either direction: the tab capsule shrinks, then the player narrows above the row, then it drops
    // into the row. Expanding runs the stages in reverse.
    fun tabFraction(progress: Float) = stage(progress, 0f, TAB_END)

    fun playerWidthFraction(progress: Float) = stage(progress, TAB_END, PLAYER_WIDTH_END)

    fun playerDropFraction(progress: Float) = stage(progress, PLAYER_WIDTH_END, 1f)

    private fun stage(progress: Float, from: Float, to: Float) = ((progress - from) / (to - from)).coerceIn(0f, 1f)
}

/** The distance from the bottom of the window to the row: the system bar, and at least [FloatingBarsMetrics.MinBottomMargin]. */
@Composable
fun floatingBarsBottomMargin(): Dp = maxOf(
    WindowInsets.systemBars.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding(),
    FloatingBarsMetrics.MinBottomMargin,
)

/** True while the keyboard is up. The bars hide then, like the tab bar of Apple Music, and keep no padding. */
@Composable
fun floatingBarsHiddenByKeyboard(): Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0

/**
 * Whether the row is collapsed: the tab capsule shows one icon, and the mini player sits in the row. Content that
 * scrolls down collapses it, content that scrolls up or reaches its top expands it.
 */
@Stable
class FloatingBarsState(private val thresholdPx: Float, private val expandThresholdPx: Float = thresholdPx) {
    var collapsed by mutableStateOf(false)
        private set

    /** The key of the entry that is on top. Motion of any other entry is not for the bars. */
    var activeEntryKey: Any? = null

    private val animatable = Animatable(0f)

    /** 0 while the row is expanded and 1 while it is collapsed. The one value that all the bars follow. */
    val progress: State<Float> = animatable.asState()

    // The distance that the content moved down (negative) since the row last expanded.
    private var travel = 0f

    // The distance that the finger went down in one direction. The page header slides back in before the content
    // moves, and takes this motion for itself, so the content alone would not show it.
    private var upTravel = 0f

    // True after the user expanded the bars while the content was still flinging: the rest of that fling must not
    // collapse them again. A new drag or the end of the fling ends it.
    private var settling = false

    fun expand() {
        travel = 0f
        upTravel = 0f
        collapsed = false
    }

    /** The user expanded the bars, for example with a tap on the small capsule. */
    fun expandByUser() {
        expand()
        settling = true
    }

    // A fling that goes on after an expansion by the user does not count. A drag does, and ends that.
    private fun ignores(source: NestedScrollSource): Boolean {
        if (source == NestedScrollSource.UserInput) settling = false
        return settling
    }

    /**
     * Collapsing counts the motion that the content really made, so a short list or a list at its end changes
     * nothing. Expanding follows the intent of the finger: a drag towards the top counts whoever takes the motion.
     */
    val nestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (ignores(source)) return Offset.Zero
            when {
                available.y > 0f -> {
                    upTravel += available.y
                    if (upTravel >= expandThresholdPx) expand()
                }
                available.y < 0f -> upTravel = 0f
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!settling && available.y > 0f) expand()
            return Velocity.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (ignores(source)) return Offset.Zero
            val moved = consumed.y
            when {
                moved > 0f -> expand()
                moved < 0f -> {
                    travel = (travel + moved).coerceAtLeast(-thresholdPx)
                    if (travel <= -thresholdPx) collapsed = true
                }
                // The finger goes down and the content cannot follow: it is at its top.
                available.y > 0f -> expand()
            }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (!settling && available.y > 0f) expand()
            settling = false
            return Velocity.Zero
        }
    }

    internal suspend fun follow(reduceMotion: () -> Boolean) {
        snapshotFlow { collapsed }.collectLatest { isCollapsed ->
            val target = if (isCollapsed) 1f else 0f
            if (reduceMotion()) {
                animatable.snapTo(target)
            } else {
                animatable.animateTo(target, tween(FloatingBarsMetrics.COLLAPSE_MILLIS))
            }
        }
    }
}

@Composable
fun rememberFloatingBarsState(): FloatingBarsState {
    val density = LocalDensity.current
    val state = remember(density) { FloatingBarsState(with(density) { 12.dp.toPx() }, with(density) { 8.dp.toPx() }) }
    val reduceMotion = LocalReduceMotion.current
    LaunchedEffect(state) { state.follow(reduceMotion) }
    return state
}

/**
 * Lets the floating bars follow the scrolling of the content below this modifier. Put it on the screens only: the
 * expanded player covers the bars and must not move them. A no-op where the bars do not float.
 */
@Composable
fun Modifier.trackFloatingBars(): Modifier {
    val state = LocalFloatingBarsState.current ?: return this
    val entryKey = LocalScrollEntryKey.current
    return nestedScroll(remember(state, entryKey) { state.connectionFor(entryKey) })
}

// Checked when the callback comes, not when the modifier is attached: a screen that leaves can still call, through
// a parent that it has cached, while it is detached.
private fun FloatingBarsState.connectionFor(entryKey: Any?): NestedScrollConnection = object : NestedScrollConnection {
    private fun owned() = entryKey == activeEntryKey

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (owned()) nestedScrollConnection.onPreScroll(available, source) else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (owned()) nestedScrollConnection.onPostScroll(consumed, available, source) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (owned()) nestedScrollConnection.onPreFling(available) else Velocity.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (owned()) nestedScrollConnection.onPostFling(consumed, available) else Velocity.Zero
}

/** Expands the floating bars whenever [key] changes, for example the active screen: a new screen starts at its top. */
@Composable
fun ExpandFloatingBarsOn(key: Any?) {
    val state = LocalFloatingBarsState.current
    LaunchedEffect(state, key) { state?.expand() }
}
