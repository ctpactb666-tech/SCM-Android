#!/usr/bin/env bash
set -euo pipefail
# Exercise the real soft keyboard and dismiss Android's first-use fullscreen hint.
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb install app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
failed=0
for layout in portrait landscape fold; do
  case "$layout" in
    portrait) adb shell wm size 1080x1920; adb shell wm density 480 ;;
    landscape) adb shell wm size 1920x1080; adb shell wm density 320 ;;
    fold) adb shell wm size 1768x2208; adb shell wm density 420 ;;
  esac
  adb shell rm -rf /sdcard/Android/data/com.scm.party/files/ui-audit
  adb shell am instrument -w -e class com.scm.party.ScmDirectUiTest#cinemaSettingsDuringBroadcast,com.scm.party.ScmDirectUiTest#cinemaPlaybackModes com.scm.party.test/androidx.test.runner.AndroidJUnitRunner | tee "results-$layout"
  mkdir -p "shots/$layout"
  adb pull /sdcard/Android/data/com.scm.party/files/ui-audit "shots/$layout"
  grep -q 'OK (2 tests)' "results-$layout" || failed=1
done
test "$failed" -eq 0
