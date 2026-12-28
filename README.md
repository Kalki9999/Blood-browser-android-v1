# Blood Browser for Android

A phone browser with a native Blood reader and an optional interactive mode.
This independent Android port uses the HTML parser, DOM and extraction code
from [Context.dev's Blood Browser](https://github.com/context-dot-dev/blood-browser/tree/ef2765964967ce34745582acf925c500c9da57cf).

[Download the Android preview](https://github.com/Kalki9999/Blood-browser-android-v1/releases/tag/v0.1.0-android) · [Blood source](pkg/mobile/reader.blood) · [Upstream desktop documentation](DESKTOP.md)

## Install

Download **Blood-Android-debug.apk** from the release on a 64-bit ARM Android
9 or newer phone. Compare its SHA-256 with the release checksum before opening
it. Android may ask you to allow installation from the app that opened the APK.
The package name is `dev.blood.browser`.

This is a debug-signed preview. It has been tested with host-side tests and
simulated Android activities. Device testing is still needed. Avoid sensitive
browsing. Builds signed with different keys require uninstalling the old app,
which removes saved pages.

## Try it

1. Enter a domain or search term and tap **Go**. Reader downloads the HTML
   over HTTPS and runs Blood on the phone. It does not execute page scripts or
   fetch linked images, stylesheets or frames. Searches go to DuckDuckGo.
2. Tap **Links** to see unique HTTPS destinations grouped by same host and
   other hosts. Tap a destination to read it. Android Back returns to the
   previous screen or fetches the preceding page again.
3. Tap **Save** to keep an offline snapshot. Later, open **Saved**, pick the
   snapshot and tap **Check**. For the same final URL, **What changed?**
   shows new and missing destinations as well as added and removed text.
   Blood compares unique trimmed lines. It ignores reordering and duplicate
   counts. A redirect to a different final URL starts a separate page.
4. **More** shares Markdown or a copy of the URL without common tracking
   parameters (`utm_*`, `fbclid`, `gclid`, `msclkid`). The original request
   stays intact. Check a cleaned link before sharing, especially for signed URLs.
5. Tap **Live** to load an interactive site in Android System WebView. Tap
   **Reader** to fetch its current URL again without WebView's cookies.
   A Live page's signed-in state or JavaScript-generated content may be absent.

## Design and limits

- [pkg/mobile](pkg/mobile) is compiled with Blood 0.0.21 to an Android ARM64
  shared library. It uses [html](pkg/html), [dom](pkg/dom) and [extract](pkg/extract).
  The [JNI bridge](android/bridge.c) carries bytes across the language boundary.
  [Android Java code](android/src/dev/blood/browser) handles touch controls,
  HTTPS, lifecycle, local SQLite storage and sharing.
- Live uses the system's Chromium-based WebView with JavaScript, DOM storage
  and first-party cookies. It blocks mixed content, file and content access, and
  third-party cookies. Sites can store data on the device. Reader saves only
  on request. Snapshots contain text, Markdown, links and URLs in app-private
  storage without additional encryption. Use **Saved → Remove** to delete one.
- Reader supports HTML over HTTPS up to 2 MiB, six redirects, 50,000 parser
  nodes, 300 HTTPS links and a 4 MiB native output buffer. Snapshots are
  limited to 512 KiB. Comparisons cover only the extracted text and indexed
  destinations. The reader can miss content hidden behind scripts or layouts.
- This version is single-tab. The desktop automation server, JavaScript VM,
  screenshot renderer and CLI are outside the Android APK.

## Build from source

Use Linux x86-64, JDK 21, Clang 19, LLD, Git, curl, zip, unzip and Android SDK
platform 35 with build-tools 35.0.0 and NDK r27d (27.3.13750724). Set
`JAVA_HOME` and `ANDROID_HOME` to your JDK and SDK roots. From the repository root run

```sh
export PATH="$JAVA_HOME/bin:$HOME/.blood/bin:$PATH"
sdkmanager "platforms;android-35" "build-tools;35.0.0" "ndk;27.3.13750724"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.3.13750724"
./install.sh toolchain
./android/build.sh
```

The build creates a local debug key in the ignored `out/android/` directory,
signs the APK, verifies the signature and checks 16 KiB alignment. Keep the
keystore private. With an authorized USB device, install using
`adb install -r out/android/Blood-Android-debug.apk`.

## Test

```sh
./android/test.sh                     # Blood and Linux JVM/JNI integration tests
./android/test.sh https://example.org # optional HTTPS smoke test
./android/test/ui/run.sh              # optional Robolectric tests, requires Maven 3.9+
```

The UI tests run on simulated API 28 and 35 with a saved fixture. They exercise
startup, offline storage, link navigation, Back, and deletion. They do not run
the ARM64 binary or a real WebView. On a phone, also test opening a live site,
switching back to Reader, reading a snapshot in airplane mode, checking for
changes after reconnecting, sharing Markdown and rotating the display.

## License

[MIT](LICENSE). See [third-party notices](THIRD-PARTY.md) and
[Blood notices](packaging/blood-notices.md). The original desktop source is
preserved without its repository-specific GitHub settings and release workflows.
