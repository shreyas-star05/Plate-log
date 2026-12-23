#!/usr/bin/env bash
# Runs every app flow on the emulator against a local stand-in for Gemini and the Sheet
# (apps-script/test/server.js: the real Code.gs on in-memory Sheets + a fake Gemini), and screenshots each screen.
set -x
APP=app/build/outputs/apk/debug/app-debug.apk
TEST=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
RUNNER=com.microfoods.app.test/androidx.test.runner.AndroidJUnitRunner
mkdir -p ui-out
node apps-script/test/server.js 8080 > ui-out/server.log 2>&1 &
SERVER=$!
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 3; done
sleep 45   # let System UI settle so its "not responding" box doesn't cover screenshots
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS
adb install -r -g "$APP"
adb install -r "$TEST"
curl -s http://127.0.0.1:8080/exec | tee ui-out/server-up.txt
run() { adb shell am instrument -w -r -e class "com.microfoods.app.UiFlowTest#$1" "$RUNNER" | tee -a ui-out/instrument.txt; }

run a_setupAndConnectionCheck
run b_photoMealReadByGeminiAndSentToSheet
run c_editQuickAddAndDelete
run d_favouriteOnAnEarlierDayAndWeight
run e_labelScanAndWeek
run f_offlineQueueCatchesUp
run g_dataSurvivesRestart
run h_typedMealWaterSupplementsAndSuggestions
run i_barcodeAndRecipe
run j_scaleScreenshotAndBodyTab
run k_watchDataThroughHealthConnect
run l_widgetReminderDarkAndBackup

adb pull /sdcard/Android/data/com.microfoods.app/files/shots ui-out/
adb shell run-as com.microfoods.app cat files/microfoods.json > ui-out/microfoods.json || true
curl -s http://127.0.0.1:8080/debug/sheet > ui-out/sheet.json || true
curl -s http://127.0.0.1:8080/debug/gemini > ui-out/gemini-requests.json || true
kill $SERVER || true
# the shrunk release build (what goes on the phone) installs over this one, starts, keeps the data and stays up
adb install -r app/build/outputs/apk/release/app-release.apk | tee ui-out/release.txt
adb shell am force-stop com.microfoods.app
adb shell am start -W -n com.microfoods.app/.MainActivity --es go body | tee -a ui-out/release.txt
sleep 8
adb exec-out screencap -p > ui-out/shots/40-release-build.png || true
adb shell pidof com.microfoods.app | tee ui-out/release-pid.txt
adb logcat -d > ui-out/logcat.txt
grep -E "FATAL EXCEPTION" -A12 ui-out/logcat.txt | grep -B2 -A10 "Process: com.microfoods.app" | head -80 > ui-out/crashes.txt
grep -E "ANR in com.microfoods" -A6 ui-out/logcat.txt >> ui-out/crashes.txt
cat ui-out/crashes.txt
grep -E "^(OK|FAILURES|Tests run)" ui-out/instrument.txt
if grep -qE "FAILURES!!!|Process crashed|INSTRUMENTATION_FAILED|shortMsg=" ui-out/instrument.txt; then echo "UI FLOW FAILED"; exit 1; fi
if [ -s ui-out/crashes.txt ]; then echo "APP CRASHED"; exit 1; fi
if [ ! -s ui-out/release-pid.txt ]; then echo "RELEASE BUILD DID NOT STAY UP"; exit 1; fi
echo "UI FLOW PASSED"
