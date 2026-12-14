import Foundation
import Security

/// The server that the widget asks by itself while the app is suspended. The app writes it
/// (`WidgetSnapshotWriter`), the widget extension reads it.
struct WidgetServer: Codable, Equatable {
    /// The origin with the base path, without a slash at its end.
    var webUrl: String
    var token: String
    /// The server that the token belongs to. Over plain HTTP, the widget checks it first.
    var serverId: String
}

/// Keeps the `WidgetServer` in the Keychain, because it holds the token of the user. The App Group
/// is also a Keychain access group on iOS, so the app and its extension share the item and no other
/// entitlement is needed. The item does not leave the device and is readable after the first unlock,
/// because WidgetKit also draws while the device is locked.
struct WidgetServerStore {
    private static let service = "widget-server"
    let accessGroup: String

    /// The store of the App Group of `bundle`, or nil if the build has the widgets off.
    static func forBundle(_ bundle: Bundle = .main) -> WidgetServerStore? {
        NowPlayingSnapshotStore.appGroupIdentifier(in: bundle.infoDictionary).map(WidgetServerStore.init)
    }

    private var query: [CFString: Any] {
        [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: Self.service,
            kSecAttrAccessGroup: accessGroup,
            kSecUseDataProtectionKeychain: true,
        ]
    }

    func read() -> WidgetServer? {
        var result: CFTypeRef?
        let request = query.merging([kSecReturnData: true, kSecMatchLimit: kSecMatchLimitOne]) { $1 }
        guard SecItemCopyMatching(request as CFDictionary, &result) == errSecSuccess, let data = result as? Data
        else { return nil }
        return try? JSONDecoder().decode(WidgetServer.self, from: data)
    }

    /// Replaces the server. Nil deletes it. False if the Keychain refused.
    @discardableResult
    func write(_ server: WidgetServer?) -> Bool {
        guard let server, let data = try? JSONEncoder().encode(server) else {
            let status = SecItemDelete(query as CFDictionary)
            return status == errSecSuccess || status == errSecItemNotFound
        }
        let values: [CFString: Any] = [
            kSecValueData: data,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemUpdate(query as CFDictionary, values as CFDictionary)
        guard status == errSecItemNotFound else { return status == errSecSuccess }
        return SecItemAdd(query.merging(values) { $1 } as CFDictionary, nil) == errSecSuccess
    }
}
