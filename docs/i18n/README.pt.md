# sandguard (Português)

**Túnel WireGuard em espaço de usuário e sessão WebView isolada por link para Android e iOS 17+ — sem ocupar o slot de VPN do sistema.**

> **Portfólio:** Este repositório público apresenta a arquitetura, documentação e implementação do **sandguard**. O desenvolvimento diário continua no repositório principal do autor.

**Idiomas:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
**Português** ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

Clique em um link `sandguard://` → um túnel WireGuard sobe em espaço de usuário → a página abre exclusivamente pelo túnel → quando o tempo expira, o túnel fecha e cookies/armazenamento são apagados.

Como `VpnService` (Android) e `NEVPNManager` (iOS) nunca são usados, o **Cloudflare WARP** ou qualquer VPN corporativa permanece conectado.

![Interface móvel do sandguard](../images/ui-overview.png)

## Arquitetura

![Arquitetura do sandguard](../images/architecture.png)

## Principais recursos

| Recurso | Descrição |
| --- | --- |
| **Esquema URI** | `sandguard://open` para navegar via peer; `sandguard://import` para importar perfis |
| **Importação de perfis** | Arquivos `.conf`, anexos, menu de compartilhamento, texto ou links |
| **Contagem regressiva** | `timeout=10s`, `2m`, `1h`, `off`; pausar, estender `+30 s` ou encerrar |
| **Sem slot de VPN** | `wireguard-go` + `gVisor` netstack + proxy loopback HTTP/SOCKS5 |
| **Fail-Closed rigoroso** | Se o proxy falhar ou o handshake passar de 12 s, a página não carrega |
| **MTU sobre outra VPN** | Calcula `MTU ativo − 60 bytes` para funcionar dentro do WARP |
| **Biometria e TOTP** | Credenciais AES-GCM no Keystore/Keychain e TOTP RFC 6238 |

## Segurança e testes multiplataforma

![Ciclo Fail-Closed](../images/fail-closed-flow.png)
![Matriz multiplataforma](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
