# Sourced by build.sh. All networking happens at build time.
ort="$PWD/build/ort"
mkdir -p "$ort"
get_verified(){
    if [[ ! -f $1 ]]; then curl -fsSL --retry 2 -o "$1.part" "$2"; mv "$1.part" "$1"; fi
    echo "$3  $1" | shasum -a 256 -c -
}
get_verified "$ort/ort.aar" https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.23.2/onnxruntime-android-1.23.2.aar 82048d1f462218adae4ba76477089ab0ba76093d84f733540066db1a8ba6b827
get_verified "$ort/notice" https://raw.githubusercontent.com/microsoft/onnxruntime/v1.23.2/ThirdPartyNotices.txt e9e90971a8e75a9a8ac0c6412e29c1202d079998389915aa485f46c816c3b4cc
unzip -qo "$ort/ort.aar" 'headers/*' 'jni/arm64-v8a/libonnxruntime.so' -d "$D/ort"
lib="$D/lib/arm64-v8a"
cp "$D/ort/jni/arm64-v8a/libonnxruntime.so" "$lib/"
"$LLVM/aarch64-linux-android28-clang++" -std=c++17 -O3 -static-libstdc++ -shared -fPIC -Wl,-z,max-page-size=16384,--exclude-libs,ALL,--no-undefined,-soname,libfngiga.so -s -I"$D/ort/headers" android/giga.cpp "$lib/libonnxruntime.so" -o "$lib/libfngiga.so"
cp "$ort/notice" "$D/assets/ORT-ThirdPartyNotices.txt"
cp android/{GigaAM,ORT}-LICENSE.txt "$D/assets/"
( cd vendor/weights; grep '  model/' ../../weights.sha256 | shasum -a 256 -c - )
cp vendor/weights/model/{decoder.onnx,step.onnx,joint.onnx,frontend.onnx,pieces.txt} "$D/assets/"
