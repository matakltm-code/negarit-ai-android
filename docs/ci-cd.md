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
- **`build-and-publish`** — Logs a boolean-only signing secrets status table to the Actions summary, validates the keystore with `keytool` when all 4 secrets exist, runs **one single Gradle pass** (`testDebugUnitTest lintDebug assembleDebug`, plus signed `assembleRelease bundleRelease` when secrets exist), audits 16 KB page alignment, writes `SHA256SUMS.txt`, uploads artifacts, and recreates the rolling **`latest`** GitHub Release (`gh release delete` + `gh release create --latest --verify-tag`) on both `push` and manual dispatch on `main` so `published_at` always refreshes to the newest build.

**Rolling `latest` Release Naming:**
- Title: `Negarit AI v<versionName>-dev.<run_number> · <YYYY-MM-DD> (<short-sha>)`
- Assets: `negarit-ai-v<versionName>-dev.<run_number>-<short-sha>-debug.apk` (plus `-release.apk` / `-release.aab` when signed) and `SHA256SUMS.txt`.

### 3. `.github/workflows/release.yml` (Tags `v*.*.*` & Manual Dispatch)
Triggers on SemVer tags (`v0.1.0`, `v0.1.0-beta.1`, `v1.2.0-rc.1`) or manual `workflow_dispatch` with inputs:
- `version_tag`: SemVer release tag (e.g. `v0.1.0`)
- `release_title`: Optional short headline (e.g. `Bilingual UI & Model Manager`)
- `prerelease`: boolean (auto-enabled for `-alpha`, `-beta`, and `-rc` tags)
- `draft`: boolean
- `allow_unsigned`: boolean (manual test runs only; labels missing-secret outputs `-unsigned`)

**2-Stage Topology (down from 5 VMs to 2):**
1. **`preflight` (~10s)** — Checks signing secrets immediately (fails fast if missing), validates SemVer format, detects release channel (`Stable`, `RC`, `Beta`, `Alpha`), calculates monotonic `versionCode`, builds the formatted release title, and runs the secret/hygiene scan.
2. **`build-and-release`** — Stamps `versionCode`/`versionName`, runs **one single Gradle pass** (`testDebugUnitTest lintDebug assembleDebug assembleRelease bundleRelease`), uploads test/lint reports, audits 16 KB alignment, generates `SHA256SUMS.txt` and categorized changelog notes (`Features`, `Fixes`, `CI & Docs`, `Other`), shreds the temporary keystore (`if: always()`), and publishes the GitHub Release attaching:
   - `negarit-ai-<version>-debug.apk`
   - `negarit-ai-<version>-release.apk` (or `-release-unsigned.apk`)
   - `negarit-ai-<version>-release.aab` (or `-release-unsigned.aab`)
   - `SHA256SUMS.txt`

**Versioned Release Title Format:**
- With custom title: `Negarit AI v0.1.0 — Bilingual UI & Model Manager (Build 10050)`
- Tag push (auto-channel): `Negarit AI v0.1.0 [Stable] (Build 10050)` / `Negarit AI v0.1.0-beta.1 [Beta] (Build 10050)`
- Unsigned test run: appends `[UNSIGNED]`

## Required GitHub Actions Secrets

Configure under **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret | Description |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded contents of your release upload `.jks` keystore (`base64 -w 0 upload-key.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | Password for the keystore file |
| `ANDROID_KEYALIAS` *(or `ANDROID_KEY_ALIAS`)* | Alias name of the signing key inside the keystore |
| `ANDROID_KEY_PASSWORD` | Password for the signing key alias |

## Creating a Release

```bash
git tag -a v0.1.0 -m "Release v0.1.0"
git push origin v0.1.0
```

Or run **Actions → Versioned Release Pipeline → Run workflow** with `version_tag`, optional `release_title`, `prerelease`, `draft`, and optional `allow_unsigned`.

## Verifying Artifacts & 16 KB Alignment Locally

```bash
sha256sum -c SHA256SUMS.txt
python3 .github/scripts/check_16kb_alignment.py path/to/app-release.apk path/to/app-release.aab
```
