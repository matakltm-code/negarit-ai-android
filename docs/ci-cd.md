# Negarit AI Android — CI/CD Guide

This repository uses streamlined GitHub Actions workflows under `.github/workflows/` designed for fast turnaround, minimal runner queue usage, 16 KB native alignment auditing, and clear release naming.

## Workflows & Fast Topology

### 1. `.github/workflows/pr-checks.yml` (Pull Requests)
Runs on pull requests targeting `main` (ignoring docs-only commits under `docs/**`, `README.md`, and `**/*.md`). Outdated runs are cancelled automatically (`cancel-in-progress: true`).
- **`fast-checks` (~10s)** — Scans tracked files for leaked keystores/secrets, verifies starter template metadata is removed, and reports any `.so` binaries under `app/src`.
- **`pr-checks` (parallel with `fast-checks`)** — Runs `./gradlew --build-cache --configuration-cache testDebugUnitTest lintDebug` with read-only permissions and uploads JUnit XML + Lint reports.

### 2. `.github/workflows/ci-checks.yml` (`main` Push & Manual Dispatch)
Runs on pushes to `main` (ignoring docs-only commits) and manual `workflow_dispatch`, so push runs show a clean 2-step graph with no skipped PR job. Outdated runs cancel automatically.
- **`fast-checks` (~10s)** — Secret, keystore, template hygiene, and native `.so` scan.
- **`build-and-publish`** — Validates all 4 signing secrets in one step (clean 4-row status table in the Actions summary, failing fast if any is empty), decodes `ANDROID_KEYSTORE_BASE64` (`tr -d '\n\r' | base64 -d`) into `$RUNNER_TEMP/negarit-release.jks`, verifies the keystore with `keytool -list`, passes `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` to **one single Gradle pass** (`testDebugUnitTest lintDebug assembleDebug assembleRelease bundleRelease`), audits 16 KB page alignment, writes `SHA256SUMS.txt`, removes `$RUNNER_TEMP/negarit-release.jks` in an `if: always()` step, uploads artifacts, and recreates the rolling **`latest`** GitHub Release (`gh release delete` + `gh release create --latest --verify-tag`) on both `push` and manual dispatch on `main` so `published_at` always refreshes to the newest build.

**Rolling `latest` Release Naming:**
- Title: `Negarit AI v<versionName>-dev.<run_number> · <YYYY-MM-DD> (<short-sha>)`
- Assets: `negarit-ai-v<versionName>-dev.<run_number>-<short-sha>-debug.apk`, `negarit-ai-v<versionName>-dev.<run_number>-<short-sha>-release.apk`, `negarit-ai-v<versionName>-dev.<run_number>-<short-sha>-release.aab`, and `SHA256SUMS.txt`.

### 3. `.github/workflows/release.yml` (Tags `v*.*.*` & Manual Dispatch)
Triggers on SemVer tags (`v0.1.0`, `v0.1.0-beta.1`, `v1.2.0-rc.1`) or manual `workflow_dispatch` with inputs:
- `version_tag`: SemVer release tag (e.g. `v0.1.0`)
- `release_title`: Optional short headline (e.g. `Bilingual UI & Model Manager`)
- `prerelease`: boolean (auto-enabled for `-alpha`, `-beta`, and `-rc` tags)
- `draft`: boolean
- `allow_unsigned`: boolean (manual test runs only; labels missing-secret outputs `-unsigned`)

**2-Stage Topology (down from 5 VMs to 2):**
1. **`preflight` (~10s)** — Validates all 4 signing secrets in one step (clean 4-row table; fails fast if any is empty), validates SemVer format, detects release channel (`Stable`, `RC`, `Beta`, `Alpha`), calculates monotonic `versionCode`, builds the formatted release title, and runs the secret/hygiene scan.
2. **`build-and-release`** — Stamps `versionCode`/`versionName`, decodes and verifies `$RUNNER_TEMP/negarit-release.jks`, passes `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` to **one single Gradle pass** (`testDebugUnitTest lintDebug assembleDebug assembleRelease bundleRelease`), uploads test/lint reports, audits 16 KB alignment, generates `SHA256SUMS.txt` and categorized changelog notes (`Features`, `Fixes`, `CI & Docs`, `Other`), removes `$RUNNER_TEMP/negarit-release.jks` (`if: always()`), and publishes the GitHub Release attaching:
   - `negarit-ai-<version>-debug.apk`
   - `negarit-ai-<version>-release.apk`
   - `negarit-ai-<version>-release.aab`
   - `SHA256SUMS.txt`

**Versioned Release Title Format:**
- With custom title: `Negarit AI v0.1.0 — Bilingual UI & Model Manager (Build 10050)`
- Tag push (auto-channel): `Negarit AI v0.1.0 [Stable] (Build 10050)` / `Negarit AI v0.1.0-beta.1 [Beta] (Build 10050)`
- Unsigned test run: appends `[UNSIGNED]`

## Release Signing & Repository Secrets

Configure these **4 exact repository secrets** under **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret | Gradle Variable | Description |
| --- | --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `RELEASE_STORE_FILE` (decoded path) | Base64-encoded contents of your release upload `.jks` or PKCS12 keystore (`base64 -w 0 upload-key.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | `RELEASE_STORE_PASSWORD` | Password for the keystore file |
| `ANDROID_KEY_ALIAS` | `RELEASE_KEY_ALIAS` | Alias name of the signing key inside the keystore |
| `ANDROID_KEY_PASSWORD` | `RELEASE_KEY_PASSWORD` | Password for the signing key alias |

- **Temporary file handling & cleanup:** Workflows strip newlines (`tr -d '\n\r'`), decode `ANDROID_KEYSTORE_BASE64` with `base64 -d` into `$RUNNER_TEMP/negarit-release.jks` (`chmod 600`), validate it with `keytool -list` before Gradle runs, and always delete `$RUNNER_TEMP/negarit-release.jks` in an `if: always()` cleanup step.
- **Local Gradle signing:** `app/build.gradle.kts` reads `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` from Gradle project properties (`-P...`) or environment variables, and attaches the `release` `signingConfig` only when `RELEASE_STORE_FILE` is provided. `debug` signing stays untouched. `*.jks`, `*.keystore`, and `keystore.properties` are git-ignored.

## Creating a Release

```bash
git tag v0.1.0 && git push origin v0.1.0
```

Or run **Actions → Versioned Release Pipeline → Run workflow** with `version_tag`, optional `release_title`, `prerelease`, `draft`, and optional `allow_unsigned`.

## Verifying Artifacts & 16 KB Alignment Locally

```bash
sha256sum -c SHA256SUMS.txt
python3 .github/scripts/check_16kb_alignment.py path/to/app-release.apk path/to/app-release.aab
```
