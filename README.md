# Crabitty mobile

The Android and iOS apps of Crabitty, the terminal with a headless session daemon: attach to
your sessions from a phone over a VPN or the LAN (direct TLS) or through the hosted channel,
pair by QR code or short code, receive end-to-end sealed push notifications, and answer agent
permission requests from an admin pairing.

Pre-alpha: nothing here is usable yet. **Nothing is published**: no store listing, no signed
build, no public repository yet (store work, signing and accounts are owner items O1, O3, O11
and O13 of the specification).

- The apps are thin native shells, Jetpack Compose on Android and SwiftUI on iOS, over one
  shared Rust library (`crabitty-mobile-core`, and `crabitty-mobile-push` for the iOS
  Notification Service Extension) reached through UniFFI 0.32.2. Protocols, cryptography, the
  terminal engine and the GPU renderer are Rust; the shells draw screens and own platform
  objects (views, keystore, camera, notifications).

## Layout

| Path | What | Owner (spec 23.2) |
|---|---|---|
| `bindings/kotlin`, `bindings/swift` | UniFFI bindings, generated from the Rust repository and committed ([bindings/README.md](bindings/README.md)) | integration (W0) |
| `android/` | Gradle project: `:core` (Android library: bindings, `NativeSurface`, `jniLibs/<abi>/`, JNA) and `:app` (Compose; flavours `play` and `foss`) | build files and `:core`: integration; app packages: see the `OWNER` files |
| `ios/` | XcodeGen `project.yml`: targets `App` (SwiftUI) and `NotificationService`, plus `AppTests` and `AppUITests` | `project.yml`: integration; folders: see the `OWNER` files |
| `assets/fonts` | Noto Sans Mono regular and bold with its licence (OFL-1.1) | MSKEL |
| `assets/splash` | the splash avatar (owner's artwork, own licence note) | — |
| `assets/icon` | the app icon as a 1024 pixel drawing; the iOS icon is rendered from it, the Android launcher layers and the status bar icon are vector drawables under `res/` | — |
| `scripts/` | build glue and guards | integration |

Every package folder holds a one-line `OWNER` file naming the package of spec section 23.2
that owns it. The product name, application id, bundle ids and palette come from the
brand-generated files (`android/brand.gradle.properties`, `android/app/src/main/res/values/brand.xml`,
`android/core/src/main/java/<package>/brand/Brand.kt`, `ios/Brand.xcconfig`,
`ios/Brand/Brand.swift`), written by `just mobile-brand` in the Rust repository; nothing else
spells the name (`scripts/brand-guard.sh`).

## Building

Everything builds offline from local caches; nothing is fetched and nothing is installed.

| Step | Command | Works today? |
|---|---|---|
| Guards (wording, brand, script syntax) | `just ci` | yes |
| Configure the Android project | `just android-help` (Gradle 8.14 wrapper on JDK 21, AGP 8.11.1, Kotlin 2.2.20) | yes |
| Android native library | `RUSTUP_TOOLCHAIN=stable just android-libs [--release]` (the Rust repository beside this one, NDK r28c linkers, API 26) | arm64-v8a: the Rust side, once its crates exist (W0); x86_64 needs owner item O5 |
| Bindings | `just mobile-bindgen` in the Rust repository | once W0 lands |
| Compile and build the Android app | `just android-compile`, `just android-build` | **no**: the Compose and JNA artifacts are not in the Gradle cache (owner item O6; then set `o6.fetched=true` in `android/gradle.properties`) |
| Android unit and instrumented tests | `just android-unit-test`; instrumented on the x86_64 API 35 emulator | after O6 (unit), after O5, O6, O8 (instrumented) |
| Licence check of the Gradle graph | `just licence-check` | runs; complete only after O6 (the POMs are not cached) |
| iOS xcframeworks and Xcode project | `just ios-xcframeworks`, `just ios-project` | **no**: needs a Mac with Xcode and XcodeGen (O2) and the Apple Rust targets (O5); written, never run |

Android: `compileSdk` 36, `targetSdk` 35, `minSdk` 26 (Android 8.0); ABIs `arm64-v8a` and
`x86_64`. iOS: 17 and later, iPhone layout.

## Licence

Apache-2.0 (see `LICENSE` and `NOTICE`), like the terminal and its core crates. Third-party
parts: UniFFI (MPL-2.0, linked into the native library), JNA (dual licensed; used under its
Apache-2.0 option), Noto Sans Mono (SIL Open Font License 1.1, `assets/fonts/OFL.txt`).
Licences are pending the owner's legal review (owner spec section 8).

## App-store rule

The app stores' rules on in-app purchases (Apple App Store Review Guideline 3.1.1) are the one
place where the apps differ from the desktop: the apps never show any key, price, purchase,
subscription, donation, sponsor or supporter wording and link to nothing that sells anything.
They take a relay URL (which may carry an access credential) and nothing else (spec section
16; ADR 0001 item 11). `scripts/wording-guard.sh` enforces it over every Kotlin and Swift
string literal, Android resource string, Apple strings file, `Info.plist` value and store
draft, with the same word list as the Rust repository's guard, and checks its own positive
control on every run.
