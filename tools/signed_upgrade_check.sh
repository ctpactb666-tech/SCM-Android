#!/usr/bin/env bash
set -euo pipefail
package=com.scm.party
timeout 90s adb install previous.apk
old="$(adb shell dumpsys package "$package")"
grep -q 'versionCode=75 ' <<< "$old"
old_uid="$(sed -n 's/.*userId=\([0-9][0-9]*\).*/\1/p' <<< "$old" | head -1)"
old_installed="$(sed -n 's/.*firstInstallTime=//p' <<< "$old" | head -1)"
test -n "$old_uid"
test -n "$old_installed"
timeout 90s adb install -r candidate.apk
new="$(adb shell dumpsys package "$package")"
new_code="$(sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' <<< "$new" | head -1)"
test "$new_code" -gt 75
test "$old_uid" = "$(sed -n 's/.*userId=\([0-9][0-9]*\).*/\1/p' <<< "$new" | head -1)"
test "$old_installed" = "$(sed -n 's/.*firstInstallTime=//p' <<< "$new" | head -1)"
echo "Signed upgrade 75 -> $new_code passed, same app UID and first install time"
