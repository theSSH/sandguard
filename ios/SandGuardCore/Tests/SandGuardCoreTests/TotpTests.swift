import XCTest
@testable import SandGuardCore

final class TotpTests: XCTestCase {

    /// The RFC 6238 appendix B secret: ASCII "12345678901234567890" in base32.
    private let rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    func testMatchesTheRFC6238VectorsForSHA1() throws {
        let vectors: [(Int64, String)] = [
            (59, "94287082"),
            (1_111_111_109, "07081804"),
            (1_111_111_111, "14050471"),
            (1_234_567_890, "89005924"),
            (2_000_000_000, "69279037"),
            (20_000_000_000, "65353130"),
        ]
        for (seconds, expected) in vectors {
            XCTAssertEqual(
                try Totp.code(secret: rfcSecret, timeMillis: seconds * 1000, digits: 8),
                expected,
                "T=\(seconds)"
            )
        }
    }

    func testSixDigitsIsTheLastSixOfTheVector() throws {
        XCTAssertEqual(try Totp.code(secret: rfcSecret, timeMillis: 59_000), "287082")
        XCTAssertEqual(try Totp.code(secret: rfcSecret, timeMillis: 1_111_111_111 * 1000), "050471")
    }

    func testTheCodeHoldsForAWholePeriodAndThenChanges() throws {
        let start: Int64 = 1_700_000_010 * 1000
        let atStart = try Totp.code(secret: rfcSecret, timeMillis: start)

        XCTAssertEqual(atStart, try Totp.code(secret: rfcSecret, timeMillis: start + 19_000))
        XCTAssertNotEqual(atStart, try Totp.code(secret: rfcSecret, timeMillis: start + 31_000))
    }

    func testSecondsRemainingCountsDownInsideThePeriod() {
        XCTAssertEqual(Totp.secondsRemaining(timeMillis: 1_700_000_010 * 1000), 30)
        XCTAssertEqual(Totp.secondsRemaining(timeMillis: 1_700_000_020 * 1000), 20)
        XCTAssertEqual(Totp.secondsRemaining(timeMillis: 1_700_000_039 * 1000), 1)
    }

    func testAcceptsSecretsTheWaySitesPrintThem() throws {
        let expected = try Totp.code(secret: rfcSecret, timeMillis: 59_000)

        let spaced = "gezd gnbv gy3t qojq gezd gnbv gy3t qojq"
        XCTAssertEqual(try Totp.code(secret: spaced, timeMillis: 59_000), expected)

        let padded = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ===="
        XCTAssertEqual(try Totp.code(secret: padded, timeMillis: 59_000), expected)
    }

    func testRejectsSecretsThatAreNotBase32() {
        XCTAssertFalse(Totp.isValidSecret("not base32 !!"))
        XCTAssertFalse(Totp.isValidSecret(""))
        XCTAssertTrue(Totp.isValidSecret(rfcSecret))
    }

    func testReadsASecretOutOfAnOtpauthURI() {
        let uri = "otpauth://totp/Example:alice@example.com?secret=\(rfcSecret)&issuer=Example&digits=6"
        XCTAssertEqual(Totp.secretFromURI(uri), rfcSecret)
        XCTAssertNil(Totp.secretFromURI("https://example.com"))
    }
}
