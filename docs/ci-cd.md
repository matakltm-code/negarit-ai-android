# Negarit AI Android — CI/CD Guide

This repository uses GitHub Actions under `.github/workflows/` to run parallel quality gates, build debug/release artifacts, audit 16 KB native page alignment, and publish versioned GitHub Releases.

## Workflows & Topology

### 1. `.github/workflows/ci-checks.yml` (PRs & `main`)
Runs on pull requests to `main`, pushes to `main`, manual `workflow_dispatch`, and as a reusable Stage 1 gate for `release.yml`.

- **Stage 1 (Parallel)**
  - `unit-and-lint`: Runs `./gradlew testDebugUnitTest lintDebug` with Temurin JDK 21 and Gradle caching; uploads JUnit XML and Lint HTML/XML reports.
  - `secret-and-hygiene`: Fails if keystores (`.jks`, `.keystore`, `.p12`, `.pfx`), `.env`, `local.properties`, or embedded keys are tracked, and ensures no starter template metadata (`My Application`, `com.example`, empty `metadata.json`) remains.
  - `native-16kb-audit`: Runs `.github/scripts/check_16kb_alignment.py` to check ELF64 `PT_LOAD` segment alignment (`>= 16384` bytes) and uncompressed APK ZIP entry offsets for 64-bit `.so` libraries (`arm64-v8a`, `x86_64`). Passes cleanly with an informational note when no native `.so` binaries are bundled yet.
- **Stage 2 (Sequential — `main` pushes & direct dispatch only)**
  - `build-artifacts`: Waits for all three Stage 1 jobs. Always builds `negarit-ai-debug.apk`. When all 4 signing secrets are configured, also builds signed `negarit-ai-release.apk` and `negarit-ai-release.aab`, audits them for 16 KB alignment, generates `SHA256SUMS.txt`, and uploads `negarit-ai-ci-artifacts`. When signing secrets are absent (forks/PRs), release signing is skipped gracefully without failing the debug build.

### 2. `.github/workflows/release.yml` (Tags `v*.*.*` & Manual Dispatch)
Triggers on SemVer tags (`v1.2.3`, `v1.2.3-alpha.1`, `v1.2.3-beta.2`, `v1.2.3-rc.1`) or manual `workflow_dispatch` (`release_type`: `patch | minor | major | prerelease`).

1. `validate-version`: Strictly validates SemVer format, calculates a monotonically increasing Android `versionCode`, determines `prerelease`/`draft` flags (`alpha` auto-drafts; `alpha`/`beta`/`rc` mark prerelease), and locates the previous tag for changelog generation.
2. `checks`: Calls `ci-checks.yml` (`is_reusable: true`) so all Stage 1 gates must pass before building a release.
3. `build-and-release`: **Fails hard** if any required signing secret is missing, stamps `versionCode`/`versionName` in the runner workspace, builds debug + signed release APK + signed AAB, runs the 16 KB alignment audit, generates `SHA256SUMS.txt` and `release-notes.md` from git commits since the previous tag, shreds the temporary keystore, and publishes the GitHub Release attaching:
   - `negarit-ai-<version>-debug.apk`
   - `negarit-ai-<version>-release.apk`
   - `negarit-ai-<version>-release.aab`
   - `SHA256SUMS.txt`

## Required GitHub Actions Secrets

Configure these under **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret | Description |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded contents of your release upload `.jks` keystore (`base64 -w 0 upload-key.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | Password for the keystore file |
| `ANDROID_KEY_ALIAS` | Alias name of the signing key inside the keystore |
| `ANDROID_KEY_PASSWORD` | Password for the signing key alias |

> **Security note:** Never commit `.jks`, `.keystore`, `.env`, or `local.properties` files. Workflows decode the keystore strictly into `${RUNNER_TEMP}` and remove it in an `if: always()` step.

## Creating a Release

- **Via Git tag:**
  ```bash
  git tag -a v1.1.0 -m "Release v1.1.0"
  git push origin v1.1.0
  ```
- **Via GitHub UI:** Open **Actions → Versioned Release Pipeline → Run workflow**, select `patch`, `minor`, `major`, or `prerelease`, and optionally toggle `draft`.

## Verifying Artifacts & 16 KB Alignment Locally

```bash
# Verify downloaded release checksums
sha256sum -c SHA256SUMS.txt

# Audit any APK/AAB or source .so libraries for 16 KB alignment
python3 .github/scripts/check_16kb_alignment.py path/to/app-release.apk path/to/app-release.aab
```

## Concurrency & Permissions

- Pull request runs automatically cancel superseded runs for the same PR number.
- `main` builds and release pipelines never cancel in-flight runs.
- Every workflow declares top-level `permissions: {}` and grants only the minimum scope per job (`contents: read` for CI/validation, `contents: write` only on `build-and-release`).
