# Negarit AI Android — CI/CD Guide

This repository uses GitHub Actions under `.github/workflows/` to run parallel quality gates, build debug/release artifacts, audit 16 KB native page alignment, and publish versioned GitHub Releases.

## Workflows & Topology

### 1. `.github/workflows/ci-checks.yml` (PRs & `main`)
Runs on pull requests to `main`, pushes to `main`, manual `workflow_dispatch`, and as a reusable Stage 1 gate for `release.yml`.

- **Stage 1 (Parallel)**
  - `unit-and-lint`: Runs `./gradlew testDebugUnitTest lintDebug` with Temurin JDK 21 (`actions/setup-java@v5`), the runner's preinstalled Android SDK (`ANDROID_HOME`), and Gradle caching; uploads JUnit XML and Lint HTML/XML reports with `if-no-files-found: ignore`.
  - `secret-and-hygiene`: Fails if keystores (`.jks`, `.keystore`, `.p12`, `.pfx`), `.env`, `local.properties`, or embedded keys are tracked, and ensures no starter template metadata (`My Application`, `com.example`, empty `metadata.json`) remains.
  - `native-16kb-audit`: Runs `.github/scripts/check_16kb_alignment.py` to check ELF64 `PT_LOAD` segment alignment (`>= 16384` bytes) and uncompressed APK ZIP entry offsets for 64-bit `.so` libraries (`arm64-v8a`, `x86_64`). Passes cleanly when no native `.so` binaries are bundled yet.
- **Stage 2 (Sequential — `main` pushes & direct dispatch only)**
  - `build-artifacts`: Waits for all three Stage 1 jobs. Always builds `negarit-ai-debug.apk`. When all 4 signing secrets are configured, also builds signed `negarit-ai-release.apk` and `negarit-ai-release.aab`, audits them for 16 KB alignment, generates `SHA256SUMS.txt`, and uploads `negarit-ai-ci-artifacts` (30-day retention). When signing secrets are absent (forks/PRs), release signing is skipped gracefully without failing the debug build.
- **Stage 3 (Sequential — `main` pushes only)**
  - `publish-latest-release`: Downloads `negarit-ai-ci-artifacts`, force-moves the rolling `latest` tag to the commit SHA, clears any stale assets from the previous `latest` release, and publishes/updates the **`latest`** GitHub Release (`permissions: contents: write`) so the newest APKs always appear directly in the repository's **Releases** sidebar.

### 2. `.github/workflows/release.yml` (Tags `v*.*.*` & Manual Dispatch)
Triggers on SemVer tags (`v0.1.0`, `v0.1.0-beta.1`, `v1.2.0-rc.1`) or manual `workflow_dispatch` with inputs:
- `version_tag`: SemVer release tag (e.g. `v0.1.0`)
- `prerelease`: boolean (auto-enabled for `-alpha`, `-beta`, and `-rc` tags)
- `draft`: boolean
- `allow_unsigned`: boolean (manual test runs only; labels missing-secret outputs `-unsigned` instead of faking a signed release)

Jobs:
1. `validate-version`: Strictly validates SemVer format, calculates a monotonically increasing Android `versionCode`, determines `prerelease`/`draft` flags, and locates the previous tag for changelog generation.
2. `checks`: Calls `ci-checks.yml` (`is_reusable: true`) so all Stage 1 gates must pass before building a release.
3. `build-and-release` (`permissions: contents: write`):
   - **Fails hard** if any required signing secret is missing (unless triggered manually with `allow_unsigned: true`, in which case release signing is cleared in the runner workspace only and outputs are clearly labeled `-unsigned`).
   - Stamps `versionCode`/`versionName` in the runner workspace.
   - Builds debug APK, release APK, and release AAB using the preinstalled Android SDK and `actions/setup-java@v5`.
   - Audits all APKs/AABs for 16 KB alignment, generates `SHA256SUMS.txt` and `release-notes.md` from git commits since the previous tag, shreds the temporary keystore (`if: always()`), creates the tag if triggered manually, and publishes the GitHub Release via `softprops/action-gh-release@v2` attaching:
     - `negarit-ai-<version>-debug.apk`
     - `negarit-ai-<version>-release.apk` (or `-release-unsigned.apk`)
     - `negarit-ai-<version>-release.aab` (or `-release-unsigned.aab`)
     - `SHA256SUMS.txt`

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

Or run **Actions → Versioned Release Pipeline → Run workflow** with `version_tag`, `prerelease`, `draft`, and optional `allow_unsigned`.

## Verifying Artifacts & 16 KB Alignment Locally

```bash
sha256sum -c SHA256SUMS.txt
python3 .github/scripts/check_16kb_alignment.py path/to/app-release.apk path/to/app-release.aab
```
