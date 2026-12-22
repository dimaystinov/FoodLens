#!/bin/bash
set -euo pipefail
mkdir -p .local/lite
while read -r hash path; do
    name=${path##*/}
    name=${name%.aar}
    if [[ ! -f "$path" ]]; then
        curl -fsSL --retry 2 "https://dl.google.com/dl/android/maven2/com/google/ai/edge/litert/$name/1.4.0/$name-1.4.0.aar" -o "$path.download"
        mv "$path.download" "$path"
    fi
    echo "$hash  $path" | shasum -c -a 256
done <<'AARS'
6308d3789d7905d36f7aa98111295dde3e57f094f16b76794d5c41f1e1919865  .local/lite/litert-api.aar
2d02d9c5da7f4d1aa9072d7d588b06dd06d178c60f174d7b9cf17fee711aa454  .local/lite/litert-gpu-api.aar
48f69a7809d82bdcc4d10d401a786c4124dc7932be6b1255eea806cd25f03274  .local/lite/litert-gpu.aar
54b567572cb2d1295571c785198f87597809cbf22d6cb8acfeac23869041887d  .local/lite/litert.aar
AARS
