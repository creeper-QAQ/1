#!/usr/bin/env bash
set -euo pipefail
echo '498495120a03b9a6ab5d155f5de3c8f0d986a449153702fb80fc80e134484f17  gradle/wrapper/gradle-wrapper.jar' | sha256sum -c -
if [ ! -d "$ANDROID_HOME/platforms/android-35" ]; then
    "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" "build-tools;35.0.0"
fi
./gradlew --no-daemon --console=plain :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
BT=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n1)
APK=app/build/outputs/apk/debug/app-debug.apk
"$BT/apksigner" verify --verbose --print-certs "$APK" | tee signature.txt
"$BT/aapt" dump badging "$APK" > manifest.txt
head -n 28 manifest.txt
grep -q "android.permission.INTERNET" manifest.txt
if grep -qE 'android.permission.(RECORD_AUDIO|MANAGE_EXTERNAL_STORAGE|ACCESS_BACKGROUND_LOCATION)' manifest.txt; then exit 3; fi
if [ -f app/src/main/java/cn/roadlens/SpaceReviewActivity.java ]; then
    grep -q "launchable-activity: name='cn.roadlens.MainActivity'" manifest.txt
    unzip -Z1 "$APK" | grep 'lib/arm64-v8a/libopencv_java4.so'
    unzip -Z1 "$APK" | grep 'lib/x86_64/libopencv_java4.so'
    mkdir -p dist
    cp "$APK" dist/RoadLens-0.4.1.apk
    cp manifest.txt signature.txt dist/
    git rev-parse HEAD > dist/revision.txt
    cp -r app/build/test-results/testDebugUnitTest dist/tests
    cp app/src/main/assets/NOTICE.txt app/src/main/assets/Apache-2.0.txt dist/
    (cd dist && sha256sum *.apk | tee SHA256SUMS)
fi
