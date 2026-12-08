# sandguard (हिन्दी)

**Android और iOS 17+ के लिए प्रति-लिंक यूज़रस्पेस WireGuard टनल और आइसोलेटेड WebView सेशन — सिस्टम VPN स्लॉट का उपयोग किए बिना।**

> **पोर्टफोलियो शोकेस:** यह सार्वजनिक रिपॉजिटरी **sandguard** के आर्किटेक्चर, दस्तावेज़ीकरण और कार्यान्वयन को प्रदर्शित करती है। दैनिक विकास लेखक के मुख्य मोनोरिपो में जारी है।

**भाषाएँ:**
[English](../../README.md) ·
[한국어](README.ko.md) ·
[日本語](README.ja.md) ·
[简体中文](README.zh-CN.md) ·
[繁體中文](README.zh-TW.md) ·
[Español](README.es.md) ·
[Français](README.fr.md) ·
[Deutsch](README.de.md) ·
[Português](README.pt.md) ·
[Русский](README.ru.md) ·
**हिन्दी**

---

`sandguard://` लिंक पर क्लिक करें → यूज़रस्पेस में WireGuard टनल शुरू होती है → पेज केवल उसी टनल के माध्यम से खुलता है → टाइमर समाप्त होने पर टनल बंद हो जाती है और कुकीज़ व स्टोरेज साफ़ हो जाते हैं।

चूंकि Android `VpnService` या iOS `NEVPNManager` का उपयोग नहीं किया जाता, **Cloudflare WARP** या कोई भी कॉर्पोरेट VPN बिना डिस्कनेक्ट हुए चलता रहता है।

![sandguard मोबाइल UI](../images/ui-overview.png)

## आर्किटेक्चर

![sandguard आर्किटेक्चर](../images/architecture.png)

## मुख्य विशेषताएँ

| विशेषता | विवरण |
| --- | --- |
| **ऐप URI स्कीम** | ब्राउज़ करने के लिए `sandguard://open`; प्रोफ़ाइल जोड़ने के लिए `sandguard://import` |
| **प्रोफ़ाइल इम्पोर्ट** | `.conf` फ़ाइल, ईमेल अटैचमेंट, शेयर शीट, पेस्ट किया गया टेक्स्ट या लिंक |
| **सेशन टाइमर** | `timeout=10s`, `2m`, `1h`, `off`; पॉज़, `+30 s` एक्सटेंशन या तुरंत बंद करें |
| **कोई VPN स्लॉट नहीं** | `wireguard-go` + `gVisor` नेटस्टैक + लूपबैक HTTP/SOCKS5 प्रॉक्सी |
| **सख्त Fail-Closed** | प्रॉक्सी विफल होने या 12 सेकंड में हैंडशेक न होने पर पेज लोड नहीं होता |
| **डायनामिक MTU** | WARP के अंदर पैकेट ड्रॉप से बचने के लिए `Active Link MTU − 60 bytes` |
| **बायोमेट्रिक और TOTP** | Keystore/Keychain AES-GCM एन्क्रिप्शन और RFC 6238 6-अंकीय TOTP |

## सुरक्षा और क्रॉस-प्लेटफ़ॉर्म परीक्षण

![Fail-Closed सुरक्षा चक्र](../images/fail-closed-flow.png)
![क्रॉस-प्लेटफ़ॉर्म परीक्षण](../images/cross-platform.png)

```bash
cd native/sandguardproxy && go test ./...
./gradlew :core:test
./gradlew :app:testReleaseUnitTest
cd ios/SandGuardCore && swift test
```
