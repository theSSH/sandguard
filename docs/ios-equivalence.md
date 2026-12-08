# sandguard on iOS: what matches, what differs, what is missing

A screen-by-screen and behaviour-by-behaviour comparison of the iOS app against
the Android one, written by walking the Android sources rather than the iOS
ones — the question is what Android does that iOS might not, and reading the
iOS code to answer it would only find what was already thought of.

Three things are checked by machine rather than by reading, because a document
goes stale and those three are where drift would be invisible:

| What | How |
| --- | --- |
| Every user-visible string | Generated from the Android resources. CI fails if the generated files differ from what is committed. |
| The injected JavaScript | Lifted out of `PageAutofill.kt` and `PageReport.kt`. CI fails if it drifts. |
| The session rules | One implementation, translated once, with the Android tests translated with it — 59 of them, run on every push. |
| That both apps *read* the same strings | `ios/Tools/keys-both-apps.py`. A key Android shows and iOS never reads fails CI unless it is listed as a deliberate difference, with the reason. |
| The numbers a session runs by | `core/SessionRules.kt` is the source; the Swift copy is generated from it by `ios/Tools/rules-from-android.py`. Ten of them — the stall thresholds, the handshake and probe timeouts, the code-field watch, how long a note and a message stay up, the refresh cap, the log's size. |

Each of the last two was added after a review found by hand what it now checks
by machine. The strings check found four places where iOS was quieter than
Android — a confirmation nobody got, a stall nobody was told about, timer labels
never localised. The rules check exists because the review after that found five
numbers that had quietly diverged: a code field watched for 45 seconds on one
side and three minutes on the other, a bar that turned red at different times.
Both were written by whoever wrote the code, which is exactly why prose did not
catch them. What follows is the part that still cannot be checked by machine,
and it should be read knowing that.

## Screens

| Android | iOS | |
| --- | --- | --- |
| **Home** — address field, paste | same | ✅ |
| Clear-on-exit chip | same | ✅ |
| Open windows, newest first | same, and they are real windows: own tunnel, own data store, own page | ✅ |
| Recent saved pages (2) | same | ✅ |
| Profile list, default radio, peer/MTU/DNS line, split-tunnel warning | same | ✅ |
| Import from a file / from pasted text | same | ✅ |
| Copy `sandguard://` link | same | ✅ |
| Delete profile, with confirmation | same | ✅ |
| **Bookmarks** — list, open, edit, delete | same (long-press → context menu) | ✅ |
| Editor: name, address, profile, cookies·storage | same | ✅ |
| **Logins** — unlock gate | same, Face ID / passcode instead of fingerprint | ✅ |
| List, reveal·hide password | same | ✅ |
| Live TOTP code, seconds remaining, copy | same | ✅ |
| Editor: site, label, username, password, TOTP | same, `otpauth://` accepted the same way | ✅ |
| Clear on exit | same | ✅ |
| Autofill sheet on detect / auto sign-in | same | ✅ |
| MTU: auto, 1420, 1380, 1280 | same | ✅ |
| Language: system, English, Korean | same, but takes effect on next launch (see below) | ⚠️ |
| Verbose log, log view · copy · clear | same | ✅ |
| **Session** — one-line bar, host | same | ✅ |
| Tap address to edit, whole-address select, clear | same | ✅ |
| Key icon when a login is saved | same | ✅ |
| ⋮ back · forward · reload | same | ✅ |
| ⋮ bookmark this · bookmarks · exit IP · desktop·mobile · reconnect · report | same | ✅ |
| Autofill sheet, wording changes when already unlocked | same | ✅ |
| Session-ended sheet: the tunnel went away, reconnect | same | ✅ |
| Stall banner when nothing is received | same | ✅ |

## Session behaviour

| Behaviour | iOS |
| --- | --- |
| Profile chosen: link → pinned saved page → default | Same code, shared `Bookmarks.fallbackProfileId`. |
| Clear on exit: link → saved page → app default | Same code, shared `Bookmarks.clearOnExit`. |
| A rebuilt tunnel does not reload the page | Same. The proxy is re-pointed and the page stays; only a page that never arrived is loaded again. |
| A page that never arrived is loaded again | Same. |
| Pull to refresh | `UIRefreshControl`. Android needed `PageRefreshLayout` to add the gesture rules UIKit already has. The spinner stops when the page finishes on both, capped at the same 20 s. |
| Refresh with no tunnel rebuilds the tunnel | Same, and both gestures go through it. iOS's pull-to-refresh used to reload directly and skip the rebuild — the exact bug Android's own comment records having found. |
| Back / forward | Same, plus the edge-swipe gesture iOS users expect. |
| `intent://`, `tel:`, `file:` refused | Same. |
| Downloads refused | Same. |
| Two-step login: fill, then watch for the code field | Same rule, same script, same three-minute window at the same 1.5 s poll. |
| Auto sign-in when one login and the setting is on | Same. |
| One unlock lasts until the screen goes off | Same. `protectedDataWillBecomeUnavailable` is iOS's ACTION_SCREEN_OFF. |
| Stall detection: sending, nothing received for 20 s | Same thresholds, and iOS says so as well as drawing the banner. |
| A dead peer fails instead of hanging | Same. The page waits behind a twelve-second handshake, and the countdown starts after it. |
| One tunnel per profile, shared by the windows on it | Same. Two tunnels from one profile would present the same key to the same peer and fight over the return path, so this is correctness, not thrift. |
| The tunnel is up only while its page is being looked at | Same rule, arrived at from opposite directions. Android suspends because it chose to; iOS is suspended anyway when the app leaves. |
| Switching between two windows on one profile | Free on both: nothing is torn down and no second handshake is run. |
| Sessions have no timer | Same. Closing the window is what ends a session on both. |
| Exit IP probe | Same, through the tunnel's own client. |

## Deliberate differences

Each of these is a place the platform, not the design, decided.

**Several profiles at once — iOS *can*, and does not.** Android's
`ProxyController` override is process-wide, so only one tunnel can be up.
`proxyConfigurations` is per data store, so iOS could run several at once — and
did, one per window, which was a bug rather than a feature: WireGuard
identifies a peer by its key, so two tunnels built from one profile present the
same key to the same peer, and whichever handshakes last takes the return path.
Two windows on one profile were intermittently unable to receive. Both builds
now keep one tunnel per profile, shared by the windows on it, and only the one
being looked at runs. **The take-over screen has no counterpart on either side
any more**: whichever window is being looked at takes the tunnel, and the window
that loses it waits for its own rather than breaking.

**Clearing on exit — iOS is exact.** Android has to go and delete afterwards,
and cannot do it precisely: cookies have no per-site delete, and
`WebStorage.deleteOrigin` does not reach local storage — both measured. On iOS
"clear when the session ends" is a `.nonPersistent()` data store: there is
nothing to delete because nothing was written. The Android limitation (storage
of a site visited earlier in the same window may survive) does not exist here.

**No ongoing notification.** Android has one because a foreground service must,
and because a session window is its own task that recents buries — so it is
often the only way back to a page. iOS has neither problem: the app is one entry
in the switcher and tapping it lands on the session. A local notification could
be posted; it would fire on every app switch to say what the switcher already
says. What the three lines *contain* is shared as `SessionNotice` — page, saved
page, tunnel — mapped to Android's title/text/subText and iOS's
title/subtitle/body, so if iOS ever needs one it says the same three things.

**Background.** This used to be the one place iOS was meaningfully worse: its
app suspends about thirty seconds after leaving the screen and the tunnel dies
with it, where Android's foreground service kept the tunnel up. Android now
takes the tunnel down on purpose for the same reason iOS had to — a tunnel
behind a page nobody is reading is keepalives for nobody — so the platforms
behave the same way and the difference is gone. It is why "a rebuilt tunnel does
not reload the page" mattered enough to measure: that measurement is what makes
this cheap enough to do everywhere.

**Desktop mode.** Android sets a desktop user agent, rewrites the page's
viewport meta and picks an initial scale, because none of those alone changed a
responsive layout. iOS has `preferredContentMode = .desktop`, which does all
three. Same intent, less machinery.

**Two errors iOS cannot reach.** Android can fail to load its native tunnel,
and can run on a WebView too old for `ProxyController`. Neither is reachable
here: the tunnel is a framework inside the app bundle, and
`proxyConfigurations` arrived in the same iOS 17 the app requires. Both strings
are still generated, and both are listed in `keys-both-apps.py` so the absence
is a decision on the record rather than an oversight.

**Wording.** Four strings differ, listed with reasons in
`ios/SandGuard/Resources/overrides.json`: three say "authenticate" where Android
says "fingerprint", and one says "keychain" where Android says "Keystore".

**Where secrets live.** Android encrypts a file with a Keystore key. iOS puts
the same JSON in the keychain with `WhenUnlockedThisDeviceOnly` — the same
bargain (useless on another device, unreadable while locked) and the same
decision that the *gate* is in the UI rather than on the key, so the list can be
drawn and a session does not re-prompt mid-login. Profile configuration, which
carries a private key, is in the keychain too; Android leaves it in app-private
storage.

## Not at parity

**A request made before the tunnel is back.** Android holds it in
`shouldInterceptRequest`, which runs on a background thread, so a tap or a
reload the moment somebody returns waits for the tunnel and then goes out
normally — the page never learns there was a gap. `WKWebView` has no equivalent
hook, so on iOS such a request fails and the page is reloaded when the window
comes forward. This is the only remaining behavioural gap, and it has no fix
short of a custom `URLProtocol` that would have to re-implement the proxy path.

**Language takes effect on next launch.** Android recreates the activity and the
new language is immediate. Setting `AppleLanguages` is the supported way to do
this on iOS and it applies when the app is next started. Making it immediate
means routing every string through an observable locale rather than
`NSLocalizedString`; it is a contained change, and it is not done.

**Profile rename.** `ProfileRepository.rename` exists on Android but no screen
calls it. The iOS store has the same method and the same absence. Neither app
can rename a profile; noted so it is not mistaken for an iOS gap.

## What is verified, and when

Two different answers now, because the runner that can build an iOS app costs
ten times what the others do and pushing to it on every commit exhausted the
quota.

**On every push, free:** the 52 rule tests on Linux, and the three generated
files checked against the Android sources they come from — the strings both
apps read, the injected scripts, the numbers a session runs by. These are the
checks that have found things.

**On request only:** the app builds for the simulator and its tests run there;
the spike loads a page from an address that exists only inside the tunnel, with
the peer's own log as the witness. Start it from the Actions tab, "sandguard
ios" → Run workflow.

So between those runs **nothing compiles the iOS app.** This machine cannot:
UIKit and SwiftUI need the Apple SDK, and `swiftc -parse` is syntax only — a
body referring to a deleted symbol parses perfectly, which is how one survived
four pushes. An iOS change made without running the job is written, not
verified, and is worth saying so about. Batch iOS work and spend one run on
several changes.

## What no runner can tell us

CI builds the app and runs its tests in a simulator, and the spike proves the
tunnel and the proxy end to end. Everything below needs a real device and a real
person, and none of it is claimed as verified:

- Face ID (the simulator only fakes it), and the unlock ending when the phone
  locks
- what the session bar feels like under a thumb, and the keyboard's effect on a
  page's own scrolling — the bug that took three rounds to find on Android
- autofill against a real internal site rather than the test peer
- battery over a day, against Android and against 1.1.1.1
- the App Store review reading of a proxying browser (see `ios-port.md`)
