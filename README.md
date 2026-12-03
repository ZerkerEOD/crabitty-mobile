# Crabitty mobile

The Android and iOS apps of Crabitty, the terminal with a headless session daemon: attach to
your sessions from a phone over a VPN or the LAN (direct TLS) or through the hosted channel,
pair by QR code or short code, receive end-to-end sealed push notifications, and answer agent
permission requests from an admin pairing.

Pre-alpha: nothing here is usable yet. **Nothing is published**: there is no store listing and
no signed build, and neither app has been built into something you can install. The Android app
does not compile yet in this checkout (see Building), and the iOS app has never been compiled
at all.

- The apps are thin native shells, Jetpack Compose on Android and SwiftUI on iOS, over one
  shared Rust library (`crabitty-mobile-core`, and `crabitty-mobile-push` for the iOS
  Notification Service Extension) reached through UniFFI 0.32.2. Protocols, cryptography, the
  terminal engine and the GPU renderer are Rust; the shells draw screens and own platform
  objects (views, keystore, camera, notifications).

## Layout

| Path | What |
|---|---|
| `bindings/kotlin`, `bindings/swift` | UniFFI bindings, generated from the Rust repository and committed ([bindings/README.md](bindings/README.md)) |
| `android/` | Gradle project: `:core` (Android library: bindings, `NativeSurface`, `jniLibs/<abi>/`, JNA) and `:app` (Compose; flavours `play` and `foss`) |
| `ios/` | XcodeGen `project.yml`: targets `App` (SwiftUI) and `NotificationService`, plus `AppTests` and `AppUITests` |
| `assets/fonts` | Noto Sans Mono regular and bold with its licence (OFL-1.1) |
| `assets/splash` | the splash avatar (the author's artwork, with its own licence note) |
| `assets/icon` | the app icon as a 1024 pixel drawing; the iOS icon is rendered from it, the Android launcher layers and the status bar icon are vector drawables under `res/` |
| `scripts/` | build glue and guards |

Comments in the sources cite numbered sections of the project's design notes ("mobile.md
19.6", "spec 23.2") and numbered set-up steps ("O5", "O6"). Those notes are not part of this
repository; the steps that matter for building are spelled out below. The product name,
application id, bundle ids and palette come from the
brand-generated files (`android/brand.gradle.properties`, `android/app/src/main/res/values/brand.xml`,
`android/core/src/main/java/<package>/brand/Brand.kt`, `ios/Brand.xcconfig`,
`ios/Brand/Brand.swift`), written by `just mobile-brand` in the Rust repository; nothing else
spells the name (`scripts/brand-guard.sh`).

## Building

Everything is set up to build offline from local caches: the build fetches nothing and
installs nothing by itself. What is missing from a cache has to be put there once, by hand.

| Step | Command | Works today? |
|---|---|---|
| Guards (wording, brand, script syntax) | `just ci` | yes |
| Configure the Android project | `just android-help` (Gradle 8.14 wrapper on JDK 21, AGP 8.11.1, Kotlin 2.2.20) | yes |
| Android native library | `RUSTUP_TOOLCHAIN=stable just android-libs [--release]` (the Rust repository beside this one, NDK r28c linkers, API 26) | arm64-v8a; x86_64 (the emulator) needs the Rust target `x86_64-linux-android` in the pinned toolchain |
| Bindings | `just mobile-bindgen` in the Rust repository | the committed bindings were generated with it; not run again since |
| Compile and build the Android app | `just android-compile`, `just android-build` | **no**: the Compose and JNA artifacts are not in the Gradle cache; after fetching them once, set `o6.fetched=true` in `android/gradle.properties` |
| Android unit and instrumented tests | `just android-unit-test`; instrumented on the x86_64 API 35 emulator | unit tests: once the app compiles; instrumented tests: also need the x86_64 Rust target and an emulator, and have not been run |
| Licence check of the Gradle graph | `just licence-check` | runs; complete only once the Compose and JNA artifacts are cached (their POMs are read) |
| iOS xcframeworks and Xcode project | `just ios-xcframeworks`, `just ios-project` | **no**: needs a Mac with Xcode and XcodeGen and the Rust targets `aarch64-apple-ios` and `aarch64-apple-ios-sim`; written, never run |

Android: `compileSdk` 36, `targetSdk` 35, `minSdk` 26 (Android 8.0); ABIs `arm64-v8a` and
`x86_64`. iOS: 17 and later, iPhone layout.

## Licence

Apache-2.0 (see `LICENSE` and `NOTICE`), like the terminal and its core crates. Third-party
parts: UniFFI (MPL-2.0, linked into the native library), JNA (dual licensed; used under its
Apache-2.0 option), Noto Sans Mono (SIL Open Font License 1.1, `assets/fonts/OFL.txt`).
The choice of licences has not had a legal review yet.

## App-store rule

The app stores' rules on in-app purchases (Apple App Store Review Guideline 3.1.1) are the one
place where the apps differ from the desktop: the apps never show any key, price, purchase,
subscription, donation, sponsor or supporter wording and link to nothing that sells anything.
They take a relay URL (which may carry an access credential) and nothing else.
`scripts/wording-guard.sh` enforces it over every Kotlin and Swift
string literal, Android resource string, Apple strings file, `Info.plist` value and store
draft, with the same word list as the Rust repository's guard, and checks its own positive
control on every run.
