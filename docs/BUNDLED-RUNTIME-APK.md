# Bundled Runtime APK — implementation plan

## Goal

Produce an ARM64 DroidRunner APK that can provision its first Linux runtime from bytes packaged with the APK, while retaining the existing signed runtime-update path for later updates.

This is a staged implementation plan, not a claim that the current APK already contains Ubuntu or the Actions runner.

## Current architecture (verified from source)

- PRoot native binaries are packaged in the APK.
- `runtime/build-bundle.sh` builds a separate Ubuntu 24.04 ARM64 rootfs and official `actions/runner` tree.
- `RuntimeInstaller` currently downloads a signed manifest and runtime archive, verifies the archive SHA-256, extracts into staging, validates rootfs and runner files, then activates the new runtime.
- Runtime data and runner registration live under app-private `filesDir/runner-runtime`.
- Runtime activation uses a staging/previous directory swap to preserve the working runtime on activation failure.
- APK release upgrades require a stable signing key; debug-signed artifacts must not be presented as safe upgrades.

## Implementation progress

### Phase A — APK asset pipeline

1. Android CI downloads the latest published `runtime-*` release from `m96-chan/DroidRunner`.
2. CI verifies the detached manifest signature against the public key in `gradle.properties`.
3. CI verifies the archive SHA-256 against the signed manifest before copying the archive, manifest and signature into `app/src/main/assets/runtime`.
4. CI stores the gzip-compressed archive under the `.tar` asset name; Gradle marks `tar` as `noCompress` so Android preserves it as an uncompressed APK entry that `AssetManager.openFd()` can address.
5. CI checks the exact `assets/runtime/droidrunner-runtime-arm64.tar` entry in the APK and reports its size.

### Phase B — first-install path

1. On a fresh install only, `RuntimeInstaller` checks for the bundled manifest. If it is absent, the existing signed network installer remains available.
2. If a bundled manifest is present, its detached signature is verified with the same trusted-key configuration as the network path. A present-but-invalid bundle fails closed; it does not silently switch to a different source.
3. The archive is copied to app-private storage only after a free-space preflight, then checked against the signed SHA-256.
4. Both bundled and network archives use the same safe tar extractor, rootfs/runner validation, staging directory and rollback-protected activation path.
5. An existing valid runtime is never replaced merely because a newer APK was installed. Runtime updates continue through the signed release feed.

### Phase C — upgrade and data preservation

1. APK versioning and runtime versioning remain separate.
2. APK upgrade alone does not trigger runtime replacement.
3. Runner registration is carried forward by the existing activation mechanism when a runtime is explicitly reinstalled.
4. Release upgrades still require a stable release keystore; package name, versionCode and signing certificate must be verified before phone testing.
5. Interrupted extraction, insufficient storage, invalid signature, failed activation and rollback still require regression and device tests.

## Required bundled software

### Base runtime

- Ubuntu 24.04 ARM64 rootfs
- PRoot (already shipped as APK native libraries)
- Official GitHub Actions Runner for linux-arm64
- CA certificates, curl, Git, OpenSSL and the runner's required shared libraries
- Python 3.11, pip and venv (to be added only after package footprint and compatibility are validated)

### Media and language tooling

- FFmpeg and subtitle utilities are planned additions; they are not currently proven to be in the runtime bundle.
- Urdu/English TTS engines and ONNX models are separate deliverables. Prefer bundling the engine/runtime and keeping large voice models in persistent app storage, with explicit model licensing and integrity checks.
- Argos translation and Nastaliq fonts require separate dependency, storage and licensing validation.

### FM Computer / MCP integration

- This is a separate integration milestone. A working Android client or HTTP API is not proof of a real MCP server.
- Require authenticated transport, server-side authorization/approval enforcement for protected operations, and a verified MCP handshake/tool invocation before calling it integrated.

## Acceptance criteria

- CI produces an APK whose contents prove the bundled runtime archive and signed manifest are present.
- A clean install can install from the bundled asset without a separate runtime download.
- An existing install upgrades without losing runner registration, runtime files, settings or credentials.
- A failed upgrade leaves the previous runtime usable.
- Runtime package inventory and archive SHA-256 are recorded in the build report.
- No package installation or dpkg repair is run on a user's phone as part of CI.
- The APK is not labelled production-ready until tests run on the target ARM64 Android devices and release-signature compatibility is verified.

## Device finding: persistent PRoot scratch space

The ZTE Z2352N (Android 13 / API 33 / Unisoc T820 ARM64) runner log from
2026-12-03 showed repeated:

`proot error: can't create temporary file: No such file or directory`

The existing launcher created `PROOT_TMP_DIR` below Android `cacheDir`.
Android is allowed to purge that directory while the foreground runner is
alive, leaving PRoot with a path that no longer exists. The launcher now
creates and validates `filesDir/proot-tmp` before every PRoot process start.
This is app-private persistent storage, not the purgeable cache. The
RunnerCommand unit test pins the new path. A device-side restart/cache-cleanup
test is still required; no existing runtime or registration was changed.

## Current status

- Branch: `feat/bundled-runtime-apk`.
- Bundled first-install code and shared archive digest verification are implemented on this branch.
- Android CI now fetches and verifies the signed upstream runtime before APK assembly.
- Successful GitHub Actions run #54 (commit `0587b4a5a2a72826be10fdd2336467245d437d50`): tools checks, native PRoot build, Android unit tests, debug APK assembly, and the exact bundled-runtime APK-entry assertion all passed.
- Run #54 produced the `app-debug` artifact (219,648,763 bytes; SHA-256 `70b0bba62e4b84f64ebde7ac7b28339946d086bd1bd503df374878d2ab9fe614`); it is a debug-signed build, not a production/release-signed upgrade package.
- The ZTE device screenshot exposed an Android asset-descriptor failure. AAPT strips `.gz` from gzip asset names, so CI copies the gzip-compressed payload to `droidrunner-runtime-arm64.tar` and Gradle marks `tar` as `noCompress`. The installer opens that exact asset, checks its length and verifies the signed manifest's SHA-256. `TarExtractor` explicitly wraps the input in `GzipCompressorInputStream`, so the `.tar` filename does not change the gzip payload format.
- CI success verifies packaging and build-time tests only. A clean install, first runtime activation, runner start, APK upgrade/data preservation and cache-cleanup behavior still require on-device tests on the target ZTE ARM64 device.
- No APK has been installed on a phone; no existing runtime or user data has been modified.


## 2026-12-05 integration hardening

The bundled-runtime branch now also carries the Android package-install recovery fix from PR #6:

- PRoot starts with `--link2symlink`, with a regression test asserting the option is present. This is intended to emulate hard links on Android app-private storage, where the earlier device log showed `dpkg` could not create `/var/lib/dpkg/status-old`.
- The bundled and network runtime installation paths now fail closed if the APK has no trusted runtime-signing public key. A signature that cannot be verified is no longer accepted as a warning-only condition by the installer.
- The existing test helper still distinguishes `Unverifiable` from `Invalid`; the installer is responsible for refusing the unverifiable state.

**Still not device-verified:** install the new APK only after confirming the release signing certificate matches the installed app. Then restart DroidRunner, run a harmless hard-link create/read/remove probe in a temporary directory, and only if that passes consider a separately approved package-manager recovery test. Do not run `dpkg --configure -a` as part of a blind retry.

The branch changes are CI candidates until a fresh workflow run passes. No phone install, runtime repair, registration change, PR merge, or release publication is implied by this documentation.
