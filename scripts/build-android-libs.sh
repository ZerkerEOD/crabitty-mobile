#!/usr/bin/env bash
# Builds the phone library (crabitty-mobile-core, which contains crabitty-mobile-push) from
# the Rust repository beside this one for each Android ABI and copies it into
# android/core/src/main/jniLibs/<abi>/ (mobile.md 19.1, 19.4; the Rust repository's
# `just mobile-lib` does the same).
#
#   scripts/build-android-libs.sh [--release] [arm64-v8a] [x86_64]
#
# Default ABIs: arm64-v8a, plus x86_64 when its Rust target is installed (owner item O5).
# Until O5 the pinned toolchain has no Android target: run with RUSTUP_TOOLCHAIN=stable
# (the same rustc commit, mobile.md 3.1). Offline; nothing is installed.
# --release uses the workspace release profile (LTO, codegen-units 1, opt-level "s"; W0 sets
# it) and strips the copy with llvm-strip. Binding generation needs an unstripped host
# library and is not done here (bindings/README.md).
set -euo pipefail
. "$(dirname "$0")/lib.sh"
. "$(dirname "$0")/android-env.sh"
need_rust_repo

profile=debug
release=()
abis=()
for a in "$@"; do
    case "$a" in
        --release) profile=release; release=(--release) ;;
        arm64-v8a | x86_64) abis+=("$a") ;;
        *) echo "unknown argument: $a" >&2; exit 2 ;;
    esac
done
# rustup chooses the toolchain from the working directory (the Rust repository pins it).
cd "$RUST_REPO"
installed=$(rustup target list --installed 2>/dev/null || true)
if [ ${#abis[@]} -eq 0 ]; then
    abis=(arm64-v8a)
    grep -qx x86_64-linux-android <<<"$installed" && abis+=(x86_64) \
        || echo "x86_64-linux-android not installed (owner item O5): emulator library skipped"
fi

target_dir=${CARGO_TARGET_DIR:-$RUST_REPO/target}
lib="lib$(lib_stem "$CORE_CRATE").so"
for abi in "${abis[@]}"; do
    case "$abi" in
        arm64-v8a) triple=aarch64-linux-android ;;
        x86_64) triple=x86_64-linux-android ;;
    esac
    grep -qx "$triple" <<<"$installed" || { echo "Rust target $triple is not installed (O5; or RUSTUP_TOOLCHAIN=stable)" >&2; exit 1; }
    cargo build --offline -p "$CORE_CRATE" --lib --target "$triple" "${release[@]}"
    out="$ROOT/android/core/src/main/jniLibs/$abi"
    mkdir -p "$out"
    cp "$target_dir/$triple/$profile/$lib" "$out/$lib"
    if [ "$profile" = release ]; then
        "$NDK_BIN/llvm-strip" --strip-unneeded "$out/$lib"
    fi
    printf '%s\t%s bytes\n' "$abi/$lib" "$(stat -c %s "$out/$lib" 2>/dev/null || stat -f %z "$out/$lib")"
done
