#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../.."
dir="$PWD/out/ui"
mkdir -p "$dir/dep"
mvn -B -f android/test/ui/pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
    -DoutputDirectory="$dir/dep" "$@"
for artifact in androidx/test/monitor/1.7.2/monitor-1.7.2 \
        androidx/test/espresso/espresso-idling-resource/3.6.1/espresso-idling-resource-3.6.1; do
    curl -fsSL "https://dl.google.com/dl/android/maven2/$artifact.aar" -o "$dir/lib.aar"
    unzip -p "$dir/lib.aar" classes.jar > "$dir/dep/${artifact##*/}.jar"
done
for version in 9-robolectric-4913185-2-i7 15-robolectric-12650502-i7; do
    jar=android-all-instrumented-$version.jar
    if [[ ! -s "$dir/$jar" ]]; then
        curl -fsSL "https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented/$version/$jar" -o "$dir/download"
        mv "$dir/download" "$dir/$jar"
    fi
done
cp="$dir/dep/*:$ANDROID_HOME/platforms/android-35/android.jar:$dir"
javac --release 11 -cp "$cp" -d "$dir" android/src/dev/blood/browser/*.java android/test/ui/Smoke.java
java -Drobolectric.offline=true -Drobolectric.dependency.dir="$dir" -cp "$cp" org.junit.runner.JUnitCore dev.blood.browser.Smoke
