import AppIntents
import SwiftUI
import WidgetKit

/// The Now Playing widget: the player that the user selected in the app, the device's own player
/// included. The app writes a snapshot into the App Group container and reloads the timeline
/// (`WidgetSnapshotWriter`); the widget never loads anything else. The position comes from the
/// anchor of the snapshot (`ProgressView(timerInterval:)`), and the next items of the queue come with
/// it, so playback that goes on needs no reload and no running app.
struct NowPlayingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: NowPlayingWidgetConstants.kind, provider: NowPlayingProvider()) { entry in
            NowPlayingWidgetView(entry: entry)
        }
        .configurationDisplayName("Now Playing")
        .description("Shows what the player that you selected in the app plays, with playback buttons.")
        .supportedFamilies([
            .systemSmall, .systemMedium,
            .accessoryCircular, .accessoryRectangular, .accessoryInline,
        ])
    }
}

// MARK: - Timeline

struct NowPlayingEntry: TimelineEntry {
    let date: Date
    /// Nil if there is no snapshot, no App Group or an unreadable file: the same as "nothing playing".
    let snapshot: NowPlayingSnapshot?
    let artwork: UIImage?

    /// The snapshot, if something plays or is paused.
    var content: NowPlayingSnapshot? {
        snapshot.flatMap { $0.nothing ? nil : $0 }
    }
}

struct NowPlayingProvider: TimelineProvider {
    static let refreshInterval: TimeInterval = 15 * 60
    /// The interval while nothing plays. Playback can still start on another device.
    static let idleRefreshInterval: TimeInterval = 30 * 60
    /// The entries of one timeline. Each holds a cover, and an extension has little memory.
    static let maxEntries = 24

    func placeholder(in context: Context) -> NowPlayingEntry {
        NowPlayingEntry(date: Date(), snapshot: .sample, artwork: nil)
    }

    func getSnapshot(in context: Context, completion: @escaping (NowPlayingEntry) -> Void) {
        completion(context.isPreview ? placeholder(in: context) : load(at: Date(), limit: 1)[0])
    }

    /// One entry for now, one for the start of each next item of the queue, and one for the date that
    /// a "playing" snapshot stops being believable, so all of that shows without the app. The app
    /// reloads for everything else. With a server to ask, the widget checks these items against it
    /// every 15 minutes while something plays, as far as the budget of WidgetKit allows. Without one,
    /// WidgetKit asks again after 15 minutes in case a reload was missed, or later, halfway through the items that are already there: a reload costs budget, and the
    /// second half covers a late one. A list that was cut at `maxEntries` asks before its last entry,
    /// because more items follow it.
    func getTimeline(in context: Context, completion: @escaping (Timeline<NowPlayingEntry>) -> Void) {
        Task {
            let server = WidgetServerStore.forBundle()?.read()
            if let server, let store = NowPlayingSnapshotStore.forBundle() {
                await WidgetServerRefresh.shared.run(store: store, server: server)
            }
            completion(timeline(asksServer: server != nil))
        }
    }

    private func timeline(asksServer: Bool) -> Timeline<NowPlayingEntry> {
        let now = Date()
        let entries = load(at: now, limit: Self.maxEntries)
        if asksServer, let snapshot = entries[0].snapshot, !snapshot.isLocal {
            let interval = snapshot.effectiveIsPlaying(at: now) ? Self.refreshInterval : Self.idleRefreshInterval
            return Timeline(entries: entries, policy: .after(now.addingTimeInterval(interval)))
        }
        let halfway = max(now.addingTimeInterval(Self.refreshInterval), entries[(entries.count - 1) / 2].date)
        let refresh = entries.count < Self.maxEntries ? halfway : min(halfway, entries[entries.count - 1].date)
        return Timeline(entries: entries, policy: .after(refresh))
    }

    /// The entries from `date` on. Never empty.
    private func load(at date: Date, limit: Int) -> [NowPlayingEntry] {
        guard let store = NowPlayingSnapshotStore.forBundle(), let snapshot = store.read() else {
            return [NowPlayingEntry(date: date, snapshot: nil, artwork: nil)]
        }
        // The tracks of an album share one cover.
        var covers: [String: UIImage] = [:]
        return snapshot.states(from: date, limit: limit).map { state in
            let cover = state.snapshot.artworkFileName.flatMap { name -> UIImage? in
                if let cached = covers[name] { return cached }
                let image = store.artworkURL(fileName: name).flatMap { UIImage(contentsOfFile: $0.path) }
                covers[name] = image
                return image
            }
            return NowPlayingEntry(date: state.date, snapshot: state.snapshot, artwork: cover)
        }
    }
}

private extension NowPlayingSnapshot {
    /// What the widget gallery shows.
    static var sample: NowPlayingSnapshot {
        let now = Date()
        return NowPlayingSnapshot(
            nothing: false, playerId: "sample", playerName: "Living Room", title: "Song title", subtitle: "Artist",
            isPlaying: true, isLocal: false, durationSec: 240, elapsedSec: 80, rate: 1, anchor: now,
            showsStop: false, canTogglePlayback: true, canSkipNext: true, canSkipPrevious: true,
            artworkFileName: nil, writtenAt: now
        )
    }
}

// MARK: - Root

struct NowPlayingWidgetView: View {
    let entry: NowPlayingEntry

    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode
    @Environment(\.colorScheme) private var colorScheme

    /// The cover is the backdrop of the Home Screen families in full color. Text must then be light.
    private var coverIsBackdrop: Bool {
        entry.artwork != nil && renderingMode == .fullColor && (family == .systemSmall || family == .systemMedium)
    }

    var body: some View {
        content
            .environment(\.colorScheme, coverIsBackdrop ? .dark : colorScheme)
            .widgetURL(entry.content?.openURL)
            .containerBackground(for: .widget) { WidgetBackdrop(artwork: entry.artwork) }
    }

    @ViewBuilder
    private var content: some View {
        if let snapshot = entry.content {
            switch family {
            case .systemMedium:
                MediumView(snapshot: snapshot, date: entry.date, artwork: entry.artwork)
            case .accessoryCircular:
                CircularView(snapshot: snapshot, date: entry.date)
            case .accessoryRectangular:
                RectangularView(snapshot: snapshot, date: entry.date)
            case .accessoryInline:
                Label(snapshot.title, systemImage: "music.note")
            default:
                SmallView(snapshot: snapshot, date: entry.date, artwork: entry.artwork)
            }
        } else {
            NothingPlayingView(family: family)
        }
    }
}

/// The blurred and dimmed cover behind a Home Screen widget in full color. Tinted and clear
/// modes, and the Lock Screen, get the plain system fill.
private struct WidgetBackdrop: View {
    let artwork: UIImage?

    @Environment(\.widgetRenderingMode) private var renderingMode
    @Environment(\.widgetFamily) private var family

    var body: some View {
        if let artwork, renderingMode == .fullColor, family == .systemSmall || family == .systemMedium {
            ZStack {
                Image(uiImage: artwork)
                    .resizable()
                    .scaledToFill()
                    .blur(radius: 30)
                Color.black.opacity(0.5)
            }
        } else {
            Rectangle().fill(.fill.tertiary)
        }
    }
}

// MARK: - Home Screen

private struct SmallView: View {
    let snapshot: NowPlayingSnapshot
    let date: Date
    let artwork: UIImage?

    var body: some View {
        GeometryReader { proxy in
            VStack(alignment: .leading, spacing: 6) {
                // The cover fills the top, like the small widget of Apple Music.
                HStack(alignment: .top, spacing: 0) {
                    Artwork(image: artwork)
                        .frame(width: proxy.size.height * 0.6, height: proxy.size.height * 0.6)
                    Spacer(minLength: 0)
                    RefreshButton()
                }
                HStack(alignment: .bottom, spacing: 6) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(snapshot.title)
                            .font(.footnote.weight(.semibold))
                            .lineLimit(1)
                            .widgetAccentable()
                        Text(snapshot.playerName)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .combine)
                    PlayPauseButton(snapshot: snapshot, date: date, diameter: 32)
                }
            }
        }
    }
}

private struct MediumView: View {
    let snapshot: NowPlayingSnapshot
    let date: Date
    let artwork: UIImage?

    var body: some View {
        HStack(spacing: 14) {
            Artwork(image: artwork)
                .aspectRatio(1, contentMode: .fit)
            VStack(alignment: .leading, spacing: 6) {
                HStack(alignment: .top, spacing: 6) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(snapshot.title)
                            .font(.headline)
                            .lineLimit(1)
                            .widgetAccentable()
                        if let subtitle = snapshot.subtitle, !subtitle.isEmpty {
                            Text(subtitle)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                        Label(snapshot.playerName, systemImage: "hifispeaker.fill")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .combine)
                    RefreshButton()
                }
                Spacer(minLength: 0)
                PlaybackProgress(snapshot: snapshot, date: date)
                HStack {
                    Spacer(minLength: 0)
                    SkipButton(snapshot: snapshot, direction: .previous)
                    Spacer(minLength: 0)
                    PlayPauseButton(snapshot: snapshot, date: date, diameter: 40)
                    Spacer(minLength: 0)
                    SkipButton(snapshot: snapshot, direction: .next)
                    Spacer(minLength: 0)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// The cover, or a placeholder when the app made none.
private struct Artwork: View {
    let image: UIImage?

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image)
                    .resizable()
                    .widgetAccentedRenderingMode(.desaturated)
                    .scaledToFill()
            } else {
                ZStack {
                    Color.secondary.opacity(0.25)
                    Image(systemName: "music.note")
                        .font(.title2)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .clipShape(ContainerRelativeShape())
        .accessibilityHidden(true)
    }
}

// MARK: - Buttons and progress

private enum SkipDirection {
    case previous, next
}

/// The main button. It sends what it shows (`mainCommand`), so a stale widget that shows Play
/// can only play, and one that shows Pause can only pause.
private struct MainTransportButton<Label: View>: View {
    let snapshot: NowPlayingSnapshot
    let date: Date
    @ViewBuilder let label: () -> Label

    var body: some View {
        let playing = snapshot.effectiveIsPlaying(at: date)
        Group {
            switch snapshot.mainCommand(at: date) {
            case .pause:
                Button(intent: WidgetPauseIntent(playerId: snapshot.playerId), label: label)
            case .stop:
                Button(intent: WidgetStopIntent(playerId: snapshot.playerId), label: label)
            default:
                Button(intent: WidgetPlayIntent(playerId: snapshot.playerId), label: label)
            }
        }
        .buttonStyle(.plain)
        .disabled(!snapshot.canTogglePlayback)
        .accessibilityLabel(PlayPauseButton.label(playing: playing, showsStop: snapshot.showsStop))
    }
}

private struct PlayPauseButton: View {
    let snapshot: NowPlayingSnapshot
    let date: Date
    let diameter: CGFloat

    var body: some View {
        let playing = snapshot.effectiveIsPlaying(at: date)
        MainTransportButton(snapshot: snapshot, date: date) {
            Image(systemName: Self.symbol(playing: playing, showsStop: snapshot.showsStop))
                .font(.system(size: diameter * 0.42, weight: .semibold))
                .frame(width: diameter, height: diameter)
                .background(.fill.tertiary, in: Circle())
        }
        .widgetAccentable()
    }

    static func symbol(playing: Bool, showsStop: Bool) -> String {
        switch (showsStop, playing) {
        case (true, true): "stop.fill"
        case (_, true): "pause.fill"
        default: "play.fill"
        }
    }

    static func label(playing: Bool, showsStop: Bool) -> LocalizedStringKey {
        switch (showsStop, playing) {
        case (true, true): "Stop"
        case (_, true): "Pause"
        default: "Play"
        }
    }
}

/// Asks the app and the server what plays now. For a change on another device, which the widget
/// otherwise sees only at its next refresh.
private struct RefreshButton: View {
    var body: some View {
        Button(intent: RefreshNowPlayingIntent()) {
            Image(systemName: "arrow.clockwise")
                .font(.system(size: 12, weight: .semibold))
                .frame(width: 26, height: 26)
                .background(.fill.tertiary, in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Refresh")
    }
}

private struct SkipButton: View {
    let snapshot: NowPlayingSnapshot
    let direction: SkipDirection

    var body: some View {
        switch direction {
        case .previous:
            Button(intent: WidgetPreviousIntent(playerId: snapshot.playerId)) {
                Image(systemName: "backward.fill").font(.title3)
            }
            .buttonStyle(.plain)
            .disabled(!snapshot.canSkipPrevious)
            .accessibilityLabel("Previous track")
        case .next:
            Button(intent: WidgetNextIntent(playerId: snapshot.playerId)) {
                Image(systemName: "forward.fill").font(.title3)
            }
            .buttonStyle(.plain)
            .disabled(!snapshot.canSkipNext)
            .accessibilityLabel("Next track")
        }
    }
}

/// The progress bar. While playing it fills by itself from the anchor of the snapshot. A
/// stream without a known length has none.
private struct PlaybackProgress: View {
    let snapshot: NowPlayingSnapshot
    let date: Date

    var body: some View {
        if snapshot.effectiveIsPlaying(at: date), let interval = snapshot.playbackInterval {
            ProgressView(timerInterval: interval, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                .tint(.primary)
                .accessibilityHidden(true)
        } else if let duration = snapshot.durationSec, duration > 0, let elapsed = snapshot.elapsed(at: date) {
            ProgressView(value: elapsed, total: duration)
                .tint(.primary)
                .accessibilityHidden(true)
        }
    }
}

// MARK: - Lock Screen

private struct CircularView: View {
    let snapshot: NowPlayingSnapshot
    let date: Date

    var body: some View {
        let playing = snapshot.effectiveIsPlaying(at: date)
        ZStack {
            AccessoryWidgetBackground()
            ring(playing: playing)
            MainTransportButton(snapshot: snapshot, date: date) {
                Image(systemName: PlayPauseButton.symbol(playing: playing, showsStop: snapshot.showsStop))
                    .font(.system(size: 16, weight: .bold))
                    .widgetAccentable()
            }
        }
    }

    @ViewBuilder
    private func ring(playing: Bool) -> some View {
        if playing, let interval = snapshot.playbackInterval {
            ProgressView(timerInterval: interval, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
                .progressViewStyle(.circular)
                .padding(2)
                .accessibilityHidden(true)
        } else if let duration = snapshot.durationSec, duration > 0, let elapsed = snapshot.elapsed(at: date) {
            Gauge(value: elapsed, in: 0...duration) { EmptyView() }
                .gaugeStyle(.accessoryCircularCapacity)
                .labelsHidden()
                .accessibilityHidden(true)
        }
    }
}

private struct RectangularView: View {
    let snapshot: NowPlayingSnapshot
    let date: Date

    var body: some View {
        let playing = snapshot.effectiveIsPlaying(at: date)
        VStack(alignment: .leading, spacing: 1) {
            HStack(spacing: 4) {
                Image(systemName: playing ? "play.fill" : "pause.fill")
                    .font(.caption)
                    .accessibilityHidden(true)
                Text(snapshot.title)
                    .font(.headline)
                    .lineLimit(1)
            }
            .widgetAccentable()
            Text(secondLine)
                .font(.caption)
                .lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    /// "Player · subtitle".
    private var secondLine: String {
        [snapshot.playerName, snapshot.subtitle]
            .compactMap { $0 }
            .filter { !$0.isEmpty }
            .joined(separator: " · ")
    }
}

// MARK: - Nothing playing

private struct NothingPlayingView: View {
    let family: WidgetFamily

    var body: some View {
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                Image(systemName: "music.note").font(.title3)
            }
        case .accessoryRectangular:
            Label("Not playing", systemImage: "music.note")
                .font(.headline)
                .frame(maxWidth: .infinity, alignment: .leading)
        case .accessoryInline:
            Label("Not playing", systemImage: "music.note")
        default:
            VStack(spacing: 6) {
                Image(systemName: "music.note")
                    .font(.title)
                Text("Not playing")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .overlay(alignment: .topTrailing) { RefreshButton() }
        }
    }
}
