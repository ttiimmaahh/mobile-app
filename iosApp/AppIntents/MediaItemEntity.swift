import AppIntents
import Foundation

/// The kind of a media item. It picks the symbol and the type word of the picker.
enum MediaKind: String, Sendable {
    case playlist, album, artist, track, radio, podcast, episode, audiobook, genre, other

    var symbol: String {
        switch self {
        case .playlist: return "music.note.list"
        case .album: return "square.stack"
        case .artist: return "music.mic"
        case .track: return "music.note"
        case .radio: return "dot.radiowaves.left.and.right"
        case .podcast, .episode: return "mic"
        case .audiobook: return "book"
        case .genre: return "guitars"
        case .other: return "music.note"
        }
    }

    var label: String {
        switch self {
        case .playlist: return String(localized: "Playlist")
        case .album: return String(localized: "Album")
        case .artist: return String(localized: "Artist")
        case .track: return String(localized: "Track")
        case .radio: return String(localized: "Radio")
        case .podcast: return String(localized: "Podcast")
        case .episode: return String(localized: "Episode")
        case .audiobook: return String(localized: "Audiobook")
        case .genre: return String(localized: "Genre")
        case .other: return String(localized: "Media")
        }
    }
}

/// A playable item of the library or of a music service. The id is its Music Assistant media uri,
/// which is what `play_media` takes. There is no artwork: a picker row cannot wait for a download.
struct MediaItemEntity: AppEntity, Equatable {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Music")
    static let defaultQuery = MediaItemQuery()

    var id: String
    var name: String
    var subtitle: String?
    var kind: MediaKind

    init(id: String, name: String, subtitle: String? = nil, kind: MediaKind = .other) {
        self.id = id
        self.name = name
        self.subtitle = subtitle
        self.kind = kind
    }

    /// "Playlist" or "Album · Artist": the type word, then the artist or owner.
    var subtitleLine: String {
        [kind.label, subtitle].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(
            title: "\(name)",
            subtitle: "\(subtitleLine)",
            image: .init(systemName: kind.symbol)
        )
    }
}

struct MediaItemQuery: EntityStringQuery {
    /// The entities of saved ids. Each has the id that was saved, whatever uri the server found.
    func entities(for identifiers: [String]) async throws -> [MediaItemEntity] {
        guard !identifiers.isEmpty, let backend = await AppIntentBackendRegistry.optional() else { return [] }
        return try await backend.media(for: identifiers)
    }

    func entities(matching string: String) async throws -> [MediaItemEntity] {
        let text = string.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return try await suggestedEntities() }
        guard let backend = await AppIntentBackendRegistry.optional() else { return [] }
        return try await backend.searchMedia(text)
    }

    func suggestedEntities() async throws -> [MediaItemEntity] {
        guard let backend = await AppIntentBackendRegistry.optional() else { return [] }
        return try await backend.suggestedMedia()
    }
}
