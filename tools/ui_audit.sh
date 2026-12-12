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
if [ "$1" = wide ]; then timeout 30s adb shell wm size 1080x1200 || exit 1; timeout 30s adb shell wm density 160 || exit 1; fi
timeout 20s adb logcat -c || true
status=0
timeout 90s adb install -r app/build/outputs/apk/debug/app-debug.apk || exit 1
timeout 90s adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
timeout 10m adb shell am instrument -w -r -e class "com.scm.party.GoldEmeraldUiTest#$2" com.scm.party.test/androidx.test.runner.AndroidJUnitRunner > ui-audit/instrumentation.txt 2>&1 || status=$?
cat ui-audit/instrumentation.txt
if ! grep -Eq "OK \(1 test\)" ui-audit/instrumentation.txt; then status=1; fi
timeout 30s adb logcat -d > ui-audit/logcat.txt || true
timeout 60s adb pull /sdcard/Android/data/com.scm.party/files/ui-audit/. ui-audit/ || true
if [ "$status" -eq 0 ] && [ "$screenshot" != - ]; then test -s "ui-audit/$screenshot" || status=1; fi
exit "$status"
