import ActivityKit
import AppIntents
import SwiftUI
import WidgetKit

/// The Lock Screen and Dynamic Island presentation of a remote player. The app updates the
/// state only when something other than the position changes; the progress bar animates on its
/// own from the anchor in the state (`ProgressView(timerInterval:)`).
struct PlaybackLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: PlaybackActivityAttributes.self) { context in
            LockScreenView(attributes: context.attributes, state: context.state, isStale: context.isStale)
                .activityBackgroundTint(Color.black.opacity(0.35))
                .widgetURL(context.attributes.openURL)
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    ArtworkView(data: context.state.thumbnail, size: 56)
                }
                DynamicIslandExpandedRegion(.center) {
                    TitleBlock(state: context.state)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    RefreshButton()
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(spacing: 8) {
                        ProgressBar(state: context.state, isStale: context.isStale)
                        TransportButtons(playerId: context.attributes.playerId, state: context.state)
                    }
                }
            } compactLeading: {
                ArtworkView(data: context.state.thumbnail, size: 22)
            } compactTrailing: {
                StateGlyph(isPlaying: context.state.isPlaying)
            } minimal: {
                ArtworkView(data: context.state.thumbnail, size: 22)
            }
            .widgetURL(context.attributes.openURL)
        }
    }
}

private struct LockScreenView: View {
    let attributes: PlaybackActivityAttributes
    let state: PlaybackActivityState
    let isStale: Bool

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                ArtworkView(data: state.thumbnail, size: 56)
                TitleBlock(state: state)
                Spacer(minLength: 0)
                RefreshButton()
            }
            ProgressBar(state: state, isStale: isStale)
            TransportButtons(playerId: attributes.playerId, state: state)
        }
        .padding(14)
    }
}

/// Title, subtitle and the player name with a speaker glyph.
private struct TitleBlock: View {
    let state: PlaybackActivityState

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(state.title)
                .font(.headline)
                .lineLimit(1)
            if let subtitle = state.subtitle, !subtitle.isEmpty {
                Text(subtitle)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Label(state.playerName, systemImage: "hifispeaker.fill")
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// The cover, or a placeholder when the app could not make a thumbnail.
private struct ArtworkView: View {
    let data: Data?
    let size: CGFloat

    var body: some View {
        Group {
            if let data, let image = UIImage(data: data) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFill()
            } else {
                ZStack {
                    Color.secondary.opacity(0.3)
                    Image(systemName: "music.note")
                        .font(.system(size: size * 0.4))
                        .foregroundStyle(.secondary)
                }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: size > 30 ? 8 : 5, style: .continuous))
        .accessibilityHidden(true)
    }
}

/// The compact trailing glyph: an animated waveform while playing, a pause mark when paused.
private struct StateGlyph: View {
    let isPlaying: Bool

    var body: some View {
        if isPlaying {
            Image(systemName: "waveform")
                .symbolEffect(.variableColor.iterative, isActive: true)
                .accessibilityLabel("Playing")
        } else {
            Image(systemName: "pause.fill")
                .accessibilityLabel("Paused")
        }
    }
}

/// The progress bar. While playing it fills by itself from the anchor of the state. Past the
/// stale date the app has not been able to update the state, so the position could be wrong
/// and the bar gives way to a hint.
private struct ProgressBar: View {
    let state: PlaybackActivityState
    let isStale: Bool

    var body: some View {
        if isStale {
            Text("May be out of date")
                .font(.caption)
                .foregroundStyle(.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
        } else if let interval = state.progressInterval() {
            ProgressView(timerInterval: interval, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                .tint(.white)
                .accessibilityHidden(true)
        } else if let duration = state.durationSec, duration > 0, let elapsed = state.elapsed(at: Date()) {
            ProgressView(value: elapsed, total: duration)
                .tint(.white)
                .accessibilityHidden(true)
        }
    }
}

/// Wakes the app to bring the activity up to date. Nothing else can while the app is suspended, so a skip on
/// another device does not show until then.
private struct RefreshButton: View {
    var body: some View {
        Button(intent: RefreshNowPlayingIntent()) {
            Image(systemName: "arrow.clockwise")
                .font(.footnote.weight(.semibold))
                .frame(width: 30, height: 30)
                .background(.white.opacity(0.15), in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Refresh")
    }
}

private struct TransportButtons: View {
    let playerId: String
    let state: PlaybackActivityState

    var body: some View {
        HStack(spacing: 36) {
            Button(intent: PlaybackPreviousIntent(playerId: playerId)) {
                Image(systemName: "backward.fill").font(.title3)
            }
            .disabled(!state.canSkipPrevious)
            .accessibilityLabel("Previous track")

            Button(intent: PlaybackTogglePlaybackIntent(playerId: playerId)) {
                Image(systemName: mainSymbol).font(.title2)
            }
            .disabled(!state.canTogglePlayback)
            .accessibilityLabel(mainLabel)

            Button(intent: PlaybackNextIntent(playerId: playerId)) {
                Image(systemName: "forward.fill").font(.title3)
            }
            .disabled(!state.canSkipNext)
            .accessibilityLabel("Next track")
        }
        .buttonStyle(.plain)
        .frame(maxWidth: .infinity)
    }

    private var mainSymbol: String {
        switch (state.showsStop, state.isPlaying) {
        case (true, true): "stop.fill"
        case (_, true): "pause.fill"
        default: "play.fill"
        }
    }

    private var mainLabel: LocalizedStringKey {
        switch (state.showsStop, state.isPlaying) {
        case (true, true): "Stop"
        case (_, true): "Pause"
        default: "Play"
        }
    }
}
