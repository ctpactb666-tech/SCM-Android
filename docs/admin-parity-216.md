# Android 216 — administrative parity audit

Baseline: SCM-Clicker main 12369416; SCM-Android main 4ef6efde.

Source inventory: SCM-Clicker keyboards.py, admin_root_keyboard, admin_manage_scm_reply, admin_manage_users_reply, admin_danger_zone_reply and nested menus. Android GoldStaff.kt contains existing staff screens; presence is not proof of parity.

| Area | Audit status |
|---|---|
| Collection modes, slots 1/2, finish/close/invite | Verify end-to-end |
| Receipts, topups, roster, collector, thresholds | Existing UI; verify server behavior |
| User creation, deletion, activity, guest randomizer | Verify missing actions |
| Announcements, broadcasts, payment packages | Verify missing actions |
| Final lists JSON/Excel | Verify export parity |
| Backups, combined ZIP, import | No root entry observed; verify API and secure implementation |
| Group/topic binding, repeat announcement, invite by ID | Verify missing actions |
| Games access, plus system, salary, bank report | Verify missing actions |
| Discipline, sanctions, staff roles, guest statistics | Existing UI; verify authorization |
| SCM reset | Verify exact scope and confirmation; never test on production |

Release acceptance: each bot action mapped to native UI, server endpoint, role and slot scope, positive and negative tests. Preserve trusted-device login and existing sessions. Do not mark audit complete until actual implementation and tests pass. No production data in CI.

## Source cross-check (2026-12-14)

- GoldStaff.kt contains 26 of the 28 collection/staff action literals inspected; GoldGameInvites.kt contains the remaining `invite_status` and `invite_game` calls. This establishes source-level presence only.
- GoldEvents.kt calls `event_review` and `event_finish`; GoldStaffContact.kt calls `staff_contact_get` and `staff_contact_set`; GoldPoints.kt calls `points_list`. GoldGuestStats.kt contains a guest statistics screen.
- Export/import, broadcasts, topic binding, game access, salary, bank reporting and reset remain unverified. Do not infer implementation or acceptance from this inventory.
- Server CI at ff9e8ff and Android CI at 2d47e0b passed before this documentation change. Device acceptance and signed release remain pending.
