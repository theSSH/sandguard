# sandguard (Русский)

**Пользовательский WireGuard-туннель по ссылке и изолированная WebView-сессия для Android и iOS 17+ — без занятия системного VPN-слота.**

> **Портфолио:** Этот публичный репозиторий демонстрирует архитектуру, документацию и реализацию **sandguard**. Основная разработка продолжается в главном репозитории автора.

**Языки:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
**Русский** ·
[हिन्दी](README.hi.md)

---

Нажмите на ссылку `sandguard://` → в пространстве пользователя поднимается WireGuard-туннель → страница открывается строго через него → по истечении таймера туннель закрывается, а cookie и хранилище очищаются.

Системный VPN (`VpnService` / `NEVPNManager`) не используется, поэтому **Cloudflare WARP** или корпоративный VPN продолжают работать без разрыва.

![Мобильный интерфейс sandguard](../images/ui-overview.png)

## Архитектура

![Архитектура sandguard](../images/architecture.png)

## Основные возможности

| Возможность | Описание |
| --- | --- |
| **URI-схема** | `sandguard://open` для открытия страницы; `sandguard://import` для импорта профиля |
| **Импорт профилей** | Файлы `.conf`, вложения, системное меню «Поделиться», текст или ссылки |
| **Таймер сессии** | `timeout=10s`, `2m`, `1h`, `off`; пауза, продление `+30 s` или закрытие |
| **Без VPN-слота** | `wireguard-go` + `gVisor` netstack + локальный HTTP/SOCKS5-прокси |
| **Строгий Fail-Closed** | При ошибке прокси или таймауте рукопожатия (12 с) страница не загружается |
| **Адаптивный MTU** | `MTU активного канала − 60 байт` для стабильной работы поверх WARP |
| **Биометрия и TOTP** | Шифрование AES-GCM в Keystore/Keychain и одноразовые коды RFC 6238 |

## Безопасность и кроссплатформенные тесты

![Модель Fail-Closed](../images/fail-closed-flow.png)
![Кроссплатформенная матрица](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
