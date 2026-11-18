#!/usr/bin/env bash
# Copies the generated Kotlin bindings to a build directory and applies the temporary
# interface-rename shim (android/bindings-shim.patch) to the COPY. bindings/ is never written.
#
#   scripts/apply-bindings-shim.sh [OUT_DIR]
#
# OUT_DIR defaults to android/core/build/generated/bindings-shim/kotlin; it is emptied first.
# :core's build runs this before compiling (core/build.gradle.kts, task bindingsShim).
#
# Once the bindings are regenerated from the renamed Rust interface the patch no longer
# applies forwards but applies in reverse: the script then copies only, and says so. Then
# delete the patch, this script and the task.
set -euo pipefail
. "$(dirname "$0")/lib.sh"

src="$ROOT/bindings/kotlin"
patch_file="$ROOT/android/bindings-shim.patch"
out=${1:-$ROOT/android/core/build/generated/bindings-shim/kotlin}

[ -d "$src" ] || { echo "bindings not found at $src" >&2; exit 1; }
[ -f "$patch_file" ] || { echo "shim patch not found at $patch_file" >&2; exit 1; }
mkdir -p "$out"
out=$(cd "$out" && pwd)
case "$out/" in
    "$ROOT/bindings/"*) echo "refusing to write into bindings/: $out" >&2; exit 1 ;;
esac

find "$out" -mindepth 1 -delete
cp -R "$src/." "$out/"
find "$out" -name .gitkeep -delete

cd "$out"
if patch -p1 --dry-run --silent --forward <"$patch_file" >/dev/null 2>&1; then
    patch -p1 --silent --forward --no-backup-if-mismatch <"$patch_file"
    echo "bindings shim applied to $out"
elif patch -p1 --dry-run --silent --reverse <"$patch_file" >/dev/null 2>&1; then
    echo "bindings already carry the interface renames: copied only (delete the shim)"
else
    echo "the bindings shim does not apply to the current bindings: regenerate the patch" >&2
    echo "(android/bindings-shim.patch) or the bindings, see its header" >&2
    exit 1
fi
