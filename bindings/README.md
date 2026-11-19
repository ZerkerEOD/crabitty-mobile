# Generated UniFFI bindings

Generated from the Rust repository (`crabitty`, beside this one) and committed here
(mobile.md 19.2). Never edit them by hand: the integration owner regenerates them when the
exported interface (`crates/mobile-core/src/api/`, spec section 11) changes.

## How they are made

`just mobile-bindgen` in the Rust repository (`scripts/mobile/bindgen.sh`, written by W0):

1. builds the host `cdylib` of `crabitty-mobile-core` and `crabitty-mobile-push`, unstripped
   (library-mode generation reads the UniFFI metadata from the library; stripped Android
   libraries carry none);
2. writes `uniffi.toml` from the brand constants: Kotlin packages `<ANDROID_PACKAGE>.core`
   and `<ANDROID_PACKAGE>.push`, Swift modules `MobileCore` and `MobilePush`, the library
   name;
3. runs `uniffi-bindgen` (a binary of `crabitty-mobile-core`, feature `bindgen`) in library
   mode for both crates into this directory.

## Layout the consumers expect

```text
bindings/kotlin/<ANDROID_PACKAGE as directories>/core/*.kt   compiled by android/core (source directory)
bindings/kotlin/<ANDROID_PACKAGE as directories>/push/*.kt
bindings/swift/MobileCore/*.swift, MobileCoreFFI.h, MobileCoreFFI.modulemap
bindings/swift/MobilePush/*.swift, MobilePushFFI.h, MobilePushFFI.modulemap
```

- Android: `android/core/build.gradle.kts` adds `bindings/kotlin` as a source directory; the
  bindings load the native library through JNA (`net.java.dev.jna:jna@aar`, owner item O6).
- iOS: `ios/project.yml` compiles `swift/MobileCore/*.swift` and `swift/MobilePush/*.swift`
  into the app and `swift/MobilePush/*.swift` into the Notification Service Extension;
  `scripts/build-ios-xcframeworks.sh` puts the headers and module maps into the
  xcframeworks. One subdirectory per Swift module (rather than one flat `swift/`) lets the
  extension take only the push module.

Until W0 lands, the directories are empty.
