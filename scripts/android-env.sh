# Source me: the NDK r28c linkers for the Rust Android targets (mobile.md 19.1), API level 26
# (the app's minSdk). Mirrors scripts/mobile/android-env.sh of the Rust repository.
# Sets CC_<target>, CXX_<target>, AR_<target> and CARGO_TARGET_<TARGET>_LINKER. 16 KB page
# alignment is the NDK r28 default.
: "${ANDROID_HOME:=/opt/android-sdk}"
: "${ANDROID_NDK_HOME:=$ANDROID_HOME/ndk/28.2.13676358}"
ANDROID_API=26
case "$(uname -s)" in
    Linux) ndk_host=linux-x86_64 ;;
    Darwin) ndk_host=darwin-x86_64 ;;
    *) echo "unsupported build host $(uname -s)" >&2; return 1 ;;
esac
NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$ndk_host/bin"
[ -x "$NDK_BIN/llvm-ar" ] || { echo "NDK not found at $ANDROID_NDK_HOME" >&2; return 1; }
for t in aarch64-linux-android x86_64-linux-android; do
    u=${t//-/_}
    U=${u^^}
    export "CC_$u=$NDK_BIN/$t$ANDROID_API-clang"
    export "CXX_$u=$NDK_BIN/$t$ANDROID_API-clang++"
    export "AR_$u=$NDK_BIN/llvm-ar"
    export "CARGO_TARGET_${U}_LINKER=$NDK_BIN/$t$ANDROID_API-clang"
done
export ANDROID_NDK_HOME ANDROID_NDK="$ANDROID_NDK_HOME" NDK_BIN
unset t u U ndk_host
