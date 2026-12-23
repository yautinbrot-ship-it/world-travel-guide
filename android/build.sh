#!/bin/bash
# World Travel Guide — manual AAB build (no Gradle): aapt2 + javac + d8 + bundletool.
# Runs both on GitHub Actions (ubuntu) and in the local sandbox.
# Env: ANDROID_HOME, JAVA_HOME, KEYSTORE_PASSWORD; keystore at android/release.jks (alias worldtravel).
set -e
cd "$(dirname "$0")/.."          # repo root
ROOT=$(pwd)
A=$ROOT/android
BT=$ANDROID_HOME/build-tools/37.0.0
AJAR=$ANDROID_HOME/platforms/android-37.0/android.jar
L=$A/libs
mkdir -p $L/gms $A/work

# --- fetch dependencies (idempotent) ---
dl() { [ -f "$2" ] || curl -sL -o "$2" "$1"; }
dl https://maven.google.com/com/android/billingclient/billing/7.1.1/billing-7.1.1.aar $L/billing.aar
dl https://maven.google.com/com/google/android/gms/play-services-basement/18.4.0/play-services-basement-18.4.0.aar $L/gms/basement.aar
dl https://maven.google.com/com/google/android/gms/play-services-base/18.5.0/play-services-base-18.5.0.aar $L/gms/base.aar
dl https://maven.google.com/com/google/android/gms/play-services-tasks/18.2.0/play-services-tasks-18.2.0.aar $L/gms/tasks.aar
dl https://repo1.maven.org/maven2/com/google/guava/guava/32.1.2-android/guava-32.1.2-android.jar $L/guava.jar
dl https://repo1.maven.org/maven2/com/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar $L/failureaccess.jar
dl https://maven.google.com/androidx/annotation/annotation-jvm/1.9.1/annotation-jvm-1.9.1.jar $L/annotation.jar
dl https://github.com/google/bundletool/releases/download/1.18.3/bundletool-all-1.18.3.jar $L/bundletool.jar
for f in billing; do mkdir -p $L/$f && (cd $L/$f && unzip -o -q ../$f.aar); done
for f in basement base tasks; do mkdir -p $L/gms/$f && (cd $L/gms/$f && unzip -o -q ../$f.aar classes.jar); done

W=$A/work
cd $W
rm -rf classes dexdir mod gen base-res.zip res.zip billing-res.zip

# --- resources ---
$BT/aapt2 compile --dir $A/res -o res.zip
$BT/aapt2 compile --dir $L/billing/res -o billing-res.zip
$BT/aapt2 link --proto-format -o base-res.zip -I $AJAR \
  --manifest $A/AndroidManifest.xml \
  --extra-packages com.android.billingclient \
  --java gen res.zip billing-res.zip

# --- java + dex ---
CP=$AJAR:$L/billing/classes.jar:$L/gms/basement/classes.jar:$L/gms/base/classes.jar:$L/gms/tasks/classes.jar:$L/guava.jar:$L/annotation.jar
mkdir -p classes dexdir
$JAVA_HOME/bin/javac -source 8 -target 8 -cp $CP -d classes \
  $A/MainActivity.java gen/com/yautin/worldtravel/R.java gen/com/android/billingclient/R.java
$BT/d8 --lib $AJAR --min-api 26 --output dexdir \
  $(find classes -name '*.class') \
  $L/billing/classes.jar $L/gms/basement/classes.jar $L/gms/base/classes.jar $L/gms/tasks/classes.jar \
  $L/guava.jar $L/failureaccess.jar $L/annotation.jar 2>&1 | grep -v "missing\|Info in" | head -5 || true

# --- module + bundle ---
mkdir -p mod/manifest mod/dex mod/assets/public
cd mod
unzip -q -o ../base-res.zip
mv AndroidManifest.xml manifest/AndroidManifest.xml
cp ../dexdir/*.dex dex/
cp $ROOT/index.html assets/public/index.html
if [ -d $ROOT/images ]; then cp -r $ROOT/images assets/public/; fi
cd ..
(cd mod && zip -q -r ../base.zip .)
$JAVA_HOME/bin/java -jar $L/bundletool.jar build-bundle --modules=base.zip --output=worldtravel-unsigned.aab

PW=${KEYSTORE_PASSWORD:?KEYSTORE_PASSWORD env required}
cp worldtravel-unsigned.aab worldtravel.aab
$JAVA_HOME/bin/jarsigner -keystore $A/release.jks -storepass "$PW" -keypass "$PW" worldtravel.aab worldtravel

# --- universal test APK ---
$JAVA_HOME/bin/java -jar $L/bundletool.jar build-apks --bundle=worldtravel.aab \
  --output=worldtravel.apks --mode=universal \
  --ks=$A/release.jks --ks-pass=pass:"$PW" --ks-key-alias=worldtravel --key-pass=pass:"$PW"
mkdir -p $ROOT/dist
cp worldtravel.aab $ROOT/dist/
unzip -o -q worldtravel.apks universal.apk -d apkout
cp apkout/universal.apk $ROOT/dist/worldtravel-test.apk
echo "BUILD_OK -> dist/worldtravel.aab + dist/worldtravel-test.apk"
