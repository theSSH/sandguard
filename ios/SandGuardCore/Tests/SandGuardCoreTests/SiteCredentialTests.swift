import XCTest
@testable import SandGuardCore

final class SiteCredentialTests: XCTestCase {

    private func credential(
        _ id: String,
        _ host: String,
        username: String = "",
        lastUsedAt: Int64 = 0,
        label: String = ""
    ) -> SiteCredential {
        SiteCredential(id: id, host: host, username: username, label: label, lastUsedAt: lastUsedAt)
    }

    func testReadsTheHostOutOfAURL() {
        XCTAssertEqual(CredentialMatcher.hostOf("https://intranet.example/a/b?c=d"), "intranet.example")
        XCTAssertEqual(CredentialMatcher.hostOf("http://intranet.example:8443/"), "intranet.example")
        XCTAssertEqual(CredentialMatcher.hostOf("https://alice@intranet.example/"), "intranet.example")
        XCTAssertNil(CredentialMatcher.hostOf("not a url"))
    }

    func testNormalisesWhateverTheUserTypedIntoTheHostField() {
        XCTAssertEqual(CredentialMatcher.normaliseHost("https://example.com/login"), "example.com")
        XCTAssertEqual(CredentialMatcher.normaliseHost("*.example.com"), "example.com")
        XCTAssertEqual(CredentialMatcher.normaliseHost(" Example.com:8443 "), "example.com")
    }

    func testAStoredDomainCoversItsSubdomainsButNotTheOtherWayRound() {
        XCTAssertTrue(CredentialMatcher.matches(credentialHost: "example.com", url: "https://example.com/login"))
        XCTAssertTrue(CredentialMatcher.matches(credentialHost: "example.com", url: "https://id.example.com/login"))
        XCTAssertFalse(CredentialMatcher.matches(credentialHost: "id.example.com", url: "https://example.com/login"))
        XCTAssertFalse(CredentialMatcher.matches(credentialHost: "example.com", url: "https://notexample.com/"))
        XCTAssertFalse(CredentialMatcher.matches(credentialHost: "example.com", url: "https://example.com.evil.test/"))
    }

    func testCandidatesPutTheExactHostAndTheRecentlyUsedFirst() {
        let credentials = [
            credential("parent", "example.com", username: "parent-user", lastUsedAt: 100),
            credential("old", "id.example.com", username: "old-user", lastUsedAt: 5),
            credential("recent", "id.example.com", username: "recent-user", lastUsedAt: 50),
            credential("any", "id.example.com"),
            credential("elsewhere", "other.test", username: "nobody"),
        ]

        let candidates = CredentialMatcher.candidatesFor(
            url: "https://id.example.com/login",
            credentials: credentials
        )

        XCTAssertEqual(candidates.map(\.id), ["recent", "old", "any", "parent"])
    }

    func testAnEntryWithoutAUsernameAppliesToAnyId() {
        let shared = credential("shared", "example.com")
        XCTAssertTrue(shared.appliesToAnyUsername)
        XCTAssertEqual(shared.displayName(), "example.com")

        let named = credential("named", "example.com", username: "alice")
        XCTAssertFalse(named.appliesToAnyUsername)
        XCTAssertEqual(named.displayName(), "alice")

        let labelled = credential("labelled", "example.com", username: "alice", label: "회사 계정")
        XCTAssertEqual(labelled.displayName(), "회사 계정")
    }

    func testAPageWeHaveNothingForYieldsNoCandidates() {
        let credentials = [credential("a", "example.com", username: "alice")]
        XCTAssertTrue(
            CredentialMatcher.candidatesFor(url: "https://unrelated.test/", credentials: credentials).isEmpty
        )
    }
}
