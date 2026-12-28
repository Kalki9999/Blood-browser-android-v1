#!/usr/bin/env bash
# Standalone Android SDK build. No Gradle or remote runtime dependencies.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME to the SDK root}"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to the NDK root}"
bt="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
ndk="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
out="$PWD/out/android"
lib="$out/lib/arm64-v8a"
mkdir -p "$lib"
unset BLOOD_CC
blood build mobile --target android-arm64 --emit cdylib --emit-header "$out/reader.h" -o "$lib/libreader.so" --opt 1
"$ndk/aarch64-linux-android28-clang" -std=c11 -Wall -Werror -O2 -fPIC -shared android/bridge.c \
    -I"$out" -L"$lib" -lreader -Wl,-z,defs,-z,max-page-size=16384,-soname,libbridge.so -o "$lib/libbridge.so"
"$ndk/llvm-strip" --strip-unneeded "$lib"/*.so
rm -rf "$out/classes" "$out/dex"
mkdir -p "$out/classes" "$out/dex"
javac --release 11 -encoding UTF-8 -classpath "$platform" -d "$out/classes" android/src/dev/blood/browser/*.java
"$bt/d8" --min-api 28 --lib "$platform" --output "$out/dex" "$out"/classes/dev/blood/browser/*.class
mkdir -p "$out/assets/licenses"
cp LICENSE THIRD-PARTY.md UNICODE-LICENSE.txt packaging/blood-notices.md pkg/fonts/OFL.txt "$out/assets/licenses/"
cp pkg/webcrypto/LICENSE "$out/assets/licenses/Blood-MIT.txt"
"$bt/aapt2" compile --dir android/res -o "$out/resources.zip"
"$bt/aapt2" link -A "$out/assets" -I "$platform" --manifest android/AndroidManifest.xml -o "$out/base.apk" "$out/resources.zip"
(
    cd "$out"
    zip -q -j base.apk dex/classes.dex
    zip -q -0 base.apk lib/arm64-v8a/*.so
    "$bt/zipalign" -P 16 -f 4 base.apk aligned.apk
    if [[ ! -f debug.keystore ]]; then
        keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
            -alias androiddebugkey -dname 'CN=Android Debug' -keyalg RSA -keysize 2048 -validity 10000
    fi
    "$bt/apksigner" sign --ks debug.keystore --ks-pass pass:android --out Blood-Android-debug.apk aligned.apk
    "$bt/apksigner" verify --verbose Blood-Android-debug.apk
    "$bt/zipalign" -c -P 16 4 Blood-Android-debug.apk
    sha256sum Blood-Android-debug.apk
)
