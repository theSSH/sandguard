import XCTest
@testable import SandGuardCore

final class SessionNoticeTests: XCTestCase {

    private func notice(
        pageTitle: String? = nil,
        host: String? = nil,
        savedName: String? = nil,
        profileName: String = "office",
        windows: Int = 1
    ) -> SessionNotice {
        SessionNotice.of(
            pageTitle: pageTitle,
            host: host,
            savedName: savedName,
            profileName: profileName,
            windows: windows,
            appName: "sandguard",
            windowsFormat: { name, count in "\(name) · \(count)" }
        )
    }

    func testThePageNamesItself() {
        let it = notice(pageTitle: "사내 위키", host: "wiki.example", savedName: "위키")
        XCTAssertEqual(it.title, "사내 위키")
        XCTAssertEqual(it.subtitle, "위키")
        XCTAssertEqual(it.body, "office")
    }

    func testBeforeAPageHasLoadedTheHostStandsInForIt() {
        XCTAssertEqual(notice(host: "wiki.example").title, "wiki.example")
    }

    func testAPageWithNeitherLeavesTheAppsOwnName() {
        XCTAssertEqual(notice().title, "sandguard")
    }

    func testAPageNobodySavedHasNoMiddleLine() {
        // 주소에서 만들어 채우면 맨 윗줄을 되풀이할 뿐이다.
        XCTAssertNil(notice(pageTitle: "대시보드").subtitle)
        XCTAssertNil(notice(pageTitle: "대시보드", savedName: "   ").subtitle)
    }

    func testSeveralWindowsOnOneTunnelSaySo() {
        XCTAssertEqual(notice(pageTitle: "x", windows: 3).body, "office · 3")
    }

    func testATitleThatIsOnlyWhitespaceIsNotATitle() {
        XCTAssertEqual(notice(pageTitle: "  ", host: "wiki.example").title, "wiki.example")
    }
}
