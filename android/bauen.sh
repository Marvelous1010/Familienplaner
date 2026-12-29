#!/bin/bash
# Baut die App ohne Gradle: bauen.sh <Seite> <Nummer> <probe|echt> <Ziel.apk>. Unsigniert ausgeben (echt) oder mit einem Wegwerf-Schlüssel (probe).
set -e
cd "$(dirname "$0")"; SEITE=$1; NR=$2; ART=$3; ZIEL=$4; B=$(mktemp -d)
BT=$(ls -d $ANDROID_HOME/build-tools/* | grep -v -- '-rc\|beta' | sort -V | tail -1); PF=$ANDROID_HOME/platforms/android-34/android.jar
mkdir -p $B/gen/de/familienplaner/tablet $B/cls $B/dex
cat > $B/gen/de/familienplaner/tablet/BuildInfo.java <<J
package de.familienplaner.tablet;
final class BuildInfo { static final String SEITE = "$SEITE"; static final int NR = $NR; static final boolean PROBE = $([ "$ART" = probe ] && echo true || echo false); }
J
M=$B/AndroidManifest.xml; cp AndroidManifest.xml $M
[ "$ART" = probe ] && sed -i 's/android:usesCleartextTraffic="false"/android:usesCleartextTraffic="true" android:debuggable="true"/' $M
$BT/aapt2 compile --dir res -o $B/res.zip
$BT/aapt2 link -o $B/a.apk -I $PF --manifest $M --java $B/gen --min-sdk-version 24 --target-sdk-version 36 --version-code $NR --version-name 1.$NR $B/res.zip
javac -nowarn --release 8 -cp $PF:$BT/core-lambda-stubs.jar -d $B/cls $(find $B/gen java -name '*.java') 2>&1 | grep -v "^warning\|^Note\|^1 warning\|^[0-9]* warnings" || true
$BT/d8 --release --min-api 24 --lib $PF --output $B/dex $(find $B/cls -name '*.class')
(cd $B/dex && zip -q -u $B/a.apk classes.dex); $BT/zipalign -f -p 4 $B/a.apk $B/z.apk
if [ "$ART" = probe ]; then keytool -genkeypair -keystore $B/k.p12 -storetype PKCS12 -storepass probe1 -keypass probe1 -alias k -keyalg RSA -keysize 2048 -validity 9999 -dname CN=Probe >/dev/null 2>&1; $BT/apksigner sign --ks $B/k.p12 --ks-pass pass:probe1 --out "$ZIEL" $B/z.apk; else cp $B/z.apk "$ZIEL"; fi
$BT/aapt2 dump badging "$ZIEL" | head -4; ls -la "$ZIEL"
