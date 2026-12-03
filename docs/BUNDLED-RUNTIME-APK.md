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

## Proposed implementation

### Phase A — build pipeline

1. Build the runtime bundle on the existing ARM64 CI host using `runtime/build-bundle.sh`.
2. Make the Android APK build depend on the runtime-bundle artifact (not on a developer's local untracked output).
3. Package the archive as a compressed APK asset, with its manifest and detached signature.
4. Add CI assertions that inspect the resulting APK and confirm the runtime asset, manifest, PRoot ARM64 libraries and device CLI are present.
5. Publish the artifact as a test build only until stable release signing and on-device upgrade checks pass.

### Phase B — first-install path

1. Add an explicit first-install source selector: bundled asset first, signed network bundle as fallback.
2. Route both sources through the same SHA-256 verification, safe tar extraction, rootfs/runner validation and staging activation code.
3. Never extract directly over the active runtime.
4. Keep the runtime in app-private persistent storage. Do not put the live rootfs in cache or a temporary APK extraction directory.
5. If bundled extraction fails, preserve any existing runtime and offer the signed network installer as recovery.

### Phase C — upgrade and data preservation

1. Keep APK versioning and runtime versioning separate.
2. On app upgrade, do not reinstall or replace a valid runtime just because the APK changed.
3. Carry forward runner registration and user data using the existing activation mechanism.
4. Require a stable release keystore for release APKs; verify package name, versionCode and signing certificate before upgrade testing.
5. Test interrupted download, interrupted extraction, insufficient storage, invalid signature, failed activation and rollback.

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

## Current status

- Branch created from `main`: `feat/bundled-runtime-apk`.
- This document records the implementation boundary and acceptance criteria.
- No APK has been installed on a phone; no existing runtime or user data has been modified.
