import XCTest
@testable import SandGuardCore

final class WgProfileInspectorTests: XCTestCase {

    private let conf = """
        # hq exit
        [Interface]
        PrivateKey = QMuT5Ov+xUmwGdEJHqK0T1PIfsdTn6RgMdlBOcQrs2Q=
        Address = 10.7.0.2/32, fd00:7::2/128
        DNS = 1.1.1.1
        MTU = 1380

        [Peer]
        PublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=
        PresharedKey = 6O0nS3lqTPTFdEeShmXJmZ5C5xUdlmZ+Xbcvr45yh2c=
        AllowedIPs = 0.0.0.0/0, ::/0
        Endpoint = vpn.example.com:51820
        PersistentKeepalive = 25
        """

    func testReadsTheFactsTheImportScreenShows() throws {
        let facts = try WgProfileInspector.inspect(conf)

        XCTAssertEqual(facts.addresses, ["10.7.0.2/32", "fd00:7::2/128"])
        XCTAssertEqual(facts.dnsServers, ["1.1.1.1"])
        XCTAssertEqual(facts.endpoints, ["vpn.example.com:51820"])
        XCTAssertEqual(facts.peerCount, 1)
        XCTAssertEqual(facts.mtu, 1380)
        XCTAssertTrue(facts.hasPresharedKey)
        XCTAssertTrue(facts.routesEverything)
        XCTAssertEqual(facts.summary(), "10.7.0.2/32, fd00:7::2/128 → vpn.example.com:51820")
    }

    func testFlagsASplitTunnelProfile() throws {
        let split = conf.replacingOccurrences(
            of: "AllowedIPs = 0.0.0.0/0, ::/0",
            with: "AllowedIPs = 10.7.0.0/24"
        )
        XCTAssertFalse(try WgProfileInspector.inspect(split).routesEverything)
    }

    func testRejectsIncompleteProfilesWithAReason() {
        let cases: [(ProfileProblem, String)] = [
            (.notAConfig, "just some text\n"),
            (.missingPrivateKey, dropping("PrivateKey")),
            (.missingAddress, dropping("Address")),
            (.missingPeer, String(conf[conf.startIndex..<conf.range(of: "[Peer]")!.lowerBound])),
            (.missingPublicKey, dropping("PublicKey")),
            (.missingEndpoint, dropping("Endpoint")),
            (.missingAllowedIps, dropping("AllowedIPs")),
            (.invalidKey, replacing("PrivateKey", with: "PrivateKey = tooshort")),
        ]

        for (problem, text) in cases {
            do {
                let facts = try WgProfileInspector.inspect(text)
                XCTFail("expected \(problem), got \(facts)")
            } catch let error as ProfileError {
                XCTAssertEqual(error.problem, problem)
            } catch {
                XCTFail("expected \(problem), got \(error)")
            }
        }
    }

    func testIsValidMirrorsInspectWithoutThrowing() {
        XCTAssertTrue(WgProfileInspector.isValid(conf))
        XCTAssertFalse(WgProfileInspector.isValid("nonsense"))
    }

    func testNamesAnImportAfterItsFileAndAvoidsCollisions() {
        XCTAssertEqual(
            WgProfileInspector.suggestName(fileName: "content://downloads/hq-seoul.conf", configText: conf),
            "hq-seoul"
        )
        XCTAssertEqual(
            WgProfileInspector.suggestName(fileName: "hq-seoul.conf", configText: conf, taken: ["hq-seoul"]),
            "hq-seoul 2"
        )
        XCTAssertEqual(
            WgProfileInspector.suggestName(
                fileName: "hq-seoul.conf",
                configText: conf,
                taken: ["hq-seoul", "hq-seoul 2"]
            ),
            "hq-seoul 3"
        )
    }

    func testFallsBackToTheEndpointHostWhenThereIsNoFileName() {
        XCTAssertEqual(
            WgProfileInspector.suggestName(fileName: nil, configText: conf),
            "vpn.example.com"
        )
    }

    func testRedactionKeepsTheShapeButDropsTheKeys() {
        let redacted = WgProfileInspector.redact(conf)

        XCTAssertFalse(redacted.contains("QMuT5Ov"))
        XCTAssertFalse(redacted.contains("6O0nS3lq"))
        XCTAssertFalse(redacted.contains("xTIBA5rb"))
        XCTAssertTrue(redacted.contains("Endpoint = vpn.example.com:51820"))
        XCTAssertTrue(redacted.contains("PrivateKey = <redacted>"))
    }

    /// Kotlin's `replace(Regex("Key.*"), "")` on a multiline string: the lines
    /// starting with `key` go, the rest stays.
    private func dropping(_ key: String) -> String {
        replacing(key, with: "")
    }

    private func replacing(_ key: String, with replacement: String) -> String {
        conf.split(separator: "\n", omittingEmptySubsequences: false)
            .map { line -> String in
                line.trimmingCharacters(in: .whitespaces).hasPrefix(key) ? replacement : String(line)
            }
            .joined(separator: "\n")
    }
}
