# FM terminal session persistence design

**Status:** design only — no implementation or device behavior change yet  
**Date:** 17 December 2026  
**Scope:** FM-maintained DroidRunner fork

## Problem confirmed in source

The current terminal process is owned by the Compose UI:

1. `MainActivity` conditionally composes `TerminalScreen` only when `showTerminal` is true.
2. `TerminalScreen` creates `TerminalSession` with `remember(runtime, sessionGeneration)`.
3. `DisposableEffect(session)` starts the shell and calls `session.stop()` from `onDispose`.
4. Returning to Dashboard removes the composable, closes the writer, and destroys the PRoot process.

The transcript is persisted in SharedPreferences, but the live shell process is not. Transcript persistence must not be described as session persistence.

## Required architecture

- Add a dedicated app-private terminal-session service/controller. It must not reuse, signal, or share the GitHub Actions listener process owned by `RunnerService`.
- The service owns at most one explicitly identified interactive Bash/PRoot session. A UI client attaches/detaches without owning process lifetime.
- The UI reconnects to the current session and observes status/output through a bounded event stream. Reconnection must not start a second shell if one is already active.
- Explicit **Stop Shell** terminates only the terminal process. It must not stop RunnerService, its listener, or its watchdog.
- Keep all current terminal affordances: command input, output selection, Copy all, Paste, Clear screen, Light/Dark theme, Start Shell, Stop Shell, and Dashboard navigation.
- Preserve existing transcript storage and migration behavior. Do not silently truncate beyond the existing documented history limit.
- Use Android-compliant foreground execution and a user-visible notification for a long-running shell when platform policy requires it. Notification denial or service-start rejection must fail visibly and safely; never pretend the shell is alive.
- Keep all sockets/endpoints absent unless a separately reviewed requirement explicitly introduces them. No public listener or network bridge is part of this design.

## Lifecycle contract

| Event | Required behavior |
|---|---|
| Dashboard ↔ Terminal navigation | Same shell PID/session ID remains active |
| App switched to background, then returned | Service retains shell; UI reattaches |
| Activity recreation/rotation | UI reattaches; no duplicate shell |
| Terminal UI detached | Shell remains owned by service |
| Explicit Stop Shell | Terminal shell ends; runner listener remains untouched |
| Service/process killed by Android | UI reports interruption; no false “Connected” state |
| User force-stops app / device reboot | No guarantee of surviving an OS force-stop; show stopped state and require explicit restart unless separately designed and approved |

## Security and resource controls

- Keep the shell under the app's private runtime and app UID; no root, no exported service, no arbitrary remote command channel.
- Accept input only from the app's own bound client; validate service caller/UID if IPC crosses a process boundary.
- Apply output buffering limits and bounded history; prevent an unbounded UI event queue.
- Handle low storage, runtime missing, process exit, broken pipes, and service startup denial as explicit states.
- Do not put command contents, tokens, or sensitive output in notifications or diagnostic logs.
- Preserve the existing PRoot process isolation safeguards and never let terminal cleanup match or kill the runner listener or FM Home sidecar.

## Required automated tests

1. Service starts one shell and returns the same session identity to a second client.
2. Client detach/reattach does not stop or duplicate the shell.
3. Repeated navigation/reattach is idempotent.
4. Stop Shell destroys only the terminal PID.
5. Runner listener PID is not selected by terminal cleanup.
6. Output buffering remains bounded and ordering is preserved.
7. Process exit and service death transition to a non-connected state.
8. Missing runtime and foreground-service start failures are reported without a phantom session.
9. Existing history, theme, clipboard, clear-screen, and command-send behavior remain intact.

## Device acceptance on FM ZTE Z2352N

Run only after CI passes and a reviewable APK is available. Verify Dashboard/Terminal navigation repeatedly, background/return, Activity recreation, explicit stop/start, runner listener health, notification visibility, battery/storage behavior, and no duplicate Bash/PRoot process. Record device model, Android API, build/version, session IDs/PIDs, and observed results in README. Do not claim force-stop survival unless explicitly tested; Android force-stop is expected to stop app components.

## Non-regression rule

This is an additive upgrade. Do not remove or rename existing terminal controls, dashboard options, runner commands, or existing behavior. Keep the implementation behind a feature-safe transition until automated and physical-device acceptance gates pass. Do not merge or install without the required review/approval.


## Platform integration audit — 17 December 2026

The current `app/src/main/AndroidManifest.xml` already declares `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, and `WAKE_LOCK`. `RunnerService` is registered as a `specialUse` foreground service with the subtype “Runs user-configured CI jobs on this device”. This is useful existing platform groundwork, but it does not make the terminal persistent: the terminal currently has no service declaration or independent notification channel.

Implementation constraints derived from this audit:

- Register a **separate, non-exported** terminal service. Do not repurpose `RunnerService` or its notification ID/channel; runner lifecycle and terminal lifecycle must remain independent.
- If the terminal service uses `specialUse`, declare its own accurate subtype property and use a distinct notification channel/ID. Review current Android target-SDK and foreground-service start rules before implementation; do not assume the existing RunnerService declaration automatically covers a second service.
- Start/attach from a user-visible Terminal action. Handle Android 13 notification-permission denial and foreground-service start exceptions explicitly; do not report a connected session unless the service confirms the live process.
- Do not acquire a wake lock by default. First measure whether the foreground service and process I/O are sufficient; any additional battery exemption or wake lock needs a narrowly justified lifecycle and release path.
- The existing runtime command is a non-PTY line-oriented Bash process. Preserve that contract in the first migration; do not imply support for curses, job control, raw Ctrl-C, or terminal resize unless a PTY is separately implemented and tested.
- Existing `TerminalScreen` controls and SharedPreferences transcript/theme keys must remain backward compatible during the migration.

**Evidence boundary:** the manifest and service declarations were inspected from `main` on 17 December 2026. No service implementation, APK build, or physical-device test was performed as part of this audit.


## Android foreground-service policy check — 17 December 2026

Official Android guidance confirms that apps targeting API 34+ must declare a foreground-service type and its corresponding permission; `specialUse` requires the service-level subtype property. This app currently targets API 35. Therefore, if the terminal needs an ongoing foreground service, the separate service must declare `specialUse`, request the already-declared `FOREGROUND_SERVICE_SPECIAL_USE` permission, and provide a precise terminal-session subtype. The runtime `startForeground()` type must match the manifest declaration.

The terminal service must be started directly from a visible user action while the Activity is foregrounded, not from a background receiver. Android 12+ restricts foreground-service starts from the background. Android 13 notification permission denial does **not** mean the app can silently claim a notification is visible: foreground-service notices may be absent from the notification drawer while remaining visible in the system's active-app/task-manager UI. The app must explain this state and must never report a shell as connected before the service confirms it.

References: Android Developers, [foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types) and [foreground-service changes](https://developer.android.com/develop/background-work/services/fgs/changes).
