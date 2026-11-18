# Recipes of the mobile repository (mobile.md 19). Everything runs offline.
# The Rust repository is expected beside this one (scripts/lib.sh; override with RUST_REPO).

set shell := ["bash", "-euo", "pipefail", "-c"]

# Gradle 8.14 runs on JDK 21, not on newer JDKs (mobile.md 3.1).
java_home := env_var_or_default("MOBILE_JAVA_HOME", "/usr/lib/jvm/java-21-openjdk")
android_home := env_var_or_default("ANDROID_HOME", "/opt/android-sdk")
gradle := "cd android && JAVA_HOME=" + java_home + " ANDROID_HOME=" + android_home + " ./gradlew --offline"

default:
    @just --list

# What CI runs here: the guards (with their positive controls) and a syntax check of the scripts.
ci: wording-guard brand-guard scripts-check

# App-store wording guard over the mobile sources (mobile.md 16 item 2).
wording-guard:
    scripts/wording-guard.sh

# The product name only where the brand rules allow it (mobile.md 19.3).
brand-guard:
    scripts/brand-guard.sh

# Shell scripts parse.
scripts-check:
    for f in scripts/*.sh; do bash -n "$f"; done

# Configures the Android project offline; needs no Compose (works before owner item O6).
android-help:
    {{gradle}} help

# Offline dependency report of the shipped class paths: FAILED lines are not in the cache.
android-deps:
    {{gradle}} :core:dependencies --configuration releaseRuntimeClasspath :app:dependencies --configuration playReleaseRuntimeClasspath :app:dependencies --configuration fossReleaseRuntimeClasspath

# Licence of every shipped Gradle module; fails on GPL-family (mobile.md 19.6). Complete after O6.
licence-check:
    JAVA_HOME={{java_home}} ANDROID_HOME={{android_home}} scripts/gradle-licence-check.sh

# Compile check between waves (mobile.md 21.3); needs O6 (set o6.fetched=true in android/gradle.properties).
android-compile:
    {{gradle}} :app:compilePlayDebugKotlin :app:compileFossDebugKotlin

# Debug APKs of both flavours; needs O6 and the native libraries (android-libs).
android-build:
    {{gradle}} :app:assemblePlayDebug :app:assembleFossDebug

# JVM unit tests (mobile.md 20.3); needs O6.
android-unit-test:
    {{gradle}} :app:testPlayDebugUnitTest :app:testFossDebugUnitTest

# Rust phone library into android/core/src/main/jniLibs/<abi>/ ([--release] [arm64-v8a] [x86_64]).
# Until owner item O5: RUSTUP_TOOLCHAIN=stable just android-libs
android-libs *ARGS:
    scripts/build-android-libs.sh {{ARGS}}

# Mac only (owner item O2): MobileCore and MobilePush xcframeworks into ios/Frameworks/.
ios-xcframeworks:
    scripts/build-ios-xcframeworks.sh

# Mac only (owner item O2): the Xcode project from ios/project.yml (needs XcodeGen).
ios-project:
    cd ios && xcodegen generate
