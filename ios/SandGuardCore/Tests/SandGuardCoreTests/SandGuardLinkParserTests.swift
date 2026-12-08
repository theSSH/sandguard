import XCTest
@testable import SandGuardCore

final class SandGuardLinkParserTests: XCTestCase {

    func testParsesAnOpenLinkWithEveryOptionAndIgnoresALegacyTimeout() throws {
        let link = "sandguard://open?url=https%3A%2F%2Fintranet.example%2Fdash%3Fq%3D1"
            + "&profile=hq-seoul&timeout=45s&clear=0&desktop=1"

        guard case let .openSession(url, profileRef, clear, desktop) =
            try SandGuardLinkParser.parse(link)
        else { return XCTFail("expected an open link") }

        XCTAssertEqual(url, "https://intranet.example/dash?q=1")
        XCTAssertEqual(profileRef, "hq-seoul")
        XCTAssertEqual(clear, false)
        XCTAssertTrue(desktop)
    }

    func testDefaultsComeFromSettingsWhenTheLinkOmitsThem() throws {
        guard case let .openSession(_, profileRef, clear, desktop) =
            try SandGuardLinkParser.parse("sandguard://open?url=https://example.com")
        else { return XCTFail("expected an open link") }

        XCTAssertNil(profileRef)
        XCTAssertNil(clear)
        XCTAssertFalse(desktop)
    }

    func testAcceptsTheActionWithATrailingSlashAndMixedCaseScheme() throws {
        guard case let .openSession(url, _, _, _) =
            try SandGuardLinkParser.parse("SANDGUARD://open/?url=https://example.com")
        else { return XCTFail("expected an open link") }
        XCTAssertEqual(url, "https://example.com")
    }

    func testRejectsLinksThatAreNotOurs() {
        XCTAssertEqual(problem(of: "https://example.com"), .unsupportedScheme)
    }

    func testRejectsTargetSchemesThatWouldEscapeTheTunnel() {
        let urls = [
            "javascript:alert(1)",
            "file:///etc/hosts",
            "content://media/1",
            "intent://evil#Intent;end",
        ]
        for url in urls {
            let escaped = url.replacingOccurrences(of: ":", with: "%3A")
            XCTAssertEqual(
                problem(of: "sandguard://open?url=\(escaped)"),
                .unsupportedURLScheme,
                "expected \(url) to be refused"
            )
        }
    }

    func testRejectsAnOpenLinkWithoutAURL() {
        XCTAssertEqual(problem(of: "sandguard://open?profile=hq"), .missingURL)
        XCTAssertEqual(problem(of: "sandguard://open?url=https%3A%2F%2F"), .missingURL)
    }

    func testRejectsUnknownActionsAndMalformedLinks() {
        XCTAssertEqual(problem(of: "sandguard://launch?url=https://example.com"), .unknownAction)
        XCTAssertEqual(problem(of: "sandguard:open"), .malformed)
    }

    func testImportsAProfileCarriedInline() throws {
        let conf = "[Interface]\nPrivateKey = key\n"
        let encoded = Data(conf.utf8).base64EncodedString()

        guard case let .importProfile(name, configText) =
            try SandGuardLinkParser.parse("sandguard://import?name=hq&conf=\(encoded)")
        else { return XCTFail("expected an import link") }
        XCTAssertEqual(configText, conf)
        XCTAssertEqual(name, "hq")

        let percentEncoded = "%5BInterface%5D%0APrivateKey%20%3D%20key%0A"
        guard case let .importProfile(noName, fromText) =
            try SandGuardLinkParser.parse("sandguard://import?conf=\(percentEncoded)")
        else { return XCTFail("expected an import link") }
        XCTAssertEqual(fromText, conf)
        XCTAssertNil(noName)
    }

    func testRejectsAnImportWithoutAUsableConfig() {
        XCTAssertEqual(problem(of: "sandguard://import?name=hq"), .missingConfig)
        XCTAssertEqual(problem(of: "sandguard://import?conf=not-a-profile"), .missingConfig)
    }

    func testKeepsPlusSignsIntactSoBase64KeysSurvive() throws {
        let conf = "[Interface]\nPrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=\n"
        let encoded = conf
            .replacingOccurrences(of: "[", with: "%5B")
            .replacingOccurrences(of: "]", with: "%5D")
            .replacingOccurrences(of: "\n", with: "%0A")

        guard case let .importProfile(_, configText) =
            try SandGuardLinkParser.parse("sandguard://import?conf=\(encoded)")
        else { return XCTFail("expected an import link") }

        XCTAssertTrue(configText.contains("QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q="))
    }

    func testBuilderOutputRoundTripsThroughTheParser() throws {
        let link = SandGuardLinkBuilder.openLink(
            url: "https://intranet.example/a b?x=1&y=2",
            profileRef: "hq seoul",
            clearBrowsingDataOnExit: true,
            desktopUserAgent: true
        )

        guard case let .openSession(url, profileRef, clear, desktop) =
            try SandGuardLinkParser.parse(link)
        else { return XCTFail("expected an open link") }

        XCTAssertEqual(url, "https://intranet.example/a b?x=1&y=2")
        XCTAssertEqual(profileRef, "hq seoul")
        XCTAssertEqual(clear, true)
        XCTAssertTrue(desktop)
    }

    /// A link written by the Android build has to mean the same thing here.
    /// These are verbatim from the Kotlin side's own round-trip test, so the two
    /// parsers cannot drift apart without one of them failing.
    func testAgreesWithTheAndroidBuildOnTheSameLink() throws {
        let link = "sandguard://open?url=http%3A%2F%2F10.7.0.1%2Flive&profile=bee&timeout=900s"
        guard case let .openSession(url, profileRef, _, _) =
            try SandGuardLinkParser.parse(link)
        else { return XCTFail("expected an open link") }
        XCTAssertEqual(url, "http://10.7.0.1/live")
        XCTAssertEqual(profileRef, "bee")
    }

    private func problem(of link: String) -> LinkProblem? {
        do {
            let parsed = try SandGuardLinkParser.parse(link)
            XCTFail("expected \(link) to be rejected, got \(parsed)")
            return nil
        } catch let error as SandGuardLinkError {
            return error.problem
        } catch {
            XCTFail("unexpected error: \(error)")
            return nil
        }
    }
}
