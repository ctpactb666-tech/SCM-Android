#!/usr/bin/env bash
set -euo pipefail
package=com.scm.party
timeout 90s adb install previous.apk
old="$(adb shell dumpsys package "$package")"
grep -Eq 'versionCode=75([[:space:]]|$)' <<< "$old"
echo 'Version 75 installed; attempting upgrade'
old_uid="$(sed -nE 's/^[[:space:]]*(appId|userId)=([0-9]+).*/\2/p' <<< "$old" | head -1)"
old_installed="$(sed -n 's/.*firstInstallTime=//p' <<< "$old" | head -1)"
timeout 90s adb install -r candidate.apk
new="$(adb shell dumpsys package "$package")"
new_code="$(sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' <<< "$new" | head -1)"
test "$new_code" -gt 75
test -n "$old_uid" || { echo 'Missing original appId/userId'; exit 1; }
test -n "$old_installed" || { echo 'Missing original install time'; exit 1; }
test "$old_uid" = "$(sed -nE 's/^[[:space:]]*(appId|userId)=([0-9]+).*/\2/p' <<< "$new" | head -1)"
test "$old_installed" = "$(sed -n 's/.*firstInstallTime=//p' <<< "$new" | head -1)"
echo "Signed upgrade 75 -> $new_code passed, same app UID and first install time"
