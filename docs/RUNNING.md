# Running sandguard without a phone

A full session — link → tunnel → handshake → proxied page → timed teardown —
can be exercised on a workstation. Two pieces make that possible: a WireGuard
peer that needs no server, and an emulator that needs no hardware.

## 1. A peer to connect to

`cmd/testpeer` runs a userspace WireGuard peer that serves a page from *inside*
its own tunnel, and prints a profile ready to import:

```bash
cd native/sandguardproxy
go run ./cmd/testpeer -endpoint 10.0.2.2:51820   # 10.0.2.2 is the host, as seen from an emulator
```

```
# sandguard test peer is up on UDP 51820, serving http://10.7.0.1/
[Interface]
PrivateKey = …
Address = 10.7.0.2/32

[Peer]
PublicKey = …
AllowedIPs = 10.7.0.0/24
Endpoint = 10.0.2.2:51820
```

Reaching `http://10.7.0.1/` proves the whole chain: only a completed handshake
and a working netstack can produce that page.

## 2. An emulator

```bash
sdkmanager "emulator" "system-images;android-30;default;x86_64"
avdmanager create avd -n wb30 -k "system-images;android-30;default;x86_64"
emulator -avd wb30 -no-window -no-audio -no-boot-anim -gpu off
```

On a machine without `/dev/kvm`, add `-accel off` and expect the boot to take
tens of minutes: the whole guest is being interpreted. Prefer the AOSP
(`default`) image over `google_apis` there — Play services and the launcher can
be more than a software-emulated CPU can keep up with, and a system_server that
misses its watchdog deadlines takes the package manager down with it.

## 3. Drive it over adb

```bash
adb install -r -g app/build/outputs/apk/release/app-x86_64-release.apk

# import the profile the test peer printed
adb shell "am start -a android.intent.action.VIEW \
  -d 'sandguard://import?name=testpeer&conf=$(base64 -w0 testpeer.conf)'"

# open a page through it, closing after 30 seconds
adb shell "am start -a android.intent.action.VIEW \
  -d 'sandguard://open?url=http%3A%2F%2F10.7.0.1%2F&profile=testpeer&timeout=30s'"

adb logcat -s sandguard        # tunnel logs, including wireguard-go's own
adb exec-out screencap -p > session.png
```

The tunnel mirrors wireguard-go's output into logcat under the `sandguard` tag, so
a failed handshake names the endpoint it dialled and the byte counters — bytes
out with none back means a blocked UDP port, a wrong endpoint, or a key the peer
does not know.
