import Foundation

/// Supported phone regions for Nova (New Zealand, Australia, India).
enum PhoneCountry: String, CaseIterable, Identifiable, Sendable {
    case nz = "NZ"
    case au = "AU"
    case `in` = "IN"

    var id: String { rawValue }

    var name: String {
        switch self {
        case .nz: "New Zealand"
        case .au: "Australia"
        case .in: "India"
        }
    }

    var dialCode: String {
        switch self {
        case .nz: "+64"
        case .au: "+61"
        case .in: "+91"
        }
    }

    var flag: String {
        switch self {
        case .nz: "🇳🇿"
        case .au: "🇦🇺"
        case .in: "🇮🇳"
        }
    }

    var exampleNational: String {
        switch self {
        case .nz: "21 555 0142"
        case .au: "412 345 678"
        case .in: "98765 43210"
        }
    }

    var exampleInternational: String { "\(dialCode) \(exampleNational)" }

    /// Valid digit count after stripping any leading national trunk '0'.
    var nationalDigitRange: ClosedRange<Int> {
        switch self {
        case .nz: 8...10
        case .au: 9...9
        case .in: 10...10
        }
    }

    /// Best starting country: device region when supported, otherwise New Zealand.
    static var detected: PhoneCountry {
        let code = Locale.current.region?.identifier.uppercased() ?? ""
        return PhoneCountry(rawValue: code) ?? .nz
    }

    /// Rider's home country from their verified number, falling back to `detected`.
    static var current: PhoneCountry {
        if let phone = SessionStore.shared.user?.phoneE164, let c = from(e164: phone) {
            return c
        }
        return detected
    }

    static func from(e164: String) -> PhoneCountry? {
        allCases.first { e164.hasPrefix($0.dialCode) }
    }

    /// Formats typed or pasted national input for display in the text field without trailing spaces.
    func formatNationalInput(_ raw: String) -> String {
        let digits = raw.filter(\.isNumber)
        guard !digits.isEmpty else { return "" }
        if digits.hasPrefix("0") {
            let rest = String(digits.dropFirst().prefix(nationalDigitRange.upperBound))
            return rest.isEmpty ? "0" : "0" + formatSignificant(rest)
        }
        return formatSignificant(String(digits.prefix(nationalDigitRange.upperBound)))
    }

    /// Formats national significant digits (without trunk '0') using this country's grouping.
    func formatSignificant(_ digits: String) -> String {
        switch self {
        case .nz:
            return grouped(digits, sizes: digits.count >= 10 ? [2, 4, 4] : [2, 3, 4])
        case .au:
            return grouped(digits, sizes: [3, 3, 3])
        case .in:
            return grouped(digits, sizes: [5, 5])
        }
    }

    /// Builds an E.164 string (e.g. "+919876543210") from national input.
    func e164(from nationalInput: String) -> String {
        var digits = nationalInput.filter(\.isNumber)
        if digits.hasPrefix("0") { digits.removeFirst() }
        digits = String(digits.prefix(nationalDigitRange.upperBound))
        return dialCode + digits
    }

    func isValidNational(_ nationalInput: String) -> Bool {
        var digits = nationalInput.filter(\.isNumber)
        if digits.hasPrefix("0") { digits.removeFirst() }
        return nationalDigitRange.contains(digits.count)
    }

    /// Parses user input; if pasted/autofilled with a supported "+code", switches to that country.
    static func normalizeInput(_ raw: String, current: PhoneCountry) -> (country: PhoneCountry, national: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("+") {
            let compact = "+" + trimmed.filter(\.isNumber)
            if let matched = from(e164: compact) {
                let rest = String(compact.dropFirst(matched.dialCode.count))
                return (matched, matched.formatNationalInput(rest))
            }
        }
        return (current, current.formatNationalInput(raw))
    }

    /// Converts a raw contact phone number into E.164 when it has a '+' prefix or matches `fallbackCountry`.
    static func normalizeContactPhone(_ raw: String, fallback: PhoneCountry = .current) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("+") {
            return "+" + trimmed.filter(\.isNumber)
        }
        if fallback.isValidNational(trimmed) {
            return fallback.e164(from: trimmed)
        }
        return trimmed
    }

    private func grouped(_ digits: String, sizes: [Int]) -> String {
        var out = ""
        var index = digits.startIndex
        for (i, size) in sizes.enumerated() {
            guard index < digits.endIndex else { break }
            if i > 0 { out.append(" ") }
            let end = digits.index(index, offsetBy: size, limitedBy: digits.endIndex) ?? digits.endIndex
            out.append(contentsOf: digits[index..<end])
            index = end
        }
        if index < digits.endIndex {
            if !out.isEmpty { out.append(" ") }
            out.append(contentsOf: digits[index...])
        }
        return out
    }
}

extension String {
    /// Formats an E.164 phone number according to its country (NZ, AU, IN); other numbers stay as they are.
    var phoneDisplay: String {
        guard let country = PhoneCountry.from(e164: self) else { return self }
        let digits = String(dropFirst(country.dialCode.count).filter(\.isNumber))
        guard !digits.isEmpty else { return self }
        return "\(country.dialCode) \(country.formatSignificant(digits))"
    }
}
