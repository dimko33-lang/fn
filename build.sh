#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
(cd vendor/weights && shasum -a 256 -c ../../weights.sha256)
mkdir -p build
stage=$(mktemp -d "$PWD/build/stage.XXXXXX")
app="$stage/Fn².app"
r="$app/Contents/Resources"
mkdir -p "$r/runtime" "$app/Contents/MacOS"
cp src/Info.plist "$app/Contents/"
cp src/{FnVoice.icns,streaming.py} vendor/weights/silero.gguf "$r/"
mkdir "$r/model"
cp vendor/weights/model/{decoder.onnx,step.onnx,frontend.onnx,joint.onnx,pieces.txt} "$r/model/"
for arch in arm64 x86_64; do
  swiftc -O -target "$arch-apple-macosx14.0" src/*.swift -o "$stage/$arch"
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
