#!/bin/bash
set -eu
dest="$PWD/.local/sdk"
sdk="$FLUTTER_ROOT/bin/cache/dart-sdk"
cd example
"$sdk/bin/dartaotruntime" "$sdk/bin/snapshots/frontend_server_aot.dart.snapshot" \
 --sdk-root "$dest/flutter_patched_sdk_product/" --target=flutter --no-print-incremental-dependencies --aot --tfa \
 -Ddart.vm.product=true -Ddart.vm.profile=false -DFLUTTER_WEB_USE_SKIA=false \
 --packages .dart_tool/package_config.json --output-dill "$dest/meal.dill" --link-platform \
 package:ultralytics_yolo_example/main.dart
"$FLUTTER_ROOT/bin/cache/artifacts/engine/android-arm64-release/darwin-x64/gen_snapshot" --deterministic --snapshot_kind=app-aot-elf --elf="$dest/libapp.so" --strip "$dest/meal.dill"
