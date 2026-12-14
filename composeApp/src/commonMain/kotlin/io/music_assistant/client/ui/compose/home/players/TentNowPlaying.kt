// Compose layout values (sizes, alphas) are visual design tokens.
@file:Suppress("MagicNumber")

package io.music_assistant.client.ui.compose.home.players

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import coil3.compose.AsyncImage
import io.music_assistant.client.data.hasFavoritableStreamTrack
import io.music_assistant.client.data.model.client.PlayerData
import io.music_assistant.client.data.model.client.QualityTier
import io.music_assistant.client.data.model.client.activeItemId
import io.music_assistant.client.data.model.client.chapterSeekSeconds
import io.music_assistant.client.data.model.client.items.AppMediaItem
import io.music_assistant.client.data.model.client.items.PodcastEpisode
import io.music_assistant.client.data.model.client.items.Track
import io.music_assistant.client.data.model.client.items.canBeFavorited
import io.music_assistant.client.data.model.client.qualityTier
import io.music_assistant.client.imageloader.rememberArtworkRequest
import io.music_assistant.client.ui.alphaOn
import io.music_assistant.client.ui.compose.common.LocalGrantedScopes
import io.music_assistant.client.ui.compose.common.action.PlayerAction
import io.music_assistant.client.ui.compose.common.boundedModalSheet
import io.music_assistant.client.ui.compose.common.icons.VolumeIcon
import io.music_assistant.client.ui.compose.common.icons.VolumeMutedIcon
import io.music_assistant.client.ui.compose.common.painters.rememberPlaceholderPainter
import io.music_assistant.client.ui.compose.common.rememberAnimatedPlayerColors
import io.music_assistant.client.ui.compose.common.rememberDynamicColorsEnabled
import io.music_assistant.client.ui.compose.common.rememberExtractedColorsSource
import io.music_assistant.client.ui.compose.common.viewmodel.ActionsViewModel
import io.music_assistant.client.ui.compose.home.HomeScreenViewModel
import io.music_assistant.client.ui.compose.home.Queue
import io.music_assistant.client.ui.compose.home.selectedPlayer
import io.music_assistant.client.ui.compose.provider.ProviderViewModel
import io.music_assistant.client.ui.inactive
import io.music_assistant.client.utils.formatDuration
import kotlinx.coroutines.flow.Flow
import musicassistantclient.composeapp.generated.resources.Res
import musicassistantclient.composeapp.generated.resources.cd_favorite
import musicassistantclient.composeapp.generated.resources.cd_lyrics
import musicassistantclient.composeapp.generated.resources.cd_mute
import musicassistantclient.composeapp.generated.resources.cd_tent_now_playing_close
import musicassistantclient.composeapp.generated.resources.cd_toggle_queue
import musicassistantclient.composeapp.generated.resources.cd_transcript
import musicassistantclient.composeapp.generated.resources.cd_unmute
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.DurationUnit

/** True while Tent Now Playing covers the app, so the navigation under it must not take Back. */
val LocalTentOverlayVisible = compositionLocalOf { false }

/**
 * Whether tent mode has something to show for [this] player: it has media, it is awake, and its queue did
 * not end. The server keeps the last item as the current media of an ended queue (see "Queue end" in
 * `architecture.md`), so queue-backed playback needs an active item. An external source has no queue and
 * keeps its own rules.
 */
internal fun PlayerData.showsOnTentNowPlaying(): Boolean =
    player.currentMedia != null &&
        !player.isPoweredOff &&
        (externalSource != null || queueInfo == null || queueInfo.activeItemId != null)

/**
 * The glanceable Now Playing screen for tent mode (see `DeviceChrome.tent`), after the layout of the
 * Apple Music tent screen. The one call site is `TopLevelNavRoot`, above every top-level destination, and
 * it calls this only while the device is in tent mode and the user has not closed the screen in this tent
 * session (the caller keeps that state). The screen shows while the selected player has something to show
 * ([showsOnTentNowPlaying]). It takes Back, hides the app under it from accessibility and clears its focus.
 * The screen under it keeps its state, because this only sits on top. Everything runs on the paths of the
 * expanded player: the same transport rules, favorite rules, lyrics, quality dialog, queue and player
 * picker. The picker and the queue are part of this screen, so they close with it.
 *
 * [onVisibleChange] reports whether the screen covers the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TentNowPlaying(
    onVisibleChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    homeScreenViewModel: HomeScreenViewModel = koinViewModel(),
    // The same instances as the main screen, which uses these keys.
    actionsViewModel: ActionsViewModel = koinViewModel(key = "player-actions"),
    dspSettingsViewModel: DspSettingsViewModel = koinViewModel(),
    providerViewModel: ProviderViewModel = koinViewModel(),
) {
    val state by homeScreenViewModel.playersState.collectAsStateWithLifecycle()
    val data = state as? HomeScreenViewModel.PlayersState.Data
    val player = data?.selectedPlayer?.takeIf { it.showsOnTentNowPlaying() }
    val shown = player != null
    DisposableEffect(shown) {
        onVisibleChange(shown)
        onDispose { onVisibleChange(false) }
    }
    if (data == null || player == null) return

    // Back dismisses the screen for the session, and the navigation under it gets nothing.
    // The navigation3 back handler, which is the one that works on iOS (the edge swipe) as well.
    NavigationBackHandler(
        state = rememberNavigationEventState(currentInfo = NavigationEventInfo.None),
        isBackEnabled = true,
        onBackCompleted = onClose,
    )
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { focusManager.clearFocus(force = true) }

    var dialogRequest by remember { mutableStateOf<PlayerDialogRequest?>(null) }
    var queueOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    PlayerDialogHost(
        request = dialogRequest,
        players = data.playerData,
        homeScreenViewModel = homeScreenViewModel,
        dspSettingsViewModel = dspSettingsViewModel,
        providerViewModel = providerViewModel,
        playlistActions = actionsViewModel,
        onNavigateToItem = { dialogRequest = null },
        onRequestChange = { dialogRequest = it },
        // This screen has no keep-screen-on badge, so it never asks for that dialog.
        onKeepScreenOn = {},
        onDismiss = { dialogRequest = null },
    )

    val chapterProgressEnabled by homeScreenViewModel.chapterProgressEnabled.collectAsStateWithLifecycle()
    val streamFavoriteSupported by actionsViewModel.streamFavoriteSupported.collectAsStateWithLifecycle()
    val canEditLibrary = LocalGrantedScopes.current.canEditLibrary
    val positionKey = player.positionKey
    val positionFlow = remember(positionKey) { positionKey?.let(homeScreenViewModel::observePosition) }
    val currentItem = player.queueInfo?.currentItem
    val lyricsAvailable = lyricsAvailable(homeScreenViewModel, player)

    TentNowPlayingContent(
        player = player,
        positionFlow = positionFlow,
        chapterProgressEnabled = chapterProgressEnabled,
        playerAction = homeScreenViewModel::playerAction,
        onFavoriteChange = actionsViewModel::onFavoriteChange.takeIf { canEditLibrary },
        onFavoriteStreamClick = actionsViewModel::onFavoriteStreamClick,
        canFavoriteStream = canEditLibrary && streamFavoriteSupported && player.hasFavoritableStreamTrack(),
        lyricsAvailable = lyricsAvailable,
        onLyrics = {
            currentItem?.track?.itemId?.let { dialogRequest = PlayerDialogRequest.Lyrics(player.playerId, it) }
        },
        onQuality = { currentItem?.id?.let { dialogRequest = PlayerDialogRequest.AudioChain(player.playerId, it) } },
        onSelectPlayer = { pickerOpen = true },
        onQueue = { queueOpen = true },
        onClose = onClose,
        modifier = modifier,
    )

    if (pickerOpen) {
        val leaderLeaveSupported by homeScreenViewModel.leaderLeaveSupported.collectAsStateWithLifecycle()
        val playerDelays by homeScreenViewModel.playerDelays.collectAsStateWithLifecycle()
        SelectPlayerSheet(
            selectedPlayer = player,
            players = data.playerData,
            onDismissRequest = { pickerOpen = false },
            onMoveToPlayer = { id ->
                data.playerData.find { it.player.id == id }?.player?.let(homeScreenViewModel::selectPlayer)
            },
            onReorder = homeScreenViewModel::onPlayersSortChanged,
            onPlayerAction = homeScreenViewModel::playerAction,
            onTransportAction = homeScreenViewModel::playerAction,
            hideUnavailable = rememberHideUnavailablePlayers(),
            onToggleHideUnavailable = rememberToggleHideUnavailablePlayers(),
            playerDelays = playerDelays,
            onLoadPlayerDelays = homeScreenViewModel::loadPlayerDelays,
            onAdjustPlayerDelay = homeScreenViewModel::adjustPlayerDelay,
            canLeaveGroup = leaderLeaveSupported,
        )
    }

    if (queueOpen) {
        ModalBottomSheet(
            modifier = Modifier.boundedModalSheet(),
            onDismissRequest = { queueOpen = false },
            sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
        ) {
            Queue(
                queue = player.queue,
                onGoToLibrary = { queueOpen = false },
                isQueueExpanded = true,
                isCurrentPage = true,
                contentPadding = PaddingValues(),
                queueAction = homeScreenViewModel::queueAction,
                livePositionFlow = positionFlow,
                onChapterClick = { chapter ->
                    homeScreenViewModel.playerAction(player, PlayerAction.SeekTo(chapterSeekSeconds(chapter.start)))
                },
            )
        }
    }
}

/** True once the lyrics of the track, or the transcript of the episode, are there. Loads them like the pager. */
@Composable
private fun lyricsAvailable(homeScreenViewModel: HomeScreenViewModel, player: PlayerData): Boolean =
    when (val item = player.queueInfo?.currentItem?.track) {
        is Track -> key(item.provider, item.itemId, item.lyrics) {
            LaunchedEffect(Unit) { homeScreenViewModel.loadTrackLyrics(item) }
            remember { homeScreenViewModel.trackLyrics(item) }.collectAsStateWithLifecycle().value.dataOrNull != null
        }

        is PodcastEpisode -> key(item.provider, item.itemId) {
            LaunchedEffect(Unit) { homeScreenViewModel.loadTranscript(item) }
            remember { homeScreenViewModel.transcript(item) }.collectAsStateWithLifecycle().value.dataOrNull != null
        }

        else -> false
    }

@Suppress("LongParameterList")
@Composable
private fun TentNowPlayingContent(
    player: PlayerData,
    positionFlow: Flow<Double>?,
    chapterProgressEnabled: Boolean,
    playerAction: (PlayerData, PlayerAction) -> Unit,
    onFavoriteChange: ((AppMediaItem, Boolean?) -> Unit)?,
    onFavoriteStreamClick: (PlayerData) -> Unit,
    canFavoriteStream: Boolean,
    lyricsAvailable: Boolean,
    onLyrics: () -> Unit,
    onQuality: () -> Unit,
    onSelectPlayer: () -> Unit,
    onQueue: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val media = player.player.currentMedia ?: return
    val colors by rememberAnimatedPlayerColors(
        imageUrl = media.imageUrl,
        fallback = MaterialTheme.colorScheme.primaryContainer,
        source = rememberExtractedColorsSource(),
        enabled = rememberDynamicColorsEnabled(),
    )
    val background = MaterialTheme.colorScheme.background
    Surface(
        // A surface takes every touch, so nothing under the screen reacts.
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .fillMaxSize()
            .testTag(TentNowPlayingSemantics.TAG)
            // Muted and full bleed: the artwork color, darker toward the bottom.
            .background(
                Brush.verticalGradient(
                    listOf(lerp(background, colors.dominant, 0.6f), lerp(background, colors.dominant, 0.2f)),
                ),
            ),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val availableWidth = maxWidth
            val availableHeight = maxHeight
            val landscape = availableWidth > availableHeight
            val details: @Composable (Modifier) -> Unit = {
                Details(
                    player, positionFlow, chapterProgressEnabled, playerAction, onFavoriteChange,
                    onFavoriteStreamClick, canFavoriteStream, onQuality, it,
                )
            }
            Column(Modifier.fillMaxSize()) {
                Grabber(onClose, Modifier.align(Alignment.CenterHorizontally))
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (landscape) {
                        val artworkSize = minOf(availableHeight * 0.72f, availableWidth * 0.42f)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Artwork(player, colors.dominant, Modifier.size(artworkSize))
                            details(Modifier.weight(1f))
                        }
                    } else {
                        // Tent mode is sideways, but the person can still upright the phone while in tent mode.
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Artwork(
                                player,
                                colors.dominant,
                                Modifier.weight(1f, fill = false).align(Alignment.CenterHorizontally),
                            )
                            details(Modifier.fillMaxWidth())
                        }
                    }
                }
                BottomRow(player, lyricsAvailable, onLyrics, onSelectPlayer, onQueue)
            }
        }
    }
}

/** The small bar at the top center. A tap or a swipe down closes the screen for this tent session. */
@Composable
private fun Grabber(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(Res.string.cd_tent_now_playing_close)
    Box(
        modifier = modifier
            .size(width = 120.dp, height = 48.dp)
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                var drag = 0f
                detectVerticalDragGestures(
                    onDragStart = { drag = 0f },
                    onVerticalDrag = { _, amount ->
                        drag += amount
                        if (drag > size.height / 2f) {
                            drag = Float.NEGATIVE_INFINITY
                            onClose()
                        }
                    },
                )
            }
            .clickable(role = Role.Button, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(width = 36.dp, height = 5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)),
        )
    }
}

@Composable
private fun Artwork(player: PlayerData, dominant: Color, modifier: Modifier = Modifier) {
    val media = player.player.currentMedia ?: return
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .shadow(elevation = 16.dp, shape = shape)
            .clip(shape)
            .background(dominant),
        contentAlignment = Alignment.Center,
    ) {
        val placeholder = rememberPlaceholderPainter(
            backgroundColor = dominant,
            iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            icon = media.defaultIcon,
        )
        media.imageUrl?.let {
            AsyncImage(
                placeholder = placeholder,
                fallback = placeholder,
                error = placeholder,
                model = rememberArtworkRequest(it),
                contentDescription = media.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } ?: Icon(
            imageVector = media.defaultIcon,
            contentDescription = null,
            modifier = Modifier.size(96.dp),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

@Suppress("LongParameterList")
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Details(
    player: PlayerData,
    positionFlow: Flow<Double>?,
    chapterProgressEnabled: Boolean,
    playerAction: (PlayerData, PlayerAction) -> Unit,
    onFavoriteChange: ((AppMediaItem, Boolean?) -> Unit)?,
    onFavoriteStreamClick: (PlayerData) -> Unit,
    canFavoriteStream: Boolean,
    onQuality: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val media = player.player.currentMedia ?: return
    val tint = MaterialTheme.colorScheme.onSurface
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    modifier = Modifier.fillMaxWidth().basicMarquee(),
                    text = media.title.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                media.subtitle?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // The same rules as the expanded player: the heart reads the queue track, and a radio
            // stream adds the on-air song.
            val track = player.queueInfo?.currentItem?.track as? AppMediaItem
            if (canFavoriteStream) {
                IconButton(modifier = Modifier.size(48.dp), onClick = { onFavoriteStreamClick(player) }) {
                    Icon(
                        imageVector = Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(Res.string.cd_favorite),
                        tint = tint,
                    )
                }
            } else if (track?.canBeFavorited == true && onFavoriteChange != null) {
                PlayerFavoriteButton(
                    item = track,
                    tint = tint,
                    onFavoriteChange = onFavoriteChange,
                    modifier = Modifier.size(48.dp),
                )
            }
        }
        TentProgress(player = player, positionFlow = positionFlow, onQuality = onQuality)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PlayerControls(
                playerData = player,
                playerAction = playerAction,
                showAdditionalButtons = false,
                mainButtonSize = 80.dp,
                tint = tint,
                chapterProgressEnabled = chapterProgressEnabled,
            )
        }
        TentVolume(player = player, playerAction = playerAction)
    }
}

@Composable
private fun TentProgress(player: PlayerData, positionFlow: Flow<Double>?, onQuality: () -> Unit) {
    val media = player.player.currentMedia ?: return
    val length = media.duration?.takeIf { it > 0 }
    val position = positionFlow
        ?.collectAsStateWithLifecycle(initialValue = player.queueInfo?.elapsedTime ?: 0.0)?.value
        ?: player.queueInfo?.elapsedTime
        ?: 0.0
    val tint = MaterialTheme.colorScheme.onSurface
    val labelStyle = MaterialTheme.typography.bodySmall
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier = Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { length?.let { (position / it).toFloat().coerceIn(0f, 1f) } ?: 0f },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
            color = tint,
            trackColor = tint.inactive(),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = length?.let { position.formatDuration(DurationUnit.SECONDS) }.orEmpty(),
                style = labelStyle,
                color = labelColor,
            )
            // The same badge as the expanded player: it opens the audio chain.
            player.queueInfo?.currentItem?.qualityTier?.let { tier ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(tint.copy(alpha = if (tier == QualityTier.LQ) 0.15f else 0.28f))
                        .clickable(onClick = onQuality)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(text = tier.name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
            Text(
                text = length?.let { "-" + (it - position).coerceAtLeast(0.0).formatDuration(DurationUnit.SECONDS) }
                    .orEmpty(),
                style = labelStyle,
                color = labelColor,
            )
        }
    }
}

/** Volume: a small speaker, the slider and a large speaker. The same gestures and commands as the expanded player. */
@Composable
private fun TentVolume(player: PlayerData, playerAction: (PlayerData, PlayerAction) -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurface
    // The same height with and without a volume control, so the rest of the screen does not move.
    Box(modifier = Modifier.fillMaxWidth().height(48.dp)) {
        val volume = player.player.currentVolume?.takeIf { player.player.isVolumeSliderAccessible } ?: return@Box
        var current by remember(volume) { mutableStateOf(volume) }
        val groupVolume by rememberUpdatedState(player.usesGroupVolume)
        val sliderColors = SliderDefaults.colors().copy(
            thumbColor = tint,
            activeTrackColor = tint,
            inactiveTrackColor = tint.inactive(),
        )
        val muted = player.player.currentMuteState
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                modifier = Modifier.size(48.dp).alphaOn(player.player.canMute),
                enabled = player.player.canMute,
                onClick = {
                    playerAction(
                        player,
                        if (groupVolume) PlayerAction.GroupToggleMute(muted) else PlayerAction.ToggleMute(muted),
                    )
                },
            ) {
                Icon(
                    modifier = Modifier.size(18.dp),
                    imageVector = if (muted) VolumeMutedIcon else VolumeIcon,
                    contentDescription = stringResource(if (muted) Res.string.cd_unmute else Res.string.cd_mute),
                    tint = tint,
                )
            }
            VolumeSliderBox(
                modifier = Modifier.weight(1f),
                hintColor = tint,
                hintIconColor = MaterialTheme.colorScheme.background,
                volume = { current },
                onStepDown = {
                    playerAction(player, if (groupVolume) PlayerAction.GroupVolumeDown else PlayerAction.VolumeDown)
                },
                onStepUp = {
                    playerAction(player, if (groupVolume) PlayerAction.GroupVolumeUp else PlayerAction.VolumeUp)
                },
            ) {
                Slider(
                    modifier = Modifier.fillMaxWidth(),
                    value = current,
                    valueRange = 0f..100f,
                    onValueChange = { current = it },
                    onValueChangeFinished = {
                        playerAction(
                            player,
                            if (groupVolume) {
                                PlayerAction.GroupVolumeSet(current.toDouble())
                            } else {
                                PlayerAction.VolumeSet(current.toDouble())
                            },
                        )
                    },
                    thumb = {
                        SliderDefaults.Thumb(
                            interactionSource = remember { MutableInteractionSource() },
                            thumbSize = DpSize(20.dp, 20.dp),
                            colors = sliderColors,
                        )
                    },
                    track = { sliderState ->
                        SliderDefaults.Track(
                            sliderState = sliderState,
                            colors = sliderColors,
                            thumbTrackGapSize = 0.dp,
                            trackInsideCornerSize = 0.dp,
                            drawStopIndicator = null,
                            modifier = Modifier.height(6.dp).clip(CircleShape),
                        )
                    },
                )
            }
            Icon(
                modifier = Modifier.size(28.dp),
                imageVector = VolumeIcon,
                contentDescription = null,
                tint = tint,
            )
        }
    }
}

/** Lyrics (only when there are some), the player picker and the queue, across the bottom. */
@Composable
private fun BottomRow(
    player: PlayerData,
    lyricsAvailable: Boolean,
    onLyrics: () -> Unit,
    onSelectPlayer: () -> Unit,
    onQueue: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lyricsAvailable) {
            IconButton(modifier = Modifier.size(48.dp), onClick = onLyrics) {
                Icon(
                    imageVector = Icons.Outlined.Lyrics,
                    contentDescription = stringResource(
                        if (player.queueInfo?.currentItem?.track is PodcastEpisode) {
                            Res.string.cd_transcript
                        } else {
                            Res.string.cd_lyrics
                        },
                    ),
                    tint = tint,
                )
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
        // The picker shows the icon of the player, where Apple Music shows AirPlay.
        IconButton(modifier = Modifier.size(48.dp), onClick = onSelectPlayer) {
            Icon(
                painter = painterResource(player.iconRes()),
                contentDescription = player.contentDescription(),
                tint = tint,
            )
        }
        IconButton(modifier = Modifier.size(48.dp), onClick = onQueue) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                contentDescription = stringResource(Res.string.cd_toggle_queue),
                tint = tint,
            )
        }
    }
}

object TentNowPlayingSemantics {
    const val TAG = "TentNowPlaying"
}
