# FM Home private source provisioning design

**Status: design proposal only — not implemented, not enabled, and not deployed.**

## Purpose

DroidRunner now has a CI-verified ARM64 Python runtime, but the FM Home authorization server and worker source live in a separate private repository. The public DroidRunner repository and its public runtime bundle must never contain that private source, credentials, database, certificates, or task data.

This document defines a gated way to provision only an approved, versioned FM Home source bundle into DroidRunner's app-private storage.

## Selected direction

Use the existing DroidRunner GitHub App device-flow sign-in as the user's identity, and obtain the FM Home source bundle from a **private GitHub Release** in `fmmustaqeem/fm-home`.

Required GitHub App configuration (must be verified before implementation):

- Install the app on the user's selected private `fmmustaqeem/fm-home` repository only.
- Grant **Contents: read-only**; no Contents write, Actions, Administration, Issues, or other repository permissions are needed for source retrieval.
- Confirm that the existing device-flow user access token can read release metadata/assets for that installation and that the signed-in user has repository access.
- If the current app configuration cannot provide this narrow access, stop and design a dedicated least-privilege GitHub App installation path. Do not fall back to a classic PAT, broad OAuth `repo` scope, embedded private key, or hard-coded credential.

The app's current `UserSession` stores the GitHub device-flow access/refresh tokens in Android Keystore-backed storage. Reuse that authenticated session only after the repository permission and installation behavior above are verified. Never expose the token to Python, shell arguments, environment dumps, logs, task payloads, or the public runtime.

## Release contract

FM Home CI, running in the private repository, should produce a deterministic source archive and a detached signature. The release must be tied to an immutable full Git commit SHA.

The signed manifest should contain only:

- schema/version identifier;
- source repository identity;
- immutable full commit SHA;
- release tag and asset identifier;
- archive SHA-256 and byte length;
- an explicit allowlist of permitted source paths;
- signing key identifier.

The signing private key remains in FM Home's protected GitHub Actions secret. DroidRunner contains only the corresponding public verification key. A missing, invalid, expired, or untrusted signature is a hard failure.

The archive allowlist should be deliberately small and reviewed. Initially it may include only the authorization server, HTTPS client, protocol/adapter/dispatcher modules and their required tests or package markers. It must exclude README examples containing operator procedures unless needed, all databases, SQLite WAL/SHM files, tokens, PEM/private keys, certificates, environment files, task payloads, customer/business data, caches, bytecode, and arbitrary scripts.

## Android retrieval and activation flow

1. Require a connected GitHub App device-flow session. If absent or expired, show a sign-in requirement; do not prompt for or accept a PAT.
2. Query the exact private repository release and verify repository identity, expected asset name, release tag, and immutable commit SHA.
3. Download the release asset through the authenticated GitHub API. If GitHub redirects to an asset host, validate HTTPS and a strict host allowlist; never forward the GitHub bearer token to the redirected host.
4. Verify the detached signature over the exact manifest bytes, then verify archive length and SHA-256 before extraction.
5. Extract only allowlisted regular files. Reject absolute paths, parent traversal, symlinks, hard links, device nodes, duplicate paths, unexpected files, oversized entries, and archive expansion beyond fixed limits.
6. Install under a dedicated directory inside `Context.noBackupFilesDir` or another explicitly chosen app-private persistent location, separate from the public runner rootfs and separate from user workspace data. Apply owner-only directory/file permissions where Android permits.
7. Activate by atomic staging/rename with rollback. Keep the last known-good source bundle until the new version passes import and self-test checks.
8. Record only non-secret metadata: source commit, manifest digest, activation time, and verification result. Never log tokens, task envelopes, payloads, private key material, or raw authorization headers.

## Service lifecycle and isolation

Source provisioning is not service activation. A later, separate implementation must:

- add an FM Home sidecar supervisor owned by Android `RunnerService`;
- start only after the runtime and private source bundle are both verified;
- launch a fixed Python module/argument vector (no shell interpolation or user-supplied command);
- bind HTTPS exclusively to `127.0.0.1:9443`;
- keep SQLite, TLS private key, operator/worker tokens, and backups in protected app-private storage, never inside the downloadable source archive or public runtime;
- health-check the exact expected process identity and endpoint;
- stop only the sidecar process tree it owns, never the GitHub Runner PRoot tree;
- stop gracefully on app shutdown and fail closed on certificate, database, source, token, or port conflicts;
- keep the existing RunnerService and Terminal independent, with regression tests proving one cannot kill the other.

No persistent daemon, worker polling loop, authorization database initialization, certificate generation, or credential creation is part of source provisioning.

## Required test gates

- Unit tests for manifest schema, signature verification, asset metadata binding, redirect-host validation, archive path/type/size limits, rollback, and corrupted/partial downloads.
- Mocked GitHub API tests proving no bearer token is forwarded to an asset redirect host.
- Permission test proving read-only access to the single private FM Home repository; access denial must stop without fallback credentials.
- Import/self-test against the extracted source using the bundled Python interpreter.
- Android lifecycle tests for start/health/stop, process ownership, crash recovery, and RunnerService/sidecar isolation.
- Device acceptance on the ZTE Z2352N: confirm app-private storage, loopback-only TLS, invalid-token denial, valid read-only request, graceful stop, restart behavior, and no regression to the GitHub Runner or Terminal.

## Explicit non-goals

- No private FM Home source copied into this public repository, public APK assets, or public runtime archive.
- No public/LAN listener, remote control endpoint, arbitrary shell execution, arbitrary task payload execution, or auto-remediation.
- No broad PAT, embedded GitHub App private key, long-lived plaintext credential, or secret in Git.
- No customer, order, payment, inventory, marketplace, generated-media, or other business data in the authorization database.
- No automatic activation merely because a source bundle was downloaded.

## Current checkpoint

- [x] DroidRunner ARM64 Python runtime build and import assertion pass in CI.
- [x] Android unit tests and Debug APK build pass with the bundled-runtime assertion.
- [x] Existing GitHub App device-flow session and Android Keystore-backed token storage identified in source.
- [ ] Verify the GitHub App's exact installation/repository permission configuration.
- [ ] Build the private FM Home signed source-release workflow.
- [ ] Implement authenticated source retrieval and verified app-private activation.
- [ ] Implement the independently gated sidecar lifecycle.
- [ ] Complete real-device acceptance tests.

**Decision:** proceed only after the GitHub App's narrow private-repository read permission is verified. Until then, keep the sidecar disabled and the current DroidRunner behavior unchanged.
