# Android app

Gradle project with two modules:

- `:core`, an Android library: the UniFFI Kotlin bindings (`../bindings/kotlin`, compiled from
  a shimmed copy, see below), `NativeSurface`, the native library in
  `core/src/main/jniLibs/<abi>/`, and JNA 5.17.0 as an Android archive.
- `:app`, the Compose application (`ui/**` screens, `platform/**` keys, trust, lock, camera and
  push), with the flavours `play` (Firebase Cloud Messaging) and `foss` (no Firebase).

The product name, application id and palette come from the brand-generated files
(`brand.gradle.properties`, `app/src/main/res/values/brand.xml`, `core/.../brand/Brand.kt`);
nothing else spells the name.

## Requirements

Everything builds offline from the local caches; nothing is fetched.

- JDK 21 (`/usr/lib/jvm/java-21-openjdk`; Gradle 8.14 does not run on newer JDKs)
- Android SDK at `/opt/android-sdk` (platform 36, build-tools 35, NDK r28c for the native
  library) and the Gradle cache filled once (owner item O6). **State on 2026-11-18:** `:core`
  compiles offline; `:app` does not yet, because seven artifact files are still missing from
  the cache (the Compose compiler plugin jar, `collection-jvm`/`collection-ktx` 1.5.0,
  `lifecycle-common-jvm`/`lifecycle-common-java8` 2.9.4, `room-common` 2.5.0, and
  `androidx.test.ext:junit` 1.3.0 for instrumented tests; listed at the top of
  `gradle/libs.versions.toml`). One online run of the build commands below fetches them.
- For an APK that runs: the native library, built from the Rust repository beside this one

All commands below run in this directory (`android/`), always with `--offline`:

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk ANDROID_HOME=/opt/android-sdk
G="./gradlew --offline --no-daemon --max-workers=2"
```

## Build

| What | Command |
|---|---|
| Compile both flavours | `$G :app:compileFossDebugKotlin :app:compilePlayDebugKotlin` |
| JVM unit tests | `$G :app:testFossDebugUnitTest` (or `:app:testPlayDebugUnitTest`) |
| Debug APK, foss | `$G :app:assembleFossDebug` → `app/build/outputs/apk/foss/debug/app-foss-debug.apk` |
| Debug APK, play | `$G :app:assemblePlayDebug` → `app/build/outputs/apk/play/debug/app-play-debug.apk` |
| Instrumented tests (emulator or phone attached) | `$G :app:connectedFossDebugAndroidTest` (needs `androidx.test.ext:junit` in the cache first) |

From the repository root the `justfile` has the same as `just android-compile`,
`just android-unit-test`, `just android-build`.

### The native library

The APK needs `libhermitty_mobile_core.so` for each ABI in `core/src/main/jniLibs/<abi>/`
(git-ignored). Build it from the Rust repository beside this one:

```sh
# from the repository root (one level up)
RUSTUP_TOOLCHAIN=stable scripts/build-android-libs.sh x86_64      # emulator
RUSTUP_TOOLCHAIN=stable scripts/build-android-libs.sh arm64-v8a   # phones
```

or `just mobile-lib` in the Rust repository. Both need the Android Rust targets
(`x86_64-linux-android`, `aarch64-linux-android`; owner item O5) and compile the whole core
crate graph for that target. Without the library the APK still builds, installs and shows its
screens; every screen that needs the core says "This build of the app is missing its core
library."

### The bindings shim (temporary)

The committed bindings do not compile: error variants with a field named `message` clash with
`Throwable.message`, and `AgentsChannel.close()` clashes with the generated
`AutoCloseable.close()`. The Rust interface renames them (`detail`, `close_channel`). Until the
bindings are regenerated, `:core`'s task `bindingsShim` runs `../scripts/apply-bindings-shim.sh`,
which copies `bindings/kotlin` into `core/build/generated/` and applies `bindings-shim.patch`
(exactly those two renames) to the copy; `bindings/` is never written. App code reaches the two
names only through `ui/app/InterfaceRenames.kt` (marked `INTERFACE-RENAME`). After the
regeneration the script reports "copied only": then delete the patch, the script and the task.

## Flavours

| | `play` | `foss` |
|---|---|---|
| Push delivery | Firebase Cloud Messaging, UnifiedPush, or none | UnifiedPush or none |
| Firebase libraries | `firebase-messaging` 25.1.3 | none |
| Needs an owner file | `app/src/play/google-services.json` (owner item O4, never committed) | no |

Without `google-services.json` the `play` flavour still compiles and builds: the
`com.google.gms.google-services` plugin is applied only when the file exists, Firebase stays
uninitialised, and Settings offers Firebase as "not set up in this build". With the file, put
it at `app/src/play/google-services.json` and build `assemblePlayDebug`; the `foss` tasks never
read it.

Both flavours still use ML Kit (a Google library) for QR decoding; replacing it on `foss` is an
open owner decision.

## Run in the emulator

An x86_64 API 35 system image is installed (`system-images;android-35;google_apis;x86_64`);
no virtual device exists yet. Create one and start it:

```sh
export ANDROID_HOME=/opt/android-sdk
$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager create avd \
    --name phone35 --package "system-images;android-35;google_apis;x86_64" --device pixel_7
$ANDROID_HOME/emulator/emulator -avd phone35 -no-snapshot-save &
$ANDROID_HOME/platform-tools/adb wait-for-device
```

Then build the x86_64 native library (above), build and install the APK, and start it:

```sh
$G :app:assembleFossDebug
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/foss/debug/app-foss-debug.apk
APP_ID=$(sed -n 's/^applicationId=//p' brand.gradle.properties)
$ANDROID_HOME/platform-tools/adb shell am start -n "$APP_ID/$(sed -n 's/^namespace=//p' brand.gradle.properties).ui.app.MainActivity"
$ANDROID_HOME/platform-tools/adb logcat --pid="$($ANDROID_HOME/platform-tools/adb shell pidof "$APP_ID")"
```

(`$G :app:installFossDebug` installs in one step.) The core logs only in debug builds, under
the tag `core`. Instrumented tests run against the same emulator. What can only be checked on a
device, and what to look at first, is in [FIRST-RUN-CHECKLIST.md](FIRST-RUN-CHECKLIST.md).

## How the parts fit

- `PhoneApplication` owns the process-wide objects: the one `WrappedKeyStore` (the core's and
  push's), the one `AppLock`, and is push's `PushHost`. `FeatureWiring.install` registers the
  core's platform objects (`KeystoreSigner`, the key store, `SystemTrust`), installs the lock
  and starts push (`PushController.onAppStart`, missed alerts on every foreground).
- `AppCore` starts the one `MobileCore` lazily, off the main thread; `WithCore` shows a spinner
  or the reason it could not start. When it starts, `CoreLifecycleHooks` (the only caller of
  `on_foreground`, `on_background`, `on_memory_warning`, `on_network_changed`) is installed;
  `AppCore.shutdown` (last activity finished) is the only caller of `shutdown`.
- `MainActivity` (a `FragmentActivity`, for `BiometricPrompt`) wraps the navigation graph in
  `AppLockGate`. `AppNavHost` calls every screen directly: terminal (`Route.Terminal` for an
  existing session, `Route.TerminalNew` for a new one), the pairing graph with
  `MobileCorePairing`, the agents destination (`AgentsNav`).
- Notification taps: the only posted intent is `PushDeepLink`; `ui/app/DeepLink` is its one
  reader.
- `FLAG_SECURE`: one reference-counted `ui/app/SecureWindow`, held by the terminal, agents and
  pairing screens.
- After a pairing or a forget, `AppCore.hostsEdited` re-syncs the ticket renewal job.
