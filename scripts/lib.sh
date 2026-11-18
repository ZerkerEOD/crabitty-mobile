# Shared by the scripts of this repository; source it, do not run it.
# ROOT: this repository. RUST_REPO: the Rust repository beside it, found by dropping the
# "-mobile" suffix from this repository's directory name (override with RUST_REPO=...).
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
: "${RUST_REPO:=${ROOT%-mobile}}"
# Rust crates the phone links (mobile.md 4.1), and their library file stems.
CORE_CRATE=hermitty-mobile-core
PUSH_CRATE=hermitty-mobile-push
lib_stem() { printf '%s' "${1//-/_}"; }
need_rust_repo() {
    [ -f "$RUST_REPO/Cargo.toml" ] || { echo "Rust repository not found at $RUST_REPO (set RUST_REPO)" >&2; exit 1; }
}
