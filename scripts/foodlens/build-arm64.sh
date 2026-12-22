#!/bin/bash
# macOS ARM64 release build with the Flutter AOT backend and Android Gradle Plugin.
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${FLUTTER_ROOT:?Set FLUTTER_ROOT to the Flutter 3.50.3 checkout}"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
engine=$(cat "$FLUTTER_ROOT/bin/internal/engine.version")
[[ "$engine" == 95122026668d749d712dbdb069255e7385e5029f ]] || { echo "Use Flutter 3.50.3"; exit 1; }
top=$PWD
bash scripts/foodlens/litert.sh
python3 scripts/foodlens/demo.py
python3 verification/unimib/prepare.py
dst=$PWD/.local/android
mkdir -p .local/sdk "$dst/jniLibs/arm64-v8a" "$dst/assets" builds
cp scripts/foodlens/{settings.gradle,gradle.properties} "$dst/"
cp scripts/foodlens/pack.gradle "$dst/build.gradle"
function fetchBinary(){
 local target=".local/sdk/${1##*/}"
 if [ ! -e "$target" ]; then
  curl -fLsS --retry 2 -o "$target.download" "https://storage.googleapis.com/$1"
  mv "$target.download" "$target"
 fi
 echo "$2  $target" | shasum -c -a 256
}
fetchBinary "flutter_infra_release/flutter/$engine/flutter_patched_sdk_product.zip" 64acc38a1b2d36941fae09b63d38a99dbc4d32dc9d95ab3a651efcc1b1d46289
fetchBinary "download.flutter.io/io/flutter/arm64_v8a_release/1.0.0-$engine/arm64_v8a_release-1.0.0-$engine.jar" 9e87eba4e133dddba4987a95ba3dccc4a8087e93304f14baefa8adb965a16c00
fetchBinary "download.flutter.io/io/flutter/flutter_embedding_release/1.0.0-$engine/flutter_embedding_release-1.0.0-$engine.jar" 0694b711cdd91123b55a52cf40810c450b9c75c31df3df814174aee329cf351c
unzip -oq .local/sdk/flutter_patched_sdk_product.zip -d .local/sdk
unzip -p ".local/sdk/arm64_v8a_release-1.0.0-$engine.jar" lib/arm64-v8a/libflutter.so >"$dst/jniLibs/arm64-v8a/libflutter.so"
if [[ ! -e example/.dart_tool/package_config.json || ! -d "$dst/assets/flutter_assets" ]]; then
 (cd example && "$FLUTTER_ROOT/bin/flutter" pub get && "$FLUTTER_ROOT/bin/flutter" build bundle --release --no-pub)
 cp -R example/build/flutter_assets "$dst/assets/"
fi
bash scripts/foodlens/aot.sh
cp .local/sdk/libapp.so "$dst/jniLibs/arm64-v8a/"
if [[ -z "${GRADLE_BIN:-}" ]]; then
 gradles=("$HOME"/.gradle/wrapper/dists/gradle-8.14.3-bin/*/gradle-8.14.3/bin/gradle)
 GRADLE_BIN="${gradles[0]}"
fi
(cd "$dst" && "$GRADLE_BIN" assembleRelease)
cp "$dst/build/outputs/apk/release/FoodLens-release.apk" "$top/builds/FoodLens.apk"
