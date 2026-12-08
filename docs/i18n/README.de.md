# sandguard (Deutsch)

**Link-basierter Userspace-WireGuard-Tunnel & isolierte WebView-Sitzung für Android und iOS 17+ — ohne den System-VPN-Slot zu belegen.**

> **Portfolio-Showcase:** Dieses öffentliche Repository präsentiert Architektur, Dokumentation und Implementierung von **sandguard**. Die laufende Entwicklung findet weiterhin im Haupt-Repository des Autors statt.

**Sprachen:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
**Deutsch** ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

Auf einen `sandguard://`-Link tippen → ein WireGuard-Tunnel startet im Userspace → die Seite öffnet sich ausschließlich durch diesen Tunnel → nach Ablauf des Timers wird der Tunnel beendet und Cookies/Speicher werden gelöscht.

Da weder `VpnService` (Android) noch `NEVPNManager` (iOS) beansprucht werden, bleiben **Cloudflare WARP** oder ein Firmen-VPN dauerhaft aktiv.

![sandguard Mobile UI](../images/ui-overview.png)

## Architektur

![sandguard Architektur](../images/architecture.png)

## Hauptfunktionen

| Funktion | Beschreibung |
| --- | --- |
| **App-URI-Schema** | `sandguard://open` für getunnelte Sitzungen; `sandguard://import` für Profile |
| **Profil-Import** | `.conf`-Dateien, E-Mail-Anhänge, Share-Sheet, Text oder Inline-Links |
| **Sitzungs-Timer** | `timeout=10s`, `2m`, `1h`, `off`; Pause, `+30 s` Verlängerung oder Beenden |
| **Kein VPN-Slot** | `wireguard-go` + `gVisor` Netstack + Loopback-HTTP/SOCKS5-Proxy |
| **Striktes Fail-Closed** | Bei Proxy-Fehler oder Handshake-Timeout (12 s) wird keine Seite geladen |
| **VPN-in-VPN MTU** | Berechnet `Link-MTU − 60 Bytes` für stabilen Betrieb innerhalb von WARP |
| **Biometrie & TOTP** | AES-GCM-verschlüsselte Logins (Keystore/Keychain) & RFC 6238 TOTP |

## Sicherheit & Plattformtests

![Fail-Closed Sicherheitsmodell](../images/fail-closed-flow.png)
![Plattformübergreifende Tests](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
