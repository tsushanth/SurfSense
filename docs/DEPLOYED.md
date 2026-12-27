# Deployed state

## 2026-12-26 Android 10.2.19 (34) committed to production 100% (failure counts)
- Carries #101: feat_week_loaded / feat_week_failed (Week history load, once per install per UTC day, id-free).
- Built from origin/main `1b048ca` (tree-identical), R8 on, signed (upload cert ED:D1:37:83). Unit tests passed in the same build. AAB sha256 444645b3b7882d6a45e7d3ccc3b290cb9b1b1d6425cb972bb881e0512e757ab5.
- Play edit `12977586196406455409`, note "Reliability improvements." Read back: production = 34 only, completed.
- S22 test on the `.prtest` copy (uninstalled after): feat_week_loaded.robot.prtest arrived. Fail path covered by unit test only: a network-caused failure send is dropped while the app is offline (retried only on the next same-name use).
- Privacy: kreative-koala-legal #359 (Week results item).

## 2026-12-26 Android 10.2.18 (33) committed to production 100% (weekly summary notice)
- Carries #93 (owner approved the wording 26 Dec): optional weekly summary notice, offered on the Week screen (no ask at launch), Settings "Weekly summary" switch. Also carries backend-only #97/#98 (no Android change).
- Built from origin/main `88e9d22`, R8 on, signed (upload cert ED:D1:37:83). Unit tests passed in the same build.
- Play edit `06092431855067153652`, release note "New: an optional weekly summary notification. Turn it on or off in Settings." Read back: production = 33 only, completed. Rollback: fix forward as 34.
- Pixel 9 test on the non-debuggable `.prtest` copy (uninstalled after): Today tab at launch, no ask; offer "Get a weekly summary?" on Week, Turn on -> permission; Settings switch toggles; the debug-only trigger posted "Your weekly summary is ready" / "Tap to see your week." (the release build only posts it Sunday evening).
- Privacy: kreativekoala-legal #333/#334 (section 13 notification line).

## 2026-12-27 02:24 UTC Backend v13: one linking code until it nears expiry; spaced codes accepted (#97)
- `usage-tracker-backend` v13, image `registry.fly.io/usage-tracker-backend:deployment-01MATMZEDHWP8WPPEP62RFZGJT`, `flyctl deploy --remote-only` from a clean detached checkout of origin/main `a9bd3eb` (`backend/` tree `239eaf28`). Only #97 since v12. No secret, `fly.toml` or schema change.
- `/initiate-linking` returns the client's unexpired code (same expiry) while it has 5+ minutes left; `/complete-linking` strips spaces/dashes/dots around six digits. Reuses are `link_events` code_created with reason `reused`.
- Live check (robot-named smoke clients, deleted after): two initiate calls returned the same code; complete-linking with "557 087" linked; link_events rows robot=true.
- Rollback: `flyctl deploy -a usage-tracker-backend --image registry.fly.io/usage-tracker-backend:deployment-01MAQWYM6ZCYMY7VDJHCXGKXXG` (v12).

## 2026-12-26 Android 10.2.17 (32) committed to production 100%
- Carries #95: tab and feature counters (FeatureCounters) to app_lifecycle.prompt_counters, family pulse, each name at most once per install per UTC day: feat_today_viewed, feat_week_viewed, feat_devices_viewed, feat_settings_opened, feat_insight_opened, feat_category_set, feat_scope_selected, feat_week_shared, feat_export_saved, feat_goal_set. No new text, no server change.
- Built from the PR head; main `07408bc` (squash of #95, after #94 backend-only) has the identical `android/` tree `dc5dafa3`. 222 unit tests, 0 failures. Bundle SHA-256 `1f5947aabdc5deabe56b2beb2bcd66e47891f359f534e17f73d737a297be5844`, built with the exit feedback key.
- Play edit `13246440293672890878`, notes "Improvements and fixes.". Read back: production = 32 only, completed. Previous: 10.2.16 (31). Rollback: promote 31 or ship 33 from a revert.
- Pixel 9 prtest (com.kreativekoala.surfsense.prtest, fresh install): Today, Week, Devices, Settings opened; prompt_counters got feat_today_viewed / feat_week_viewed / feat_devices_viewed / feat_settings_opened `.robot.prtest`, n=1 each; reopening Week and Settings kept n=1 (once per day). prtest uninstalled.
- Privacy: kreativekoala-legal PR #312 adds the 10.2.17 item to section 13.

## 2026-12-26 00:47 UTC Backend v12: linking steps counted in link_events (#91)
- `usage-tracker-backend` v12, image `registry.fly.io/usage-tracker-backend:deployment-01MAQWYM6ZCYMY7VDJHCXGKXXG`, `flyctl deploy --remote-only` from a clean detached checkout of origin/main `3efc5ec` (`backend/` tree `cb681b9f`). Only #91 since v11. No secret or `fly.toml` change.
- Schema: new table `public.link_events` (`backend/migrations/2026-12-25-link-events.sql`, applied before the deploy; RLS on, no policies, same grants as the other tables). Columns: event (code_created / code_rejected / linked / relinked / unlinked), device type, robot flag, rejection code. No client id, code, device name or IP.
- Why: `client_links` only holds links that still exist (FK cascade on client delete, unlink, 30-day idle cleanup), so "0 links" could not be told from "links made and later removed" (pg_stat since 2 Oct: 136 codes, 15 links inserted, 15 deleted).
- Verified live: `/health` 200, `/initiate-linking` 401 without a key. On the S22 (installed SurfSense 10.2.5): Share this device made code 114113, a `verify-r1415` client completed it (200), the S22 listed it under Linked devices, Remove on the phone unlinked it, a reused code got 400 LINK_CODE_INVALID; link_events got code_created (ANDROID, real), linked (CHROME_EXTENSION, robot), unlinked (ANDROID), code_rejected (LINK_CODE_INVALID). The test client and those 4 rows were deleted afterwards.
- Rollback: `flyctl deploy -a usage-tracker-backend --image registry.fly.io/usage-tracker-backend:deployment-01MAQCF3C6RW5TAW0S00Q6NKK7` (v11). The table can stay (writes are best-effort) or `DROP TABLE public.link_events;`.

## 2026-12-25 19:57 UTC Backend v11: refusals from Google's test robots are not reported (#88)
- `usage-tracker-backend` v11, image `registry.fly.io/usage-tracker-backend:deployment-01MAQCF3C6RW5TAW0S00Q6NKK7`, from a clean checkout of origin/main `bf9d09b` (`backend/` tree `9081d85be3e006adb6206e1a7db613b2e58b5888`). Only #88 since v10 (`bc039af`). No secret, `fly.toml` or schema change.
- Why: all 10 `POST /complete-linking` refusals of 17-24 Dec were Google's OnePlus8Pro robot (each 2-3 min after that robot registered) and were counted as real users. The auth middleware now reads `client_name`; robot, emulator and smoke/verify clients are left out of refusal reports.
- Verified live: two throwaway clients linked (initiate 200, complete 200, both list each other, reused code 400, unlink 200), before and after the deploy; the reused-code refusal after the deploy was NOT reported (the 19:55 UTC one in the reporter is the pre-deploy run, ours). On the S22 (app 10.2.15 prtest): Add a device with a code from a second client linked it, and Share this device's code completed from the second client; both shown in Linked devices. Test clients and links deleted.
- Rollback image: v10 `registry.fly.io/usage-tracker-backend:deployment-01M9XXS771GEMAHEKXSFYS6DXR`.

## 2026-12-19 Android 10.2.9 (24) submitted to Play production

- Full rollout requested with ERROR_IF_IN_REVIEW. The production track returned completed for build 24. Google review and storefront availability are separate.
- In-app feedback question from #73, commit `9bf03368ef`, tag `play/10.2.9-24`.
- Bundle SHA-256 `c64d1dbabf1e33f4618da69eb9018c2338c6132cc64b50fb8a6e0a4b5a7e4cac`.
- Signed release launched on the emulator. Isolated S22 today feedback verified, deleted by ID, zero remaining.

Newest entries first. Backend deploys come from a clean worktree of origin/main.

## 2026-12-18 Play store listing: en-US full description (committed)
- Play store listing, en-US full description updated (committed). Prior text of every locale and the exact change: docs/play-listing-history/2026-12-18-before.json and 2026-12-18-change.md. No build or track change.
- committed through the Android Publisher API on 2026-12-18 (edit 05889015587732553052, commit with changesInReviewBehavior=ERROR_IF_IN_REVIEW); en-US read back from Play equal to the new text, every other locale unchanged. Google reviews listing changes before the store shows them.
- Only the main store listing's en-US fullDescription was written (one short-lived edit, nothing else in it). Custom store listings were not touched.

## Android 10.2.8 (23) 2026-12-18: production completed 100% (exit and check-in questions)
- Contains (since `play/10.2.7-22`): #68 only (owner request 2026-12-18). Exit and check-in questions through UserSignalKit-Android: Settings > About > Send feedback (always opens); "Welcome back. What kept you away?" once after 14+ days away, 25 s into the session. Answers go to Supabase ScribeAI `app_lifecycle.feedback`, app `surfsense`, with no install id and no usage or account data. Off below Android 8 (the kit needs java.time); English only (i18n baseline accepted).
- Source: origin/main `6b7ae254f4a65f0953e2bf533c929cf6ae52374b` (`android/` tree `8074e2a0f752724b00072db012a05f893ad865a0`, identical to the built branch), tag `play/10.2.8-23`. `:app:testDebugUnitTest :app:bundleRelease --no-build-cache`: 205 tests, 0 failures.
- AAB sha256 `92ae1bf110a2ee5ddeff82d8df75a9bf9b2e4510524062ecda7030d11a9374e4` (Play reported the same). Upload certificate ED:D1:37:83:...:52:F7. BuildConfig differs from Play's 10.2.7 (22) universal APK only in VERSION_CODE, VERSION_NAME and the new EXIT_FEEDBACK_KEY (sha256 prefix 1a6d990c54c8, matches the registered app).
- Uploaded through the Play edit API straight to production, completed 100% (the first edit was deleted by Play mid-upload; a fresh edit succeeded). Read-back: production `10.2.8 (23)` completed; internal `10.2.8 (23)` completed. Release note (en-US): "New: a quick, optional question when you leave or come back after a while, and Send feedback in Settings. Tell us what is not working so we can fix it." claudevin deploy-notes: nothing else riding.
- Not verified: the release build on a device. Data safety needs feedback answers (App activity, collected, not shared, optional) added in Play Console.
- Rollback: a fix ships as versionCode 24.

## Android 10.2.7 (22) 2026-12-18: production completed 100% (crash and handled-failure reports)
- Contains (since `play/10.2.6-21`): #66 only. FailureReporter sends crashes and handled failures to app-failure-reporter as `surfsense` (key in source, a public identifier). Handled-failure flows: Register device, Load Today, Usage sync, Export load, Export save, Read app usage; only the flow name, exception class names and the first SurfSense frame are sent, never exception messages, usage data, device names or the device id. FailureReporterInterceptor on both OkHttp clients reports backend 5xx with method and redacted path (`/client/:id`). Test Lab / pre-launch reports carry `test_lab=true`; usage-access-refused requests send `test_lab: true` (backend ignores it for now). No permission change (bundle: INTERNET, PACKAGE_USAGE_STATS, WAKE_LOCK, ACCESS_NETWORK_STATE, RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE).
- Source: origin/main `569aac035b04c093b0601117bbd1a560adfb659b` (`android/` tree `8fe235deeacfee931d23032233c5a0790207647b`), tag `play/10.2.7-22`, `ratingkit` from RatingKit-Android `c7509a0`. Built from a clean detached worktree: `clean :app:testDebugUnitTest :app:bundleRelease :app:assembleDebug --no-daemon`: 200 tests, 0 failures, 0 skipped (193 before plus 7 in FailureReportsTest).
- AAB 14,499,089 bytes, sha256 `a97d94f40078b7062f4bf7949f4641f6d4fe16af034dc6ab831d028f2ba9f7a4` (Play reported the same). jarsigner: jar verified; certificate SHA-256 ED:D1:37:83:69:02:CD:88:8B:BF:97:4D:E4:BC:68:11:58:73:BC:A7:DB:F6:66:A3:CF:4D:86:AB:C8:75:52:F7 (upload key). Manifest versionCode 22, versionName 10.2.7.
- Uploaded through the Play edit API straight to production, completed 100% (owner rule: fix forward). Edit 02094902064264097564. Read-back: production `10.2.7 (22)` completed. Release note (en-US): "Stability: crash reports now reach us so we can fix problems faster."
- Verified: the debug build of this commit on the shared emulator (Android 14): `am crash` produced a D1 row in app-failure-reporter (app surfsense, kind crash, platform android, version 10.2.7, ts 1797617098276).
- Not verified: the handled-failure flows and the 5xx interceptor on a device (no failure was induced); the release build on a device. Play Data safety must declare App info and performance > Crash logs and Diagnostics (collected, not shared, App functionality); the privacy policy's SurfSense section does not yet mention crash and failure reports.
- Rollback: Play cannot roll back a completed release; a fix ships as versionCode 23 (remove the `FailureReporter.init` line to turn reporting off).
## Android 10.2.6 (21) 2026-12-16: production completed 100% and internal completed
- Uploaded by hand through the Play edit API on the owner's instruction of 2026-12-17 ("complete all rollouts now and start the new builds immediately after", "just go 100 we will fix forward"). Straight to production completed 100%, no staged rollout. Play read-back after both commits: production 10.2.6 (21) completed, internal 10.2.6 (21) completed (replaced 20 on both).
- Contains (since `play/10.2.5-20`): #59 the Today screen shows how many times this phone was unlocked today (Android 9+, with Usage Access, this phone in scope; counted on the phone from KEYGUARD_HIDDEN usage events, not synced); #62 durations follow the app language (ICU MeasureFormat; English unchanged). Other commits since 20 are backend (#60, deployed separately as v10) and docs.
- Release note (en-US; machine translated into the other 30 listing languages): "The Today screen now shows how many times you unlocked this phone today. Durations are now written in the app's language." Release name "10.2.6 (21)".
- Built on this Mac from a clean worktree of origin/main `0dd0379` plus the version bump (20 -> 21, 10.2.5 -> 10.2.6), `ratingkit` from RatingKit-Android `c7509a0`. `:app:testDebugUnitTest :app:bundleRelease`: 193 tests, 0 failures, 0 skipped.
- AAB 14,495,214 bytes, sha256 `ec1467970fbc4e6d4d1b609b19c2e49b2546965afebbdb6399fd986eb034d1fd` (Play reported the same). Signing certificate SHA-256 ED:D1:37:83:69:02:CD:88:8B:BF:97:4D:E4:BC:68:11:58:73:BC:A7:DB:F6:66:A3:CF:4D:86:AB:C8:75:52:F7 (upload key). Manifest: versionCode 21, versionName 10.2.6.
- Not verified: the app on a device (the unlock count needs a phone with Usage Access; claudevin #59 check left open).
## Android 10.2.5 (20) 2026-12-16: production completed 100% (raised by the release-approvals engine on its normal 48 h ladder)
- Source: origin/main `25c4065`, tag `play/10.2.5-20`. AAB sha256 `96721b83cda35e7ff9bfe9c40a1d719d4ee739d044f9bdd8ae51245c079cc23e`. [ra-completed play/10.2.5-20]
- Every step of the rollout (time at each fraction, gate results, who changed it) is in the release-approvals ledger on the Mac mini; the earlier entry for this versionCode below records the internal upload and its checks.
## Android 10.2.5 (20) 2026-12-16: production inProgress 20% (staged by the release-approvals engine; 10.2.4 (19) stays completed)
- Source: origin/main `25c4065`, tag `play/10.2.5-20`. AAB sha256 `96721b83cda35e7ff9bfe9c40a1d719d4ee739d044f9bdd8ae51245c079cc23e`. [ra-staged play/10.2.5-20]
- Every step of the rollout (time at each fraction, gate results, who changed it) is in the release-approvals ledger on the Mac mini; the earlier entry for this versionCode below records the internal upload and its checks.
## 2026-12-15 Backend v10: refused and failing syncs are recorded, without the device id (#60)
- `usage-tracker-backend` v10, image `registry.fly.io/usage-tracker-backend:deployment-01M9XXS771GEMAHEKXSFYS6DXR`, from a clean checkout of origin/main `bc039af` (`backend/` tree `1aeee37aedf8f52fc9a1e35d5c53bd86549a4a19`). Before it, the 18 running .js files of v9 were hash-equal to `backend/` on main. No secret, `fly.toml` or schema change.
- Refusals (4xx) of registered devices' requests go to app-failure-reporter, which mails none of them. `REPORT_USER_REF` is NOT set, so no device id is sent: the privacy text must name it first.
- Tests: 163 pass. Verified: `/health` 200; usage, summary, usage access and linking without or with a bad key 401, an empty registration 400, all as before. NOT verified live: a refusal of a registered device.
- Rollback image: v9 `registry.fly.io/usage-tracker-backend:deployment-01M8D8KN5EGBXVBZCQTSS88F6B`.

## 2026-12-14 Android 10.2.5 (20): daily goal, exclude an app, category change and share on Week; internal track only (tag `play/10.2.5-20`)

10.2.5 (20): `:app:testDebugUnitTest` then `:app:bundleRelease` (each with `--no-daemon --no-build-cache`, in a fresh clone) from the version-bump commit `de0a2c6` of #53, squash-merged to main as `25c4065d3246e6e837914c059f5bc07c65b4a33a`, tag `play/10.2.5-20` (`android/` tree `2cb483b25ef1281140e7b9d7d190dfc2c03a8b35`, equal to origin/main for `android/` and to the tree that was built), AAB sha256 `96721b83cda35e7ff9bfe9c40a1d719d4ee739d044f9bdd8ae51245c079cc23e` (Play reported the same sha256 for the uploaded bundle), upload-key signature (jarsigner: jar verified; certificate SHA-256 ED:D1:37:83:69:02:CD:88:8B:BF:97:4D:E4:BC:68:11:58:73:BC:A7:DB:F6:66:A3:CF:4D:86:AB:C8:75:52:F7, the same as 19), manifest 10.2.5 (20), minSdk 24, targetSdk 36, minify off. Permissions added: none (source manifest, version catalog and build files are identical to tag `play/10.2.4-19` apart from the two version lines; the bundle declares INTERNET, PACKAGE_USAGE_STATS, WAKE_LOCK, ACCESS_NETWORK_STATE, RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE; no READ_MEDIA). Unit tests (`:app:testDebugUnitTest`): 188 tests, 0 failures. Built with RatingKit-Android c7509a0 (unchanged). Uploaded 2026-12-14 (about 17:36 PT) to the INTERNAL track only, `completed`, replacing 19 there; production not touched. Play read-back after the commit: internal 10.2.5 (20) `completed`; production 10.2.4 (19) `completed` and unchanged. Release note (en-US): "Set an optional daily screen-time goal in Settings and follow your progress on Today. Choose "Don't count this app" to leave an app out of your totals. The Week view now shows how each category changed versus last week, and has a button to share a plain-text summary of your week." Contents since 19: #39 (merged as `7b5f6d5`: optional daily screen-time goal set in Settings, with progress on the Today screen; cleared by Reset), #50 (exclude an app from screen-time totals with "Don't count this app"; an excluded app is left out of the category summary that is synced instead of counting as Other), #48 (each category's change versus last week on the Week screen), #49 (share button on Week that sends a plain-text summary of the week through the system share sheet), #53 (version bump only). New strings in English and 32 translations. No change to analytics, billing, permissions, privacy text, SDK levels or network endpoints. NOT verified: no device or emulator run was done, so the look and behaviour of the goal, exclude, category-change and share additions on a phone, and the 32 translations of the new strings (no native review), are unchecked. No `changelogs/20.txt` was added under `android/fastlane/metadata` (the bump changed the version lines only). Rollback: internal only, production users are unaffected; if it is staged later, halt that rollout in Play Console; a fix ships as a higher versionCode.

## Android 10.2.4 (19) 2026-12-11: production completed 100% (raised by the release-approvals engine on its normal 48 h ladder)
- Source: origin/main `8a6d3bf`, tag `play/10.2.4-19`. AAB sha256 `5b25a3af1323ff833dc01d4e3056a127d2d53ff06b2f969816db8cdfca50c4d3`. [ra-completed play/10.2.4-19]
- Every step of the rollout (time at each fraction, gate results, who changed it) is in the release-approvals ledger on the Mac mini; the earlier entry for this versionCode below records the internal upload and its checks.
## Android (Play, package `com.kreativekoala.surfsense`)

| Version | Code | Source | Track | Rollback |
|---|---|---|---|---|
| 10.2.5 | 20 | main `25c4065`, tag `play/10.2.5-20` (daily screen-time goal, #39; exclude an app from totals, #50; category change versus last week, #48; share a plain-text week summary, #49; contains everything in 19) | internal only, completed (2026-12-14); production 10.2.4/19 completed (read from Play that day) | production untouched |
| 10.2.4 | 19 | main `8a6d3bf`, tag `play/10.2.4-19` (Week tab: tap a day for its total and categories, #38; daily average and busiest day, #40; contains everything in 18) | internal only, completed (2026-12-07); production 10.2.2/17 completed (read from Play that day); 10.2.3/18 replaced on internal, never staged | production untouched |
| 10.2.3 | 18 | main `737521f`, tag `play/10.2.3-18` (review moment from Today as well as Week, #32; also the unreleased usage-access explanation, #26) | internal only, completed (2026-12-03); production 10.2.2/17 completed (read from Play that day) | production untouched |
| 10.2.2 | 17 | main `9620b2a`, tag `play/10.2.2-17` (Traditional Chinese zh-TW/zh-HK) | production, completed at 100% (read from Play on 2026-12-03, 2026-12-07 and 2026-12-11; 10.2.1/16 replaced). It was staged at 20% on 2026-11-23; the date and who raised it to 100% are not recorded in this file or in the release-approvals ledger (no SurfSense promotion record), only that it was complete by 2026-12-03 | a halt is no longer possible at 100%: a fix ships as a higher versionCode. The earlier note about holding at 20% pending a review is superseded: the release is at 100% |
| 10.2.1 | 16 | main `bc2c300`, tag `play/10.2.1-16` | production, completed at 100% (2026-11-23) | previous release |

## 2026-12-07 Android 10.2.4 (19): Week day details and daily average; internal track only (tag `play/10.2.4-19`)

10.2.4 (19): `:app:testDebugUnitTest :app:bundleRelease` from main `8a6d3bf` (#41 version bump; `android/` tree `aa4d02994d4927ebb132c4bcb03e9b29055dc401`, equal to origin/main for `android/` and to the tree that was built), AAB sha256 `5b25a3af1323ff833dc01d4e3056a127d2d53ff06b2f969816db8cdfca50c4d3`, upload-key signature (jarsigner verified; certificate SHA-256 ED:D1:37:83:69:02:CD:88:8B:BF:97:4D:E4:BC:68:11:58:73:BC:A7:DB:F6:66:A3:CF:4D:86:AB:C8:75:52:F7), manifest 10.2.4 (19), minify off, no READ_MEDIA, manifest and dependencies not changed. `:app:testDebugUnitTest` 176 tests, 0 failures (172 in 18 plus 4 new). Needs RatingKit-Android c7509a0 (unchanged). Uploaded 2026-12-07 (about 14:42 PT) to the INTERNAL track only, `completed`, replacing 18 there (18 had never been staged); read back: internal 19 `completed`, production 17 `completed` and unchanged, alpha and beta 17. Release note (en-US): "Tap a day in the Week view to see that day's total and categories, and see your daily average and busiest day under the weekly total." Contents since 18: #38 (tap a Week column to show that day's total and categories; selected day is a button for accessibility) and #40 (daily average over days with data, and the busiest day, under the weekly total, hidden while any day failed to load; one new string, `week_average_busiest`, in English and 32 translations). Not verified: any emulator or phone run, the look of the new Week interactions, the 32 translations of the new string (machine translated, no native review). Rollback: internal only, production users are unaffected; if staged later, halt that rollout in Play Console.

10.2.3 (18): `:app:bundleRelease` from main `737521f` (`android/` tree equals origin/main), AAB sha256 `ee08a6ac4b9bd49d0a18b557d3612c3a0eb93ca1e398bd1e6b3e8167916f55cf`, upload-key signature, minify off, no READ_MEDIA. `:app:testDebugUnitTest` 172 tests, 0 failures. Needs RatingKit-Android c7509a0. Not verified on an emulator or phone.

## Backend (Fly app `usage-tracker-backend`)

| Release | Date (PT) | Source | Image | Rollback |
|---|---|---|---|---|
| v9 | 2026-11-26 | origin/main `02f80d2` (tree `02585fe2`, backend tree `77ecced3`, PR #26: `POST /usage-access-refused`) | `registry.fly.io/usage-tracker-backend:deployment-01M8D8KN5EGBXVBZCQTSS88F6B` | `cd backend && flyctl deploy -a usage-tracker-backend --image registry.fly.io/usage-tracker-backend:deployment-01M8CSB9RMSH9DTAJ0T6KEK9SX` |
| v8 | 2026-11-26 | origin/main `98fcdbd` (tree `cb7f676f`, PR #22: rate limits counted per caller) | `registry.fly.io/usage-tracker-backend:deployment-01M8CSB9RMSH9DTAJ0T6KEK9SX` | `cd backend && flyctl deploy -a usage-tracker-backend --image registry.fly.io/usage-tracker-backend:deployment-01M8A0MMYSFE0CTPCBMMGZY0KZ` |
| v7 | 2026-11-25 | origin/main `40e4eec` (tree `3702a033`, PR #20: `ANDROID_PHONE` stored as `ANDROID`) | `registry.fly.io/usage-tracker-backend:deployment-01M8A0MMYSFE0CTPCBMMGZY0KZ` | `cd backend && flyctl deploy -a usage-tracker-backend --image registry.fly.io/usage-tracker-backend:deployment-01M852RPQ8QJNXCQBAK10HJEXC` |
| v6 | 2026-11-23 | origin/main `f9da028` (tree `359787f5`, PR #13: stable `code` on every 4xx, `error` text unchanged) | `registry.fly.io/usage-tracker-backend:deployment-01M852RPQ8QJNXCQBAK10HJEXC` | `cd backend && flyctl deploy -a usage-tracker-backend --image registry.fly.io/usage-tracker-backend:deployment-01M6BTT1ATG50YJA0VA8JEJNHX` |

Verified after v9: `/health` ok; the new route answers 401 without a key and with a wrong key (it existed in no earlier release); machine logs show "Server listening" and no error. The 202 and 400 answers and the single report were checked only on a local run against a mock database and reporter, not in production (that would have created a test client and sent an alert). No schema or secret change. The Android side is merged and not released.

Verified after v8: two callers have separate `ratelimit-remaining` counters, a forged `Fly-Client-IP` or `X-Forwarded-For` does not start a new one, and device linking passed in both directions (published extension 4.0.0 in headless Chromium, Android request shapes over HTTP): code shown, code entered, wrong code refused, each side reads the other's day, unlink, read refused afterwards. Test devices deleted. No Android build was run.

Verified after deploy: `/health` returns ok, a 4xx returns both `error` and `code`, rate-limit headers unchanged.

Verified after v7: the versionCode 8 request sequence (register, category mapping, summary submit and read back, linked clients, linking code) passed through `legacy-proxy` run locally against production; the test device it created was deleted.

## Legacy address proxy (Cloud Run, `legacy-proxy/`)

Not deployed (2026-11-25). Android versionCode 7 and 8 still get 404 from the old address. Deploy command, cost and limits: `legacy-proxy/README.md`.

