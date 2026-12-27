#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
mkdir -p device-results
if [ ! -e /dev/kvm ]; then echo 'No KVM available for emulator' | tee device-results/problem.txt; exit 1; fi
if [ ! -w /dev/kvm ]; then sudo setfacl -m u:"$(id -un)":rw /dev/kvm; fi
image='system-images;android-30;google_apis;x86_64'
echo "Installing $image"
timeout 270 sdkmanager 'platform-tools' 'emulator' "$image" > device-results/setup.txt || { tail -c 1200 device-results/setup.txt; exit 1; }
echo "Starting AVD"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd -n roadlens -k "$image" -d pixel_4 -p "$ANDROID_AVD_HOME/roadlens.avd" --force
test -f "$ANDROID_AVD_HOME/roadlens.avd/config.ini"
printf 'avd.ini.encoding=UTF-8\npath=%s/roadlens.avd\ntarget=android-30\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/roadlens.ini"
emulator -list-avds | tee device-results/profiles.txt
grep -q '^roadlens$' device-results/profiles.txt
emulator @roadlens -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader -camera-back emulated -camera-front none -memory 3072 -cores 2 > device-results/emulator.log 2>&1 &
emu=$!
cleanup() {
  tail -n 25 device-results/emulator.log
  timeout 10 adb logcat -d -t 2500 > device-results/logcat.txt || true
  grep -E 'RoadLens|AndroidRuntime|FATAL EXCEPTION|ANR in|Recorder|MediaCodec|CameraDevice|VideoEncoder|VideoCapture' device-results/logcat.txt | tail -n 70 || true
  timeout 5 adb emu kill || true
}
trap cleanup EXIT
adb start-server
for i in $(seq 1 75); do
  if ! kill -0 "$emu" 2>/dev/null; then tail -n 50 device-results/emulator.log; exit 1; fi
  if timeout 4 adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then break; fi
  sleep 2
done
timeout 10 adb shell getprop sys.boot_completed | grep -q 1 || { echo "AVD failed to boot"; exit 1; }
adb shell getprop ro.build.fingerprint
adb shell input keyevent 82
timeout 45 adb install -r dist/RoadLens-0.5.0.apk
timeout 45 adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
timeout 45 adb shell am start -W -n cn.roadlens.terrain/cn.roadlens.MainActivity
sleep 3
adb exec-out screencap -p > device-results/home.png
adb shell am force-stop cn.roadlens.terrain
timeout 210 adb shell am instrument -w -r cn.roadlens.terrain.test/androidx.test.runner.AndroidJUnitRunner | tee device-results/result.txt
adb exec-out run-as cn.roadlens.terrain cat cache/world-fixture.zip > device-results/world-fixture.zip || true
adb exec-out run-as cn.roadlens.terrain cat cache/fence-screen.png > device-results/fence-screen.png || true
adb exec-out run-as cn.roadlens.terrain cat cache/fence-check.zip > device-results/fence-check.zip || true
adb exec-out run-as cn.roadlens.terrain cat cache/world-check.png > device-results/world-check.png || true
for file in terrain-mini.png terrain-model.png terrain-check.zip; do
  adb exec-out run-as cn.roadlens.terrain cat cache/"$file" > device-results/"$file"
done
adb logcat -d -s RoadLensCheck:I RoadLens:I Surfaces:I AndroidRuntime:E | tee device-results/measurements.txt
grep -q 'OK (.* test' device-results/result.txt

# Only the instrumentation fixture in the disposable AVD. Nothing from a user's device.
if git log -1 --format=%s | grep -Fq '[public-sample]'; then
  timeout 85 adb shell am instrument -w -r -e testPublicArea yes -e class 'cn.roadlens.DistrictFlowTest#optionalPublicExample' cn.roadlens.terrain.test/androidx.test.runner.AndroidJUnitRunner | tee device-results/public-run.txt || true
  adb exec-out run-as cn.roadlens.terrain cat cache/public-test.txt > device-results/public-test.txt || true
  adb exec-out run-as cn.roadlens.terrain cat cache/public-screen.png > device-results/public-screen.png || true
  head -c 600 device-results/public-test.txt || true
fi
mkdir -p "$RUNNER_TEMP/phone-roundtrip"
adb exec-out run-as cn.roadlens.terrain tar -cf - -C cache/studio-fixture . | tar -xf - -C "$RUNNER_TEMP/phone-roundtrip"
python3 tools/verify_export.py "$RUNNER_TEMP/phone-roundtrip"
python3 -m venv "$RUNNER_TEMP/glb-env"
"$RUNNER_TEMP/glb-env/bin/python" -m pip -q install -r tools/requirements.txt
"$RUNNER_TEMP/glb-env/bin/python" tools/roundtrip.py "$RUNNER_TEMP/phone-roundtrip"

# Run the read-only preflight once more with Google's 1.49 emulator service.
# Never package or publish this external APK. This checks availability only,
# without opening the AR camera or claiming hardware depth on an AVD.
ar="$RUNNER_TEMP/google-ar-emulator-149.apk"
curl --fail --location --retry 2 --max-time 90 -o "$ar" 'https://github.com/google-ar/arcore-android-sdk/releases/download/1.49.0/Google_Play_Services_for_AR_1.49.0_x86_for_emulator.apk'
bt=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n1)
"$bt/apksigner" verify --print-certs "$ar" > device-results/ar-signature.txt
"$bt/aapt" dump badging "$ar" | grep '^package: ' | tee device-results/ar-package.txt
grep -q "name='com.google.ar.core'.*versionName='1.49\." device-results/ar-package.txt
timeout 60 adb install -r "$ar"
rm -f "$ar"
timeout 75 adb shell am instrument -w -r -e requireAr149 true -e class 'cn.roadlens.SpaceFlowTest#serviceInspectorIsReadOnlyAndRetryable' cn.roadlens.terrain.test/androidx.test.runner.AndroidJUnitRunner | tee device-results/ar-result.txt
adb logcat -d -s RoadLensCheck:I | grep 'AR inspector' | tee device-results/ar-measurements.txt
grep -q 'OK (1 test)' device-results/ar-result.txt
grep -q 'SUPPORTED_INSTALLED' device-results/ar-measurements.txt
adb exec-out run-as cn.roadlens.terrain cat cache/ar-check.png > device-results/ar-check.png || true
