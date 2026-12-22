#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
base="$PWD"; d="$base/.local/verification"
mkdir -p "$d"/{classes,out}
src="$base/example/android/app/src/main"
if [ ! -f "$d/ort.jar" ]; then
 curl -fLsS https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar -o "$d/ort.jar"
fi
echo "41bb3b51b6a2e489cd39f538d5a1c74e4333845ab1ccad63e752b6f19ebeee45  $d/ort.jar" | shasum -c -a 256
javac -encoding UTF-8 -cp "$d/ort.jar" -d "$d/classes" "$src"/java/studio/foodlens/{Engine,TrayHead,MultiScale,Meal,Polygons,Plate,PlateMatch,Personal,Review,CameraInput,RecognitionHistory}.java verification/*.java
cd "$d"
if [ ! -e assets ]; then ln -s "$src/assets" assets; fi
if [ ! -e out/test ]; then python3 "$base/verification/get_samples.py" test; fi
if [ ! -e out/holdout ]; then python3 "$base/verification/get_samples.py" holdout; fi
function runCheck(){
 java -ea -cp "$d/classes:$d/ort.jar" "studio.foodlens.$1" "${@:2}"
}
runCheck PlateCheck
runCheck ManyPlatesCheck
runCheck PlateMatchCheck
runCheck TrayHeadCheck
runCheck ReviewCheck
runCheck CustomCheck
runCheck CameraInputCheck
runCheck MultiScaleCheck
runCheck HistoryCheck
runCheck Check test
runCheck Check holdout
if [ -n "${TEST_ZIP:-}" ]; then runCheck ModelCheck "$TEST_ZIP"; fi
