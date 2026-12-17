# DroidRunner

# FM fork context

This repository is the FM-maintained fork at https://github.com/fmmustaqeem/DroidRunner. The upstream project is https://github.com/m96-chan/DroidRunner; upstream authorship, issues, and releases remain distinct. FM-specific changes and device testing should be recorded in this fork's commits and pull requests. Do not describe an FM fork build as an official upstream release. The app is a self-hosted Android GitHub Actions runner, so register it only to the intended repository and treat workflow code as code executing on the device.

---

# DroidRunner

**Turn your sleeping Android devices into real-hardware GitHub Actions runners.**

[日本語版 README はこちら](README.ja.md)

**[Site and tutorial](https://droidrunner.m96-chan.dev/)** — what it is, what it looks like, and a step-by-step device setup.

DroidRunner is an Android app that runs an ARM64 Android device as a repository-scoped
GitHub Actions self-hosted runner.

No Termux, no root, no permanent USB connection to a PC. The APK manages a Linux
execution environment and the installation, registration, and background operation of
the official GitHub Actions Runner.

Beyond ordinary ARM64 builds, a job can hand the device a `.tflite` model and get
latency back from the actual accelerator — 0.65 ms on a Tensor G4's EdgeTPU where
the same phone's CPU takes 141 ms. That is the measurement a virtual ARM64 runner
cannot produce, and the reason this exists.

> [!WARNING]
> A self-hosted runner executes whatever code a workflow contains, on your phone.
> Use a device dedicated to CI, and never let it pick up pull requests from forks
> of a public repository. Qualcomm NPUs need an opt-in, because reaching them means
> accepting Qualcomm's terms; MediaTek and Google Tensor work out of the box.

## Goals

- Reuse spare phones and tablets as ARM64 build capacity
- Verify real-hardware differences across Qualcomm, Google Tensor, MediaTek, and Exynos from GitHub Actions
- Classify multiple devices with labels and route jobs to the SoC or NPU they need
- Complete installation, updates, and monitoring with nothing but the Android app
- Accept jobs safely with battery, charging, and thermal state in mind

## Features

- **Single APK** — no Termux or other companion app required
- **No root** — runs a Linux ARM64 environment on top of PRoot
- **Official runner** — uses GitHub's official Linux ARM64 Actions Runner
- **Repository or organization scope** — serve one repository, or every repository in an organization from a single device
- **GitHub App login** — device-flow sign-in with a repository picker; no manual PAT handling
- **Automatic device classification** — generates runner labels from Android API level, SoC, and what the accelerators actually answer
- **Safe credential handling** — encrypts the PAT with the Android Keystore
- **Background standby** — keeps the runner alive with a Foreground Service and a wake lock
- **Tamper detection** — verifies the runtime bundle's SHA-256 before extracting it
- **btop-style dashboard** — live CPU, memory, battery, thermal, disk, and network monitor together with runner status
- **Self-protecting** — holds jobs while the device is low on battery, hot, or short on space, and restarts the listener on its own after a failure. A power cut alone does not stop a charged phone: the battery carries it until the level actually falls. A held device really does go offline to GitHub, rather than only believing it has. A hold is not counted as a crash, so the device comes straight back when the condition clears instead of serving out a backoff it never earned ([#210](https://github.com/m96-chan/DroidRunner/issues/210))
- **Says what it is doing** — the notification carries the runner state and, when work is held, the reason; a picture-in-picture window keeps it on screen while the phone is used for something else
- **Hands over its own log** — the device report and the tail of the runner log, on the clipboard. A release build refuses `run-as`, so this is the only way a phone that is not yours can say what happened to it
- **Ephemeral mode** — optionally re-registers and wipes the work directory after every job
- **Usable from another repository** — a composite action, a documented result contract, and exit statuses that tell a refusal apart from a phone that stopped answering

## Architecture overview

```mermaid
flowchart TD
    GH["GitHub Actions"] --> LR["Official Linux ARM64 Runner"]
    subgraph APK["DroidRunner APK"]
        CT["Android Controller"] --> PR["PRoot + Linux rootfs"]
        PR --> LR
        LR --> DA["Device Agent"]
        DA --> HW["NNAPI / QNN / Neuron / ENN"]
    end
    CT --> KS["Android Keystore"]
```

Ordinary shells, Git, Node.js, Python, Rust, Go, Gradle, and so on run inside PRoot.
Tests that need Android APIs or the NPU are delegated to the Device Agent inside the
APK through a loopback API.

## Dashboard

The app's main screen is a btop-inspired terminal dashboard rendered with Jetpack
Compose:

<img src="docs/images/dashboard.png" alt="DroidRunner dashboard" width="320">


- **cpu** — load history graph plus per-core meters with current frequency
  (per-core load uses `/proc/stat` deltas where readable, otherwise the scaling
  frequency relative to each core's maximum)
- **mem / disk** — usage meters and history for RAM and app-private storage
- **pwr/net** — battery level and charging state, battery temperature, Android thermal
  status, and network throughput
- **runner** — runner state (stopped / starting / listening / running job), registered
  repository, uptime, succeeded and failed job counts, how long the device stayed
  offline after a reboot that left it locked, and a live tail of the runner log
- **setup** — a separate screen (⚙) with GitHub sign-in, repository picker, runtime
  install, registration, and the job policy (charging / battery / thermal / storage
  thresholds, ephemeral mode, start-on-boot); a registered runner starts automatically
  on app launch

The runner state is parsed from the official runner's listener output by the foreground
service and streamed to the UI as a `StateFlow`.

## What it does

Everything below runs on real phones — the fleet this is developed against is a
MediaTek MT6899, a Google Tensor G4, and two Snapdragons.

**Running CI**

- Registers as a repository or organization runner from the app, via GitHub App
  device flow — no PAT to create by hand, and the token never enters the Linux side
- Runs the official `linux-arm64` Actions runner under PRoot, with proot shipped
  inside the APK because Android 10+ will not `exec()` from app storage
- Holds jobs while the device is low on battery, hot or short on space, and takes
  them again when it recovers. Mains power going away is not enough on its own —
  a charged phone keeps working through it. A held device really does go offline to GitHub,
  and comes back the moment the condition clears: a hold is the design working,
  not a failure to count against the runner
- Restarts a listener that dies, backing off if it keeps dying, and alerts once
  rather than once per attempt. A pass of the supervisor that throws — a storage
  reading that failed, a fork refused under memory pressure — is slept off and
  retried, rather than ending the runner until the watchdog notices
- Ephemeral mode re-registers and wipes the work directory per job

**Running models on the silicon**

- A job hands the device a `.tflite` file and gets latency back, per NNAPI driver
- Labels are probe-verified — `nnapi-accelerator` means an accelerator answered,
  not that the SoC name looked promising — and are corrected on GitHub when the
  device disagrees with what it registered
- The Device Agent is reached over loopback with a token minted per job

**Staying honest about itself**

- btop-style dashboard, a notification carrying the runner state and the reason
  jobs are held, and a picture-in-picture window for watching it elsewhere
- Runtime manifests are ECDSA-signed and verified against keys compiled into the
  APK; an install that fails leaves the previous runtime in place
- The log keeps its history across restarts and records the app's own decisions
  next to the runner's output

**Not yet**

| | |
| --- | --- |
| MediaTek Neuron | [#83](https://github.com/m96-chan/DroidRunner/issues/83) — blocked: the public runtime takes `.dla` and nobody can produce one. NNAPI still reaches this hardware |
| Android 9 | [#146](https://github.com/m96-chan/DroidRunner/issues/146) — the declared floor, never run on a device that old. Nobody in this pool owns one |
| Qualcomm's older DSP | [#147](https://github.com/m96-chan/DroidRunner/issues/147) — one Hexagon generation, V66, and no handset from it |
| The cost of an engine boundary | [#159](https://github.com/m96-chan/DroidRunner/issues/159) — two delegates can be named as an experiment; the measurement needs a phone whose NPU is in-process |

The [roadmap](#roadmap) is the full list; this is the short one, and it is the
short one that drifted — it went on calling the fleet view and runtime updates
unbuilt after both had shipped.

## Runner labels

In addition to the standard labels the official runner adds, DroidRunner uses these
custom labels.

| Label | Meaning |
| --- | --- |
| `android` | Physical Android device running DroidRunner |
| `arm64` | ARM64 device |
| `android-api-N` | Android API level |
| `soc-*` | Detected SoC information |
| `nnapi` | NNAPI is usable on this device |
| `nnapi-accelerator` | **An accelerator answered the probe** — the label to select on for model work |
| `android-npu` | The SoC family is known to have an NPU. A hint, not a promise |
| `npu-qnn` | **A model has run on this phone's Hexagon** — measured, not guessed |
| `npu-tflite` | Google Tensor / LiteRT candidate |
| `npu-neuron` | MediaTek Neuron candidate |
| `npu-enn` | Samsung ENN candidate |

`npu-tflite`, `npu-neuron` and `npu-enn` come from the SoC name and are **hints**;
`nnapi`, `nnapi-accelerator` and `npu-qnn` come from asking the device and are
measurements. Hints and measurements can disagree, so select on a measurement when a
job needs acceleration or it may quietly get a CPU.

Qualcomm is the case where they disagreed most. Those phones have a Hexagon that
NNAPI cannot reach at all — Qualcomm ships no NNAPI driver, and a Snapdragon
enumerates only `nnapi-reference`, the CPU. `npu-qnn` used to come from the SoC name,
so a job selecting it landed on a device that ran everything on its CPU and said
nothing. It is now emitted only after a model has demonstrably executed on the
Hexagon, which needs the opt-in below.

Labels are recomputed when the app starts and corrected on GitHub if they have
drifted — they used to be frozen at registration, which left one phone announcing
what a much older build believed about it.

### Qualcomm NPU: opt in first

The Hexagon needs Qualcomm's own runtime, which DroidRunner fetches rather than
ships. On a Snapdragon the setup screen offers it:

1. **Review Qualcomm's terms.** Two licences, from two Qualcomm entities, with
   field-of-use restrictions that bind whoever runs the device — so they are yours
   to accept, not ours. The documents are fetched and opened in a PDF reader; what
   is recorded is their digests, so terms that change ask again and a release that
   leaves them alone does not.
2. **Install.** 38MB to download, 102MB on disk, and only the Hexagon generation
   this phone has.
3. **Check the NPU.** Runs a model and reports the split — `all 64 operators on the
   Hexagon, 1.24ms`. Only this earns `npu-qnn`.

Nothing is fetched before step 1, and a phone that never opts in behaves exactly as
before. Devices without a Snapdragon never see the panel.

Measured on a nubia NX769J (Snapdragon 8 Gen 3), EfficientNet-Lite0:

| model | route | median |
| --- | --- | --- |
| int8 | `nnapi-reference` (NNAPI's only option here) | 113.2 ms |
| int8 | CPU | 4.46 ms |
| int8 | **Hexagon** | **1.22 ms** |
| int8 | Adreno, through TFLite's GPU delegate | 4.95 ms |
| float32 | `nnapi-reference` | 39.8 ms |
| float32 | **Hexagon** | **2.78 ms** |

A job asking for `qnn-htp` is refused rather than quietly run on the CPU:
`droidrunner-device test model x.tflite --device qnn-htp` fails unless the delegate
says how much of the graph it took.

### The GPU, which every phone has

`--device gpu` reaches TFLite's own GPU delegate. Not the fastest route on any
phone here — the Hexagon is four times quicker — but it is the only accelerator
present on **every** device, including the ones whose vendor ships no NNAPI
driver, and it is the one where precision is a **declared choice** rather than a
discovery:

| path to the same Adreno | EfficientNet-Lite0 int8 |
| --- | --- |
| `gpu` — TFLite's delegate, OpenCL | all 64 operators, 4.95 ms, full precision |
| `qnn-gpu` — Qualcomm's own GPU backend | refuses at graph finalize, error 6020 |

One piece of silicon, two vendors' software, one of which will run the model.

That declared precision is worth something. On the same phone, given f32 inputs
whose exact sums are representable, the GPU asked for full precision returns
**1024 of 1024 bit-exact**, and the Hexagon returns 1016 of 1024 off by one ULP
because it computed in fp16 without being asked. See
[`tools/ulp/README.md`](tools/ulp/README.md).

TFLite's own compatibility list says this phone is **not** supported, which is
why nothing gates on it: the list ships inside the library and predates the
handset. `capabilities` reports it as `allowlisted` — advisory, and the delegate
is asked regardless.

## Example workflows

### Run on any Android device

```yaml
name: Android device test

on:
  workflow_dispatch:

permissions:
  contents: read

jobs:
  test:
    runs-on: [self-hosted, android, arm64]
    steps:
      - uses: actions/checkout@v4
      - run: uname -a
      - run: ./ci/test-arm64.sh
```

### Ask the silicon a question

```yaml
jobs:
  npu:
    runs-on: [self-hosted, android, nnapi-accelerator]
    steps:
      - run: droidrunner-device capabilities                 # device, thermal, drivers
      - run: droidrunner-device devices                      # what NNAPI exposes here
      - run: droidrunner-device test model my-model.tflite --device google-edgetpu --iterations 30
```

`droidrunner-device` is installed into the guest from the APK on every start, so
it stays in step with the agent it talks to.

### Verifying a model, not just timing it

Latency says a graph was *accepted*. Whether it was computed *correctly* is a
different question, and the one a compiler cares about — a lowering bug that only
appears on the vendor's silicon looks exactly like a working compiler when the
check runs on an x86 reference.

```yaml
      - uses: m96-chan/DroidRunner/actions/run-model@main
        id: device
        with:
          model: build/model.tflite
          device: qnn-htp
          inputs: fixtures/input-0.bin      # raw, little-endian, one file per tensor
          output-dir: out
      - run: test "${{ steps.device.outputs.executed }}" = accelerator
      - run: cmp out/output-0.bin fixtures/golden-0.bin
```

That is a differential test between a vendor's NPU and a reference implementation,
running on push — which no cloud runner can do at all. Outputs come back with their
quantization parameters, so int8 bytes do not have to be reverse-engineered into
numbers.

### Sweeps, for when the unit of work is not one model

A few hundred single-op models is a few hundred workflow steps otherwise, which is
the expensive part:

```sh
droidrunner-device test batch manifest.json --output sweep.json
```

One entry back per entry sent, in order. A failing row never ends the sweep — a
sweep is largely *made of* rejections, and each one is the data. `iterations: 0`
means load, delegate and allocate but do not time, for the rows that only ask
whether a graph was accepted. A row that also names an `outputDir` is run once
anyway, untimed: a file under `outputFiles` only ever holds what an invocation
produced.

That sweep has a workflow of its own: **Operator support matrix** builds one
model per operator and precision, runs every one on every driver the phone
exposes, and prints which operators were taken and which were not. A whole
network cannot answer that — one refused node pushes its entire partition back
to the CPU, so a fallback says a table is wrong somewhere without saying where.
Every model is also run with no device at all, so a model that is simply broken
is excluded rather than filed as an operator some driver refuses. See
[`docs/OPERATOR-MATRIX.md`](docs/OPERATOR-MATRIX.md) for what a cell claims, and
the rather longer list of what it does not.

### What another repository pins to

[`docs/RESULT-CONTRACT.md`](docs/RESULT-CONTRACT.md) — a `schema` on every response,
a `code` from a closed set when something fails, and wrapper exit statuses that
separate the cases a sweep must treat differently:

| exit | meaning |
| --- | --- |
| `0` | it ran |
| `1` | yours to fix — a model nothing can load, inputs that do not fit it, or an option value that cannot go in a request |
| `2` | the driver refused the graph — record it and carry on |
| `3` | no such device on this phone |
| `4` | the agent is unreachable — stop |
| `5` | the phone is busy and attempted nothing — wait and send the same request again |

The prose in `error` is for a person and gets reworded; the code is for a program
and does not.

A timed result also says **what the phone was doing while it was measured** —
thermal status, headroom, battery temperature, charging and screen at each end
of the loop, plus `p90Us`/`p99Us` and a blunt `conditions.stable`. A regression
gate that fails a build because the phone was warm gets muted inside a week, and
then the real regressions arrive unnoticed.

#### What that actually tells you

EfficientNet-Lite0, median of 30 runs (int8) and 20 (float32), same model and the
same harness on both phones:

| device | driver | int8 | float32 |
| --- | --- | --- | --- |
| Tensor G4 | `google-edgetpu` | **0.65 ms** | 16.7 ms |
| SM8650 | `qnn-htp` (Hexagon) | 1.22 ms | **2.78 ms** |
| MT6899 | `mtk-neuron_shim` | 2.12 ms | 7.29 ms |
| MT6899 | `mtk-mdla_shim` | 2.69 ms | *fell back to the CPU* |
| Tensor G4 | *NNAPI's own choice* | 5.65 ms | — |
| MT6899 | `mtk-dsp_shim` | *fell back to the CPU* | *fell back to the CPU* |
| SM8650 | `nnapi-reference` (CPU) | 113 ms | 39.8 ms |
| Tensor G4 | `nnapi-reference` (CPU) | 141 ms | 64.1 ms |
| MT6899 | `nnapi-reference` (CPU) | 257 ms | 106 ms |

Four things a spec sheet would not have told you:

- **The winner changes with the quantization, across vendors.** EdgeTPU takes int8;
  the Hexagon takes float32 by 2.6× over its nearest rival. Neither phone is "the
  fast one" — it depends on the model you ship.
- **Some of those cells are not measurements of the accelerator at all.** An earlier
  version of this table gave MediaTek's MDLA a float32 number. It never ran there:
  the driver refused the graph and the CPU picked it up. Every run now reports
  [who executed it](docs/RESULT-CONTRACT.md#executed--the-field-most-consumers-branch-on),
  and a fallback says so instead of arriving as a plausible number.
- **Quantizing can decide whether an accelerator is reachable at all**, not just how
  fast it is: MediaTek's MDLA takes int8 and refuses float32 outright.
- **Letting NNAPI choose costs most of the speedup**, and NNAPI cannot reach a
  Hexagon at all — a Snapdragon enumerates only its CPU, which is why that row needs
  the opt-in above.

This is the question a device pool exists to answer, and a virtual ARM64 runner
cannot answer it at all.

## Requirements

### Android device

- ARM64 (`arm64-v8a`)
- Android 9 / API 28 or later
- A few GB of free storage
- A stable network connection
- A charger and some form of cooling are recommended for long-running operation

32-bit ARM, x86 Android, Docker, KVM, and nested virtualization are not supported.

### Install

Releases are published to [GitHub Releases](https://github.com/m96-chan/DroidRunner/releases)
as `droidrunner-v<version>.apk` (arm64 only).

**With [Obtainium](https://github.com/ImranR98/Obtainium)** — recommended, since an
unattended runner should not wait for someone to notice a release:

1. Add app → paste `https://github.com/m96-chan/DroidRunner`
2. APK filter — `droidrunner-v.*\.apk`. Not optional: every release also carries
   the corresponding-source archive `droidrunner-v<version>-source.tar.gz`, and
   without the filter Obtainium has two assets to choose between

Obtainium then updates the app in place as new tags are published.

**By hand**: download the APK from the latest release and install it.

> [!NOTE]
> Updates install over the existing app only while the signing key stays the same.
> Reinstalling from a differently signed source — your own build, say — requires
> uninstalling first, which discards the runner registration and the stored GitHub
> credentials, so you would have to register the device again.

Google Play is not a distribution target: the app exists to execute code fetched from
outside the store, which runs into the Device & Network Abuse policy on dynamic code
execution.

F-Droid is not one either. Its promise is that everything running on your device was
built from source, and this app cannot honour it: on first setup it downloads a
~200MB Ubuntu rootfs and GitHub's prebuilt runner, and then executes whatever a
workflow contains. Building the APK from source would guarantee the least dangerous
part of what actually runs. Releases here, or Obtainium, serve the same people
without that mismatch.

## Build environment

- JDK 17
- Android SDK 35
- Android Studio (any version supporting AGP 9.4); Gradle comes from the wrapper

## Build

```bash
git clone <repository-url>
cd DroidRunner
ANDROID_NDK_ROOT=$ANDROID_HOME/ndk/<version> runtime/build-proot.sh
./gradlew assembleDebug
```

`build-proot.sh` cross-compiles proot with the NDK into `app/src/main/jniLibs/`
(required once — Android 10+ can only exec binaries shipped inside the APK).

Resulting APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

This repository also contains a GitHub Actions build definition.

### Publishing a release

Pushing a `v*` tag builds and publishes the APK. `versionName` and `versionCode` are
derived from the tag, so an update always outranks the version it replaces; a local
build without a tag reports `0.0.0-dev`.

The tag must be exactly `v<major>.<minor>.<patch>`. Anything else — an `-rc1` suffix,
say — does not match the regex the build reads, so `versionName` falls back to
`0.0.0-dev` and `versionCode` to 1: a release installed as a development build, which
can never be upgraded from. The workflow refuses such a tag before the keystore is
anywhere near the runner. It can also be dispatched by hand with a tag, and it builds
that tag's commit rather than whatever branch dispatched it. Publication refuses a tag
that already has a release rather than overwriting its APK — publish changed code under
a new version ([#252](https://github.com/m96-chan/DroidRunner/issues/252)). Each
release carries two assets: the APK and the corresponding-source archive
`droidrunner-v<version>-source.tar.gz`.

Releases must be signed with a stable key, and the build refuses to produce a tagged
release with the debug key. Create one keystore, keep it safe, and store it in the
repository secrets:

```bash
keytool -genkey -v -keystore release.jks -alias droidrunner \
    -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 release.jks   # → ANDROID_KEYSTORE_BASE64
```

Secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`,
`ANDROID_KEY_PASSWORD`. Losing the key means users have to uninstall and re-register
their devices to move to a new one.

## Setup

1. Install the DroidRunner APK on the device
2. Tap **Connect GitHub** on the setup screen — an 8-character code is shown (and
   copied to the clipboard); enter it at `github.com/login/device` and approve
3. If the DroidRunner GitHub App is not installed on any of your repositories, the app
   prompts you to install it — install it on the repository this runner should serve
4. Choose the **scope** — a single repository, or an organization the app is
   installed on — pick the target, and tap **Register** . The runtime bundle
   (~200MB) is discovered from the newest `runtime-*` GitHub Release and installed
   automatically

   > [!WARNING]
   > An organization runner accepts jobs from **every repository in the
   > organization** unless you place it in a [runner group](https://docs.github.com/en/actions/hosting-your-own-runners/managing-self-hosted-runners/managing-access-to-self-hosted-runners-using-groups)
   > with an allow-list. On a device that executes workflow code, that is a
   > materially wider trust boundary than repository scope — the repository
   > default exists for a reason.

   Changing the target later is possible: stop the runner, pick the new target,
   and the button offers **Re-register**.
5. Done — the runner starts automatically whenever the app launches
   (Start/Stop controls live in the dashboard's runner panel)

   **Stop** returns at once and the runner reads *stopping* until it is down. It
   takes up to about half a minute, nearly all of it waiting for the listener to
   hand its session back to GitHub — which is what saves the next start minutes
   of "a session for this runner already exists". Waiting it out is the point;
   the app no longer waits with you.

The app resolves the runtime from the repository named by the
`droidrunner.runtimeRepo` build property. That repository publishes app and
runtime releases to one list, so the list is read page by page until a
`runtime-*` release turns up: the bundle stays findable however many app
releases were published after it. A manual manifest URL override lives under
`advanced` for GitHub Enterprise Server or self-hosted bundles. Maintainers
publish new bundles with the **Runtime bundle** workflow (see `runtime/README.md`).

The runtime panel tells the three outcomes of that lookup apart: a release was
found, this repository publishes none, or GitHub could not be reached. Only the
last one is a bad minute rather than a configuration to change, and it is the
one that offers **Retry** — the others send you to `advanced`.

The repository picker lists every installation the app is on — all of them, not
just the first hundred — and up to 500 repositories per installation.

Sign-in uses the GitHub App device flow, so no client secret is embedded in the APK
and no PAT has to be created by hand. The user token is encrypted with the Android
Keystore and never enters the Linux environment; the controller exchanges it for a
short-lived registration token. The refresh token is stored the same way, and the
sign-in is renewed before it expires (and again if GitHub rejects a token anyway),
so an ephemeral device keeps re-registering without anyone opening the app. If a
renewal is refused, the device says so in a notification: that one does need a
person.

A manual fallback (`advanced: manual PAT setup`) accepts a fine-grained PAT with the
repository Administration read/write permission, for GitHub Enterprise Server or
builds without a GitHub App. The PAT typed there is the credential that registers,
whether or not a GitHub sign-in is also active — so it is also the way to reach a
repository the App is not installed on, with no need to disconnect first.

Leaving the repository the device is already in is a separate question, and is
answered separately: that PAT is scoped to the repository being *joined*, so
when the old one refuses it the stored sign-in is tried instead. If neither can
reach the old target the registration still goes ahead, and the status line
names the repository that still holds an entry for you to remove by hand. Like
**Re-register** above it, it waits for the runner to be stopped: registering
rewrites the identity files a running listener is holding open.

### GitHub App registration (for self-builders)

The device flow needs a GitHub App identity. Register one once (free, no server
required):

1. GitHub → Settings → Developer settings → **New GitHub App**
2. Repository permission **Administration: Read and write**; no webhook
3. Enable **Device flow**
4. Optional: opt out of user access token expiration (Optional features). The app
   now stores the refresh token and renews the sign-in before it lapses, so this is
   advice for a quieter setup rather than something the app depends on
5. Put the public identifiers into `gradle.properties`:

```properties
droidrunner.githubAppClientId=Iv1.xxxxxxxxxxxxxxxx
droidrunner.githubAppSlug=your-app-slug
```

Without these values the app hides the GitHub login and offers only the manual PAT
setup.

## Runtime bundle

The Linux environment is not embedded in the APK; it is downloaded during first-time
setup. This keeps the APK small and lets the rootfs and the official runner update
independently of the APK. No companion app is needed.

proot itself ships **inside the APK** as jniLibs and is executed from
`nativeLibraryDir`, because Android 10+ refuses to `exec()` binaries stored in app
data. The downloaded bundle is therefore data only:

```text
bundle/
├── rootfs/            Ubuntu ARM64 base + runner dependencies
│   ├── bin/
│   └── usr/
└── home/
    └── runner/        official Actions runner (linux-arm64)
        ├── config.sh
        ├── run.sh
        └── bin/Runner.Listener
```

The **Runtime bundle** CI workflow builds and publishes this to a GitHub Release
together with a matching manifest:

```json
{
  "version": "runner-2.337.0-ubuntu-24.04.3+runtime-0.1.0",
  "url": "https://github.com/OWNER/DroidRunner/releases/download/runtime-0.1.0/droidrunner-runtime-arm64.tar.gz",
  "sha256": "..."
}
```

The SHA-256 proves the archive matches the manifest. It says nothing about who wrote
the manifest — and whoever can replace a manifest can point devices at a rootfs of
their choosing, which is where CI jobs execute. So the manifest is signed too, and the
app verifies it against public keys compiled into the APK before anything is
downloaded.

Generate a signing key once, keep it safe, and put the private key in the repository
secret `RUNTIME_SIGNING_KEY`:

```bash
openssl ecparam -genkey -name prime256v1 -noout -out runtime-signing.pem
openssl ec -in runtime-signing.pem -pubout -outform DER | base64 -w0
```

Put that public key in `gradle.properties`:

```properties
droidrunner.runtimeSigningKeys=MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE...
```

Several keys can be trusted at once, comma-separated, so a key can be rotated: ship the
new one in a release, sign with either while both are trusted, then drop the old one.

A build with no key configured cannot verify anything and says so during install rather
than pretending otherwise; a build that *does* carry a key refuses an unsigned or
wrongly signed manifest.

## NPU Device Agent

A Linux process inside PRoot cannot call Android's NNAPI or vendor Java APIs directly.
NPU tests therefore cross this boundary:

```text
GitHub job
  └─ droidrunner-device CLI
      └─ 127.0.0.1 + job capability token
          └─ isolated Android Service
              └─ NNAPI / QNN / Neuron / ENN adapter
```

The design never loads arbitrary `.so` files into the controller. Approved adapters run
in an isolated service and accept only test requests with explicit models, inputs,
timeouts, and output destinations.

See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for the detailed design.

## Security

A self-hosted runner executes whatever code the workflow contains, on your device.

- Never auto-run pull requests from forks of public repositories
- Minimize repository and PAT permissions
- Do not casually combine `pull_request_target` with self-hosted runners
- Use devices wiped and dedicated to CI, not devices in personal use
- Keep secrets out of the runner work directory
- Enable ephemeral runners, which re-register and wipe the work directory after each job

PRoot is a compatibility layer, not a strong security boundary like Docker or a VM.

## Limitations

- Docker-based actions and service containers are not available
- PRoot's syscall translation adds overhead
- Android battery optimization and vendor task killers can interfere. The runner is
  restarted by a persisted `JobScheduler` watchdog if the system kills it, which was
  measured to bring a killed runner back within one 15-minute period on a Xiaomi
  2511FPC34G. **Some ROMs defeat every mechanism available to an app.** On a RedMagic 8
  (ZTE), a killed runner is never restarted: not by `START_STICKY`, not by an alarm, and
  not by the watchdog job with every constraint satisfied and half an hour to run in —
  with the app exempt from battery optimization, in the EXEMPTED standby bucket, not
  background-restricted and not dozing. The vendor's per-app power screen is behind a
  signature permission, so the app cannot even open it for you; it has to be granted by
  hand in the phone's own settings
  ([#184](https://github.com/m96-chan/DroidRunner/issues/184)).
  A watchdog tick writes a line only when it actually found the runner down, so
  `watchdog (job): the runner was not running` in the log means a real recovery
  and is worth counting ([#214](https://github.com/m96-chan/DroidRunner/issues/214))
- Start-on-boot resumes the runner once the device is **unlocked**, not when it boots:
  Android holds `BOOT_COMPLETED` back while the user is credential-locked, and the
  runtime bundle and the stored credentials sit in credential-encrypted storage that is
  unreadable until first unlock. A device dedicated to CI should therefore have no
  secure lock screen — otherwise a power cut takes CI down until someone picks the
  phone up. The dashboard reports how long a boot went unserved
  ([#41](https://github.com/m96-chan/DroidRunner/issues/41))
- **An organisation with more than 100 registered runners** is more than this app
  looks at. Reconciling this device's labels means finding its own runner by name,
  and that search reads a single page of 100 — so on a larger org the phone is not
  on the page, its labels reconcile against nothing, and it neither errors nor says
  so. Repository-scoped runners are unaffected, and so is every org below the
  threshold. Known and not fixed
  ([#230](https://github.com/m96-chan/DroidRunner/issues/230))
- **Per-core CPU usage is unavailable on many phones.** Android restricts
  `/proc/stat`, and where the app cannot read it no core can be measured: the
  dashboard marks each core with the clock it is running at (`~902MHz`) instead,
  and the average reads `--` rather than a load nobody measured
  ([#239](https://github.com/m96-chan/DroidRunner/issues/239)). Confirmed
  unreadable on a nubia NX769J running Android 16
- Android 12+ restricts how foreground services may be started
- Some actions do not support ARM64 or a Linux environment on Android
- The rootfs and build caches can consume significant storage

## Roadmap

- [x] Stabilize the runtime bootstrap on real devices, following GABE
- [x] Job admission control based on battery, thermal, and free storage, holding only
      once the phone is spending its own charge below the floor
      ([#185](https://github.com/m96-chan/DroidRunner/issues/185)) — a power cut no
      longer stops a charged device
- [x] Listener crash recovery with restart backoff, telling a crash apart from a
      stop the supervisor asked for
      ([#210](https://github.com/m96-chan/DroidRunner/issues/210)) — a hold no
      longer raises "not staying up" or delays the return by minutes
- [x] A stop that does not freeze the app for the twenty seconds it takes
      ([#209](https://github.com/m96-chan/DroidRunner/issues/209))
- [x] A supervisor that survives a transient error instead of ending the runner
      with a dashboard that reads exactly like the Stop button
      ([#211](https://github.com/m96-chan/DroidRunner/issues/211))
- [x] Restart the runner after the system itself kills the service
      ([#184](https://github.com/m96-chan/DroidRunner/issues/184)) — `START_STICKY`
      plus a deadline-bound watchdog job, because each was measured failing alone;
      some vendor ROMs defeat both, which the Limitations section names
- [x] Ephemeral runners with post-job cleanup
- [x] Organization-scoped runners (one device serving a whole organization)
- [x] Device Agent with per-job capability tokens
- [x] NNAPI capability probe and smoke test — run on every CI build against a real device
- [x] Run a caller-supplied model rather than the built-in benchmarks
- [x] Reach Qualcomm NPUs, which NNAPI cannot ([#82](https://github.com/m96-chan/DroidRunner/issues/82)) — 1.22ms against the CPU's 4.46ms
- [x] Run a caller-supplied model's own inputs and return its outputs ([#92](https://github.com/m96-chan/DroidRunner/issues/92))
- [x] Report which driver actually ran the graph, not which one was asked for ([#93](https://github.com/m96-chan/DroidRunner/issues/93))
- [x] A documented result contract and a composite action other repositories can use ([#95](https://github.com/m96-chan/DroidRunner/issues/95))
- [x] Run a manifest of models in one request ([#94](https://github.com/m96-chan/DroidRunner/issues/94))
- [ ] MediaTek Neuron — blocked: the public runtime takes `.dla` and nobody can produce one ([#83](https://github.com/m96-chan/DroidRunner/issues/83))
- [x] An operator support matrix measured on silicon rather than read off a datasheet ([#96](https://github.com/m96-chan/DroidRunner/issues/96)) — three MediaTek drivers disagree on one SoC
- [x] Say what state the device was in when a number was measured ([#98](https://github.com/m96-chan/DroidRunner/issues/98))
- [x] Compare a matrix against the last one, so a driver that stops taking an operator is a red build ([#126](https://github.com/m96-chan/DroidRunner/issues/126))
- [x] Fail the build when TFLite stops printing what the delegation report is parsed from ([#128](https://github.com/m96-chan/DroidRunner/issues/128))
- [x] Test the `droidrunner-device` wrapper every consumer goes through ([#125](https://github.com/m96-chan/DroidRunner/issues/125))
- [x] One command to put a build on every attached phone ([#127](https://github.com/m96-chan/DroidRunner/issues/127))
- [x] Reach the GPU, the one accelerator every phone has ([#140](https://github.com/m96-chan/DroidRunner/issues/140)) — 4.95 ms on an Adreno, and bit-exact f32
- [x] One shape for a failure, whichever layer produced it ([#138](https://github.com/m96-chan/DroidRunner/issues/138))
- [ ] Samsung Exynos — deprioritised: few devices, and those that exist are either
      flagship-priced or bargain oddities, so a test phone is hard to justify
- [ ] Qualcomm's older Hexagon DSP — parked: the published runtime covers exactly
      V66, and no Snapdragon 855-class device is on hand to verify it on
      ([#147](https://github.com/m96-chan/DroidRunner/issues/147))
- [x] Runtime manifest signature verification
- [x] Notification carrying the runner state, the hold reason, and alerts for what GitHub cannot see
- [x] Picture-in-picture window for watching a runner while using the phone
- [x] Report how long a reboot left the device unserved because it was locked ([#41](https://github.com/m96-chan/DroidRunner/issues/41))
- [x] Reinstall a missing runtime without re-registering, and never leave a device with none
- [x] Renew the GitHub sign-in instead of losing it when the token expires
- [x] Stop holding jobs for a condition that lasts one sample
- [x] Skip unreadable entries in GitHub responses rather than losing the whole list
- [x] Notify or auto-install when the runtime bundle is out of date ([#14](https://github.com/m96-chan/DroidRunner/issues/14))
- [x] Say why a delegate declined, not only who ran the graph
      ([#158](https://github.com/m96-chan/DroidRunner/issues/158)) — **answered, not
      built**: TFLite ships XNNPACK's per-node reasons and no NNAPI equivalent, so
      nothing here can know why an NNAPI driver refused, and the contract says so
      with the evidence
- [ ] Measure what crossing between two engines costs
      ([#159](https://github.com/m96-chan/DroidRunner/issues/159)) — the vocabulary
      is in, as an experiment; the measurement needs a phone whose NPU is an
      in-process delegate
- [ ] Android 9 — the declared floor since the first commit, and never once run on a
      device that old ([#146](https://github.com/m96-chan/DroidRunner/issues/146))
- [x] Fleet dashboard showing the state of multiple devices ([#7](https://github.com/m96-chan/DroidRunner/issues/7))
      — `tools/fleet.sh`, the read-only half: it joins GitHub's runner state with
      what the devices say about themselves, and needs no new infrastructure
- [x] Ship the corresponding source for the GPL binaries we distribute ([#116](https://github.com/m96-chan/DroidRunner/issues/116))

## Related projects

- [GitHub Actions Runner](https://github.com/actions/runner)
- [Godot Android Editor Build Environment (GABE)](https://github.com/godotengine/android-editor-buildenv-app)
- [PRoot](https://github.com/termux/proot)
- [UserLAnd](https://github.com/CypherpunkArmory/UserLAnd)

DroidRunner is heavily inspired by GABE, in particular its design of managing a PRoot
environment from an Android service.

## License

DroidRunner is released under the **GNU General Public License v2.0 only
(`GPL-2.0-only`)** — see [`LICENSE`](LICENSE).

The APK and the runtime bundle also carry third-party components under their
own licenses:

| Component | License | Corresponding source |
| --- | --- | --- |
| [PRoot](https://github.com/termux/proot) (`libproot.so`, loaders) | GPL-2.0 | source ships beside every release as `droidrunner-<tag>-source.tar.gz`; commit pinned in [`runtime/build-proot.sh`](runtime/build-proot.sh), patches in [`runtime/patches/`](runtime/patches) |
| [talloc](https://talloc.samba.org/) (statically linked into proot) | LGPL-3.0 | in the same archive, with the script to rebuild and relink |
| The runtime bundle's Ubuntu rootfs | GPL / LGPL / various | `PACKAGES.txt` and `SOURCE-OFFER.txt` inside the bundle name every package and version, and how to get its source |

The runtime bundle carries more: the [GitHub Actions Runner](https://github.com/actions/runner)
(MIT) and an Ubuntu rootfs whose packages keep their own licenses. If you distribute a
bundle, provide the corresponding sources, patches, build instructions, and copyright
notices along with it — `runtime/build-bundle.sh` pins exactly what goes in.

The app's About screen makes the same offer on the device: it names
`droidrunner-<tag>-source.tar.gz` for the release that build came from and
links to it, points at `PACKAGES.txt` and `SOURCE-OFFER.txt` for the rootfs,
and says plainly when a development build has no release behind it.
`tools/check-licence-tables-match.sh` fails the build if a component in this
table is missing from that screen.


## FM device compatibility test log

This section records FM's device-side observations separately from upstream project claims. Historical results are not treated as proof that the current device state is healthy. Do not repeat a test merely because it appears here; rerun it only when a new change or a changed environment makes a fresh result necessary.

### Recorded observations (26 November 2026)

| Check | Recorded result | Status |
| --- | --- | --- |
| PRoot Ubuntu environment | Ubuntu 24.04 ARM64 environment has been used on the FM test device | Previously observed |
| dpkg version | Earlier device output reported dpkg 1.22.6ubuntu6.1 | Historical; recheck only if version matters |
| dpkg audit / package state | A later session reported that dpkg was interrupted; `apt-get check` requested `dpkg --configure -a` | Known issue; not resolved |
| dpkg status backup | `dpkg --configure -a` failed while creating `/var/lib/dpkg/status-old` with `Permission denied` | Known blocker |
| Core command availability | In the earlier command lookup, `python3`, `pip3`, `ffmpeg`, and `espeak-ng` were not found in PATH | Historical observation |
| Hard-link creation | Hard-link creation had already been tested and was denied in this PRoot/filesystem environment | Previously tested; do not repeat without a specific reason |
| Latest permission/stat probe | UID/GID 0; `/var/lib/dpkg` mode 0700 root:root; `status` mode 0600 root:root; directory write check reported writable; root mount shown as F2FS read-write | Observed 26 Nov 2026 |
| Mount and SELinux context | No separate `/var/lib/dpkg` mount entry was found; both directory and status showed SELinux label `u:object_r:app_data_file:s0:c55,c258,c512,c768`; SELinux mode could not be queried | Observed; SELinux enforcement state unknown |
| Ordinary file create / rename | `touch /var/lib/dpkg/fm-write-test` exit 0; rename to `fm-rename-test` exit 0; test files removed; original `status` and `status-new` remained | PASS, 26 Nov 2026 |
| Current dpkg metadata | dpkg 1.22.6 (arm64); architecture `arm64`; `dpkg --audit` produced no reported audit entries; `status` 126334 bytes mode 0600; `status-new` 126334 bytes mode 0644; no `status-old` present | Observed 26 Nov 2026 |
| Backup-operation hypothesis | Ordinary create/rename work, while a previously recorded hard-link test was denied. This is consistent with dpkg's status backup requiring a hard-link operation, but the exact failing syscall has not been captured in this session | Strong hypothesis; not yet independently confirmed |

### Current diagnosis and safe next step

1. Ordinary directory write and same-directory rename both succeeded. Do not repeat those checks without a changed environment.
2. The earlier hard-link denial plus dpkg's backup behavior makes hard-link support the leading explanation for the `status-old` error; this remains a hypothesis until the exact operation is independently isolated.
3. Do not run `dpkg --configure -a`, package upgrades, package reinstalls, or modify/delete `status` / `status-new` while the cause remains unresolved.
4. Next investigation should inspect the PRoot invocation/runtime configuration and the prior hard-link test evidence. Any further test must be narrowly scoped, reversible, and avoid the dpkg database.
5. Record each new test with exact command, full output, device/runtime context, and date. Do not use GitHub Actions for these checks.

## FM verified APK reference (2 December 2026)

The following CI artifact is the verified signing-identity reference for the APK reported as installed on the FM test device. The certificate fingerprints were extracted from the APK's v2 signing block and compared with the fingerprints supplied from the installed app; both SHA-1 and SHA-256 match exactly.

| Field | Verified value |
| --- | --- |
| Repository | `fmmustaqeem/DroidRunner` |
| GitHub Actions run | [Run #19](https://github.com/fmmustaqeem/DroidRunner/actions/runs/45834625058) |
| Run ID | `45834625058` |
| Commit | `31a0518f5ec30bfac91cffa09b2b9c3a0725b1be` |
| Artifact name | `fmdroid` |
| Artifact ID | `15125760793` |
| APK filename | `app-debug.apk` |
| APK size | `31,506,481 bytes` |
| APK SHA-256 | `c852e420a44c294b0e0056784edc6b36bf6c95262ba483e53e3b54b88cf95fd6` |
| Artifact ZIP SHA-256 | `f3e024ba6124b64f790b5c4cb1791d1e42b24358b11771bb46c7e6f205788384` |
| Signing scheme | APK Signature Scheme v2 |
| Certificate subject / issuer | `C=US, O=Android, CN=Android Debug` |
| Certificate SHA-1 | `44:BD:DC:35:51:44:57:11:9C:B7:70:F7:9B:B2:C4:F7:32:14:F0:61` |
| Certificate SHA-256 | `88:5A:4C:40:22:E5:51:69:30:0D:D0:F1:7C:EA:F0:29:8A:5A:9B:4E:CC:91:0C:18:CE:05:FA:8F:82:8A:36:09` |

### What this verification proves

- The Run #19 APK's signing certificate matches the installed APK's supplied SHA-1 and SHA-256 certificate fingerprints.
- Run #19 is therefore the verified reference artifact for signing-identity comparisons.
- The APK file SHA-256 above identifies the downloaded Run #19 APK. It has **not** been compared with a SHA-256 computed directly from the APK file currently installed on the phone; byte-for-byte identity with the installed file is not claimed.
- A matching certificate establishes signing identity, not identical application contents, runtime contents, or device state.

### Safe update and runtime-preservation rules

1. Treat Run #19 as the known signing-certificate reference. Before considering any future APK installation, independently inspect the candidate APK and require its signing-certificate SHA-1 and SHA-256 to match this reference.
2. Do not uninstall DroidRunner, clear its app data, replace the installed APK, or install a candidate build without explicit user approval.
3. Preserve the existing app-private Ubuntu runtime, runner registration, and credentials. Uninstalling or clearing app data can remove app-private runtime data and registration state.
4. Do not assume a newly generated Android debug keystore will reproduce this certificate. The certificate alone does not contain the private signing key.
5. APK signature matching is a precondition for a safe in-place update, not proof that an update is otherwise compatible. Review versioning, runtime behavior, and device testing separately.
6. The existing release workflow expects `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. These secrets were not present when the release-signing inspection was attempted; no release signing key has been established by that check.

This section records verification evidence only. It does not authorize an APK install, runtime reinstall, runner re-registration, or any change to the device.

### PR #6 static compatibility review (2 December 2026)

PR [#6 — Enable PRoot hard-link emulation for Android package installs](https://github.com/fmmustaqeem/DroidRunner/pull/6) was reviewed against the exact PRoot source commit pinned by `runtime/build-proot.sh`:

- Pinned PRoot commit: `7266fb3e8516535682f5a9c8f3a7e70f6506eddb`.
- That source contains the `--link2symlink` option handler, which initializes the link2symlink extension. The option is therefore present in the PRoot revision this repository builds; it is not an option copied from an unrelated newer release.
- The extension source documents `PROOT_L2S_DIR` as an optional backing directory. If it is unset, the implementation places intermediate entries beside the guest file inside the guest rootfs; when configured, it uses the configured directory. The current DroidRunner invocation does not set `PROOT_L2S_DIR`.
- CI run [#21](https://github.com/fmmustaqeem/DroidRunner/actions/runs/46562532711) completed successfully. The build job compiled PRoot and completed `testDebugUnitTest assembleDebug`; the tools job also passed.
- The PR changes the PRoot argument list and adds a unit test asserting the option is present. Those checks establish build-time compatibility and argument construction, not successful hard-link emulation on the actual ZTE Android device.

**Status:** Static source compatibility and CI checks PASS. On-device runtime behavior NOT YET VERIFIED. Keep PR #6 open until a safe device test is designed and approved. Do not run dpkg repair, apt operations, hard-link probes, install a new APK, or alter the installed runtime as part of this review.

## FM Android APK inspection snapshot (2 December 2026)

This section records the Android package-inspection details transcribed from the user's nine screenshots of DroidRunner's installed-app inspection screen. These are screenshot-derived observations, not an independent live device query or a fresh APK manifest extraction.

### App information and installation paths

| Field | Screenshot observation |
| --- | --- |
| App / package | DroidRunner / `io.github.m96chan.droidrunner` |
| Main activity | `io.github.m96chan.droidrunner.MainActivity` |
| Date installed | 27 November 2026, 8:24 PM |
| Date updated | 27 November 2026, 8:24 PM |
| Installer | Package installer |
| Android user ID | `10569` |
| Primary ABI | `arm64-v8a` |
| App flags | `FLAG_DEBUGGABLE`, `FLAG_HARDWARE_ACCELERATED` |
| Hidden API enforcement | Enforce (dark-grey and black lists) |
| SELinux display | `default:targetSdkVersion=35:complete` |

**Paths shown by the inspector**

- Source directory: `/data/app/~~Ri_Ggp5e0F0DJHB_M7pOMQ==/io.github.m96chan.droidrunner-rMIbBktfWFZcxJ1WW-509w==`
- App data directory: `/data/user/0/io.github.m96chan.droidrunner`
- Device-protected data directory: `/data/user_de/0/io.github.m96chan.droidrunner`
- Native JNI library directory: `/data/app/~~Ri_Ggp5e0F0DJHB_M7pOMQ==/io.github.m96chan.droidrunner-rMIbBktfWFZcxJ1WW-509w==/lib/arm64`

### Providers

| Provider | Authority | Grant URI permissions | Class |
| --- | --- | --- | --- |
| File Provider | `io.github.m96chan.droidrunner.licences` | `true` | `androidx.core.content.FileProvider` |
| Initialization Provider | `io.github.m96chan.droidrunner.androidx-startup` | `false` | `androidx.startup.InitializationProvider` |

The screenshot showed no entries under the displayed path-permissions or patterns-allowed fields.

### Declared / referenced permissions shown

| Permission | Classification / protection shown |
| --- | --- |
| `android.permission.BIND_JOB_SERVICE` | EXTERNAL; signature |
| `android.permission.DUMP` | EXTERNAL; signature | privileged | development |
| `io.github.m96chan.droidrunner.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | INTERNAL; signature |

The inspector also displayed the external `android.permission.BIND_...` row associated with `android.permission.BIND_JOB_SERVICE`. The screenshot transcription does not preserve the full first-row label, so it is not expanded beyond the visible text here.

### Receivers

| Receiver | Permission shown | Component class |
| --- | --- | --- |
| Profile Install Receiver | `android.permission.DUMP` | `androidx.profileinstaller.ProfileInstallReceiver` |
| Boot Receiver | None required | `io.github.m96chan.droidrunner.runner.BootReceiver` |

### Services

| Service | Permission shown | Process / component |
| --- | --- | --- |
| QNN Service | None required | Process `io.github.m96chan.droidrunner:qnn`; `io.github.m96chan.droidrunner.qnn.QnnService` |
| Runner Service | None required | `io.github.m96chan.droidrunner.runner.RunnerService` |
| Watchdog Job Service | `android.permission.BIND_JOB_SERVICE` | `io.github.m96chan.droidrunner.runner.WatchdogJobService` |
| Floating Overlay Service | None required | `io.github.m96chan.droidrunner.ui.FloatingOverlayService` |

### Native libraries shown

The inspector identified the following packaged native libraries:

| Library | Reported size | ABI / type |
| --- | ---: | --- |
| `libandroidx.graphics.path.so` | 10.10 kB | 64-bit, AArch64, shared |
| `libnnapi_probe.so` | 20.82 kB | 64-bit, AArch64, shared |
| `libOpenCL.so` | 0 B | Shared-library entry |
| `libproot-loader.so` | 18.21 kB | 64-bit, AArch64, executable |
| `libproot-loader32.so` | 6.24 kB | 32-bit, ARM, executable |
| `libproot.so` | 251 kB | 64-bit, AArch64, shared |
| `libqnn_probe.so` | 10.80 kB | 64-bit, AArch64, shared |
| `libtensorflowlite_gpu_jni.so` | 2.03 MB | 64-bit, AArch64, shared |
| `libtensorflowlite_jni.so` | 3.55 MB | 64-bit, AArch64, shared |

The non-empty library paths shown use `lib/arm64-v8a/`. The `libOpenCL.so` row was shown as a zero-byte entry; this inspection alone does not establish that an OpenCL implementation is usable on the device.

### Interpretation and evidence limits

- The package inspector reports a debuggable, hardware-accelerated app using the ARM64 ABI, with target-SDK-related SELinux display text ending in `targetSdkVersion=35`.
- The listed components and libraries are what the screenshots displayed. They do not independently prove that each service starts successfully, that the boot receiver is permitted to run under every Android background restriction, or that QNN / NNAPI / GPU acceleration works.
- The screenshot's app source and data paths identify the installed package locations at the time of inspection. Do not delete or alter these directories manually.
- This inventory does not change the previously recorded APK signing-certificate comparison. It does not prove byte-for-byte identity between the installed APK and the Run #19 reference artifact.
- No app, runtime, runner registration, credential, or device setting was changed to collect this screenshot-derived inventory.

### PR #6 follow-up status check (2 December 2026)

A fresh read-only check of PR [#6](https://github.com/fmmustaqeem/DroidRunner/pull/6) and its current head commit was performed after the Android app-inspection inventory was added:

- Current PR state: **OPEN**, not merged; head branch `fix/proot-hardlink-emulation`.
- Current head commit: `597f981d0f4bee5315974405bf317f4eb292ed70`.
- GitHub Actions run [#21](https://github.com/fmmustaqeem/DroidRunner/actions/runs/46562532711) is attached to this head commit and completed with **SUCCESS**.
- Both workflow jobs completed successfully: `build` (including PRoot JNI build and `testDebugUnitTest assembleDebug`) and `tools` (all listed tool/unit checks).
- The current PR metadata reports `mergeable: false`. The available PR response does not provide a definitive explanation for that value; inspect the branch/base relationship and GitHub's merge-conflict details before any merge attempt.
- Diff review also noted that this PR removes a substantial set of explanatory comments from `RunnerCommand.kt` and `RunnerCommandTest.kt` (72 deletions versus 15 additions overall). Those deletions are not needed to add the PRoot option and should be considered for restoration to preserve the rationale behind the existing launch-argument tests.

**Decision:** Do not merge PR #6 yet. CI success confirms the code builds and the tests pass, but it does not prove the extension works on the installed Android runtime. No on-device probe, APK installation, runtime modification, dpkg repair, or package operation was performed during this follow-up. Keep the existing device/runtime untouched until the mergeability state and a safe, approved device-test plan are resolved.



---

## FM YouTube production runner role and continuity (3 December 2026)

This section documents how the FM-maintained DroidRunner fork may support the separate `mujtabawakil/youtube-shorts-automation` production repository. It does not merge the two repositories or change DroidRunner's general-purpose identity.

### Repository boundary

- DroidRunner repository: `fmmustaqeem/DroidRunner`.
- Production repository: `mujtabawakil/youtube-shorts-automation`.
- DroidRunner is the Android app / PRoot / self-hosted GitHub Actions runner. The production repository owns its scripts, story engine, voice/subtitle tools, FFmpeg renderer and YouTube workflow.
- Register this device only to the intended repository or organization scope. The production workflow must target the correct self-hosted runner labels and verify the expected runtime path before doing device-dependent work.
- Do not copy production code, credentials, generated media or repository-specific workflow configuration into DroidRunner merely to make the integration appear unified.

### Intended role in the production workflow

DroidRunner can provide real Android ARM64 execution for compatible jobs, including narrowly scoped diagnostics, Python/voice checks, rendering experiments and artifact generation where the device has sufficient storage, memory, dependencies and runtime support.

The production workflow remains responsible for:
1. research and source collection;
2. editorial strategy and original script generation;
3. local voice synthesis and language checks;
4. FFmpeg video assembly and subtitle rendering;
5. output validation and artifact packaging;
6. human approval and optional YouTube publishing.

The broader production roadmap includes Urdu/English subtitles, a human approval gate, optional upload and a proposed 06:00 schedule. These are not DroidRunner app features and must not be represented as already automated by this repository.

### Android runtime preservation and safety

- Preserve the installed app, app-private Ubuntu/PRoot runtime, runner registration and credentials during diagnosis.
- Do not uninstall DroidRunner, clear app data, replace the APK, re-register the runner, reinstall the runtime, or modify package state without explicit approval.
- Do not run `dpkg --configure -a`, APT repair/install/upgrade commands, or modify `/var/lib/dpkg/status` / `status-new` while the previously recorded dpkg hard-link/backup issue remains unresolved.
- Keep device diagnostics read-only unless a separate installation or mutation step is explicitly approved.
- A successful GitHub Actions build is not proof of on-device behavior. Record the exact device, Android version, runner labels, command, output and artifact for each device test.
- Do not run untrusted pull-request code on a personal/self-hosted device. Workflow code executes with the runner's device-level access.

### Recorded DroidRunner state and open work

- The README's verified APK reference remains Actions Run #19, artifact `fmdroid`, APK `app-debug.apk`, commit `31a0518f5ec30bfac91cffa09b2b9c3a0725b1be`. Its recorded signing-certificate fingerprints are a reference for comparison, not proof that a future APK has identical contents.
- PR #6, “Enable PRoot hard-link emulation for Android package installs”, remains OPEN and must not be treated as merged. Its CI build/unit checks passed in Actions Run #21, but on-device hard-link emulation is NOT VERIFIED. The recorded PR metadata reported `mergeable: false`; resolve mergeability and review the diff before considering a merge.
- The prior PRoot/dpkg investigation recorded ordinary file create/rename as successful and a hard-link denial as the leading explanation for dpkg's `status-old` failure. The exact failing syscall was not independently captured. Do not repeat broad package-manager repair attempts.
- The latest user-provided terminal evidence in this project history showed Ubuntu 24.04.3 ARM64 under DroidRunner, UID 0 in PRoot, and dpkg 1.22.6 (arm64). These facts are historical observations, not a guarantee of the current live device state.
- Earlier package-inspector screenshots documented the app package, Android components and ARM64 native libraries. They do not prove that every service or accelerator is operational.
- The user has also reported using a realme RMX3197 Android 11 device. Confirm which physical device is currently registered before routing a workflow; do not assume the older ZTE runner and the realme device are interchangeable.

### Integration acceptance checklist

Before a production job is routed to DroidRunner:
- [ ] Confirm the intended repository registration and online runner labels.
- [ ] Confirm the app and existing runtime are still present; do not reinstall as a preflight shortcut.
- [ ] Confirm the workflow's expected runtime path and Python executable/shared-library paths.
- [ ] Check available storage and memory before rendering or model work.
- [ ] Run read-only diagnostics first and upload their report as an artifact.
- [ ] Test one small, non-destructive voice/render task before a larger workload.
- [ ] Keep generated output and logs as artifacts; do not commit large video files or voice models.
- [ ] Require human approval before any YouTube upload or public release.

**Status language:** “CI passed” means the named GitHub Actions checks passed; “device verified” requires a real on-device execution; “runtime preserved” requires checking the installed app/runtime without modifying it; and “integrated” requires an end-to-end job that actually used this runner.


### 2026-12-03 cross-repository evidence — dpkg failure boundary

The YouTube production repository's historical Android dependency-install run [#46561619400](https://github.com/mujtabawakil/youtube-shorts-automation/actions/runs/46561619400), job [142350233112](https://github.com/mujtabawakil/youtube-shorts-automation/actions/runs/46561619400/job/142350233112), was reviewed from its full job log:

- Runner: `android-Z2352N-c17207`, ARM64, UID 0 inside PRoot.
- Python 3.11.18 was available; reported home filesystem free space was approximately 92 GB at the time.
- The job stopped at `dpkg --configure -a` with `status-old: Permission denied`, exit code 2.
- Due to `set -e`, it did not reach APT update or install Fontconfig, Noto fonts, FFmpeg, or Argos. Do not report those dependencies as installed by this run.
- This reinforces the need to validate PR #6's `--link2symlink` change on a device before attempting package-manager recovery. CI alone is not device verification.

No phone, APK, runtime, dpkg database, or package state was changed during this log review.


## FM integration and APK verification checkpoint (2026-12-03)

### PR #6: PRoot hard-link emulation

[PR #6](https://github.com/fmmustaqeem/DroidRunner/pull/6) adds PRoot's `--link2symlink` option to the guest launch command and a unit test that checks the option is present. The change is intended to work around Android app-private filesystem hard-link behavior encountered by `dpkg`.

- CI build/test run: [#46786307095](https://github.com/fmmustaqeem/DroidRunner/actions/runs/46786307095).
- A PR #6 debug APK artifact was produced and inspected on 2026-12-03.
- The APK contains ARM64 PRoot/loader native libraries and the `droidrunner-device` asset.
- The APK does **not** contain the Ubuntu rootfs or the complete GitHub Actions runner. Those remain in the separately downloaded, signed runtime bundle, installed during first setup.
- Archive SHA-256 for the inspected PR #6 APK: `e9ac0d094ba3f7a746aea21ba8c24647ab164b72cc6efa101026a48fe5bbb29e`.

**Verification boundary:** CI proves the build and unit-level command construction; it does not prove that the target phone's filesystem accepts the emulated hard-link operation or that `dpkg --configure -a` succeeds. Do not run package repair/install as a workaround until the PR #6 APK is tested on the intended device with a non-destructive filesystem probe and the result is recorded.

### Main-branch documentation builds

The README-only commits triggered two Android workflows:

- [Run #47090951139](https://github.com/fmmustaqeem/DroidRunner/actions/runs/47090951139) — completed successfully.
- [Run #47091277474](https://github.com/fmmustaqeem/DroidRunner/actions/runs/47091277474) — completed successfully.

Both produced debug APK artifacts. These are development artifacts, not stable signed releases. They must not be installed over an existing app unless package identity, signing certificate, version code, and runtime/data preservation have been checked.

### Updatable APK and runtime preservation

- The app package is `io.github.m96chan.droidrunner`.
- Published upgrades must use the same stable release-signing key and a higher version code.
- A debug-signed APK is not a substitute for the stable release-signed APK.
- The Ubuntu rootfs and Actions runner are a separately signed, hash-verified runtime bundle; the APK contains the PRoot executables needed to start it.
- Keep the previous runtime active until a new bundle has passed signature, digest, extraction, and startup checks. A failed install must leave the previous runtime available.

### FM Computer / MCP boundary

DroidRunner remains a general Android execution host. It is not the AI control plane and does not itself implement MCP. FM Computer owns AI/RAG and the future MCP gateway; FM Home owns approvals and orchestration. Only scoped, approved jobs should be dispatched to a specifically registered DroidRunner repository. Do not expose a personal self-hosted runner to untrusted pull-request code.

---

## FM DroidRunner Terminal missing / runtime installed checkpoint (2026-12-06)

This checkpoint records the user's latest on-device report and the current troubleshooting boundary. It is an evidence log, not a claim that the Terminal has been restored or that the runner is healthy.

### User-confirmed state

- On 2026-12-06, the user confirmed that the separately delivered DroidRunner runtime has now installed successfully.
- After that installation, the user confirmed that the Terminal is still missing from the app. Runtime installation therefore must not be described as Terminal restoration.
- The Terminal is a required part of the FM-maintained app experience. The current task is to restore the Terminal UI and its existing functionality, not to replace it with the Jobs/diagnostics dashboard.
- No new APK has been confirmed installed as part of this checkpoint. Do not infer that the latest installed APK, source branch, or build artifact are identical.

### Device information transcribed from the 2026-12-06 screenshot

| Field | Screenshot observation |
| --- | --- |
| Device | ZTE Z2352N |
| Android / API | Android API 33 |
| Architecture | ARM64 |
| SoC | Spreadtrum / Unisoc T820 (UMS9620 family text was visible) |
| Memory | 4.4 GB / 7.3 GB used |
| App/device storage display | 138 GB / 230 GB used |
| Screen shown | DroidRunner Jobs / device diagnostics |
| Terminal | Not visible in the shown app screen |
| Runner | Startup failure was displayed after boot; the message indicated that the device was not fit and the runner could not start |

These values are transcribed from the user's screenshot, not from a fresh device query. The screenshot does not establish the exact reason the device was marked unfit, nor does it prove that the Terminal code was removed from the installed APK. The missing UI and the runner startup failure must be diagnosed as separate symptoms until evidence connects them.

### Repository investigation notes — last reported state on 2026-12-06

A prior repository review reported the following; refresh these refs before merging or building because branch and PR state can change:

- The reviewed `main` source at commit `e1a4042` did not contain the expected FM Terminal UI.
- The earlier Terminal implementation was reported on branch `feat/fmdroid-terminal-ui-2026-11-10`.
- PRs #2 and #3 were reported as unmerged at the time of that review.
- Actions Run #19 (artifact `fmdroid`, APK `app-debug.apk`, source commit `31a0518f5ec30bfac91cffa09b2b9c3a0725b1be`) is the previously documented signing-certificate reference. Its successful build does not prove that the currently installed APK contains the Terminal or that it was installed on this device.
- A later README checkpoint records that Run #19's certificate fingerprints matched the installed APK fingerprints supplied for comparison. This is a signing-identity comparison only; it is not proof of byte-for-byte APK identity or feature completeness.

### Required Terminal behavior to preserve and restore

The restoration must retain the established Terminal experience and must not remove or silently redesign these capabilities:

- Terminal screen and terminal output view.
- Ubuntu / PRoot shell access using the installed runtime.
- Start Shell and Stop Shell controls.
- Command input and usable terminal output.
- Copy and Paste actions.
- Clear terminal output action.
- Existing font-size controls / terminal readability controls.
- Existing dashboard and Jobs/device diagnostics screens; restoring Terminal must not remove these.
- Runtime, app-private Ubuntu data, runner registration and credentials must remain intact.

Do not substitute a screenshot, placeholder panel, web terminal mock-up, or dashboard-only screen for a working shell connected to the installed runtime.

### Runtime and data status

- **Runtime installation:** USER-CONFIRMED SUCCESS on 2026-12-06.
- **Terminal UI:** STILL MISSING after runtime installation, user-confirmed.
- **Ubuntu shell launch:** NOT VERIFIED in this checkpoint.
- **Runner startup / listening:** NOT VERIFIED; the screenshot displayed a device-unfit startup failure.
- **Existing Ubuntu data and runner registration:** PRESERVATION REQUIRED; their current contents and integrity have not been independently checked in this checkpoint.
- **New APK installation / upgrade:** NOT CONFIRMED by this checkpoint.

Do not reinstall the runtime merely to address a missing UI. Do not uninstall the app, clear app data, delete app-private directories, re-register the runner, or replace the installed APK as a diagnostic shortcut. Preserve the installed runtime and user data.

### Next engineering steps and acceptance criteria

1. Read the current `main` branch, Terminal feature branch, and PR #2 / #3 diffs. Identify the exact source changes that provide the last known working Terminal.
2. Restore the Terminal implementation to the intended app navigation while preserving the Jobs/dashboard screens and current runtime integration.
3. Inspect the runtime-to-shell launch path and the runner's device-unfit reason independently. Do not assume fixing the Terminal UI will also fix runner startup.
4. Add or update tests for Terminal navigation, shell start/stop state, command input/output wiring, and the Copy/Paste/Clear/font controls where the existing architecture permits.
5. Build a candidate APK with a higher version code. Before any installation, verify package identity, signing-certificate continuity, release signing, and upgrade compatibility. A debug-signed APK is not an acceptable substitute for the required upgradable signed APK.
6. Install only after the candidate passes the signing/version checks and the user-approved preservation plan. Do not uninstall or clear data.
7. Verify on the ZTE Z2352N that the Terminal opens, starts the existing Ubuntu shell, accepts a harmless command, displays its output, and that Stop Shell and the existing controls work.
8. Separately verify the runner's startup/online state and record the actual device-fit reason if it remains blocked.

### Completion checklist

- [ ] Terminal navigation is present in the APK.
- [ ] Terminal is connected to the already-installed Ubuntu / PRoot runtime.
- [ ] Start Shell and Stop Shell work.
- [ ] Command input and output work.
- [ ] Copy, Paste, Clear and font controls work.
- [ ] Jobs/dashboard and diagnostics remain available.
- [ ] Existing app-private Ubuntu data, credentials and runner registration are preserved.
- [ ] Candidate APK has a higher version code and the correct stable signing identity.
- [ ] In-place upgrade is verified without uninstalling or clearing app data.
- [ ] Runner startup status is tested and reported separately from Terminal UI status.

**Current overall status (2026-12-06):** Runtime installation confirmed; Terminal still missing; runner startup failure observed in the screenshot; Terminal restoration and on-device verification remain OPEN. No completion claim should be made until the checklist is tested on the device.


## FM DroidRunner runner diagnostics — 2026-12-06 (09:22:42Z)

### Latest device and app report

- App: `DroidRunner 0.1.0 (1000)`
- Device: `ZTE Z2352N`
- Android: API 33
- SoC: Spreadtrum T820 / UMS9620_2h10 / Unisoc T820
- Labels: `android android-api-33 arm64 soc-spreadtrum-t820-ums9620-2h10-unisoc-t820`
- Runtime: `runner-2.337.0-ubuntu-24.04.3+runtime-0.3.0`
- PRoot: `7266fb3e8516`

### What the latest runner log proves

- GitHub authentication succeeded: `Connected to GitHub`.
- Runner registration succeeded: `Runner successfully added`.
- Runner settings were saved.
- Listener started at `2026-12-06T03:47:44Z`.
- The runner reached `Listening for Jobs` at `03:48:13Z`.
- Automatic update to runner `2.338.2` failed after three download attempts for the ARM64 runner package.
- A later connection attempt to `broker.actions.githubusercontent.com:443` reported `Resource temporarily unavailable`; the log then recorded `Connected to GitHub` again.

### Accurate status interpretation

The latest supplied log confirms that the self-hosted runner authenticated, registered, started its listener, and reached the job-listening state. It later reconnected after a transient broker connection error. This is stronger evidence than the earlier startup-failure screenshot and should be treated as the later diagnostic state.

The log does **not** prove that a GitHub Actions job was actually accepted or completed, nor does it prove the runner is still online now. The failed automatic update is a separate issue; it does not establish the cause of the missing Terminal interface.

### Terminal status — unchanged

- User-confirmed: Runtime installation completed.
- User-confirmed: Terminal interface is still missing from the app.
- Terminal shell launch and interactive command execution remain unverified.
- Restoring Terminal must not remove or regress Jobs/dashboard functionality.
- Do not uninstall the app, clear app data, reinstall Runtime, re-register the runner, or replace the installed APK as part of diagnosis.

### Remaining verification checklist

- [ ] Restore the Terminal UI without removing existing Jobs/dashboard screens.
- [ ] Verify that Terminal launches the installed Ubuntu/PRoot environment.
- [ ] Verify command input, output, and basic interactive shell operation.
- [ ] Verify runner online status from GitHub and execute a harmless test job.
- [ ] Investigate the runner auto-update download failure only if it persists; do not treat it as the cause of Terminal being absent.



## Safe Terminal restoration work (2026-12-06)

A separate integration branch, `fix/restore-terminal-safe-2026-12-06`, was created from the current `main` after PR #7 had merged. Draft PR #8 contains the first integration pass: https://github.com/fmmustaqeem/DroidRunner/pull/8

### Source changes in the draft

- Restore `TerminalScreen.kt` using the existing app-private Ubuntu/PRoot shell implementation.
- Add a Terminal entry from the Dashboard and a dedicated Terminal screen route in `MainActivity`.
- Keep Terminal execution in its own Process; it does not start, stop, or own `RunnerService`.
- Keep the existing Picture-in-Picture implementation. The old PR #2 also replaced PiP with a floating overlay; that unrelated behavior was deliberately excluded.
- Apply the existing fixed 10sp terminal text/input preference; remove font resize controls.
- Retain output selection/copy, paste, clear-screen, light/dark display, saved output history, and a Start Shell control after Stop or a failed start.
- Preserve the existing Dashboard and runner controls.

### Validation and limits

- Draft PR #8 is open; it has not been merged.
- The PR now reports `mergeable: true`; this only means GitHub currently sees no merge conflict, not that CI or device validation has passed.
- GitHub Actions Android workflow run #67 (`47633552700`) has been queued for the PR head. Android compilation/unit tests are **pending**, not yet verified.
- The implementation is a line-oriented Bash shell, not a full PTY terminal. Full-screen TUI/curses apps, job control, raw Ctrl-C and terminal resizing are not claimed.
- No APK has been released or installed. No phone runtime, app data, credentials, or runner registration was changed.

### Next checks

1. Review the three-file diff and confirm the PR head is current.
2. Obtain a successful Android CI build and unit-test result.
3. Only after CI review, prepare a signed, upgradable APK; do not replace the installed app or touch its data/runtime without the separate device-validation step.
4. On the ZTE Z2352N, verify Terminal opens, starts the Ubuntu shell, accepts commands, shows output, and Start/Stop works without affecting the GitHub Runner.


## Terminal restoration CI update — 2026-12-06 (12:21Z)

### Latest build result

- PR: #8 — https://github.com/fmmustaqeem/DroidRunner/pull/8
- Branch: `fix/restore-terminal-safe-2026-12-06`
- Tested head commit: `4c97be0eb80268ef59031109c6c47e016535bf1f`
- Android workflow run: #69 / `47648444239`
- Result: **SUCCESS** — both `tools` and `build` jobs completed successfully.
- The initial compile failure on the preceding commit was `Unresolved reference 'TerminalScreen'` in `MainActivity.kt`. The missing `io.github.m96chan.droidrunner.ui.TerminalScreen` import was added in commit `4c97be0`.
- Successful steps include ARM64 bundled-runtime fetch/verification, PRoot native library build, `testDebugUnitTest assembleDebug`, APK bundled-runtime assertion, TFLite wording check, executed-everywhere check, and artifact upload.

### CI artifact — not a release APK

- Artifact: `app-debug` (GitHub Actions artifact ID `15986754715`).
- Artifact size: 219,677,611 bytes.
- This is the workflow's **debug build artifact for CI validation only**. It is not the user's requested stable-key signed, upgradable release APK. Do not install it as an update and do not present it as a release.
- CI success proves the source compiles, unit-test task succeeds, and the workflow's bundled-runtime assertion passes. It does not prove Terminal behavior on the ZTE phone.

### Remaining release and device gates

- PR #8 remains open and Draft; it has not been merged.
- No APK has been installed on the phone. Existing app data, Ubuntu runtime, credentials and runner registration remain untouched.
- A stable release signing identity/keystore must be verified before generating a user-installable APK. Never substitute a debug signing key.
- Confirm the release versionCode is greater than the installed app's versionCode before any in-place upgrade.
- After those checks, test Terminal on the ZTE Z2352N: launch shell, run a harmless command, verify output, Stop/Start Shell, and confirm RunnerService remains independent.


## Terminal restoration CI update — 2026-12-06 (12:25Z)

### Latest PR-head validation

- PR: #8 — https://github.com/fmmustaqeem/DroidRunner/pull/8
- Branch: `fix/restore-terminal-safe-2026-12-06`
- Current tested head: `05ab6e28af2a3cef8790a65b78cb56b68d1c7875`
- Android workflow run: #70 / `47648902195`
- Result: **SUCCESS** on the current PR head.
- Both `tools` and `build` jobs completed successfully.
- The build completed `testDebugUnitTest assembleDebug`, ARM64 runtime fetch/verification, PRoot native build, bundled-runtime APK assertion, TFLite wording check, executed-everywhere check, and artifact upload.
- The tools job also completed the operator-matrix, runtime CLI, licence-table, action-pin, fleet-roll, workflow-run-block, and release-workflow tests.

### Artifact boundary

- Artifact: `app-debug`, ID `15987735707`, approximately 219.7 MB.
- SHA-256 digest reported by GitHub: `0843187609ad01df42174d12e08d54d378b5087fe63212996f44eadbec7141fb`.
- This remains a **debug CI artifact**, not a stable-key signed release APK. Do not install it as an update.

### Current release and device gates

- PR #8 is still Draft, Open, mergeable, and not merged.
- Release workflow source requires the configured release keystore and checks its certificate SHA-256 against `CERTIFICATE_SHA_256`; the secret values themselves are not readable through this repository review.
- Installed app was previously reported as `0.1.0 (1000)`; a `v0.1.1` release would produce versionCode 1001 under the current version formula, subject to confirming the installed version again before upgrade.
- No release tag was created, no release was published, and no APK was installed on the phone.
- No app data, runtime, credentials, or runner registration were modified.
- Device verification of Terminal shell launch, command input/output, Stop/Start, and RunnerService independence remains pending on the ZTE Z2352N.


## Terminal restoration CI update — 2026-12-06 (12:33Z)

### Latest PR-head validation

- PR: #8 — https://github.com/fmmustaqeem/DroidRunner/pull/8
- Branch: `fix/restore-terminal-safe-2026-12-06`
- Tested head: `2764211c74f22ba833144e47ff6ea48e49008972`
- Android workflow run: #71 / `47649584044`
- Result: **SUCCESS** — both `tools` and `build` jobs completed successfully.
- Android unit-test/build task, ARM64 runtime fetch and verification, PRoot native library build, bundled-runtime APK assertion, TFLite wording check, executed-everywhere check, and artifact upload all completed successfully.
- The tools job passed operator-matrix, runtime CLI, licence-table, action-pin, fleet-roll, workflow-run-block, and app-release workflow tests.

### CI artifact — debug only

- Artifact: `app-debug`, ID `15987936424`.
- Size: 219,677,598 bytes.
- GitHub-reported SHA-256: `c9b488e69c38b9eb54fe1f732202a04e9528b72230edbd4beed1cbbdd0d7fd8a`.
- This is a **debug CI artifact**, not the stable-key signed, upgradable release APK. Do not install it as an update.

### Remaining gates

- PR #8 remains Draft, Open, mergeable, and not merged.
- No release tag was created, no release was published, and no APK was installed.
- Actual release secret values/status cannot be read through this review; stable signing identity must be verified by the release workflow before a release build is accepted.
- Reconfirm the installed app versionCode and release certificate before any in-place upgrade. Never use a debug-signed APK.
- Device verification remains pending on the ZTE Z2352N: open Terminal, launch the existing Ubuntu shell, run a harmless command, verify output, Stop/Start, and confirm RunnerService remains independent.
- No app data, installed runtime, credentials, or runner registration were modified during this CI review.


## Signed Release APK artifact workflow — 2026-12-06

- Added `.github/workflows/app-release-artifact.yml` on the Terminal restoration branch.
- It is a manual `workflow_dispatch` workflow: choose a source ref and semantic version (default `0.1.1`).
- It requires the configured release keystore and its passwords, builds `testDebugUnitTest assembleRelease`, verifies the APK signature, records the signing certificate and APK SHA-256, and uploads the APK as a 30-day GitHub Actions artifact.
- It does **not** publish a GitHub Release or create a tag.
- Per the user's instruction, it does not require the new signing certificate to match the previously installed app. A different signing key means Android will not accept it as an in-place update; install is a separate decision.
- The workflow must first be present on the default branch before GitHub exposes its manual dispatch control. PR #8 is still Draft and has not been merged, so no signed Release APK has been built yet.
- The workflow uses the same authenticated runtime-bundle verification steps as the existing Android CI before building, so the APK retains the bundled ARM64 Ubuntu runtime.

## FM Runner Manager replacement project — 9 December 2026

FM is developing a separate Android application, **FM Runner Manager** ([fmmustaqeem/Runner_Manager](https://github.com/fmmustaqeem/Runner_Manager)), with the long-term goal of becoming an independent replacement for DroidRunner. DroidRunner remains a separate project and is used as a technical reference and field-test environment; this does not imply that the two apps are currently interchangeable.

### What the FM field experiment established

- On the FM ZTE Z2352N (Android 13 / API 33, Unisoc T820, ARM64), DroidRunner was observed with an Ubuntu 24.04 ARM64 PRoot runtime and the official GitHub Actions runner.
- A supplied device log previously reached `Connected to GitHub` and `Listening for Jobs`.
- The available evidence does **not** yet demonstrate a completed GitHub Actions job on that device.
- Historical package-manager and filesystem limitations recorded above remain relevant compatibility evidence; do not treat them as resolved without a fresh, targeted test.

### FM replacement roadmap (implemented in the separate FM repository)

1. Preserve DroidRunner as a reference installation while FM Runner Manager is incomplete.
2. Reproduce the required ARM64 runtime bootstrap with version-pinned, integrity-verified components.
3. Implement an FM-owned runtime supervisor and a single-listener state machine with duplicate-session prevention.
4. Implement secure GitHub registration, isolated credentials/configuration, and explicit re-registration.
5. Implement job lifecycle handling: listener, execution, logs, cancellation, and result reporting.
6. Connect Android foreground-service lifecycle, restart/recovery, boot behavior, and resource-policy enforcement.
7. Verify harmless end-to-end Actions jobs on the ZTE device.
8. Prove in-place APK and runtime upgrades preserve app data, registration, credentials, and workspaces.
9. Demonstrate that FM Runner Manager can perform the full workflow with DroidRunner absent from the execution path.

### Compatibility and reuse rules

- Inspect the relevant source and licence before copying or adapting any DroidRunner component. Preserve required notices and source offers.
- Do not assume every GitHub Action, Docker action, service container, or Linux binary works under Android/PRoot.
- Do not uninstall DroidRunner, clear its data, or replace its installed APK merely because FM Runner Manager is being developed.
- Mark every FM milestone as planned, partial, or verified against a real-device acceptance test. A runner reaching `Listening for Jobs` is not proof of a completed job.

The FM replacement plan is maintained in [FM Runner Manager README](https://github.com/fmmustaqeem/Runner_Manager#fm-runner-direction--updated-2026-12-09).


## FM progress log — 15–17 December 2026

This section records FM-fork work and evidence; it does not change upstream DroidRunner status or claim an upstream release.

### Completed and CI-verified

- **PR #17 — PRoot process isolation:** draft PR [#17](https://github.com/fmmustaqeem/DroidRunner/pull/17), branch `fix/fm-home-proot-process-isolation`. The listener process scan is constrained to the GitHub Runner guest command so an independent FM Home Python PRoot sidecar is not selected for listener cleanup. Regression coverage includes two PRoot roots and verifies that only the runner PID is selected. CI run [#50068227955](https://github.com/fmmustaqeem/DroidRunner/actions/runs/50068227955) passed after correcting the test fixture.
- **PR #18 — bundled Python:** draft PR [#18](https://github.com/fmmustaqeem/DroidRunner/pull/18), branch `feat/bundled-python-runtime`. The ARM64 runtime build installs Python 3 and verifies imports inside the built rootfs. Runtime bundle workflow [#50075373683](https://github.com/fmmustaqeem/DroidRunner/actions/runs/50075373683) passed; the Android workflow [#50075373857](https://github.com/fmmustaqeem/DroidRunner/actions/runs/50075373857) passed unit tests, debug APK assembly, runtime verification, and tools checks. The uploaded debug APK is a CI artifact, not a published release or installed update.
- **PR #20 — private FM Home source provisioning design:** draft documentation-only PR [#20](https://github.com/fmmustaqeem/DroidRunner/pull/20). It specifies least-privilege repository access, signed immutable source archives, signature/hash/size validation, safe extraction, atomic activation and rollback. It does not add credentials, start a service, or activate a sidecar.

### Terminal persistence — investigation, not yet fixed

Source review of `TerminalScreen.kt` and `MainActivity.kt` found that the shell process is owned by a Compose `DisposableEffect`; disposal calls `session.stop()`. Navigating away from Terminal changes the screen state and removes that composable. Therefore the current implementation does not provide a service-owned shell session that survives screen disposal. App-process death is also not covered by a persistence mechanism for the interactive shell. This is a confirmed source-level lifecycle gap, not a device-reproduced fix.

**Required next work:** introduce an additive, service-owned terminal-session lifecycle and reconnectable UI, preserve the existing terminal controls/history, and add lifecycle regression tests before changing behavior. Do not remove existing buttons, commands, or options. The foreground runner service must remain isolated from terminal stop/restart operations.

### Security and release boundaries

- FM Home's private source is not bundled into the public DroidRunner runtime; authenticated provisioning remains a design, not a working integration.
- The visible GitHub Connector permission to `fm-home` is not proof of the Android app's GitHub App permission. Android app access remains **NOT VERIFIED**.
- PRs #17, #18 and #20 are drafts and unmerged. No APK from these changes is recorded as installed on the ZTE device.
- No token, private key, or secret is documented here.


### Terminal lifecycle source audit — 17 December 2026 (follow-up)

The source-level cause was confirmed in the current `main` implementation:

- `MainActivity` renders `TerminalScreen` only while `showTerminal == true`; Dashboard navigation sets it to false, removing the terminal composable from the composition.
- `TerminalScreen` owns `TerminalSession` through `remember(runtime, sessionGeneration)` and starts/stops it in `DisposableEffect(session)`.
- The `DisposableEffect` cleanup calls `session.stop()`, which closes the shell writer and destroys the PRoot process. Therefore navigating away intentionally terminates the interactive shell; persisted transcript history is not the same as a persistent live session.
- `RunnerService` already owns the GitHub Actions listener and its lifecycle. The terminal must not share or interfere with that listener process, stop action, or PRoot cleanup.

**Implementation direction (not yet implemented):** move terminal process ownership into a dedicated, app-private service/session controller that is independent of the Dashboard composable and GitHub Actions listener. The UI should attach/detach as a client, reconnect to the same session, and preserve existing command input, output history, copy/paste, clear-screen, theme, and Start/Stop controls. Background execution must use Android-compliant foreground-service behavior and a visible notification where required. Service death must be reported as a session interruption, not falsely represented as a live shell.

**Required regression gates before enabling the change:** navigate Dashboard ↔ Terminal repeatedly without losing the shell; switch apps and return; rotate/recreate Activity; verify service/session reconnection; explicitly Stop Shell and verify only the terminal process ends; verify RunnerService listener remains alive; retain history and all existing controls; verify service shutdown and notification behavior; run unit tests and ARM64 device acceptance tests. App force-stop/process death cannot be promised as survivable and must be documented as a session interruption unless device evidence proves otherwise.

This audit is based on source inspection, not a new physical-device reproduction. No terminal lifecycle code has been changed by this documentation update.


Detailed additive implementation and acceptance plan: [`docs/FM-TERMINAL-SESSION-PERSISTENCE.md`](docs/FM-TERMINAL-SESSION-PERSISTENCE.md). This is a design document only; terminal session persistence is not implemented or device-verified yet.


### Terminal platform integration audit — 17 December 2026 (follow-up)

- Inspected the current manifest and runner notification/service implementation. Existing permissions include FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS, and WAKE_LOCK. The existing RunnerService is a separate specialUse foreground service for GitHub Actions work; it must not be reused as the terminal owner.
- The terminal migration must register its own non-exported service, use its own notification channel/ID and accurately declared foreground-service subtype if specialUse is selected. Existing runner declarations do not automatically cover a second service.
- Handle Android 13 notification denial and foreground-service start failures explicitly. Do not show “Connected” until the service confirms a live Bash/PRoot process. No default wake lock or battery-optimization exemption is justified yet.
- Preserve the existing line-oriented, non-PTY shell contract and SharedPreferences history/theme compatibility. PTY features are out of scope unless separately implemented and tested.
- Detailed constraints added to docs/FM-TERMINAL-SESSION-PERSISTENCE.md.

**Status:** platform audit and design refinement complete; implementation, CI, APK build, and ZTE device acceptance remain NOT DONE. No existing terminal control or runner behavior was changed.


### Android foreground-service policy verification — 17 December 2026

Official Android guidance was checked against this app's targetSdk 35. A terminal background session needs its own declared foreground-service type and service-level subtype; the existing RunnerService subtype does not describe terminal ownership. Start the terminal service only from a visible user action, with the runtime type matching the manifest. Android 12+ restricts background starts. Android 13 notification permission denial does not itself prevent every foreground-service start, but notification visibility changes; the UI must accurately explain visibility and never claim a connected shell until confirmed by the service. No implementation or device test is claimed. See docs/FM-TERMINAL-SESSION-PERSISTENCE.md for the design and official references.
