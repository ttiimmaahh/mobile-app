import AppIntents
import Foundation

/// The kind of a speaker. It picks the symbol and the second line of the picker.
enum SpeakerKind: String, Sendable {
    case thisDevice, speaker, group, stereoPair

    var symbol: String {
        switch self {
        case .thisDevice: return "iphone"
        case .speaker: return "hifispeaker"
        case .group: return "hifispeaker.2"
        case .stereoPair: return "hifispeaker.2.fill"
        }
    }

    var label: LocalizedStringResource {
        switch self {
        case .thisDevice: return "This device"
        case .speaker: return "Speaker"
        case .group: return "Group"
        case .stereoPair: return "Stereo pair"
        }
    }
}

/// A Music Assistant player that a Shortcut can name. The id is the player id.
struct SpeakerEntity: AppEntity, Equatable {
    static let typeDisplayRepresentation = TypeDisplayRepresentation(name: "Speaker")
    static let defaultQuery = SpeakerQuery()

    var id: String
    var name: String
    var kind: SpeakerKind

    init(id: String, name: String, kind: SpeakerKind = .speaker) {
        self.id = id
        self.name = name
        self.kind = kind
    }

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(
            title: "\(name)",
            subtitle: kind.label,
            image: .init(systemName: kind.symbol)
        )
    }
}

struct SpeakerQuery: EntityStringQuery {
    func entities(for identifiers: [String]) async throws -> [SpeakerEntity] {
        let all = await (try? AppIntentBackendRegistry.current())?.speakers() ?? []
        return all.filter { identifiers.contains($0.id) }
    }

    func entities(matching string: String) async throws -> [SpeakerEntity] {
        let all = await (try? AppIntentBackendRegistry.current())?.speakers() ?? []
        return Self.filter(all, matching: string)
    }

    func suggestedEntities() async throws -> [SpeakerEntity] {
        await (try? AppIntentBackendRegistry.current())?.speakers() ?? []
    }

    /// The speakers whose name contains the spoken or typed text, ignoring case and accents.
    static func filter(_ speakers: [SpeakerEntity], matching text: String) -> [SpeakerEntity] {
        let needle = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !needle.isEmpty else { return speakers }
        return speakers.filter { $0.name.range(of: needle, options: [.caseInsensitive, .diacriticInsensitive]) != nil }
    }
}
