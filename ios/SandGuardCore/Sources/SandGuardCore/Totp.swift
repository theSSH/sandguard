import Crypto
import Foundation

/// RFC 6238 time-based one-time passwords.
///
/// The app stores only the shared secret; everything else is fixed to what
/// virtually every site issues: HMAC-SHA1, six digits, a thirty second step.
public enum Totp {

    public static let digits = 6
    public static let periodSeconds = 30

    public struct SecretError: Error, CustomStringConvertible {
        public let detail: String
        public var description: String { detail }
    }

    /// The code valid at `timeMillis` (wall clock, as the server sees it).
    public static func code(
        secret: String,
        timeMillis: Int64,
        digits: Int = Totp.digits,
        periodSeconds: Int = Totp.periodSeconds
    ) throws -> String {
        precondition((6...10).contains(digits), "unsupported digit count: \(digits)")
        precondition(periodSeconds > 0, "period must be positive")

        let counter = floorDiv(timeMillis / 1000, Int64(periodSeconds))
        var message = [UInt8](repeating: 0, count: 8)
        for index in 0..<8 {
            message[index] = UInt8((UInt64(bitPattern: counter) >> UInt64((7 - index) * 8)) & 0xFF)
        }

        let key = SymmetricKey(data: try decodeBase32(secret))
        let hash = Array(HMAC<Insecure.SHA1>.authenticationCode(for: message, using: key))

        // Dynamic truncation, RFC 4226 section 5.3.
        let offset = Int(hash[hash.count - 1] & 0x0F)
        let binary = (Int(hash[offset] & 0x7F) << 24)
            | (Int(hash[offset + 1]) << 16)
            | (Int(hash[offset + 2]) << 8)
            | Int(hash[offset + 3])

        var modulus = 1
        for _ in 0..<digits { modulus *= 10 }
        let value = String(binary % modulus)
        return String(repeating: "0", count: max(0, digits - value.count)) + value
    }

    /// How long the current code stays valid, for the countdown next to it.
    public static func secondsRemaining(timeMillis: Int64, periodSeconds: Int = Totp.periodSeconds) -> Int {
        Int(Int64(periodSeconds) - floorMod(timeMillis / 1000, Int64(periodSeconds)))
    }

    public static func isValidSecret(_ secret: String) -> Bool {
        guard let decoded = try? decodeBase32(secret) else { return false }
        return !decoded.isEmpty
    }

    /// Decodes a base32 secret as issuers write it: spaces and lower case are
    /// common in the strings people copy out of a setup page, and the trailing
    /// padding is often missing.
    public static func decodeBase32(_ secret: String) throws -> Data {
        let cleaned = secret.filter { $0 != " " && $0 != "-" && $0 != "=" }.uppercased()
        if cleaned.isEmpty { throw SecretError(detail: "the secret is empty") }

        var bytes = [UInt8]()
        bytes.reserveCapacity(cleaned.count * 5 / 8)
        var buffer = 0
        var bitsInBuffer = 0
        for character in cleaned {
            guard let value = alphabet.firstIndex(of: character).map({ alphabet.distance(from: alphabet.startIndex, to: $0) }) else {
                throw SecretError(detail: "'\(character)' is not a base32 character")
            }
            buffer = (buffer << 5) | value
            bitsInBuffer += 5
            if bitsInBuffer >= 8 {
                bitsInBuffer -= 8
                bytes.append(UInt8((buffer >> bitsInBuffer) & 0xFF))
            }
        }
        if bytes.isEmpty { throw SecretError(detail: "the secret is too short") }
        return Data(bytes)
    }

    /// Pulls the secret out of an `otpauth://totp/...` URI, for QR or paste import.
    public static func secretFromURI(_ uri: String) -> String? {
        guard uri.lowercased().hasPrefix("otpauth://totp") else { return nil }
        guard let mark = uri.firstIndex(of: "?") else { return nil }
        let query = String(uri[uri.index(after: mark)...])
        for pair in query.split(separator: "&", omittingEmptySubsequences: true) {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            let key = String(parts[0])
            let value = parts.count > 1 ? String(parts[1]) : ""
            if key.lowercased() == "secret" && !value.isBlank { return value }
        }
        return nil
    }

    private static let alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /// Kotlin's Math.floorDiv / floorMod: they round towards negative infinity,
    /// and a clock set before 1970 must not produce a different code here.
    private static func floorDiv(_ value: Int64, _ divisor: Int64) -> Int64 {
        var quotient = value / divisor
        if (value % divisor != 0) && ((value < 0) != (divisor < 0)) { quotient -= 1 }
        return quotient
    }

    private static func floorMod(_ value: Int64, _ divisor: Int64) -> Int64 {
        value - floorDiv(value, divisor) * divisor
    }
}
