#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
TOOLS="${ANDROID_TOOLS:-$PWD/../xiangqi-apk/tools}"
export JAVA_HOME="$TOOLS/jdk"; export PATH="$JAVA_HOME/bin:$PATH"
BT="$TOOLS/android-sdk/build-tools/android-14"
AJAR="$TOOLS/android-sdk/platforms/android-34/android.jar"
BUILD="$PWD/build"; OUT="$PWD/out"; KS="$PWD/signing.keystore"
KS_PASS="${KS_PASS:-enbxboard2026}"
VERSION_CODE="${VERSION_CODE:-2}"; VERSION_NAME="${VERSION_NAME:-0.2.0}"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$OUT"
"$BT/aapt2" compile --dir app/res -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/unsigned.apk" -I "$AJAR" --manifest app/AndroidManifest.xml \
  --min-sdk-version 23 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" "$BUILD/res.zip"
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 8 -target 8 -classpath "$AJAR" \
  -d "$BUILD/classes" app/src/com/kevin/enbxboard/MainActivity.java
"$BT/d8" --lib "$AJAR" --min-api 23 --output "$BUILD/dex" "$BUILD"/classes/com/kevin/enbxboard/*.class
python3 - <<'PY'
import zipfile, shutil
shutil.copy("build/unsigned.apk", "build/with-dex.apk")
with zipfile.ZipFile("build/with-dex.apk", "a", zipfile.ZIP_DEFLATED) as z:
    z.write("build/dex/classes.dex", "classes.dex")
PY
if [ ! -f "$KS" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KS" -alias enbxboard -keyalg RSA \
    -keysize 2048 -validity 10000 -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=YunliBoard, OU=Education, O=Kevin, C=CN"
fi
"$BT/zipalign" -f -p 4 "$BUILD/with-dex.apk" "$BUILD/aligned.apk"
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$OUT/enbx-board.apk" "$BUILD/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT/enbx-board.apk" | head -4
"$BT/aapt2" dump badging "$OUT/enbx-board.apk" | grep -E "package:|sdkVersion|application-label|uses-permission" || true
ls -lh "$OUT/enbx-board.apk"
