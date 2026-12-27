#!/usr/bin/env bash
set -u
case "$2" in
  authorizationUsesRealComponentsAndControls) screenshot=01-authorization.png ;;
  permissionRowsAndFixedFooter) screenshot=02-permissions.png ;;
  collectionCardAndSelectedTabs) screenshot=03-collection.png ;;
  collectionDashboardRoles) screenshot=16-collection-dashboard.png ;;
  chatMessageGesturesAndMenu) screenshot=17-chat-message-menu.png ;;
  mainTilesAndSettings) screenshot=04-main-tiles.png ;;
  ratingPodiumAndSearchUseRealRows) screenshot=rating-leaderboard.png ;;
  ratingNarrowPodiumFits) screenshot=rating-narrow.png ;;
  staffUnlockSeparateChoices) screenshot=05-staff-unlock.png ;;
  verifiedProfileFourRows) screenshot=06-verified-profile.png ;;
  profileScreenRowsStayUsable) screenshot=profile-screen.png ;;
  eventWizardUsesNativeSteps) screenshot=event-wizard.png ;;
  rosterActionsUseAvailableWidth) screenshot=07-roster-actions.png ;;
  notificationCardOpensExactReceipt) screenshot=08-notifications.png ;;
  applicationHistoryCard) screenshot=18-application-history.png ;;
  compactNewReceiptCardShowsExactRoundAndAlternateProfile) screenshot=receipt-review-pending.png ;;
  receiptReviewFiltersSwitch) screenshot=receipt-review-filters.png ;;
  receiptViewerOnlyDisplaysMedia) screenshot=receipt-viewer-read-only.png ;;
  fullRoundReadOnly) screenshot=09-full-round.png ;;
  staffModesSeparate) screenshot=10-staff-modes.png ;;
  overlayDemoLocalOnlyAndControls) screenshot=overlay-test-panel.png ;;
  floatingNavigationAndBurger) screenshot=15-floating-navigation.png ;;
  cityWallpaperNeverEntersChat) screenshot=19-chat-independent-background.png ;;
  viewportTransitionRetainsContent) screenshot=20-viewport-transition.png ;;
  wallpaperSettingsUseSingleVideoNotZip) screenshot=21-single-video-settings.png ;;
  pinEnrollmentProgressiveConfirmation) screenshot=22-pin-enrollment.png ;;
  localCacheEncryptionAndSessionIsolation) screenshot=- ;;
  *) echo "Unsupported UI audit case: $2" >&2; exit 2 ;;
esac
mkdir -p ui-audit
timeout 60s adb wait-for-device || exit 1
case "$1" in
  phone) ;;
  wide) size=1080x1200; density=160 ;;
  fold_cover_narrow) size=720x1800; density=400 ;;
  fold_cover_standard) size=1080x2376; density=440 ;;
  fold_inner_square) size=2160x2160; density=440 ;;
  fold_inner_landscape) size=2400x2000; density=400 ;;
  trifold) size=3184x2232; density=400 ;;
  flip_half) size=1080x1200; density=480 ;;
  compact) size=720x1440; density=360 ;;
  tall) size=1080x2520; density=480 ;;
  landscape) size=1920x1080; density=320 ;;
  tablet) size=1600x2560; density=320 ;;
  tablet_landscape) size=2560x1600; density=320 ;;
  large_text) size=1080x2400; density=480 ;;
  *) echo "Unsupported screen: $1" >&2; exit 2 ;;
esac
if [ "$1" != phone ]; then
  timeout 30s adb shell wm size "$size" || exit 1
  timeout 30s adb shell wm density "$density" || exit 1
fi
if [ "$1" = large_text ]; then timeout 30s adb shell settings put system font_scale 1.5 || exit 1; fi
timeout 20s adb logcat -c || true
status=0
timeout 90s adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
timeout 90s adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
if [ "$2" = chatMessageGesturesAndMenu ]; then
  # The first-run immersive tutorial takes keyboard focus away from the mini-chat.
  timeout 15s adb shell settings put secure immersive_mode_confirmations confirmed || exit 1
  timeout 15s adb shell settings put secure show_ime_with_hard_keyboard 1 || exit 1
  timeout 6m adb shell am instrument -w -r -e class com.scm.party.ScmDirectHistoryTest,com.scm.party.ScmDirectUiTest com.scm.party.test/androidx.test.runner.AndroidJUnitRunner > ui-audit/direct-history.txt 2>&1 || status=$?
  timeout 15s adb shell settings delete secure show_ime_with_hard_keyboard || exit 1
  cat ui-audit/direct-history.txt
  python3 tools/check_direct_results.py ui-audit/direct-history.txt || status=1
fi
timeout 10m adb shell am instrument -w -r -e class "com.scm.party.GoldEmeraldUiTest#$2" com.scm.party.test/androidx.test.runner.AndroidJUnitRunner > ui-audit/instrumentation.txt 2>&1 || status=$?
cat ui-audit/instrumentation.txt
if ! grep -Eq "OK \(1 test\)" ui-audit/instrumentation.txt; then status=1; fi
timeout 30s adb logcat -d > ui-audit/logcat.txt || true
timeout 60s adb pull /sdcard/Android/data/com.scm.party/files/ui-audit/. ui-audit/ || true
if [ "$status" -eq 0 ] && [ "$screenshot" != - ]; then test -s "ui-audit/$screenshot" || status=1; fi
exit "$status"
