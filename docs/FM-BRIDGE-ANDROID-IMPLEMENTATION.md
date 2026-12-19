# FM Bridge on Android — implementation scaffold

## Status

This change adds only an isolated Android service lifecycle scaffold and its
admission-policy unit tests. It does **not** connect DroidRunner to FM Home.

- Service: `FmBridgeService`, separate from the existing GitHub
  `RunnerService`.
- Default: disabled (`fm_bridge/enabled=false`).
- Start: requires both the local opt-in flag and the explicit
  `ACTION_START` intent.
- Restart: `START_NOT_STICKY`; no boot receiver or watchdog is attached.
- Stop: explicit `ACTION_STOP`.
- Network: no HTTP client, socket, listener, or polling code is present.
- Execution: no shell, PRoot, task handler, or device probe is present.
- Credentials: no token, certificate, or private key is created or stored.

The Dashboard provides a local opt-in settings screen with explicit
Start/Stop controls. The service is non-exported and cannot be started by
another application. The screen does not provision credentials or register a
worker.

## Preserved boundaries

The existing GitHub Actions runner, its watchdog, boot behavior, Ubuntu
terminal, and runtime installer are not modified. FM Bridge does not share
their process handles, lifecycle, notifications, or cleanup paths.

The Android manifest continues to disallow cleartext traffic. A later HTTPS
transport must use certificate validation, a narrowly scoped local CA, bounded
timeouts, no redirects, and fail-closed response binding. The FM Home
authorization contract requires distinct fresh decisions for enqueue and
execute; this scaffold does not implement either phase.

## Next implementation gates

1. Add a reviewed settings UI for explicit enable/disable and worker identity.
2. Design Android Keystore-backed storage for the FM Home worker credential and
   trusted CA certificate; never log or export either.
3. Implement a strict HTTPS client for the documented authorization API.
4. Add protocol parsing and binding checks for task ID, project, environment,
   worker identity, action, capability, payload digest, policy version, phase,
   and decision expiry.
5. Wire only `bridge.self_test` initially, with no arbitrary command payload.
6. Add fake-server integration tests, TLS rejection tests, replay/expiry tests,
   and regression tests for the existing RunnerService and Terminal.
7. Validate PRoot-to-Android loopback reachability on the actual device before
   enabling a local endpoint.

No server initialization, token generation, certificate generation, service
startup, or device test is part of this PR.


## Local settings screen

The Dashboard now exposes an FM Bridge settings screen with a local opt-in
switch and explicit Start/Stop controls. The switch persists only the enabled
flag in app-private preferences; it does not start the service. Start requires
the opt-in flag and sends the explicit start action. Disabling the switch sends
the stop action. The screen labels the worker identity as not registered and shows the last
recorded local lifecycle state. It does not query the operating system for live
service state, so this label is not proof that the service is currently alive.

This UI does not provision credentials, register a worker, contact FM Home, or
execute tasks. Service status shown in the screen is a local lifecycle hint,
not proof of a live worker connection. Physical-device validation remains
required.
