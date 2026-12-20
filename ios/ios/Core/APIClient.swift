import Foundation

/// Error codes come back as `{"error": "code"}`.
nonisolated struct APIError: Error, LocalizedError, Equatable {
    var code: String
    var status: Int

    var errorDescription: String? { APIError.message(for: code) }

    static let offline = APIError(code: "offline", status: 0)

    static func message(for code: String) -> String {
        switch code {
        case "offline": "You're offline. Check your connection and try again."
        case "invalid_code": "That code isn't right. Check it and try again."
        case "too_many_attempts": "Too many tries. Ask for a new code."
        case "code_not_found", "code_expired": "That code has expired. Ask for a new one."
        case "account_not_found": "There's no Nova account with that number yet."
        case "already_registered": "That number already has a Nova account. Sign in instead."
        case "invalid_phone": "Enter a valid New Zealand mobile number."
        case "rate_limited", "http_429": "Please wait a moment before trying again."
        case "quote_expired": "That fare has expired. We'll get you a new one."
        case "outside_service_area": "Nova isn't available at this pickup yet."
        case "ride_active": "You already have a ride in progress."
        case "chat_closed": "Messages open once a driver accepts your ride."
        case "no_saved_card": "Add a card in Wallet before you book."
        case "payment_due": "Settle your last trip's fare in Wallet before you book again."
        case "card_unavailable_here": "Card payments aren't available in this area yet."
        case "schedule_too_soon": "Pick a time at least 15 minutes from now."
        case "schedule_too_far": "You can schedule up to 30 days ahead."
        case "quote_already_booked": "You already have a ride in progress."
        case "ride_not_cancellable": "This ride can't be cancelled any more."
        case "no_products": "No Nova rides are available here right now."
        case "no_address", "invalid_location": "We couldn't find an address there."
        case "unauthorized", "http_401": "Please sign in again."
        case "s3_unavailable", "upload_failed": "Photos can't be uploaded right now. Try again later."
        case "proof_mismatch": "That code was for a different number or email. Ask for a new one."
        default: "Something went wrong. Please try again."
        }
    }
}

/// Talks to the Nova API (snake_case JSON, Bearer auth with refresh on 401).
/// Lives on the main actor; URLSession does the networking off the main thread.
final class APIClient {
    static let shared = APIClient()

    #if DEBUG
    static let baseURL = URL(string: "http://10.237.196.215:3000")!
    #else
    static let baseURL = URL(string: "https://api.novataxis.co.nz")!
    #endif

    private let session: URLSession
    private var refreshTask: Task<Session, Error>?

    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 20
        config.waitsForConnectivity = false
        session = URLSession(configuration: config)
    }

    // MARK: Coding

    static let decoder: JSONDecoder = {
        let d = JSONDecoder()
        d.keyDecodingStrategy = .convertFromSnakeCase
        d.dateDecodingStrategy = .custom { decoder in
            let raw = try decoder.singleValueContainer().decode(String.self)
            if let date = ISO8601.parse(raw) { return date }
            throw DecodingError.dataCorrupted(.init(codingPath: decoder.codingPath, debugDescription: "Bad date \(raw)"))
        }
        return d
    }()

    static let encoder: JSONEncoder = {
        let e = JSONEncoder()
        e.keyEncodingStrategy = .convertToSnakeCase
        e.dateEncodingStrategy = .custom { date, encoder in
            var c = encoder.singleValueContainer()
            try c.encode(ISO8601.string(date))
        }
        return e
    }()

    // MARK: Requests

    func send<T: Decodable>(_ method: String, _ path: String, body: (any Encodable)? = nil, auth: Bool = true, as: T.Type = T.self) async throws -> T {
        let data = try await raw(method, path, body: body, auth: auth)
        if T.self == Empty.self { return Empty() as! T }
        do {
            return try APIClient.decoder.decode(T.self, from: data.isEmpty ? Data("{}".utf8) : data)
        } catch {
            #if DEBUG
            print("Decode \(T.self) failed for \(path): \(error)")
            #endif
            throw APIError(code: "bad_response", status: 200)
        }
    }

    func send(_ method: String, _ path: String, body: (any Encodable)? = nil, auth: Bool = true) async throws {
        _ = try await raw(method, path, body: body, auth: auth)
    }

    /// The response body as it came (used for the data export file).
    func data(_ method: String, _ path: String) async throws -> Data {
        try await raw(method, path, body: nil, auth: true)
    }

    /// Sends a body that's already JSON (used for WebAuthn payloads whose keys must not be snake_cased).
    func sendJSON<T: Decodable>(_ method: String, _ path: String, json: Data, auth: Bool = true, as: T.Type = T.self) async throws -> T {
        let data = try await raw(method, path, body: nil, bodyData: json, auth: auth)
        do { return try APIClient.decoder.decode(T.self, from: data.isEmpty ? Data("{}".utf8) : data) }
        catch { throw APIError(code: "bad_response", status: 200) }
    }

    private func raw(_ method: String, _ path: String, body: (any Encodable)?, bodyData: Data? = nil, auth: Bool, retried: Bool = false) async throws -> Data {
        var request = URLRequest(url: URL(string: path, relativeTo: APIClient.baseURL)!)
        request.httpMethod = method
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("NovaRider-iOS/\(Bundle.main.shortVersion)", forHTTPHeaderField: "User-Agent")
        if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try APIClient.encoder.encode(AnyEncodable(body))
        } else if let bodyData {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = bodyData
        }
        if auth, let token = SessionStore.shared.accessToken {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await session.data(for: request)
        } catch let error as URLError where [.notConnectedToInternet, .networkConnectionLost, .timedOut, .cannotFindHost, .cannotConnectToHost, .dataNotAllowed].contains(error.code) {
            throw APIError.offline
        }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if (200..<300).contains(status) { return data }

        let code = (try? JSONDecoder().decode([String: String].self, from: data))?["error"] ?? "http_\(status)"
        if status == 401, auth, !retried, SessionStore.shared.refreshToken != nil {
            _ = try await refresh()
            return try await raw(method, path, body: body, bodyData: bodyData, auth: auth, retried: true)
        }
        if status == 401, auth {
            SessionStore.shared.signOutLocally()
        }
        throw APIError(code: code, status: status)
    }

    /// One refresh at a time; concurrent 401s wait on the same task.
    private func refresh() async throws -> Session {
        if let refreshTask { return try await refreshTask.value }
        let task = Task<Session, Error> {
            guard let token = SessionStore.shared.refreshToken else { throw APIError(code: "unauthorized", status: 401) }
            struct Body: Encodable { var refreshToken: String }
            let data = try await self.raw("POST", "/v1/auth/refresh", body: Body(refreshToken: token), auth: false, retried: true)
            let session = try APIClient.decoder.decode(Session.self, from: data)
            SessionStore.shared.save(session)
            return session
        }
        refreshTask = task
        defer { refreshTask = nil }
        do { return try await task.value } catch {
            SessionStore.shared.signOutLocally()
            throw error
        }
    }
}

nonisolated struct Empty: Codable, Sendable {}

nonisolated private struct AnyEncodable: Encodable {
    let value: any Encodable
    init(_ value: any Encodable) { self.value = value }
    func encode(to encoder: Encoder) throws { try value.encode(to: encoder) }
}

nonisolated enum ISO8601 {
    nonisolated(unsafe) private static let fractional: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()
    nonisolated(unsafe) private static let plain: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime]
        return f
    }()

    static func parse(_ s: String) -> Date? { fractional.date(from: s) ?? plain.date(from: s) }
    static func string(_ d: Date) -> String { plain.string(from: d) }
}

extension Bundle {
    var shortVersion: String { (infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.0" }
}
