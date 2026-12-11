#!/usr/bin/env bash
# Customises the Android project that `npx cap add android` generates.
set -euo pipefail
cd "$(dirname "$0")/.."
RES=android/app/src/main/res

# Full-screen activity
PKG=android/app/src/main/java/io/github/bergie15/clickwheel
mkdir -p "$PKG"
cp android-extras/MainActivity.java "$PKG/MainActivity.java"
cp android-extras/MusicLibraryPlugin.java "$PKG/MusicLibraryPlugin.java"

# Permission to read the phone's music library
MANIFEST=android/app/src/main/AndroidManifest.xml
grep -q READ_MEDIA_AUDIO "$MANIFEST" || sed -i 's#</manifest>#    <uses-permission android:name="android.permission.READ_MEDIA_AUDIO" />\n    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" />\n</manifest>#' "$MANIFEST"
grep -q READ_MEDIA_AUDIO "$MANIFEST"

# App icon and plain splash background
cp -r android-extras/res/. "$RES/"
find "$RES" -name 'splash.png' -exec cp android-extras/splash.png {} \;

# Version code goes up with every build so each APK installs as an update
sed -i -E "s/versionCode [0-9]+/versionCode ${GITHUB_RUN_NUMBER:-1}/" android/app/build.gradle
sed -i -E "s/versionName \"[^\"]+\"/versionName \"1.0.${GITHUB_RUN_NUMBER:-1}\"/" android/app/build.gradle

# Same signing key every build, so updates install over the previous version
mkdir -p ~/.android
cp android-extras/debug.keystore ~/.android/debug.keystore
