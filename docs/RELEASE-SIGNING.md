# Release signing (Victorious Framework)

How to produce a **signed** ShizukuV release APK. The repository never contains a release key and never falls back to the
public debug key: `:manager:assembleRelease` is unsigned unless a key is supplied (`signing.gradle`, `manager/build.gradle`).
`scripts/release-artifacts.sh` labels each APK `UNSIGNED`, `DEBUG-SIGNED` or `SIGNED`, and refuses a file named `*-release.apk`
that is not `SIGNED`.

## What was verified, and what was not

Verified on 2026-12-01 with a **throwaway** RSA-2048 key (deleted afterwards), Linux x86_64, JDK 21, `master` `ed3b486`:

| Check | Result |
|---|---|
| `signing.properties` with an absolute `KEYSTORE_FILE`, then `./gradlew :manager:assembleRelease` | built `shizukuv-v13.6.0.r61.ed3b486-release.apk` |
| `apksigner verify -v --print-certs` | `Verifies`; APK Signature Scheme **v2** only (v1, v3, v3.1, v4 not applied) |
| `bash scripts/release-artifacts.sh` | labelled `SIGNED`, accepted the `-release.apk` name |
| `bash scripts/verify-apk.sh` | all packaging checks passed on the signed APK |
| `KEYSTORE_FILE=../key.jks` (the form the CI job writes), `:manager:signingReport` | `Store` resolved to the repository root `key.jks` |

**Not verified:** the CI job `release-signed` with real secrets (it has only run without them, where it builds the unsigned
release and warns); installing the signed APK on any device; a real release key (none exists in this repository).
v2-only signing is enough for minSdk 24 and above. [Likely] It also means key rotation through the v3 scheme is not available
until the build is configured for it; decide that before you ship, because it is hard to add after users have installed.

## 1. Create the release key (once, on a machine you control)

```sh
keytool -genkeypair -keystore shizukuv-release.jks -storetype PKCS12 \
  -alias shizukuv-release -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=ShizukuV,O=Victorious93"
```

`keytool` prompts for the store password and the key password. With PKCS12 use the same value for both. Rules that matter:

* **The key is the app's identity.** Android only installs an update over an existing install if it is signed with the same
  key. Lose it and every user must uninstall and reinstall. Keep at least two encrypted backups in different places.
* **Never commit it.** `*.jks` and `signing.properties` are git-ignored; do not rename the key to dodge that.
* **Do not reuse** the debug keystore or any key from another app.
* Record the certificate fingerprint now and keep it somewhere other than this repository:

```sh
keytool -list -v -keystore shizukuv-release.jks -alias shizukuv-release | grep 'SHA256:'
```

## 2. Sign a release locally

Create `signing.properties` in the repository root (git-ignored):

```properties
KEYSTORE_FILE=/absolute/path/to/shizukuv-release.jks
KEYSTORE_PASSWORD=...
KEYSTORE_ALIAS=shizukuv-release
KEYSTORE_ALIAS_PASSWORD=...
```

A relative `KEYSTORE_FILE` is resolved from the `manager/` directory, so `../key.jks` means the repository root. Then:

```sh
export ANDROID_HOME=...                                  # docs/TOOLCHAIN.md
./gradlew :manager:assembleRelease
bash scripts/release-artifacts.sh                        # SHA256SUMS + BUILD-INFO.txt in out/artifacts
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify -v --print-certs manager/build/outputs/apk/release/shizukuv-*-release.apk
```

Compare the printed `certificate SHA-256 digest` with the fingerprint you recorded in step 1. `release-artifacts.sh` only proves
the APK is *not* debug-signed; it cannot know whether it is *your* key. Delete `signing.properties` when you are done.

## 3. Sign in CI (optional)

The `release-signed` job in `.github/workflows/app.yml` runs on pushes to `master` in the `release` environment. Add these as
secrets of that environment (Settings, Environments, `release`):

| Secret | Value |
|---|---|
| `KEYSTORE` | `base64 -w0 shizukuv-release.jks` (single line) |
| `KEYSTORE_PASSWORD` | store password |
| `KEYSTORE_ALIAS` | `shizukuv-release` |
| `KEYSTORE_ALIAS_PASSWORD` | key password |

Without them the job still succeeds and uploads an **unsigned** release, so a green run does not mean the artifact is signed:
check `BUILD-INFO.txt` in the `shizukuv-release` artifact for `signing: SIGNED`. Consider requiring reviewers on the `release`
environment, since anyone who can run that job can sign with the key. The job removes `key.jks` and `signing.properties` at the end
(`if: always()`).

## 3b. Make a GitHub release (draft)

`.github/workflows/release.yml` (Actions, "Release (production-signed, draft)", Run workflow, on `master`) builds the signed
release with the same `release` environment secrets, runs `verify-apk.sh` and `release-artifacts.sh`, and creates a **draft**
GitHub release with the APK and `SHA256SUMS`. It fails if any secret is missing or the APK is not signed with a non-debug key.
Nothing is public until you publish the draft. Once published, the fleet feed (Victorious93/fleet-manifest) picks it up within
about an hour and VictorLaunch can offer ShizukuV on Install / Update. [Not run yet: no release key is configured.]

## 4. Before you distribute

1. The on-device checks in [VERIFICATION.md](VERIFICATION.md) ("NOT done") have not been performed by anyone. A signed APK of
   service code that has never executed on Android is still untested.
2. Verify the signer fingerprint against your recorded value.
3. Publish `SHA256SUMS` next to the APK. A checksum from the same place as the file proves integrity, not origin; the signature
   fingerprint is what proves origin.
4. Update the README badge (currently "no release yet") only when a signed release actually exists.
