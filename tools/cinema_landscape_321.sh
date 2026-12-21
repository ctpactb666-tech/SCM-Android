#!/usr/bin/env bash
set -euo pipefail
mkdir -p captures
adb wait-for-device
adb shell wm size 1920x1080
adb shell wm density 320
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
testclass=com.scm.party.ScmDirectUiTest
timeout 240s adb shell am instrument -w -r -e class "$testclass#cinemaPlaybackModes,$testclass#cinemaSettingsDuringBroadcast,$testclass#cinemaMessagesAndSource" com.scm.party.test/androidx.test.runner.AndroidJUnitRunner | tee captures/results.txt
adb pull /sdcard/Android/data/com.scm.party/files/ui-audit/. captures/
grep -Fq 'OK (3 tests)' captures/results.txt
test -s captures/cinema-mini-keyboard.png
python3 - <<'PY'
import struct
with open('captures/cinema-mini.png','rb') as f:
    width,height=struct.unpack('>II',f.read(24)[16:])
    print('Landscape resolution',width,height)
    assert width>height
PY
