#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?JDK 17}" "${TOOLS:?SDK build-tools 37}" "${JAR:?android.jar API 37}" "${LLVM:?NDK r28c prebuilt bin directory}" "${SIGN_KEY:?PKCS12 file}" "${SIGN_PASS:?password file}"
export PATH="$JAVA_HOME/bin:$TOOLS:$PATH"
TINY=${TINY:-$PWD/build/tiny}
D=$(mktemp -d "$PWD/build/android-apk.XXXXXX")
mkdir -p "$D"/{classes,dex,assets,lib/arm64-v8a} dist/android
python3 tiny/prepare.py "$TINY"
cp vendor/tiny/{LICENSE,NOTICE.txt,en-ru-uk.tzf,tinypar.tpar,silero_vad.onnx} "$D/assets/"
"${RUSTC:-rustc}" --edition=2024 --crate-name tinyasr --crate-type staticlib --cfg 'feature="std"' --cfg 'feature="c-api"' -C opt-level=3 -C panic=abort --target aarch64-linux-android "$TINY/src/lib.rs" -o "$D/libtinyasr.a"
"$LLVM/aarch64-linux-android28-clang" -shared -fPIC -O3 -Wl,-z,max-page-size=16384,--exclude-libs,ALL,--no-undefined,-soname,libfnvoice.so -s -I"$TINY/include" android/bridge.c "$D/libtinyasr.a" -ldl -llog -lunwind -lm -o "$D/lib/arm64-v8a/libfnvoice.so"
source android/giga.sh
python3 -IB models/prepare.py "$D/assets/dev" "$D/assets/pieces.txt"
cp -R android/res "$D/res"
python3 android/softkeyboard/layouts.py "$D/res/xml"
cp android/softkeyboard/LICENSE "$D/assets/AOSP-LICENSE.txt"
cp android/softkeyboard/NOTICE.txt "$D/assets/AOSP-NOTICE.txt"
aapt2 compile --dir "$D/res" -o "$D/resources.zip"
aapt2 link --java "$D/generated" -I "$JAR" --manifest android/AndroidManifest.xml -A "$D/assets" -o "$D/base.apk" "$D/resources.zip"
javac -encoding UTF-8 --release 11 -classpath "$JAR" -d "$D/classes" "$D/generated/app/fnsquared/voice/R.java" android/src/app/fnsquared/voice/*.java
d8 --min-api 28 --lib "$JAR" --output "$D/dex" "$D"/classes/app/fnsquared/voice/*.class
(cd "$D"; zip -q base.apk lib/arm64-v8a/*.so; cd dex; zip -q ../base.apk classes.dex)
zipalign -p 4 "$D/base.apk" "$D/aligned.apk"
APK=dist/android/fn-android-arm64.apk
apksigner sign --ks "$SIGN_KEY" --ks-pass "file:$SIGN_PASS" --out "$APK" "$D/aligned.apk"
apksigner verify --verbose --print-certs "$APK"
aapt2 dump badging "$APK" | grep -E '^(package|native-code|uses-permission|sdkVersion|targetSdkVersion)'
(cd dist/android; shasum -a 256 fn-android-arm64.apk >SHA256SUMS)
