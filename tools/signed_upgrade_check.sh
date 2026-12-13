#!/usr/bin/env bash
set -euo pipefail
package=com.scm.party
read -r expected_old expected_new < upgrade-versions.txt
[[ "$expected_old" =~ ^[0-9]+$ && "$expected_new" =~ ^[0-9]+$ ]]
test "$expected_old" -ge 75
test "$expected_new" -gt "$expected_old"
version(){ sed -n 's/.*versionCode=\([0-9][0-9]*\).*/\1/p' | sed -n '1p'; }
app_uid(){ sed -nE 's/^[[:space:]]*(appId|userId)=([0-9]+).*/\2/p' | sed -n '1p'; }
installed(){ sed -n 's/.*firstInstallTime=//p' | sed -n '1p'; }
timeout 90s adb install previous.apk
old="$(adb shell dumpsys package "$package")"
old_code="$(version <<< "$old")"
test "$old_code" = "$expected_old" || { echo "Unexpected baseline version: $old_code (expected $expected_old)"; exit 1; }
echo "Version $old_code installed; attempting upgrade to $expected_new"
old_uid="$(app_uid <<< "$old")"
old_installed="$(installed <<< "$old")"
test -n "$old_uid" || { echo 'Missing original appId/userId'; exit 1; }
test -n "$old_installed" || { echo 'Missing original install time'; exit 1; }
if [ "${SCM_EXPECT_FOREIGN_APK:-0}" = 1 ]; then
  test -f foreign.apk || { echo 'Missing foreign-signed test APK'; exit 1; }
  set +e
  foreign_result="$(timeout 90s adb install -r foreign.apk 2>&1)"
  foreign_status=$?
  set -e
  if [ "$foreign_status" -eq 0 ] || [[ "$foreign_result" != *INSTALL_FAILED_UPDATE_INCOMPATIBLE* ]]; then
    echo "Foreign-signed update was not rejected for signature mismatch: $foreign_result"
    exit 1
  fi
  unchanged="$(adb shell dumpsys package "$package")"
  test "$(version <<< "$unchanged")" = "$expected_old"
  test "$(app_uid <<< "$unchanged")" = "$old_uid"
  test "$(installed <<< "$unchanged")" = "$old_installed"
  echo 'Foreign-signed update rejected; installed application remains intact'
fi
timeout 90s adb install -r candidate.apk
new="$(adb shell dumpsys package "$package")"
new_code="$(version <<< "$new")"
test "$new_code" = "$expected_new" || { echo "Unexpected upgraded version: $new_code"; exit 1; }
test "$old_uid" = "$(app_uid <<< "$new")"
test "$old_installed" = "$(installed <<< "$new")"
echo "Signed upgrade $old_code -> $new_code passed, same app UID and first install time"
