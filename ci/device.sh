#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
mkdir -p device-results
if [ ! -e /dev/kvm ]; then echo 'No KVM available for emulator' | tee device-results/problem.txt; exit 1; fi
if [ ! -w /dev/kvm ]; then sudo setfacl -m u:"$(id -un)":rw /dev/kvm; fi
image='system-images;android-30;google_apis;x86_64'
sdkmanager 'platform-tools' 'emulator' "$image" > device-results/setup.txt
echo no | avdmanager create avd -n roadlens -k "$image" -d pixel_4 --force
emulator @roadlens -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect -camera-back virtualscene -camera-front none -memory 3072 -cores 2 > device-results/emulator.log 2>&1 &
emu=$!
cleanup() {
  adb logcat -d -t 2500 > device-results/logcat.txt || true
  adb emu kill || true
}
trap cleanup EXIT
adb start-server
for i in $(seq 1 130); do
  if ! kill -0 "$emu" 2>/dev/null; then tail -n 50 device-results/emulator.log; exit 1; fi
  if timeout 4 adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then break; fi
  sleep 2
done
adb shell getprop ro.build.fingerprint
adb shell input keyevent 82
adb install -r -t dist/RoadLens-0.1.0.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am start -W -n cn.roadlens/.MainActivity
sleep 3
adb exec-out screencap -p > device-results/home.png
adb shell am force-stop cn.roadlens
timeout 220 adb shell am instrument -w -r cn.roadlens.test/androidx.test.runner.AndroidJUnitRunner | tee device-results/result.txt
adb logcat -d -s RoadLensCheck:I RoadLens:W AndroidRuntime:E | tee device-results/measurements.txt
grep -q 'OK (.* test' device-results/result.txt
