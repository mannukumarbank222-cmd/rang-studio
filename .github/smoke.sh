#!/bin/bash
# Emulator smoke test for Mitra (CI only). Never fails the release build; results are uploaded as an artifact.
set -x
OUT=smoke-out; mkdir -p $OUT
PKG=com.playrang.rangstudio
adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity
sleep 10
adb exec-out screencap -p > $OUT/1_main.png
adb shell input keyevent 4
sleep 1
adb shell am start -W -a android.intent.action.ASSIST -n $PKG/.AssistTrampoline
sleep 6
adb exec-out screencap -p > $OUT/2_assistant_sheet.png
adb shell input keyevent 4
adb shell am force-stop $PKG
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.AgentService
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell am instrument -w -r -e class $PKG.SmokeTest $PKG.test/androidx.test.runner.AndroidJUnitRunner > $OUT/instrument.txt 2>&1
cat $OUT/instrument.txt | tail -40
adb exec-out screencap -p > $OUT/3_after_agent.png
adb pull /sdcard/Android/data/$PKG/files/smoke $OUT/ || true
adb logcat -d > $OUT/logcat.txt
grep -E "MitraSmoke|AndroidRuntime|FATAL" $OUT/logcat.txt | tail -120
exit 0
