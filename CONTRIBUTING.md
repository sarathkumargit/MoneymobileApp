# Contributing to MoneyMobile (Android app)

This app is one half of the MoneyMobile system; the staff website is the other half (separate repo, `Moneymobile-WEB`).
For how the app works, see [README.md](README.md) and the architecture section of [CLAUDE.md](CLAUDE.md).

## Branches

| Branch | Name | Example | Created from | Pull request into |
|---|---|---|---|---|
| Feature | `feat/<github-id>/<featureName>` | `feat/jdoe/offlineReleaseCode` | `main` | `main` |
| Feature sub-branch | `<feature branch>-<partName>` | `feat/jdoe/offlineReleaseCode-plan` | its feature branch | its feature branch |
| Fix, docs, refactor, chore | `<type>/<github-id>/<description>` | `fix/jdoe/clockResync` | `main`, or a release / hotfix branch for a fix to that release | the branch it was created from |
| Release | `release/<X.Y.Z>` | `release/1.11.6` | `main` | `main`, after publishing |
| Hotfix | `hotfix/<X.Y.Z>` | `hotfix/1.11.7` | the tag of the release it fixes (`v1.11.6`) | `main`, after publishing |

- `github-id` is your GitHub username.
- `featureName`, `partName` and `description` are **camelCase with a lowercase first letter**: `offlineReleaseCode`,
  not `offline-release-code`, `OfflineReleaseCode` or `offline_release_code`. A hyphen only ever separates a
  sub-branch's part name from its feature branch.
- `X.Y.Z` is the app's `versionName` (see [Releasing](#releasing-a-new-app-version)).

### Building a feature

A feature gets its own branch from `main`. The work itself is done in sub-branches of the feature branch, each
reviewed and merged into the feature branch on its own. When the feature is complete, the feature branch is reviewed
and merged into `main`.

```
main
 └─ feat/jdoe/offlineReleaseCode               ← feature branch
     ├─ feat/jdoe/offlineReleaseCode-plan      ← sub-branch, pull request into the feature branch
     └─ feat/jdoe/offlineReleaseCode-releaseDialog
```

```bash
git checkout main && git pull
git checkout -b feat/<github-id>/offlineReleaseCode
git push -u origin feat/<github-id>/offlineReleaseCode

git checkout -b feat/<github-id>/offlineReleaseCode-plan
# work, commit, push, then open a pull request into feat/<github-id>/offlineReleaseCode
```

Start each new sub-branch from the feature branch as it is now (`git checkout feat/<github-id>/offlineReleaseCode && git pull`).

## Commit messages

Commit messages follow this pattern:

```
<type>: <short summary>
```

- `type`: the same types as branch names: `feat`, `fix`, `docs`, `refactor` or `chore`
- `short summary`: one line saying what the commit changes

Examples:

```
feat: add offline release code
fix: re-sync trusted clock after reboot
docs: update phone setup checklist
```

If a commit needs more explanation, leave a blank line after the summary and write the details below it.

## Pull requests and peer review

- Every change reaches `main`, a feature branch, a release branch or a hotfix branch through a pull request. Nobody
  pushes to those branches directly.
- **Every pull request needs an approving review from another developer before it is merged**, and all CI checks
  must pass.
- Merge with **Squash and merge** only. The pull request becomes one commit on the target branch, with the pull
  request **title** as its message, so the title must follow the commit message format too (CI checks it).
- Delete the branch after merging: sub-branches once they are in the feature branch, the feature branch once it is
  in `main`.

### `/pr-review` in Claude Code

The repo includes a Claude Code skill for reviewers ([.claude/skills/pr-review](.claude/skills/pr-review/SKILL.md)).
In Claude Code, opened in this repo, run:

```
/pr-review 42
```

It reads the pull request with the GitHub CLI (`gh`, logged in to an account that can see the repo), checks it
against this project's rules ([checklist.md](.claude/skills/pr-review/checklist.md)) and for bugs, and drafts a
review with Blocking / Should fix / Nit findings and a recommendation. It changes nothing. It posts the review as a
comment only if you ask it to, and approves only if you explicitly say so. You are still the reviewer: read the
change yourself before approving.

When a project rule changes, update `checklist.md` in the same pull request.

## Setting up the build

You need JDK 17 and the Android SDK (compileSdk 34).

- **JDK path:** `gradle.properties` points `org.gradle.java.home` at the build Mac's JDK. On any other machine, set your
  own path in your user-level `~/.gradle/gradle.properties` (Windows: `%USERPROFILE%\.gradle\gradle.properties`), or
  pass `-Dorg.gradle.java.home=<your JDK>` to Gradle. Don't change the committed file.
- **Firebase:** get `app/google-services.json` from the project owner. It is not in git, and the build fails without it.

```bash
./gradlew assembleDebug     # talks to a LAN dev server (BASE_URL in app/build.gradle.kts)
./gradlew assembleRelease   # talks to the live website
./gradlew lintDebug         # CI runs this on every pull request (release builds skip lint)
```

Lint fails only on issues that aren't recorded in `app/lint-baseline.xml`. The baseline holds the issues that
existed when CI was added. Fix new issues rather than adding them to the baseline.

There are no automated tests. Test every change on a real phone set up as Device Owner (see
[scripts/README.txt](scripts/README.txt)) and check `adb logcat`. Changes to locking need testing both online and
offline (airplane mode, and after a reboot).

## CI checks

Two workflows run on pull requests: [.github/workflows/pull-request.yml](.github/workflows/pull-request.yml) checks the
pull request itself and re-runs when its title or base branch is edited, and [.github/workflows/ci.yml](.github/workflows/ci.yml)
checks the code. `ci.yml` also runs on pushes to `main`, `release/*` and `hotfix/*`, and on release tags.

| Check | What fails it |
|---|---|
| **Branch name** | A branch name that breaks the rules above; a sub-branch whose pull request doesn't go into its feature branch; a release or hotfix branch whose pull request doesn't go into `main`; a `feat` or `refactor` branch going into a release or hotfix branch (they are frozen: only `fix`, `docs` and `chore`). A valid name with someone else's GitHub id on a feature branch only gives a warning. |
| **PR title** | A title that doesn't match `<type>: <short summary>`. |
| **Commit messages** | A commit in the pull request that doesn't match `<type>: <short summary>`. Merge commits and `git revert` commits are skipped. |
| **Secrets and version** | A tracked `google-services.json`, `scripts/config.txt`, `local.properties`, `CLAUDE.local.md`, `.claude/settings.local.json`, keystore or APK. On pull requests: `versionCode` going down, `versionName` changing without `versionCode` going up, or a pull request into `release/X.Y.Z` / `hotfix/X.Y.Z` that leaves `versionName` at anything other than `X.Y.Z`. On a release tag: a tag `vX.Y.Z` on a commit whose `versionName` isn't `X.Y.Z`. |
| **Build and lint** | `./gradlew assembleDebug lintDebug` failing. You can download the lint report from the run's artifacts. |

CI builds with a placeholder `google-services.json`, so the APKs it builds can't use Firebase and must never be published.
You can run the checks yourself before pushing:

```bash
bash .github/scripts/check-branch-name.sh "$(git branch --show-current)" <github-id> <base-branch>
bash .github/scripts/check-commit-messages.sh origin/<base-branch>
bash .github/scripts/check-commit-messages.sh --title "<pull request title>"
bash .github/scripts/check-forbidden-files.sh
bash .github/scripts/check-version-bump.sh origin/<base-branch> <base-branch>
```

## Rules for changes

- **Locking comes first.** Add new features after the lock logic in `ManagementService.doHeartbeat`, each in its own
  `try/catch`, so a failure can never stop a phone from locking or unlocking.
- **Wrap each Device Policy call on its own.** Phones from different brands support different restrictions, and one
  that fails must not stop the others.
- **Keep the app and the website in step.** Signatures and codes in `util/CommandSig`, `util/FcmCommand`,
  `util/OfflineUnlock`, `util/OfflineRelease` and `security/*` must match the website's `src/lib` files exactly.
  Change both sides together and link the two pull requests.
- **Use the trusted clock.** For deadlines, code windows and lockouts, use `OfflineLockGuard.trustedNow()`, never
  `System.currentTimeMillis()`, which the customer can change.
- **Never commit secrets or personal files.** That covers `scripts/config.txt` (it holds the shop secret),
  `google-services.json`, keystores, APKs and `CLAUDE.local.md`. `.gitignore` already excludes them; keep it that way.

## Releasing a new app version

### Version numbers

- **`versionName`** is `MAJOR.MINOR.PATCH`. The website shows it to shops, and release branches and tags are named
  after it.
  - `MINOR` goes up for a release with new features, for example `1.11.5` → `1.12.0`.
  - `PATCH` goes up for a release with fixes only, which includes every hotfix, for example `1.12.0` → `1.12.1`.
  - `MAJOR` goes up for a change that breaks compatibility with phones or the website already in use.
- **`versionCode`** goes up by one for every build that goes to phones, and is never reused. Android only installs
  a build with a higher `versionCode`, and the website rejects an upload that isn't newer.

### Release

1. When everything for the release is in `main`, open a `chore` pull request into `main` that sets `versionName` to
   the new version, raises `versionCode`, and adds a `## vX.Y.Z — <title>` section to [README.md](README.md)
   describing what changed (including any matching website change).
2. Create the release branch from `main` and push it. From now on it is **frozen**: only `fix`, `docs` and `chore`
   pull requests go into it, and `versionName` stays `X.Y.Z` (CI enforces both).
   ```bash
   git checkout main && git pull
   git checkout -b release/1.11.6
   git push -u origin release/1.11.6
   ```
3. Test the release branch on real phones. Fixes go in as `fix/<github-id>/<description>` branches created from the
   release branch, with pull requests into it.
4. Build and publish from the release branch **on the build Mac** with `publish-app.command`. Release builds must be
   signed with the **original** `~/.android/debug.keystore` from that Mac. An APK signed with any other key can never
   update the phones already in use, and they can only be fixed with a factory reset. Never publish a release built
   anywhere else.
5. Tag the commit you published and push the tag. CI checks that the tag matches `versionName`.
   ```bash
   git tag -a v1.11.6 -m "MoneyMobile 1.11.6"
   git push origin v1.11.6
   ```
6. If the release branch got fixes, open a pull request from it into `main`, so `main` has them too.

### Hotfix

For an urgent fix to the version that is already on phones:

1. Create the hotfix branch from that version's tag and push it.
   ```bash
   git fetch --tags
   git checkout -b hotfix/1.11.7 v1.11.6
   git push -u origin hotfix/1.11.7
   ```
2. The first pull request into the hotfix branch sets `versionName` to the hotfix version (`1.11.7`) and raises
   `versionCode`. CI requires this before anything else can go in.
3. The fix goes in as a `fix` branch created from the hotfix branch, with a pull request into it.
4. Publish, tag (`v1.11.7`) and open a pull request into `main`, exactly as in steps 4 to 6 of a release.

## Repository settings (maintainers)

CI can't enforce reviews or the merge method; GitHub settings do. A repository admin sets these once:

- **Settings → General → Pull Requests:** allow **squash merging** only (untick merge commits and rebase merging);
  set the default squash commit message to **Pull request title**; turn on **Automatically delete head branches**.
- **Settings → Rules → Rulesets**, a branch ruleset for `main`, `release/*`, `hotfix/*` and feature branches
  (include `feat/*/*`, exclude sub-branches `feat/*/*-*`):
  - require a pull request before merging, with **1 required approval**;
  - require the status checks **Branch name**, **PR title**, **Commit messages**, **Secrets and version** and
    **Build and lint** to pass;
  - block force pushes and restrict deletions.
- **A tag ruleset for `v*`** that restricts updates and deletions, so a published release's tag can't be moved.
