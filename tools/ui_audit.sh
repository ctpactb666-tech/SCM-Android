#!/usr/bin/env bash
set -u
mkdir -p ui-audit
timeout 60s adb wait-for-device
if [ "$1" = wide ]; then timeout 30s adb shell wm size 1080x1200; timeout 30s adb shell wm density 160; fi
timeout 20s adb logcat -c || true
status=0
timeout 90s adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
timeout 90s adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
timeout 10m adb shell am instrument -w -r com.scm.party.test/androidx.test.runner.AndroidJUnitRunner > ui-audit/instrumentation.txt 2>&1 || status=$?
cat ui-audit/instrumentation.txt
if ! grep -q "OK (4 tests)" ui-audit/instrumentation.txt; then status=1; fi
timeout 30s adb logcat -d > ui-audit/logcat.txt || true
timeout 60s adb pull /sdcard/Android/data/com.scm.party/files/ui-audit/. ui-audit/ || true
if [ "$status" -eq 0 ]; then test -s ui-audit/01-authorization.png && test -s ui-audit/02-permissions.png && test -s ui-audit/03-collection.png && test -s ui-audit/04-main-tiles.png || status=1; fi
exit "$status"
