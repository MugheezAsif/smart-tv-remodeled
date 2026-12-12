#!/bin/bash
# Builds CustomHome.apk using only the Android SDK tools (no Gradle).
set -euo pipefail
cd "$(dirname "$0")"

SDK="$HOME/Library/Android/sdk"
BT="$SDK/build-tools/35.0.0"
PLAT="$SDK/platforms/android-34/android.jar"
JDK="$HOME/Library/Java/JavaVirtualMachines/jbr-21.0.5/Contents/Home"
export JAVA_HOME="$JDK" PATH="$JDK/bin:$PATH"

rm -rf build
mkdir -p build/gen build/classes build/dex

"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$PLAT" --manifest AndroidManifest.xml --java build/gen \
    --min-sdk-version 26 --target-sdk-version 31 --version-code "${VERSION_CODE:-1}" --version-name 1.0 \
    -A assets -0 jpg -0 ttf -o build/app.unsigned.apk build/res.zip

javac -nowarn -Xlint:-options --release 8 -classpath "$PLAT" -d build/classes \
    $(find build/gen src -name '*.java')

"$BT/d8" --release --min-api 26 --lib "$PLAT" --output build/dex $(find build/classes -name '*.class')
(cd build/dex && zip -q ../app.unsigned.apk classes.dex)

"$BT/zipalign" -f -p 4 build/app.unsigned.apk build/app.aligned.apk

# Signing key for this app only (a local test key, kept next to the project).
if [ ! -f home.keystore ]; then
    keytool -genkeypair -keystore home.keystore -storepass android -keypass android -alias home \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Custom TV Home" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks home.keystore --ks-pass pass:android --key-pass pass:android \
    --out build/CustomHome.apk build/app.aligned.apk

ls -lh build/CustomHome.apk
