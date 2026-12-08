# sandguard (한국어)

**시스템 VPN 슬롯을 점유하지 않고, 링크 단위로 동작하는 Android / iOS 17+용 유저스페이스 WireGuard 터널 및 격리된 WebView 세션 앱입니다.**

> **포트폴리오 안내:** 이 공개 저장소는 **sandguard**의 아키텍처, 문서, 구현을 보여주기 위한 포트폴리오 미러입니다. 실제 일상 개발은 메인 모노레포에서 계속 진행되며, 주요 마일스톤이 이곳에 공개됩니다.

**언어 선택:**
[English](../../README.md) ·
**한국어** ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
[हिन्दी](README.hi.md)

---

`sandguard://` 링크를 클릭하면 → 유저스페이스에서 WireGuard 터널이 열리고 → 해당 터널을 통해서만 웹페이지가 열리며 → 타이머가 만료되면 터널이 종료되고 쿠키와 스토리지가 자동으로 삭제됩니다.

Android의 `VpnService`나 iOS의 `NEVPNManager` 같은 시스템 VPN 슬롯을 **전혀 사용하지 않기 때문에**, **Cloudflare WARP**나 상시 연결된 사내 VPN을 끊지 않은 상태에서도 특정 페이지 트래픽만 별도의 WireGuard 피어로 보낼 수 있습니다.

![sandguard 모바일 UI 쇼케이스](../images/ui-overview.png)

---

## 아키텍처 개요

![sandguard 유저스페이스 WireGuard 아키텍처](../images/architecture.png)

```text
sandguard://open?url=https://intranet.example&profile=hq-seoul&timeout=10s
        │
        ├─ SessionActivity / iOS 탭이 링크와 프로파일을 검증 (core)
        ├─ TunnelService가 gVisor netstack 위에서 wireguard-go 실행 (VpnService 미사용)
        │     └─ 루프백 프록시 바인딩: http://127.0.0.1:<port> + socks5://127.0.0.1:<port>
        ├─ WebView / WKWebView에 루프백 프록시 고정 적용
        └─ 카운트다운 만료 → 터널 종료, 쿠키/스토리지 초기화, 세션 닫기
```

상세 설계는 [`ARCHITECTURE.md`](../ARCHITECTURE.md) 및 [`DESIGN.md`](../DESIGN.md)를 참고하세요.

---

## 주요 기능

| 기능 | 설명 |
| --- | --- |
| **앱 URI 스킴** | `sandguard://open`으로 터널 세션 실행, `sandguard://import`로 프로파일 가져오기 |
| **외부 프로파일 지원** | 파일, 메일 첨부, 공유 시트, 텍스트 붙여넣기, 링크 인라인으로 `.conf` 프로파일 등록 |
| **실시간 카운트다운** | 링크별 타임아웃(`10s`, `2m`, `1h`, `off`) 또는 기본값 적용, 일시정지, `+30s` 연장, 즉시 종료 |
| **VPN 슬롯 비점유** | `wireguard-go` + `gVisor` 루프백 프록시로 WARP 등 기존 VPN 연결 유지 |
| **엄격한 Fail-Closed** | 프록시 적용 실패 또는 12초 내 핸드셰이크 미완료 시 페이지를 아예 로드하지 않음 |
| **이중 VPN MTU 자동 보정** | 활성 네트워크 MTU에서 60바이트를 차감해 WARP(MTU 1280) 내부에서도 패킷 손실 방지 |
| **생체인증 로그인 & TOTP** | Keystore/Keychain AES-GCM 암호화 자격 증명 및 RFC 6238 6자리 TOTP 자동 입력 |
| **크로스 플랫폼 일관성** | Go 터널 코어 공유 및 Kotlin(`core`) / Swift(`SandGuardCore`) 규칙 동등성 CI 검증 |

---

## Fail-Closed 보안 모델

![sandguard Fail-Closed 보안 수명주기](../images/fail-closed-flow.png)

- `http://` 및 `https://` 스킴만 허용하며 `javascript:`, `intent:`, `file:`, `content:` 링크는 차단합니다.
- URL 디코딩 시 `+`를 공백으로 변환하지 않아 base64 WireGuard 키가 손상되지 않습니다.
- 세션 내 파일 다운로드 및 외부 앱 전환을 차단해 트래픽 우회를 방지합니다.

---

## 크로스 플랫폼 및 테스트

![크로스 플랫폼 아키텍처 및 테스트](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...   # 인프로세스 WireGuard 핸드셰이크 및 MTU 테스트
./gradlew :core:test                      # 링크 문법, 타이머, wg-quick 파서 테스트
./gradlew :app:testReleaseUnitTest        # gomobile AAR 브리지 리플렉션 테스트
cd ios/SandGuardCore && swift test        # Swift 도메인 동등성 테스트
```
