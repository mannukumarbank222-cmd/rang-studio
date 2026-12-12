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
sleep 3
adb exec-out screencap -p > $OUT/1b_main_no_dialog.png
adb shell uiautomator dump /sdcard/ui_main.xml && adb pull /sdcard/ui_main.xml $OUT/ui_main.xml
adb shell am start -W -a android.intent.action.ASSIST -n $PKG/.AssistTrampoline
sleep 6
adb exec-out screencap -p > $OUT/2_assistant_sheet.png
adb shell input keyevent 4
adb shell am force-stop $PKG
adb shell am instrument -w -r -e class $PKG.SmokeTest $PKG.test/androidx.test.runner.AndroidJUnitRunner > $OUT/instrument.txt 2>&1
cat $OUT/instrument.txt | tail -40
adb exec-out screencap -p > $OUT/3_after_agent.png
adb exec-out run-as $PKG tar -cf - files/smoke > $OUT/smoke.tar || true
(cd $OUT && tar -xf smoke.tar && rm smoke.tar) || true
adb logcat -d > $OUT/logcat.txt
grep -E "MitraSmoke|AndroidRuntime|FATAL" $OUT/logcat.txt | tail -120
exit 0
