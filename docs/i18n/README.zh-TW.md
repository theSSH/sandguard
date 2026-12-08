# sandguard (繁體中文)

**無需佔用系統 VPN 插槽，基於連結觸發的 Android / iOS 17+ 使用者空間 WireGuard 通道與隔離 WebView 工作階段應用。**

> **作品集說明：** 本公開儲存庫用於展示 **sandguard** 的架構設計與文件成果。日常開發仍於作者的主儲存庫中持續進行。

**語言:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
**繁體中文** ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

點擊 `sandguard://` 連結 → 於使用者空間啟動 WireGuard 通道 → 僅透過該通道載入目標頁面 → 倒數計時結束後自動關閉通道並清除 Cookie 與網頁儲存空間。

由於不佔用 Android `VpnService` 或 iOS `NEVPNManager`，**Cloudflare WARP** 或企業常駐 VPN 可全程保持連線，同時將單一頁面導向獨立的 WireGuard 節點。

![sandguard 行動端介面展示](../images/ui-overview.png)

## 架構概覽

![sandguard 架構圖](../images/architecture.png)

## 核心功能

| 功能 | 說明 |
| --- | --- |
| **URI 協定** | `sandguard://open` 開啟隔離頁面，`sandguard://import` 匯入設定檔 |
| **多元匯入** | 支援 `.conf` 檔案、郵件附件、分享選單、貼上文字與連結內嵌設定 |
| **工作階段計時** | 支援 `timeout=10s` / `2m` / `1h` / `off`，可暫停、延長 30 秒或提早結束 |
| **免佔 VPN 插槽** | `wireguard-go` + `gVisor` 網路堆疊 + 本機迴環 HTTP/SOCKS5 代理 |
| **嚴格 Fail-Closed** | 代理無法套用或 12 秒內未完成交握即拒絕載入，絕不降級直連 |
| **雙層 VPN MTU 推算** | 自動設定 `Active Link MTU − 60 bytes`，確保在 WARP 內部穩定傳輸 |
| **生物辨識與 TOTP** | Keystore/Keychain AES-GCM 加密憑證與 RFC 6238 驗證碼自動填入 |

## 安全機制與跨平台測試

![Fail-Closed 安全流程](../images/fail-closed-flow.png)
![跨平台測試矩陣](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
