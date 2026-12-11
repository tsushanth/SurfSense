# Deployed state

Newest entries first. Backend deploys come from a clean worktree of origin/main.

## Android 10.2.4 (19) 2026-12-11: production completed 100% (raised by the release-approvals engine on its normal 48 h ladder)
- Source: origin/main `8a6d3bf`, tag `play/10.2.4-19`. AAB sha256 `5b25a3af1323ff833dc01d4e3056a127d2d53ff06b2f969816db8cdfca50c4d3`. [ra-completed play/10.2.4-19]
- Every step of the rollout (time at each fraction, gate results, who changed it) is in the release-approvals ledger on the Mac mini; the earlier entry for this versionCode below records the internal upload and its checks.
## Android (Play, package `com.kreativekoala.surfsense`)

| Version | Code | Source | Track | Rollback |
|---|---|---|---|---|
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

