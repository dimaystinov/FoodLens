#!/bin/bash
# Test build only. Use with local Firebase Auth (9194) and Firestore (8186) emulators.
set -euo pipefail
cd "$(dirname "$0")/../.."
d=.local/restorecheck
src=example/android/app/src/main
mkdir -p "$d"/{java,assets}
cp "$src"/java/studio/foodlens/{Engine,TrayHead,MultiScale,Cloud,Firestore,Dataset,Meal,Plate,Personal,Polygons,Review,Scope}.java verification/google/RestoreCheck.java "$d/java"
cp "$src"/assets/meal.onnx "$d/assets"
echo '{"projectId":"demo-foodlens","apiKey":"fake-test-key"}' >"$d/assets/firebase.json"
cp scripts/foodlens/{settings.gradle,gradle.properties} "$d/"
sed -i.bak -e 's@https://firestore.googleapis.com/@http://10.0.2.2:8186/@g' -e 's@https://identitytoolkit.googleapis.com/@http://10.0.2.2:9194/identitytoolkit.googleapis.com/@g' -e 's@https://securetoken.googleapis.com/@http://10.0.2.2:9194/securetoken.googleapis.com/@g' "$d/java/Firestore.java"
cat >"$d/AndroidManifest.xml" <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
 <uses-permission android:name="android.permission.INTERNET"/>
 <application android:label="RestoreCheck" android:allowBackup="false" android:usesCleartextTraffic="true">
  <activity android:name="studio.foodlens.RestoreCheck" android:exported="true">
   <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
  </activity>
 </application>
</manifest>
XML
sed -e 's/studio.foodlens/studio.foodlens.restorecheck/g' -e 's/io.github.dimaystinov.foodlens/studio.foodlens.restorecheck/g' -e '/def src =/d' -e '/res.srcDirs/d' -e 's|\$src/||g' -e 's/"assets","assets"/"assets"/' -e '/implementation.*sdk/d' -e '/implementation.*androidx/d' -e '/implementation.*relinker/d' -e '/implementation.*googleid/d' -e '/implementation.*lite/d' scripts/foodlens/pack.gradle >"$d/build.gradle"
cd "$d"
"$HOME"/.gradle/wrapper/dists/gradle-8.14.3-bin/*/gradle-8.14.3/bin/gradle --offline assembleDebug
