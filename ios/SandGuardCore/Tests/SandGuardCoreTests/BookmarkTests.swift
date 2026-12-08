import XCTest
@testable import SandGuardCore

final class BookmarkTests: XCTestCase {

    func testABareHostBecomesAnHTTPSAddress() {
        XCTAssertEqual(Bookmarks.normaliseURL("iam.example"), "https://iam.example")
        XCTAssertEqual(Bookmarks.normaliseURL(" iam.example/a "), "https://iam.example/a")
        XCTAssertEqual(Bookmarks.normaliseURL("http://iam.example"), "http://iam.example")
        XCTAssertEqual(Bookmarks.normaliseURL("   "), "")
    }

    func testUsableMeansItHasAHost() {
        XCTAssertTrue(Bookmarks.isUsable("iam.example/admin"))
        XCTAssertTrue(Bookmarks.isUsable("https://iam.example"))
        XCTAssertFalse(Bookmarks.isUsable(""))
        XCTAssertFalse(Bookmarks.isUsable("https://"))
    }

    func testTheListShowsATitleOrTheAddressWithoutItsScheme() {
        XCTAssertEqual(
            Bookmark(id: "1", title: "조직도", url: "https://iam.example/admin/org").displayName(),
            "조직도"
        )
        XCTAssertEqual(
            Bookmark(id: "1", title: "", url: "https://iam.example/admin/org/").displayName(),
            "iam.example/admin/org"
        )
    }

    func testAPageWithNoUsefulTitleFallsBackToItsHost() {
        XCTAssertEqual(Bookmarks.titleFor("  조직도 ", url: "https://iam.example/admin/org"), "조직도")
        XCTAssertEqual(Bookmarks.titleFor(nil, url: "https://iam.example/admin/org"), "iam.example")
        XCTAssertEqual(
            Bookmarks.titleFor("https://iam.example/admin/org", url: "https://iam.example/admin/org"),
            "iam.example"
        )
    }

    func testAPagePinnedToAProfileOpensThroughIt() {
        XCTAssertEqual(
            Bookmarks.fallbackProfileId(pinned: "lab", defaultId: "office", known: ["office", "lab"]),
            "lab"
        )
    }

    func testAPageWithNoProfileOfItsOwnFollowsTheDefault() {
        XCTAssertEqual(
            Bookmarks.fallbackProfileId(pinned: nil, defaultId: "office", known: ["office", "lab"]),
            "office"
        )
    }

    func testAProfileThatWasDeletedFallsBackToTheDefault() {
        XCTAssertEqual(
            Bookmarks.fallbackProfileId(pinned: "gone", defaultId: "office", known: ["office", "lab"]),
            "office"
        )
    }

    func testASavedPageDecidesForItselfWhetherItIsWiped() {
        // The site the wiki lives on is read all day: clearing it means a fresh
        // login, and a fresh OTP, on every visit.
        XCTAssertFalse(Bookmarks.clearOnExit(asked: nil, saved: false, default: true))
        XCTAssertTrue(Bookmarks.clearOnExit(asked: nil, saved: true, default: false))
    }

    func testAPageThatSaysNothingFollowsTheAppDefault() {
        XCTAssertTrue(Bookmarks.clearOnExit(asked: nil, saved: nil, default: true))
        XCTAssertFalse(Bookmarks.clearOnExit(asked: nil, saved: nil, default: false))
    }

    func testALinkThatSaysSoOutranksTheSavedPage() {
        XCTAssertTrue(Bookmarks.clearOnExit(asked: true, saved: false, default: false))
        XCTAssertFalse(Bookmarks.clearOnExit(asked: false, saved: true, default: true))
    }

    func testALinkFindsTheSavedPageWithTheSameAddress() {
        let wiki = Bookmark(id: "1", title: "위키", url: "https://iam.example/wiki", profileId: "office")
        XCTAssertEqual(Bookmarks.matching("https://iam.example/wiki", in: [wiki]), wiki)
    }

    func testALinkIntoTheSameSiteFindsItToo() {
        let home = Bookmark(id: "1", title: "포털", url: "https://iam.example", profileId: "office")
        // 경로·쿼리를 달고 와도, http 로 와도 같은 사이트다.
        XCTAssertEqual(Bookmarks.matching("https://iam.example/admin/org?tab=1", in: [home]), home)
        XCTAssertEqual(Bookmarks.matching("http://iam.example/admin", in: [home]), home)
    }

    func testAnotherSiteDoesNotBorrowAProfile() {
        let home = Bookmark(id: "1", title: "포털", url: "https://iam.example", profileId: "office")
        XCTAssertNil(Bookmarks.matching("https://other.example/admin", in: [home]))
    }

    func testAmongPagesOnOneHostTheOneNamingAProfileAnswers() {
        let plain = Bookmark(id: "1", title: "문서", url: "https://iam.example/docs/deep/page")
        let pinned = Bookmark(id: "2", title: "포털", url: "https://iam.example", profileId: "lab")
        XCTAssertEqual(Bookmarks.matching("https://iam.example/anything", in: [plain, pinned]), pinned)
    }
}
