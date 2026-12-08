# sandguard (简体中文)

**无需占用系统 VPN 插槽，基于链接触发的 Android / iOS 17+ 用户态 WireGuard 隧道与隔离 WebView 会话应用。**

> **作品集说明：** 本公开仓库用于展示 **sandguard** 的架构设计与文档成果。日常开发仍在作者的主仓库中持续推进。

**语言:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
**简体中文** ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

点击 `sandguard://` 链接 → 在用户态启动 WireGuard 隧道 → 仅通过该隧道加载目标页面 → 倒计时结束后自动断开隧道并清除 Cookie 与本地存储。

由于完全不调用 Android `VpnService` 或 iOS `NEVPNManager`，**Cloudflare WARP** 或其他常驻企业 VPN 可保持连接，同时将单个页面的流量隔离路由至另一 WireGuard 节点。

![sandguard 移动界面展示](../images/ui-overview.png)

## 架构概览

![sandguard 架构图](../images/architecture.png)

## 核心特性

| 特性 | 说明 |
| --- | --- |
| **URI 协议** | `sandguard://open` 打开隔离会话，`sandguard://import` 导入配置 |
| **多渠道导入** | 支持本地 `.conf` 文件、邮件附件、系统分享、粘贴文本及内联链接 |
| **会话倒计时** | 支持 `timeout=10s` / `2m` / `1h` / `off`，可暂停、延长 30 秒或提前关闭 |
| **不占 VPN 插槽** | `wireguard-go` + `gVisor` 网络栈 + 本地回环 HTTP/SOCKS5 代理 |
| **严格 Fail-Closed** | 代理失效或 12 秒内未完成握手则直接中止加载，绝不回退直连 |
| **双层 VPN MTU 适配** | 自动计算 `活动链路 MTU − 60 字节`，避免在 WARP 内层丢包 |
| **生物识别与 TOTP** | Keystore/Keychain AES-GCM 加密凭据与 RFC 6238 6 位动态口令 |

## 安全机制与跨平台测试

![Fail-Closed 安全流程](../images/fail-closed-flow.png)
![跨平台与测试矩阵](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
