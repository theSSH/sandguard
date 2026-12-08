#!/usr/bin/env python3
"""Every string the Android app shows, the iOS app shows too.

The equivalence review is a document and a document goes stale. This is the
part of it a machine can keep: a string the Android app reads and the iOS app
never reads is a screen that says less, or a confirmation nobody gets - which
is how four real gaps were found the first time this was run by hand.

A key iOS deliberately does not read is listed in DELIBERATE with the reason.
That list is the review: it should be short, and every line of it should be a
decision somebody made rather than something nobody noticed.
"""

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
ANDROID = ROOT / "app/src/main"
IOS = ROOT / "ios/SandGuard"

DELIBERATE = {
    # Android's notification exists because a foreground service must have one,
    # and because a session window is its own task that recents buries - so it
    # is often the only way back to a page. iOS has neither problem: the app is
    # one entry in the switcher, and tapping it lands on the session. A local
    # notification could be posted, but it would fire on every app switch to
    # say something the switcher already says. What the three lines *contain*
    # is shared as SessionNotice, so if iOS ever does need one it says the same
    # three things.
    "notification_channel": "no foreground service, and no way back to offer",
    "notification_stop": "no foreground service, and no way back to offer",
    "notification_tunnel_windows": "no foreground service, and no way back to offer",
    # The tunnel is a framework inside the app bundle. If it were missing the
    # app would not launch, so there is no screen to say so on.
    "error_native_missing": "the framework cannot be absent at runtime",
    # proxyConfigurations arrived in iOS 17 and the deployment target is 17.0,
    # so the OS that could not do this cannot run the app either.
    "error_proxy_unsupported": "the iOS 17 floor makes it unreachable",
}

# Android has it and iOS has not caught up. Not the same thing as DELIBERATE:
# nobody decided iOS should be without these, they are simply not written yet.
# An entry here is a debt with a name, and the list should get shorter.
NOT_YET_ON_IOS = {
    # Sentry has an iOS SDK and the same argument applies there, so this is a
    # debt rather than a decision. The Android side went first because that is
    # where the app is disappearing.
    "crash_reports": "crash reporting",
    "crash_dsn": "crash reporting",
    "crash_dsn_hint": "crash reporting",
    "crash_dsn_off": "crash reporting",
    "crash_dsn_help": "crash reporting",
}


def android_keys() -> set[str]:
    used = set()
    for path in ANDROID.rglob("*.kt"):
        used |= set(re.findall(r"R\.string\.([a-z0-9_]+)", path.read_text()))
    return used


def ios_keys() -> set[str]:
    used = set()
    for path in IOS.rglob("*.swift"):
        # L("key") and L(\n  "key", ...) both count: the second is how a call
        # with arguments wraps, and missing it would report a false gap.
        used |= set(re.findall(r'\bL\(\s*"([a-z0-9_]+)"', path.read_text()))
    return used


def main() -> int:
    android = android_keys()
    ios = ios_keys()

    known = set(DELIBERATE) | set(NOT_YET_ON_IOS)
    missing = sorted(android - ios - known)
    stale = sorted(k for k in known if k in ios or k not in android)

    for key in missing:
        print(f"iOS never reads {key}, which Android shows")
    for key in stale:
        why = "iOS reads it now" if key in ios else "Android no longer uses it"
        print(f"{key} is listed as a known difference, but {why}")

    if missing or stale:
        print()
        print("Use the string on iOS, or list it in DELIBERATE (a decision)")
        print("or NOT_YET_ON_IOS (a debt), with the reason.")
        return 1

    print(f"{len(android & ios)} strings read by both apps, "
          f"{len(DELIBERATE)} deliberately iOS-less, "
          f"{len(NOT_YET_ON_IOS)} owed to iOS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
