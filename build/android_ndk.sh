#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME}"
bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
lib=android/app/src/main/jniLibs/arm64-v8a
mkdir -p "$lib" out/abi
unset BLOOD_CC
export BLOOD_CPU=generic
blood build browser --target android-arm64 --opt 1 --emit cdylib --emit-header out/abi/browser.h -o "$lib/libblood_browser.so"
"$bin/aarch64-linux-android28-clang" -shared -fPIC -O2 -Wall -Werror -Iout/abi android/app/bridge.c -L"$lib" -lblood_browser -Wl,-z,defs,-z,max-page-size=16384,-soname,libdock.so -o "$lib/libdock.so"
"$bin/llvm-strip" --strip-unneeded "$lib"/*.so
"$bin/llvm-nm" -D --defined-only "$lib/libblood_browser.so" >out/abi/exports
for name in browser_init navigate_url check_request_shield toggle_burner_tab get_ui_state_json browser_read session_store; do
    grep -Eq " T $name$" out/abi/exports
done
