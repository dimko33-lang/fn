#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
export PATH="${JAVA_HOME:?}/bin:${TOOLS:?}:$PATH"
mkdir -p build dist/android
D=$(mktemp -d "$PWD/build/updater.XXXXXXXX")
mkdir "$D/classes" "$D/dex"
aapt2 link -I "${JAR:?}" --manifest android/updater/AndroidManifest.xml -o "$D/base.apk"
javac -encoding UTF-8 --release 11 -classpath "$JAR" -d "$D/classes" android/updater/*.java
d8 --min-api 28 --lib "$JAR" --output "$D/dex" "$D"/classes/app/fnsquared/updater/*.class
(cd "$D/dex"; zip -q ../base.apk classes.dex)
zipalign -p 4 "$D/base.apk" "$D/aligned.apk"
apk=dist/android/fn-updater.apk
apksigner sign --ks "${SIGN_KEY:?}" --ks-pass "file:${SIGN_PASS:?}" --out "$apk" "$D/aligned.apk"
apksigner verify --print-certs "$apk" | grep 'certificate SHA-256 digest: 29521008daf3c90e38a59aab144413e11d6352b90cf03374337a54ed06e9f277'
aapt2 dump badging "$apk" | grep -E '^(package|uses-permission)'
