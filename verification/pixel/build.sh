#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../.."
d=.local/bench
src=example/android/app/src/main
bash scripts/foodlens/litert.sh
mkdir -p "$d"/{java,assets/test}
cp "$src"/java/studio/foodlens/{Engine,TrayHead,MultiScale,Lite,Meal,Plate,Personal,CameraInput}.java verification/pixel/{Bench,LegacyInput,CameraReplay}.java "$d/java"
cp "$src"/assets/meal.* "$d/assets"
cp scripts/foodlens/{settings.gradle,gradle.properties} "$d/"
cp .local/verification/out/holdout/Images/img_dir/test/*.jpg "$d/assets/test"
cat >"$d/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
 <application android:label="FoodBench">
  <uses-native-library android:name="libOpenCL.so" android:required="false"/>
  <activity android:name="studio.foodlens.Bench" android:exported="true" android:screenOrientation="portrait">
   <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
  </activity>
 </application>
</manifest>
XML
sed -e 's/studio.foodlens/studio.foodlens.bench/g' -e '/def src =/d' -e '/res.srcDirs/d' -e 's|\$src/||g' -e 's/"assets","assets"/"assets"/' -e '/implementation.*sdk/d' -e '/implementation.*androidx/d' -e '/implementation.*googleid/d' -e '/implementation.*relinker/d' scripts/foodlens/pack.gradle >"$d/build.gradle"
cd "$d"
"$HOME"/.gradle/wrapper/dists/gradle-8.14.3-bin/*/gradle-8.14.3/bin/gradle --offline assembleRelease
