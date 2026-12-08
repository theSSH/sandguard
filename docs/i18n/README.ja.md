# sandguard (日本語)

**システムVPNスロットを占有せず、リンク単位で動作する Android / iOS 17+ 向けユーザースペース WireGuard トンネル＆隔離 WebView セッションアプリ。**

> **ポートフォリオ案内:** 本リポジトリは **sandguard** の設計・実装・ドキュメントを公開するためのポートフォリオ用ミラーです。日々の開発は作者のメインモノレポで継続されています。

**言語:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
**日本語** ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

`sandguard://` リンクをクリックすると、ユーザースペースで WireGuard トンネルが起動し、そのトンネル経由でのみページを開きます。タイマーが切れるとトンネルを停止し、Cookie とストレージを自動消去します。

Android の `VpnService` や iOS の `NEVPNManager` を使わないため、**Cloudflare WARP** や常時接続の企業 VPN を切断することなく、特定のページだけを別の WireGuard ピアへルーティングできます。

![sandguard モバイル UI ショーケース](../images/ui-overview.png)

## アーキテクチャ概要

![sandguard アーキテクチャ](../images/architecture.png)

## 主な特徴

| 項目 | 説明 |
| --- | --- |
| **アプリ URI スキーム** | `sandguard://open` で閲覧、`sandguard://import` でプロファイル追加 |
| **外部プロファイル読込** | `.conf` ファイル、メール添付、共有シート、テキスト貼り付け、リンクからインポート |
| **カウントダウン制御** | `timeout=10s` / `2m` / `1h` / `off`、一時停止、`+30s` 延長、即時終了 |
| **システム VPN 非占有** | `wireguard-go` + `gVisor` netstack + ループバック HTTP/SOCKS5 プロキシで WARP と共存 |
| **Fail-Closed 設計** | プロキシ未対応または 12 秒以内にハンドシェイク未完了の場合はページを一切読み込まない |
| **二重 VPN 対応 MTU** | `Active Link MTU − 60 bytes` を自動計算し、WARP 配下でもパケット欠落を防止 |
| **生体認証ログイン & TOTP** | Keystore/Keychain AES-GCM 暗号化と RFC 6238 TOTP 生成・自動入力 |

## Fail-Closed セキュリティモデル

![Fail-Closed セキュリティフロー](../images/fail-closed-flow.png)

## クロスプラットフォーム & テスト

![クロスプラットフォーム構成](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
