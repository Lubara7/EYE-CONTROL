#!/usr/bin/env bash
# The emulator is disposable. Grant test permissions before exercising the app's normal Start button.
set -euo pipefail
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure enabled_accessibility_services com.eyecontrol/com.eyecontrol.EyeService
adb shell settings put secure accessibility_enabled 1
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
result="$(adb shell am instrument -w -r com.eyecontrol.test/androidx.test.runner.AndroidJUnitRunner)"
printf '%s\n' "$result"
if ! grep -Fq 'OK (1 test)' <<< "$result"; then
    adb logcat -d -t 1200 -s EyeControl AndroidRuntime TestRunner CameraX FaceLandmarker
    exit 1
fi
