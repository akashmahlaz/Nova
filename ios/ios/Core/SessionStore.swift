import Foundation
import Observation
import Security

/// Keeps the signed-in session in the Keychain and publishes the current user.
@Observable
final class SessionStore {
    static let shared = SessionStore()

    private(set) var session: Session?
    var user: User? { didSet { if var s = session { s.user = user; session = s; persist() } } }

    var isSignedIn: Bool { session != nil }
    var accessToken: String? { session?.accessToken }
    var refreshToken: String? { session?.refreshToken }

    private let account = "nova.rider.session"

    init() {
        if let data = Keychain.read(account), let s = try? JSONDecoder().decode(Session.self, from: data) {
            session = s
            user = s.user
        }
    }

    func save(_ newSession: Session) {
        var s = newSession
        if s.user == nil { s.user = user }
        session = s
        if let u = s.user { user = u }
        persist()
    }

    func signOutLocally() {
        session = nil
        user = nil
        Keychain.delete(account)
    }

    private func persist() {
        guard let session, let data = try? JSONEncoder().encode(session) else { return }
        Keychain.write(data, account)
    }
}

nonisolated enum Keychain {
    static let service = "nz.co.novataxis.rider"

    static func read(_ account: String) -> Data? {
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess else { return nil }
        return out as? Data
    }

    static func write(_ data: Data, _ account: String) {
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        let attrs: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        if SecItemUpdate(q as CFDictionary, attrs as CFDictionary) == errSecItemNotFound {
            SecItemAdd(q.merging(attrs) { $1 } as CFDictionary, nil)
        }
    }

    static func delete(_ account: String) {
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(q as CFDictionary)
    }
}
