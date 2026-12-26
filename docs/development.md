# Building HavenCore Companion

[App overview](../README.md) · [Phone setup](phone-guide.md) · [Tablet setup](kiosk-guide.md) · [Wireless ADB](#wireless-adb) · [Shared project](#continuing-work-across-repositories)

## Build and check

For camera work, use only the owner's live cameras or recordings from them.
Check the feature on the actual phone or tablet and report any gap.
Pictures in the README and the design docs are drawn in tests from
invented data, because this repository is public. They show the layout
and are not evidence that a camera feature works.

Open the project root in Android Studio with Gradle set to JDK 17,
or set `JAVA_HOME` and `ANDROID_HOME` in a shell. Install Android SDK
Platform 35 and Build Tools 35.0.0. Use the checked-in wrapper.

The [wake models](wake-word.md#onnx-asset-layout) are supplied locally.
Kiosk touch voice needs Silero VAD. Hands-free requests additionally
need all three wake models. Wake-only mode uses the three wake models.
The personal wall listener needs all four files. You can build and use
ordinary phone chat without them.

```bash
./gradlew :app:assembleDebug :app:lintDebug
./gradlew :app:testDebugUnitTest
```

On Windows, use `gradlew.bat`. The debug APK is at
`app/build/outputs/apk/debug/app-debug.apk`. The checks run without an
attached device. The first run downloads dependencies and the Android 35
test runtime. Robolectric and MockWebServer exercise the app with
synthetic inputs. Look in `app/build/reports/` for the test reports
and native screen captures.

These tests render Home, the four studios, tablet controls
and the voice panel. The test scenarios include failure states and may
use different data, dimensions and service availability from the README.

```bash
./gradlew :app:testDebugUnitTest --tests '*HomeDashboardTest' --tests '*StudioTest' \
  --tests '*DeviceGridTest' --tests '*RoomVoiceTest'
```

The README's three Camera events pictures come from one test. Copy
`app/build/reports/events/readme-list.png`, `readme-event.png` and
`readme-subject.png` to `docs/screenshots/camera-events-list.png`,
`camera-events-clip.png` and `camera-events-subject.png`. The
[design notes](mobile-design.md#recorded-events) say what is drawn.

```bash
./gradlew :app:testDebugUnitTest --tests '*CameraEventsTest.drawnViewForTheReadme'
```

See the [design system](design-system.md) before changing the UI.
The [roadmap](companion-roadmap.md#implementation-handoff) records
simulation results and hardware checks separately.

## Stack

- Kotlin 2.0.21 + Jetpack Compose (Material 3)
- OkHttp 4.12 + kotlinx-serialization-json 1.7
- Navigation Compose 2.8.4 for personal and shared display navigation
- Jetpack DataStore (Preferences) for persisted settings
- UnifiedPush connector 3.0.x
- minSdk 31 (Android 12) — `AudioManager.setCommunicationDevice()` is
  the only Bluetooth-mic routing path
- compileSdk / targetSdk 35
- AGP 8.7.3, Gradle 8.10.2, JDK 17

See the [version catalog](../gradle/libs.versions.toml) and
[app build file](../app/build.gradle.kts) for the pinned versions.
The [wire protocol](wire-protocol.md) covers chat, media jobs,
notifications and paired access. For a new Android device action,
check [the event format](wire-protocol.md#device_action-event),
the [capture flow](wire-protocol.md#camera-capture-flow) and the
[development conventions](../AGENTS.md#backend-the-app-talks-to).

## Wireless ADB

Use [`scripts/adb-env.sh`](../scripts/adb-env.sh) from a Linux build
host on the same network as your Android device. Check the toolchain
paths below before sourcing it. Wireless debugging authorizes ADB.
HavenCore [phone pairing](phone-guide.md#optional-phone-pairing) and
[display pairing](kiosk-guide.md#shared-room-display) are independent.

### One-time pairing

1. Enable **Developer options → Wireless debugging** on Android.
2. Tap **Pair device with pairing code**. Use the address and port
   shown with the six-digit code.
3. On the build host, run `adb pair <pair-host:port>` with that address
   and enter the code when prompted.

Pairing survives reboots. Repeat for each device, after a wipe or
when the build host’s ADB keys change.

### Each shell session

The connect port can change after a reboot or after toggling wireless
debugging. The helper uses mDNS to discover it. With several devices,
the interactive picker disconnects the unselected transports. A
non-interactive shell selects the first match. To choose explicitly
or bypass failed discovery, use the connect address from the main
Wireless debugging screen, for example
`PHONE_HOST=192.0.2.10:39961 source scripts/adb-env.sh`.

```bash
source scripts/adb-env.sh
adb devices
```

Verify the target before installing. Disconnect any unwanted or
duplicate transport with `adb disconnect <host:port>`. Unlock the
device, then install and launch.

```bash
./gradlew :app:installDebug
adb shell am start -n ai.havencore.companion/.MainActivity
```

For local diagnostics, filter the log by component. Keep private
content and credentials out of shared logs and reports.

```bash
adb logcat | grep -Ei 'havencore|ChatWs|ChatVM|MicRec|TtsPlay|Voice:|Push:|DeviceAction|CaptureActivity|WakeWord'
```

### Build host toolchain

The helper sets JDK 17 at `/home/matt/.local/jdk/jdk-17.0.19+10`
and the Android SDK at `/home/matt/.local/android-sdk`. Adjust
those paths for a different host. The Gradle wrapper supplies Gradle.

## Continuing work across repositories

For work across both repositories, open [HavenCore.code-workspace](../HavenCore.code-workspace)
with the two checkouts side by side. The [active queue](https://github.com/ThatMattCat/havencore/blob/main/docs/next-steps.md)
holds current work and handoff instructions. The [shared board](https://github.com/ThatMattCat/havencore/blob/main/docs/havencore-project.md)
keeps decisions, history and device checks. The repositories retain separate Git histories.

| Where | Command or message | Result |
|---|---|---|
| Linux terminal | `haven-next` | Start a new interactive Codex chat with both repositories writable and work on one step. |
| Linux terminal | `haven-next --show` | Preview the full handoff without starting Codex. |
| Codex in either checkout | `next` | Verify one step in the current chat and update the queue and affected docs. |
| Codex with new-thread support | `fresh next` | Request a separate chat to do that work. |

The chat messages are project conventions. On a new Linux host with
Codex installed, run `./scripts/haven-next` or link that script into a
directory on your `PATH`. The launcher and `fresh next` use the server's
`python3 scripts/next-step.py` to pass just the first open task and its
indented details. An empty queue ends the launcher without starting a chat.

When dashboard routes or coverage change, update the
[mobile inventory](mobile-coverage.md) and run
`python3 scripts/check-mobile-coverage.py` with the sibling checkout present.
