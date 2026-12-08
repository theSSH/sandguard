// swift-tools-version: 5.9
import PackageDescription

// The rules a sandguard session runs on, with no platform in them.
//
// This is the Kotlin `core` module, translated. It is a SwiftPM package rather
// than an Xcode target on purpose: it builds and tests on Linux, so the part of
// an iOS port that can be proved without a Mac is proved on every push.
let package = Package(
    name: "SandGuardCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "SandGuardCore", targets: ["SandGuardCore"]),
    ],
    dependencies: [
        // CryptoKit on Apple platforms, a vendored BoringSSL on Linux - one
        // HMAC-SHA1 that behaves the same in CI and on a phone.
        .package(url: "https://github.com/apple/swift-crypto.git", from: "3.0.0"),
    ],
    targets: [
        .target(
            name: "SandGuardCore",
            dependencies: [.product(name: "Crypto", package: "swift-crypto")]
        ),
        .testTarget(name: "SandGuardCoreTests", dependencies: ["SandGuardCore"]),
    ]
)
