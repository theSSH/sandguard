# sandguard (Français)

**Tunnel WireGuard en espace utilisateur et session WebView isolée par lien pour Android et iOS 17+, sans occuper l'emplacement VPN du système.**

> **Vitrine Portfolio :** Ce dépôt public présente l'architecture, la documentation et l'implémentation de **sandguard**. Le développement actif se poursuit dans le dépôt principal de l'auteur.

**Langues :**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
**Français** ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

Cliquez sur un lien `sandguard://` → un tunnel WireGuard démarre en espace utilisateur → la page s'ouvre exclusivement via ce tunnel → à l'expiration du minuteur, le tunnel se ferme et les cookies/données sont effacés.

Parce que `VpnService` (Android) et `NEVPNManager` (iOS) ne sont jamais sollicités, **Cloudflare WARP** ou tout VPN d'entreprise reste connecté pendant qu'une page isolée passe par un autre pair WireGuard.

![Aperçu mobile de sandguard](../images/ui-overview.png)

## Architecture

![Architecture sandguard](../images/architecture.png)

## Fonctionnalités clés

| Fonctionnalité | Description |
| --- | --- |
| **Schéma URI** | `sandguard://open` pour naviguer via un pair ; `sandguard://import` pour importer un profil |
| **Import de profils** | Fichiers `.conf`, pièces jointes, feuille de partage, texte collé ou liens |
| **Compte à rebours** | `timeout=10s`, `2m`, `1h`, `off` ; pause, extension `+30 s` ou fermeture |
| **Zéro slot VPN** | `wireguard-go` + `gVisor` netstack + proxy loopback HTTP/SOCKS5 |
| **Fail-Closed strict** | Si le proxy échoue ou si le handshake dépasse 12 s, rien ne se charge |
| **MTU adaptatif** | Dérive `MTU actif − 60 octets` pour traverser WARP sans perte de paquets |
| **Biométrie & TOTP** | Identifiants chiffrés AES-GCM (Keystore/Keychain) et TOTP RFC 6238 |

## Sécurité et tests multiplateformes

![Cycle Fail-Closed](../images/fail-closed-flow.png)
![Matrice multiplateforme](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
