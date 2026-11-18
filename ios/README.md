# iOS app: first build on a Mac

Nothing under `ios/` has been generated, compiled, signed or run yet: the development machine
has no Mac (owner item O2). This page is the exact path for the first session on a Mac;
`FIRST-BUILD-CHECKLIST.md` beside it lists what could only be checked by reading, most
doubtful first. Go through both in one sitting.

## What is here

| Path | What | Target |
|---|---|---|
| `project.yml` | the XcodeGen project (`Mobile.xcodeproj`, scheme `App`) | all |
| `Brand.xcconfig`, `Brand/Brand.swift` | brand-generated identifiers and palette (never edit; `just mobile-brand` in the Rust repository) | all |
| `App/` | SwiftUI app: `App/` (start-up, routes, seams), `Hosts`, `Sessions`, `Pair`, `Terminal`, `Agents`, `Settings`, `About`, `Splash`, `Platform/{Keys,Trust,Lock,Camera,Push}`, `Theme` | `App` |
| `NotificationService/` | Notification Service Extension; `Shared/` is binding-free push code also compiled into the app and `PushTests` | `NotificationService` |
| `AppTests/`, `App/Agents/Tests/`, `App/Terminal/Tests/` | unit tests hosted by the app | `AppTests` |
| `NotificationService/Tests/` | push logic tests without a host app and without Rust | `PushTests` |
| `AppUITests/` | UI test target (EXIT7) | `AppUITests` |
| `Frameworks/` | `MobileCore.xcframework` (app) and `MobilePush.xcframework` (extension), written by the build script; not committed | |

The app links only `MobileCore.xcframework` (it contains the push crate too); the extension
links only `MobilePush.xcframework`. The Swift bindings in `../bindings/swift/` are compiled as
sources of each target; their C headers and module maps travel inside the xcframeworks.

## Prerequisites (owner items; nothing here installs anything)

- An Apple-silicon Mac with Xcode 16 or later (the code assumes the iOS 18 SDK or later, where
  SwiftUI's `View` is main-actor isolated; deployment target iOS 17; Swift 5 language mode).
- XcodeGen on the `PATH` (O2).
- The Rust repository checked out beside this one: the same directory name without the
  `-mobile` suffix (or set `RUST_REPO=/path/to/it`). Its pinned toolchain with the targets
  `aarch64-apple-ios` and `aarch64-apple-ios-sim` (O5). There is no Intel-simulator target
  (`x86_64-apple-ios`): Intel Macs cannot run the simulator build.
- For a device build: membership of the Apple Developer Program (O1), see "Signing".

## Steps

All commands run from the root of this repository.

1. **Rust libraries into xcframeworks** (about the time of one release build per target):

   ```sh
   just ios-xcframeworks          # = scripts/build-ios-xcframeworks.sh
   ```

   It builds `hermitty-mobile-core` and `hermitty-mobile-push` (the crate names are the Rust
   repository's) as static libraries for `aarch64-apple-ios` and `aarch64-apple-ios-sim`,
   offline, and writes `ios/Frameworks/MobileCore.xcframework` and
   `ios/Frameworks/MobilePush.xcframework`. Check that each contains two library slices and a
   `Headers` directory with a `module.modulemap` (`MobileCore`'s defines the modules
   `MobileCoreFFI` and `MobilePushFFI`, `MobilePush`'s only `MobilePushFFI`).

2. **Xcode project**:

   ```sh
   just ios-project               # = cd ios && xcodegen generate
   ```

   This writes `ios/Mobile.xcodeproj` (not committed). Regenerate after every change to
   `project.yml`; settings made in Xcode's editor are lost at the next generation.

3. **Simulator build first** (no team, no signing account needed):

   ```sh
   xcodebuild -project ios/Mobile.xcodeproj -scheme App \
     -destination 'platform=iOS Simulator,name=iPhone 16' build
   ```

   Pick any installed iPhone simulator (`xcrun simctl list devices available`). Work through
   `FIRST-BUILD-CHECKLIST.md` from the top while fixing the errors this shows.

4. **Tests on the simulator**:

   ```sh
   xcodebuild -project ios/Mobile.xcodeproj -scheme App \
     -destination 'platform=iOS Simulator,name=iPhone 16' \
     -only-testing:PushTests test        # pure push logic, the quickest signal
   xcodebuild -project ios/Mobile.xcodeproj -scheme App \
     -destination 'platform=iOS Simulator,name=iPhone 16' \
     -only-testing:AppTests test         # view models, platform helpers, routes
   ```

   The Rust side is stubs in places ("not implemented" errors): screens must still render
   and say so in a plain sentence; tests use fakes and do not reach the core.

5. **Run it**: open `ios/Mobile.xcodeproj` in Xcode, scheme `App`, a simulator, Run. The
   first launch shows the splash, then the host list. Pairing, attaching and push need a
   daemon and (for push) a relay holding the owner's APNs key.

6. **Device build** (after "Signing"):

   ```sh
   xcodebuild -project ios/Mobile.xcodeproj -scheme App \
     -destination 'generic/platform=iOS' DEVELOPMENT_TEAM=<TEAM ID> build
   ```

## Signing (owner item O1)

`project.yml` leaves `DEVELOPMENT_TEAM` empty and uses automatic signing. Before a device build:

- Put the team id in `project.yml` (`settings.base.DEVELOPMENT_TEAM`) or pass
  `DEVELOPMENT_TEAM=<TEAM ID>` to `xcodebuild` as above, then regenerate the project.
- In the developer account, the app id `BRAND_BUNDLE_ID` and the extension id
  `BRAND_PUSH_EXTENSION_ID` (`Brand.xcconfig`) need the capabilities the entitlements ask
  for: Push Notifications (`aps-environment`, app only), App Groups (`BRAND_APP_GROUP`, both)
  and Keychain Sharing (`$(AppIdentifierPrefix)` + `BRAND_KEYCHAIN_GROUP`, both). Automatic
  signing registers them when the account allows it.
- `BGTaskSchedulerPermittedIdentifiers` (`BRAND_RENEW_TASK_ID`) needs no portal setting.
- `aps-environment` is `development`; a store or TestFlight build needs `production`.

## What is expected to fail without an Apple Developer Program membership

- Device builds signed with a free personal team: the Push Notifications capability is not
  available to personal teams, so signing the app with `aps-environment` fails; App Groups
  may be refused as well. Workaround for a quick device look only: remove `aps-environment`
  (and if needed the App Group) from `App/App.entitlements` locally; push and the extension's
  access to the state directory then do not work.
- Real pushes anywhere: the relay must hold the owner's APNs key (O1, spec 8.1). Without
  it, registration fails with a plain sentence in Settings, and nothing else breaks.
- On the simulator: the shared keychain group and App Group may behave differently from a
  device (the simulator does not enforce entitlements the same way); Secure Enclave keys are
  not available, so the device key is a software keychain key (Settings shows "Software").
  `BGTaskScheduler` refuses every request on the simulator (expected; the code ignores it).

## Where the seams are

`App/App/Seams.swift` names every screen and platform object of the other packages;
`App/App/BindingRenames.swift` holds the factories for the binding errors the app and its
tests build (`CoreError.invalid(_:)`, `PlatformError.failed(_:)`, ...; field `detail`). App-wide lifecycle calls to the core have one owner,
`App/Terminal/CoreLifecycleBridge.swift`; push has one application delegate (`AppDelegate`,
a subclass of `PushAppDelegate`) and one path from a tapped notification to the router
(`PushCoordinator.consumePendingRoute()` in `App/App/RootView.swift`).
