#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
(cd vendor/weights && shasum -a 256 -c ../../weights.sha256)
mkdir -p build vendor
sparkle=vendor/Sparkle.tar.xz
if [[ ! -f $sparkle ]]; then
  curl -fsSL --retry 2 -o "$sparkle" https://github.com/sparkle-project/Sparkle/releases/download/2.11.2/Sparkle-2.11.2.tar.xz
fi
echo "5bf1bedbee125ed4de7fa2499969976ba5bd8e2a5bd0c2e3a6ad8757178ac528  $sparkle" | shasum -a 256 -c -
stage=$(mktemp -d "$PWD/build/stage.XXXXXX")
app="$stage/Fn².app"
r="$app/Contents/Resources"
mkdir -p "$r/runtime" "$app/Contents/MacOS"
cp src/Info.plist "$app/Contents/"
mkdir -p "$app/Contents/Frameworks"
tar -xf "$sparkle" -C "$app/Contents/Frameworks" Sparkle.framework
codesign --verify --deep --strict "$app/Contents/Frameworks/Sparkle.framework"
tar -xOf "$sparkle" LICENSE > "$r/Sparkle-LICENSE.txt"
cp src/{FnVoice.icns,streaming.py} vendor/weights/silero.gguf "$r/"
mkdir "$r/model"
cp vendor/weights/model/{decoder.onnx,step.onnx,frontend.onnx,joint.onnx,pieces.txt} "$r/model/"
for arch in arm64 x86_64; do
  swiftc -O -target "$arch-apple-macosx14.0" -F "$app/Contents/Frameworks" -framework Sparkle -Xlinker -rpath -Xlinker @executable_path/../Frameworks src/*.swift -o "$stage/$arch"
  ditto "vendor/$arch" "$r/runtime/$arch"
  while IFS= read -r -d '' f; do
    lipo "$f" -verify_arch "$arch"
    codesign -fs - "$f" 2>>"$stage/sign.log" || { tail "$stage/sign.log"; exit 1; }
  done < <(find "$r/runtime/$arch" -type f \( -name '*.dylib' -o -name '*.so' -o -name python3.12 \) -print0)
done
exe="$app/Contents/MacOS/FnVoice"
lipo -create "$stage/arm64" "$stage/x86_64" -output "$exe"
lipo "$exe" -verify_arch arm64 x86_64
codesign -fs "${FN_SIGN_IDENTITY:--}" "$app"
codesign --verify --strict "$app"
"$exe" --panel-test
"$exe" --delivery-test
if [[ -n ${1:-} ]]; then
  "$exe" --test "$1" | awk '/^partial / && NF>2 {p++} /^final / && NF>2 {n++} END {if(!p || n!=1) exit 1;print "PASS: streaming partials and final"}'
fi
echo "$app"
