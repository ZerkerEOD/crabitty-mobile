#!/usr/bin/env bash
# Builds the static libraries for iOS devices and the Apple-silicon simulator and wraps them
# into ios/Frameworks/MobileCore.xcframework (hermitty-mobile-core, containing
# hermitty-mobile-push; linked by the app) and ios/Frameworks/MobilePush.xcframework
# (hermitty-mobile-push only; linked by the Notification Service Extension), mobile.md 19.1.
#
# Needs a Mac with Xcode (owner item O2) and the Rust targets aarch64-apple-ios and
# aarch64-apple-ios-sim (O5). Written, never run: there is no Mac on the development machine.
# The C headers and module maps come from the committed bindings (bindings/swift/<Module>/).
set -euo pipefail
. "$(dirname "$0")/lib.sh"
need_rust_repo
[ "$(uname -s)" = Darwin ] || { echo "needs macOS with Xcode (owner item O2)" >&2; exit 1; }
command -v xcodebuild >/dev/null || { echo "xcodebuild not found (owner item O2)" >&2; exit 1; }

targets=(aarch64-apple-ios aarch64-apple-ios-sim)
target_dir=${CARGO_TARGET_DIR:-$RUST_REPO/target}
# rustup chooses the toolchain from the working directory (the Rust repository pins it).
for crate in "$CORE_CRATE" "$PUSH_CRATE"; do
    for t in "${targets[@]}"; do
        (cd "$RUST_REPO" && cargo build --offline --release -p "$crate" --lib --target "$t")
    done
done

stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
sw="$ROOT/bindings/swift"
# Headers for MobileCore: both FFI modules, because the app compiles the Swift bindings of
# both crates and links only MobileCore (it contains mobile-push's symbols).
mkdir -p "$stage/core" "$stage/push"
cp "$sw"/MobileCore/*.h "$sw"/MobilePush/*.h "$stage/core/"
cat "$sw"/MobileCore/*.modulemap "$sw"/MobilePush/*.modulemap > "$stage/core/module.modulemap"
cp "$sw"/MobilePush/*.h "$stage/push/"
cat "$sw"/MobilePush/*.modulemap > "$stage/push/module.modulemap"

make_xcf() { # name crate headers
    local name=$1 crate=$2 headers=$3 lib args=()
    lib="lib$(lib_stem "$crate").a"
    for t in "${targets[@]}"; do
        args+=(-library "$target_dir/$t/release/$lib" -headers "$headers")
    done
    rm -rf "$ROOT/ios/Frameworks/$name.xcframework"
    xcodebuild -create-xcframework "${args[@]}" -output "$ROOT/ios/Frameworks/$name.xcframework"
}
mkdir -p "$ROOT/ios/Frameworks"
make_xcf MobileCore "$CORE_CRATE" "$stage/core"
make_xcf MobilePush "$PUSH_CRATE" "$stage/push"
echo "xcframeworks written to ios/Frameworks/"
