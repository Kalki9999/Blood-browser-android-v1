#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME to SDK with platform 35 and build-tools 35.0.0}"
export PATH="$HOME/.blood/bin:$PATH"
blood pkg fetch
build/android_ndk.sh
gradle -p android :app:assembleDebug
apk=android/app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify "$apk"
"$ANDROID_HOME/build-tools/35.0.0/zipalign" -c -P 16 4 "$apk"
for lib in blood_browser dock; do
    unzip -p "$apk" "lib/arm64-v8a/lib$lib.so" | cmp - "android/app/src/main/jniLibs/arm64-v8a/lib$lib.so"
done
sha256sum "$apk"
