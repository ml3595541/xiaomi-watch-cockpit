#!/bin/sh
# Build the phone-side bridge APK: GPS + accelerometer -> Xiaomi wearable interconnect
set -e
cd "$(dirname "$0")"

SDK="${SDK_DIR:-../android-sdk}"
BT="$SDK/build-tools/35.0.0"
AJ="$SDK/platforms/android-33/android.jar"

rm -rf build/classes build/dex build/stage.apk build/aligned.apk out
mkdir -p build/classes build/dex out

javac -source 1.8 -target 1.8 -encoding UTF-8 -Xlint:-options \
  -bootclasspath "$AJ" -classpath libs/xms-wearable.jar \
  -d build/classes $(find src -name '*.java')

"$BT/d8" --lib "$AJ" --min-api 19 --output build/dex \
  $(find build/classes -name '*.class') libs/xms-wearable.jar

"$BT/aapt2" compile --dir res -o build/res.zip

"$BT/aapt2" link -o build/base.apk -I "$AJ" \
  --manifest AndroidManifest.xml \
  -R build/res.zip \
  --min-sdk-version 19 --target-sdk-version 30 \
  --version-code 1 --version-name 1.0

cp build/base.apk build/stage.apk
zip -q -j build/stage.apk build/dex/classes.dex
"$BT/zipalign" -f -p 4 build/stage.apk build/aligned.apk

openssl pkcs12 -export \
  -in "${SIGN_DIR:-./sign}/certificate.pem" \
  -inkey "${SIGN_DIR:-./sign}/private.pem" \
  -out build/cockpit.p12 -name cockpit -passout pass:cockpit

"$BT/apksigner" sign --ks build/cockpit.p12 \
  --ks-pass pass:cockpit --key-pass pass:cockpit --ks-key-alias cockpit \
  --min-sdk-version 19 \
  --out out/com.dsh.cockpit.bridge.apk build/aligned.apk

"$BT/apksigner" verify --print-certs out/com.dsh.cockpit.bridge.apk | head -5
ls -l out
