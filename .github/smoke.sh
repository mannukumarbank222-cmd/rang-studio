#!/bin/bash
# Emulator smoke test for Mitra Astra (CI only). Every adb step has a timeout (v6.1's run hung on `am start -W`).
# Results: smoke-out/ (instrument_*.txt, logcat.txt, screenshots, video frames). Exits 1 when any test class fails.
set -x
OUT=smoke-out; mkdir -p $OUT
PKG=com.playrang.rangstudio
T() { timeout "$@"; }
T 120 adb wait-for-device
T 300 adb install -r -g app/build/outputs/apk/debug/app-debug.apk
T 300 adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
(adb logcat -v time > $OUT/logcat.txt 2>&1 &)
adb shell getprop ro.build.version.sdk > $OUT/api.txt
# fresh install = signed out: the launcher icon must show the Google sign-in gate, nothing else
T 30 adb shell am start -n $PKG/.MainActivity
sleep 8
T 20 adb exec-out screencap -p > $OUT/1_signed_out_launch.png
T 20 adb shell uiautomator dump /sdcard/ui_gate.xml && T 20 adb pull /sdcard/ui_gate.xml $OUT/ui_gate.xml
T 30 adb shell am start -a android.intent.action.ASSIST -n $PKG/.AssistTrampoline
sleep 6
T 20 adb exec-out screencap -p > $OUT/2_signed_out_assist.png
T 10 adb shell input keyevent 3
T 10 adb shell am force-stop $PKG
FAIL=0
for C in AppSmokeTest VideoSmokeTest SmokeTest; do
  T 1500 adb shell am instrument -w -r -e class $PKG.$C $PKG.test/androidx.test.runner.AndroidJUnitRunner > $OUT/instrument_$C.txt 2>&1
  grep -E "^OK \(|^FAILURES|Tests run|Process crashed|INSTRUMENTATION_RESULT|shortMsg" $OUT/instrument_$C.txt
  grep -q "^OK (" $OUT/instrument_$C.txt || { echo "### $C FAILED"; FAIL=1; tail -60 $OUT/instrument_$C.txt; }
  T 10 adb shell am force-stop $PKG
done
T 60 adb exec-out run-as $PKG tar -cf - files/smoke > $OUT/smoke.tar || true
(cd $OUT && tar -xf smoke.tar && rm smoke.tar) || true
sleep 2
grep -E "MitraSmoke|AndroidRuntime|FATAL" $OUT/logcat.txt | tail -150
cat $OUT/files/smoke/video_kinds.txt 2>/dev/null
exit $FAIL
