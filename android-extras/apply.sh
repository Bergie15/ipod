#!/usr/bin/env bash
# Customises the Android project that `npx cap add android` generates.
set -euo pipefail
cd "$(dirname "$0")/.."
RES=android/app/src/main/res

# Full-screen activity
PKG=android/app/src/main/java/io/github/bergie15/clickwheel
mkdir -p "$PKG"
cp android-extras/MainActivity.java "$PKG/MainActivity.java"
for f in MusicLibraryPlugin Library PlaybackService NativePlayerPlugin ClickWheelWidget WidgetListService; do cp "android-extras/$f.java" "$PKG/$f.java"; done

# Permission to read the phone's music library
MANIFEST=android/app/src/main/AndroidManifest.xml
grep -q READ_MEDIA_AUDIO "$MANIFEST" || sed -i 's#</manifest>#    <uses-permission android:name="android.permission.READ_MEDIA_AUDIO" />\n    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" />\n</manifest>#' "$MANIFEST"
grep -q READ_MEDIA_AUDIO "$MANIFEST"

# Native playback service (background play, lock screen, Bluetooth, Android Auto)
if ! grep -q PlaybackService "$MANIFEST"; then
  python3 - "$MANIFEST" <<'PYEOF'
import sys
p = sys.argv[1]
s = open(p).read()
perms = """    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
"""
app = """        <service
            android:name=".PlaybackService"
            android:exported="true"
            android:foregroundServiceType="mediaPlayback">
            <intent-filter>
                <action android:name="androidx.media3.session.MediaLibraryService" />
                <action android:name="android.media.browse.MediaBrowserService" />
            </intent-filter>
        </service>
        <meta-data
            android:name="com.google.android.gms.car.application"
            android:resource="@xml/automotive_app_desc" />
        <service
            android:name=".WidgetListService"
            android:exported="false"
            android:permission="android.permission.BIND_REMOTEVIEWS" />
        <receiver
            android:name=".ClickWheelWidget"
            android:exported="false"
            android:label="Click Wheel">
            <intent-filter>
                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
            </intent-filter>
            <meta-data
                android:name="android.appwidget.provider"
                android:resource="@xml/click_wheel_widget_info" />
        </receiver>
    </application>"""
assert s.count("</application>") == 1
s = s.replace("</application>", app).replace("</manifest>", perms + "</manifest>")
open(p, "w").write(s)
PYEOF
fi
grep -q PlaybackService "$MANIFEST"

# Media3 player libraries
grep -q media3-session android/app/build.gradle || cat >> android/app/build.gradle <<'GRADLE'

dependencies {
    implementation "androidx.media3:media3-exoplayer:1.4.1"
    implementation "androidx.media3:media3-session:1.4.1"
}
GRADLE

# App icon and plain splash background
cp -r android-extras/res/. "$RES/"
find "$RES" -name 'splash.png' -exec cp android-extras/splash.png {} \;

# Version code goes up with every build so each APK installs as an update
sed -i -E "s/versionCode [0-9]+/versionCode ${GITHUB_RUN_NUMBER:-1}/" android/app/build.gradle
sed -i -E "s/versionName \"[^\"]+\"/versionName \"1.0.${GITHUB_RUN_NUMBER:-1}\"/" android/app/build.gradle

# Same signing key every build, so updates install over the previous version
grep -q "signingConfigs.clickwheel" android/app/build.gradle || cat >> android/app/build.gradle <<'GRADLE'

android {
    signingConfigs {
        clickwheel {
            storeFile file("../../android-extras/debug.keystore")
            storePassword "android"
            keyAlias "androiddebugkey"
            keyPassword "android"
        }
    }
    buildTypes {
        debug { signingConfig signingConfigs.clickwheel }
    }
}
GRADLE
