# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

MoneyMobile is an Android **Device Owner (DPC) app** for phones sold on installment. It locks the phone into a kiosk when payment is overdue, the SIM is swapped, or the shop says so, and unlocks or releases it when the server says so. It is one half of a system. The other half is the Next.js + Supabase staff website, a separate git repo (`Moneymobile-WEB`) normally checked out next to this one, and that **server is the source of truth for lock state**. Read the web repo's `ARCHITECTURE.md` ("How locking works", "Offline overdue lock") before changing lock behaviour.

Personal, machine-specific notes (local paths, this machine's build setup, the user's GitHub username) live in `CLAUDE.local.md`, which is gitignored. Keep this file free of them.

There is one Gradle module, `:app`, with package `com.moneymobile.installment`. Code is Kotlin with XML layouts and viewBinding.

## Build

```bash
./gradlew assembleDebug     # BASE_URL = http://192.168.8.168:3000/api (LAN dev server), cleartext allowed, HTTP body logging
./gradlew assembleRelease   # BASE_URL = https://moneymobileweb.vercel.app/api, HTTPS only, not debuggable
./gradlew lintDebug         # what CI runs; fails only on issues not in app/lint-baseline.xml (lintVital is off for release builds)
```

- **CI**: `.github/workflows/pull-request.yml` checks the branch name and base branch, and the PR title. `.github/workflows/ci.yml` checks the commit messages, that no secrets or personal files are tracked, the version rules, and that `assembleDebug lintDebug` pass with a placeholder `google-services.json`. All checks are bash scripts in `.github/scripts/` that also run locally; `CONTRIBUTING.md` has the full table. Don't add issues to `app/lint-baseline.xml` to make lint pass; fix them.
- **There are no tests.** There is no `src/test` or `src/androidTest` and no test dependencies. You verify a change by building it and running it on a real phone (`adb logcat`; log tags are the class names, e.g. `ManagementService`, `DPC`, `OfflineLockGuard`, `CommandSig`).
- A server URL saved during setup overrides `BuildConfig.BASE_URL` at runtime (`ApiClient.baseUrl()`).
- `publish-app.command` is a macOS bash script. It runs `assembleRelease`, copies the APK to `scripts/MoneyMobile.apk`, and copies the APK, both setup scripts and `version.txt` into `../Moneymobile WEB/setup-kit/` (with a space), the web repo's folder name on the build Mac.

### Build-environment gotchas (the release machine is a Mac)
- `gradle.properties` sets `org.gradle.java.home` to a **macOS** Temurin 17 path. On any other machine, override it in the user-level `~/.gradle/gradle.properties` or pass `-Dorg.gradle.java.home=<JDK>` to Gradle; never edit the committed file.
- `app/google-services.json` (Firebase) is gitignored. The `com.google.gms.google-services` plugin fails the build without it. For a local check build without the real file, write the placeholder that `ci.yml` uses, and delete it afterwards.
- **Release builds are signed with the debug keystore** (`signingConfig = signingConfigs.getByName("debug")`). Phones in the field can only be updated by an APK signed with the *original* `~/.android/debug.keystore` from the build Mac. A Device Owner app cannot be uninstalled and reinstalled, so a wrong key means the phone can never be updated without a factory reset. On any other machine the first debug build generates a new `debug.keystore`; an APK signed with it must never be published to phones.
- **Every release must raise `versionCode`** in `app/build.gradle.kts`. The website rejects an upload that is not newer, and Android refuses downgrades. `versionName` is what the website shows.

## Architecture

### Runtime core: `service/ManagementService`
This is a sticky foreground service and almost everything runs through it. It is started by `BootReceiver`, `AppUpdatedReceiver` (`MY_PACKAGE_REPLACED`), enrollment and provisioning, FCM, and the deadline alarm. `HeartbeatWorker` (WorkManager, every 4 hours) is only a fallback that restarts it. The service runs these loops:
- Heartbeat every **60 s** (`doHeartbeat`, serialised by a `Mutex`), plus an immediate check-in whenever a network becomes available.
- SIM check every 5 s (`monitor/SimWatcher`). Android 8+ only delivers SIM broadcasts to receivers registered at runtime.
- Offline-lock tick every 15 s (`OfflineLockGuard.isDue` and `LockWarnings`).

`doHeartbeat` handles the response in an order that matters:
1. An undelivered SIM alert is sent *before* the heartbeat.
2. The command key is stored, once.
3. The agreement signature is verified.
4. The FRP account list is applied, only if signed.
5. `OfflineLockGuard.onSynced` runs.
6. The command runs if its signature checks out and `lastCmdId` passes the replay guard.
7. `reconcileLockState(agreement.locked)` runs. The server flag is authoritative, and `null` means do nothing.
8. Optional extras run last, each in its own try/catch: app update, attestation, USB policy, support messages, tamper notice.

**Convention:** a new feature goes after the lock logic and is isolated so that it can never affect locking or commands.

A 401 from the heartbeat means the server forgot the phone. The service clears `enrolled` and re-registers through `AutoEnrollWorker` using the saved shop config. `AppPreferences.isReleased` means the service stops itself for good.

### Locking: `admin/DevicePolicyController`
- Every lock path runs the same three calls: `dpc.enterLockedMode()`, `AppPreferences.setDeviceLocked(true)`, `showLockedScreen()`.
- `enterLockedMode` sets up the lock-task kiosk allowlist (MoneyMobile, dialer and SMS, so the customer can still call the shop), disables the keyguard and status bar, and adds USB restrictions.
- It also keeps Wi-Fi on and blocks airplane mode, because Wi-Fi is how an Unlock arrives. Then it enables the `ui.LockedHomeAlias` activity-alias as a persistent preferred HOME app, so the lock survives a reboot.
- `LockedActivity` polls `isDeviceLocked` and exits the kiosk by itself after an unlock.
- Every DPM call is wrapped in its own try/catch so that one restriction an OEM doesn't support never blocks the rest. Keep it that way.
- `applyAllRestrictions()` is idempotent and re-runs on every service start.

### Trust model: HMAC schemes mirrored on the server
These must stay byte-for-byte identical to their server counterparts. If you change one side, change the other in the same change.

| App | Server (web repo, `src/...`) | Notes |
|---|---|---|
| `util/CommandSig` | `lib/devices/command-sign.ts` | Per-phone command key, handed over once in a heartbeat. Message prefixes are `cmd\|`, `agr\|`, `dl\|`, `upd\|`, `frp\|`, `usb\|`, `ntc\|`. A phone without a key still accepts commands, agreement and FRP (legacy), but never updates, USB policy or notices. |
| `util/FcmCommand` | `lib/fcm.ts` | Key = sha256(device token). 10-minute replay window. |
| `util/OfflineUnlock` | `lib/offline-unlock.ts` | 6-digit code, 5-minute steps, label `mm-unlock`, 30-minute window. |
| `util/OfflineRelease` | `lib/devices/offline-release.ts` | 10-digit code, 10-minute steps, label `mm-release`. An unlock code can never release a phone. |
| `security/DeviceKey`, `security/CheckinSigner` | `lib/devices/device-keys.ts` | Hardware EC key with attestation. `X-MM-Ts` / `X-MM-Sig` headers on check-ins. |
| `OfflineLockGuard.CODE_GRACE_MS` | `OFFLINE_UNLOCK_GRACE_MINUTES`, `lib/billing/overdue-lock.ts` | |

### Trusted clock: `util/OfflineLockGuard`
`trustedNow()` is the server time from the last check-in plus `SystemClock.elapsedRealtime()`. It tracks the boot count, and after a reboot it never moves backwards. Use it, not `System.currentTimeMillis()`, for every security-relevant time decision: deadlines, code windows and lockouts. Alarms use `ELAPSED_REALTIME_WAKEUP`. The server sends `overdue_lock_at` (plus signed `later_lock_at` for later months) and `server_time`, and the phone locks at the deadline with no internet. The next heartbeat still wins.

### Enrollment / provisioning
- **USB setup** is the normal path. `scripts/setup-windows.bat` and `scripts/setup-mac.command` do the following:
  1. `adb install`
  2. `dpm set-device-owner com.moneymobile.installment/.admin.DeviceAdminReceiver`
  3. `am start -n .../.ui.EnrollmentActivity --es action REGISTER_DEVICE --es shop_id … --es enroll_secret … --es server_url …`

  An already-set-up phone only gets its app updated (`UPDATE_SERVER_URL` action). The scripts read `scripts/config.txt`, which holds the real shop secret, is gitignored, and is never committed. `config.example.txt` is the template.
- **QR provisioning** lives in `provisioning/*` and reads an admin-extras bundle with `shop_id`, `enroll_secret` and `server_url`. Per `scripts/README.txt`, Google currently blocks it.
- Both paths end in `AppPreferences.setSetupConfig` and then `AutoEnrollWorker`, which calls `/devices/auto-enroll`. `SetupReportWorker` and `SetupLog` report setup steps and crashes to the website. A global crash handler in `MoneyMobileApp` sets this up.

### Other pieces
- **API**: Retrofit (`api/ApiService`). Gson maps any unknown `CommandType` to `NONE` for forward compatibility. A new command needs an enum value in `model/Models.kt` and a branch in `ManagementService.executeCommand`.
- **Storage**: `util/AppPreferences` uses EncryptedSharedPreferences (one instance per process, falling back to plain prefs). A few subsystems keep their own plain prefs files: `mm_security`, `mm_release`, `mm_app_update`.
- **Self-update**: `update/AppUpdater`. A signed offer arrives in a heartbeat. The app downloads the APK and checks the SHA-256, size, package, version and signing certificate, then installs it silently through `PackageInstaller`.
- **UI**: follows Apple HIG styling. Semantic colours live in `res/values/colors.xml` and `res/values-night/colors.xml` (`bg_dark`, `surface`, `text_primary/secondary/muted`). `ui/MainTabs` holds the Home / Google / Help tabs.

## Branches, pull requests and releases
Full rules are in `CONTRIBUTING.md`; CI enforces most of them.
- **Branch names** (types `feat`, `fix`, `docs`, `refactor`, `chore`; descriptions camelCase with a lowercase first letter):
  - feature `feat/<github-id>/<featureName>` from `main`; its work happens in sub-branches `<feature branch>-<partName>` (e.g. `feat/<github-id>/offlineReleaseCode-plan`), each with a PR into the feature branch; the feature branch then gets a PR into `main`.
  - fix / docs / refactor / chore: `<type>/<github-id>/<description>`, PR into the branch it was created from.
  - releases: `release/X.Y.Z` from `main`, hotfixes `hotfix/X.Y.Z` from the tag `vX.Y.Z` of the release they fix. Both are frozen (only `fix`, `docs`, `chore` PRs; `versionName` stays `X.Y.Z`) and get a PR into `main` after publishing. Each published build is tagged `vX.Y.Z`.
  - `<github-id>` is the user's GitHub username (see `CLAUDE.local.md`).
- **Commit messages and PR titles** are `<type>: <short summary>` with the same types (e.g. `fix: re-sync trusted clock after reboot`).
- **Every change goes in through a PR** that needs a peer review (an approval from another developer) and is merged with **Squash and merge**. Never push directly to `main`, feature, release or hotfix branches, and never merge a PR yourself.
- **`/pr-review <number>`** (`.claude/skills/pr-review/`) drafts a review of a PR against `checklist.md` there. When a rule in this file or `CONTRIBUTING.md` changes, update that checklist in the same PR.
- Each release adds a `## vX.Y.Z — <title>` section to `README.md` describing the behaviour and the files involved, plus a matching web change where there is one.
- Before larger changes, the originals of the edited files have been copied to `.backup-YYYY-MM-DD-<topic>/`, which is gitignored.
