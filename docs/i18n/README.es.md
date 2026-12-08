# sandguard (Español)

**Túnel WireGuard en espacio de usuario y sesión WebView aislada por enlace para Android e iOS 17+, sin ocupar la ranura VPN del sistema.**

> **Portafolio:** Este repositorio público muestra la arquitectura, documentación e implementación de **sandguard**. El desarrollo diario continúa en el repositorio principal del autor.

**Idiomas:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
**Español** ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

Haz clic en un enlace `sandguard://` → se levanta un túnel WireGuard en espacio de usuario → la página se abre únicamente a través de él → al expirar el temporizador, el túnel se cierra y se borran las cookies y el almacenamiento.

Como nunca se utiliza `VpnService` (Android) ni `NEVPNManager` (iOS), **Cloudflare WARP** o cualquier VPN corporativa permanente sigue activa mientras una página concreta se enruta por otro peer WireGuard.

![Interfaz móvil de sandguard](../images/ui-overview.png)

## Arquitectura

![Arquitectura de sandguard](../images/architecture.png)

## Características principales

| Característica | Descripción |
| --- | --- |
| **Esquema URI** | `sandguard://open` para navegar por un peer; `sandguard://import` para añadir perfiles |
| **Importación flexible** | Archivos `.conf`, adjuntos, hoja de compartir, texto pegado o enlaces |
| **Temporizador** | `timeout=10s`, `2m`, `1h`, `off`; pausa, extensión `+30 s` o cierre anticipado |
| **Sin ranura VPN** | `wireguard-go` + `gVisor` netstack + proxy loopback HTTP/SOCKS5 |
| **Fail-Closed estricto** | Si falla el proxy o el handshake tarda más de 12 s, la página nunca se carga |
| **MTU sobre otra VPN** | Calcula `MTU de enlace activo − 60 bytes` para funcionar dentro de WARP |
| **Biometría y TOTP** | Credenciales cifradas con AES-GCM en Keystore/Keychain y códigos TOTP RFC 6238 |

## Seguridad y pruebas multiplataforma

![Ciclo de seguridad Fail-Closed](../images/fail-closed-flow.png)
![Matriz multiplataforma y pruebas](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
