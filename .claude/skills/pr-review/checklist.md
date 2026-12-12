# MoneyMobile pull request checklist

Project rules for `/pr-review`. They come from [CLAUDE.md](../../../CLAUDE.md) and
[CONTRIBUTING.md](../../../CONTRIBUTING.md); when those change, update this list too.

## Process (CI checks names, titles, commits, secrets and version numbers; check the rest)

- Failing CI checks: name them and what they say. Don't repeat checks that passed.
- The description says what changed and why. For a change in phone behaviour, it says how it was tested on a real
  phone; a change to locking needs testing online, offline (airplane mode) and after a reboot.
- A sub-branch's pull request stays within its part (`-plan`, `-releaseDialog`, ...).
- A pull request into `release/X.Y.Z` or `hotfix/X.Y.Z` contains only fixes, docs or release chores, even when the
  branch type is `fix`. New behaviour belongs in `main`.
- When `versionName` changes, `README.md` gains a `## vX.Y.Z — <title>` section describing the behaviour and the
  files involved.

## Locking comes first (Blocking when broken)

- Every lock path runs `dpc.enterLockedMode()`, `AppPreferences.setDeviceLocked(true)` and `showLockedScreen()`;
  every unlock path runs `dpc.exitLockedMode()` and `AppPreferences.setDeviceLocked(false)`.
- New work in `ManagementService.doHeartbeat` comes after `reconcileLockState(...)` and sits in its own
  `try/catch`. Nothing new can throw before or inside the SIM alert, command and lock-state handling.
- Lock state is never changed on missing or unverified data: an unknown server state (`null`) does nothing.
- While locked, the customer can still reach the shop. Dialer and SMS stay in the kiosk allowlist, Wi-Fi stays usable,
  and airplane mode stays blocked.
- Every `DevicePolicyManager` call checks `isDeviceOwner` and is wrapped in its own `try/catch`, so one restriction a
  phone brand doesn't support can't stop the rest.
- Release (`RELEASE_DEVICE`, offline release code) removes everything: restrictions, USB block, kiosk home alias,
  reset protection, support messages and Device Owner.

## Trust, signatures and time (Blocking when broken)

- Data from the server that changes what the phone does is used only after a `CommandSig` check. Anything new follows
  the `updateOk` / `usbOk` pattern: a phone without a command key gets no new powers.
- A change to `util/CommandSig`, `util/FcmCommand`, `util/OfflineUnlock`, `util/OfflineRelease`, `security/*` or
  `OfflineLockGuard.CODE_GRACE_MS` needs the identical change in the web repo. Message strings, labels, step sizes and
  windows must match exactly, and the description should link the web pull request. If the web repo is checked out
  next to this one, compare the files; otherwise list it under "Not checked".
- Deadlines, code windows and lockouts use `OfflineLockGuard.trustedNow()`, never `System.currentTimeMillis()`.
  Alarms use `ELAPSED_REALTIME_WAKEUP`.
- Signatures and codes are compared in constant time.
- No secrets in logs (`Log.*`): device token, command key, shop secret, codes.
- No committed secrets or personal files: `google-services.json`, `scripts/config.txt`, keystores, APKs,
  `local.properties`, `CLAUDE.local.md`.

## Android

- `AndroidManifest.xml`: each new permission is needed and explained. A new component is exported only when it must
  be, and then protected (permission or validated input). Extras on exported activities are validated:
  `EnrollmentActivity` only accepts a re-registration with the same shop details and a local or current server.
- A new `CommandType` has its enum value in `model/Models.kt`, a branch in `ManagementService.executeCommand` and an
  acknowledgement.
- New response fields have `@SerializedName` matching the server's JSON and are nullable, so older servers still work.
- API calls newer than Android 8.0 (API 26) are behind `Build.VERSION.SDK_INT` checks.
- No network or disk-heavy work on the main thread. A foreground service calls `startForeground` quickly.
- New lint baseline entries (`app/lint-baseline.xml`) are a Should fix at least: the issue should be fixed instead.

## Build and release (Blocking when broken)

- Changes to `signingConfig`, `applicationId` or `namespace` in `app/build.gradle.kts`: phones already in use could
  never update.
- Changes to the release `BASE_URL`, `isDebuggable` or the `cleartext` placeholder need a clear reason.
- `versionCode` never goes down (CI checks this too).
- `gradle.properties` keeps the build Mac's `org.gradle.java.home`; local JDK paths belong in the user's own Gradle
  settings.
- Dependency upgrades: note any risk for old Android versions and other phone brands.

## Docs

- A change to how the app works is reflected in `CLAUDE.md` (architecture) or `README.md` (behaviour) where they
  describe it.
