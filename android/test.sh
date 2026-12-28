#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?Set JAVA_HOME to a Linux JDK}"
blood test mobile
mkdir -p out/host
blood build mobile --emit cdylib --emit-header out/host/reader.h -o out/host/libreader.so --opt 1
cc -Wall -Werror -shared -fPIC -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    -Iout/host android/bridge.c -Lout/host -lreader -Wl,-rpath,'$ORIGIN' -o out/host/libbridge.so
javac --release 11 -encoding UTF-8 -d out/host android/src/dev/blood/browser/Reader.java android/test/ReaderTest.java
java -ea -Djava.library.path=out/host -cp out/host dev.blood.browser.ReaderTest "$@"
