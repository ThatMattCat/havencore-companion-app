# HavenCore Companion development guide

Shared instructions for agents working in this Android repository.
Edit this file for project-wide guidance. `CLAUDE.md` imports it.

## Shared HavenCore project

The server's [active queue](../havencore/docs/next-steps.md) covers
both checkouts. For `next` or a request for the next step, run
`python3 ../havencore/scripts/next-step.py`. Read its output and the
[workflow](../havencore/docs/next-steps.md#workflow). Skip completed
items and deployment history. Report an empty queue. Verify one item
in the current chat. For `fresh next`, follow the workflow to pass the
entire freshly generated request to one new chat.

For HavenCore work, the owner approves committing verified changes
directly to local `main` in both repositories. Keep using the same branch
across chats. If direct commits are unavailable, use the shared
`work/havencore` fallback in the [workflow](../havencore/docs/next-steps.md#workflow).
Do not create per-task branches or push unless specifically requested.

Update affected docs in the same change. Record checks, limitations
and doc updates under the active item and Android implementation
evidence in `docs/companion-roadmap.md`. Consult the relevant sections
of the [shared board](../havencore/docs/havencore-project.md) for
decisions, handoffs and device results. Update it when shared decisions
or handoffs change. If the sibling is unavailable, keep working here
and record assumptions. Read the server's AGENTS.md before editing it.

Keep the [extended tablet trial](docs/kiosk-design.md#extended-device-trial)
and [dashboard gaps](docs/mobile-coverage.md#remaining-work) separate.
Coding alone does not request installation, deployment, device access,
household capture or real notifications. Record simulated and hardware
results separately. Keep personal data, secrets and transcripts out of notes.

Run `python3 scripts/check-mobile-coverage.py` with the sibling checkout
when dashboard routes or coverage change. Update the inventory, its totals
and the shared backlog together. Keep dashboard administration separate
from paired actions.

## What this is

A native Kotlin Android app — user-facing companion to
[HavenCore](https://github.com/ThatMattCat/havencore), the self-hosted
AI smart-home assistant. The agent itself lives in the sibling repo at
`../havencore`. The companion app currently delivers:

- Personal Home with Today, recent chats, shortcuts, service health
  and tool discovery. Create covers speech, transcription, image jobs
  and vision with media review and export.
- HTTPS phone pairing with Keystore storage, private reminders with
  Done and Snooze, and separate owner grants for rooms, speakers,
  memory, routines, decisions, cameras, people and household metrics.
- Shared Kiosk with its own pairing, assigned room, local owner PIN,
  screensaver, voice and optional Compose moon. Keep personal chat,
  notifications, shares and History out of this role. One local PIN
  unlock opens the editor for cross-room selection, tile layout and
  actions. Live camera tiles need individual access and local consent.
  Sessions start muted and only one view can play audio at a time. Room alerts,
  camera previews and phone management require explicit setup.
- Opted-in foreground Android audio receivers. Keep these separate
  from direct Home Assistant speaker output and personal voice replies.
- Android sharing for plain text and a single still image. The preview
  stays local until the user explicitly requests image analysis. The
  reviewed text enters a new chat as an unsent draft.
- Text chat over `/ws/chat` with a history list and resume
- In-app push-to-talk voice over `/api/stt/transcribe` and `/api/tts/speak/stream`
- The Android default-assistant slot (long-press home / power,
  lockscreen, `Intent.ACTION_ASSIST`) via a `VoiceInteractionService`
- Inbound push notifications via UnifiedPush + ntfy with deep-link
  tap-through into chat
- Device-side actions: the agent emits `device_action` WS events
  alongside its normal `tool_call` / `tool_result` pair when it calls a
  device-targeted MCP tool. Wired actions cover an alarm intent
  (`set_alarm` → `AlarmClock.ACTION_SET_ALARM` against the user's Clock
  app) and a camera-capture+upload primitive shared by four MCP tools
  (`take_photo`, `identify_object_in_photo`, `read_text_from_image`,
  `who_is_in_view`) that bounce a JPEG back to the agent via
  `POST /api/companion/upload` for the agent to process.
- Legacy personal wall mode uses an opt-in foreground microphone service that runs an
  on-device "hey selene" wake-word detector (openWakeWord +
  Silero VAD), captures the post-wake utterance, and launches
  `MainActivity` in a fullscreen personal window so the chat path
  transcribes + sends without a user tap. Off by default; intended
  for a docked tablet. See `docs/wake-word.md`. With the optional
  Live2D overlay enabled and permission granted, wake captures go to
  `AvatarOverlayService` instead. The overlay defaults off.

`README.md` is the user-facing description; this file is for working in
the codebase.

## Stack

- Kotlin 2.0.21 + Jetpack Compose (Material 3)
- AGP 8.7.3, Gradle 8.10.2, JDK 17 (Eclipse Temurin)
- minSdk 31 / target 35 — Android 12+, lets `AudioManager.setCommunicationDevice()`
  be the only BT mic routing path (no `startBluetoothSco` fallback)
- OkHttp 4.12 + kotlinx-serialization-json 1.7.3
- Navigation Compose 2.8.4 — `home`, `settings`, `history` and `chat`
  (optional `sessionId` or `reviewed` arguments)
- UnifiedPush connector 3.0.10 — pinned to the Kotlin-2.0.21-compatible
  3.0.x patch line; 3.1+ requires Kotlin stdlib 2.2+
- Jetpack DataStore (Preferences) for persisted settings
- Manual DI (no Hilt) — `AppContainer` instantiated in `HavenCoreApp.onCreate()`
- `applicationId = ai.havencore.companion` (user owns `havencore.ai`)

Versions are pinned in `gradle/libs.versions.toml`. Upgrade deliberately.

## Local verification

For Android changes, use JDK 17 and Android SDK 35. These commands
build and check the app without connecting to a device.

```bash
./gradlew :app:assembleDebug :app:lintDebug
./gradlew :app:testDebugUnitTest
```

Tests under `app/src/test/kotlin/` include navigation, pairing, reminder
outcomes, media, room controls, schedules and review, memory, visitors,
operations, display management, alerts, audio and voice. Robolectric and
MockWebServer cover simulated Android and server behavior. The first
run downloads the Android 35 test runtime.
For device-dependent behavior, report which paths you exercised on
hardware and which remain unverified. See `README.md` for pairing and
the locally supplied wake-word model assets.

## Day-to-day dev loop — Wireless ADB

Build host is this Linux server. Test devices are the user's Android
phone and (for wall-display work) a docked tablet, each paired once via
Wireless debugging. The connect port rotates each time Wireless
debugging is toggled or a device reboots; the helper script discovers
paired devices via mDNS so most days you never touch IPs.

```bash
source scripts/adb-env.sh        # PATHs + mDNS-discover + adb connect
./gradlew installDebug           # build + push in one step
adb shell am start -n ai.havencore.companion/.MainActivity
adb logcat | grep -i 'havencore\|ChatWs\|ChatVM\|MicRec\|TtsPlay\|Voice:VIS\|Voice:Sess\|Push:Recv\|Push:Reg\|Push:Api\|WakeWord'   # tail logs
```

If multiple devices are paired (phone + wall-display tablet is the
common case), the script lists them by `ro.product.model` and prompts
for a pick in interactive shells, then disconnects the unselected
transports so `installDebug` sees a single device. Non-interactive
shells fall back to the first mDNS match — pin the target explicitly
with `PHONE_HOST=<ip:port> source scripts/adb-env.sh` to avoid pushing
to the wrong device. The same override unblocks mDNS-blocked networks.

Pairing persists across reboots — only re-pair (`adb pair <ip:pair-port>`
with the 6-digit code from the device) if it's wiped or the server's
adb keys change. Full one-time-pairing instructions in `README.md`.

If `adb devices` shows two transports for the same device (mDNS alias
plus a stale `ip:port`), `adb disconnect <ip:port>` to drop the
duplicate before running `am start` / `installDebug` — otherwise adb
refuses with "more than one device/emulator". The picker handles
*cross-device* duplicates; same-device duplicates still need a manual
disconnect.

## Toolchain locations on the build host

- JDK 17: `/home/matt/.local/jdk/jdk-17.0.19+10`
- Android SDK: `/home/matt/.local/android-sdk` (`platform-tools`,
  `platforms;android-35`, `build-tools;35.0.0`)
- Gradle 8.10.2: `/home/matt/.local/gradle/gradle-8.10.2` (also fetched
  by the wrapper)
- `local.properties` (gitignored) sets `sdk.dir`.

## Project layout

Selected files and packages for both roles follow.

```
app/src/main/kotlin/ai/havencore/companion/
├── HavenCoreApp.kt              # Application class — manual DI container
├── MainActivity.kt              # Compose host for navigation, push, wake captures and one-use draft IDs
├── data/
│   ├── ServerConfig.kt
│   ├── ThemeMode.kt             # System / Light / Dark enum (DataStore-persisted)
│   ├── SettingsRepository.kt    # DataStore<Preferences>: baseUrl, deviceName, lastSessionId, autoSpeak, default_assistant_prompt_seen, push_*, silence_timeout_ms, dynamic_color, theme_mode, companion_camera_*_enabled, wall_display_enabled, wakeword_model_asset, wakeword_threshold_milli
│   └── DeviceAction.kt          # sealed DeviceAction with five variants (SetAlarm + TakePhoto / IdentifyObjectInPhoto / ReadTextFromImage / WhoIsInView sharing a CameraCapture sub-interface keyed by toolCallId) + DeviceActionResult; fromEvent maps ChatEvent.DeviceAction wire payload to typed action
├── device/
│   ├── DeviceActionDispatcher.kt # dispatches both fire-and-forget intents (e.g. AlarmClock.ACTION_SET_ALARM with FLAG_ACTIVITY_NEW_TASK + EXTRA_SKIP_UI) and the camera capture+upload round-trip; checks Settings toggles before launching CaptureActivity / posting to CompanionUploadApi
│   └── CaptureActivity.kt        # transparent ComponentActivity that fires the system camera intent, writes the JPEG into cacheDir/photos via FileProvider, and delivers the file to a per-tool_call_id callback registered by the dispatcher
├── audio/
│   ├── MicRecorder.kt           # AAC-in-MP4 capture with peak-amplitude polling for hasSpeech() gate; exposes currentAmplitude for live endpointing
│   └── TtsPlayer.kt             # Media3 ExoPlayer wrapper for TTS playback
├── net/
│   ├── HavenCoreClient.kt       # shared OkHttp client builder
│   ├── ConversationsApi.kt      # GET /api/conversations probe + history list
│   ├── ChatProtocol.kt          # HavenJson + WS DTOs + REST DTOs + parseChatFrame
│   ├── ChatApi.kt               # history list + resume REST
│   ├── ChatWsSession.kt         # WS supervisor with reconnect ladder
│   ├── HomeModels.kt            # phone dashboard models
│   ├── StudioApi.kt             # audio capabilities and requests
│   ├── ImageApi.kt              # per-job grants and image results
│   ├── TodayApi.kt              # independent reads of autonomy and memory routes
│   ├── VisionApi.kt             # POST /api/vision/ask after explicit review
│   ├── SttApi.kt                # POST /api/stt/transcribe multipart upload
│   ├── TtsApi.kt                # buffered POST /api/tts/speak client
│   ├── TtsStreamApi.kt          # POST /api/tts/speak/stream for chat, assist and avatar
│   ├── CompanionUploadApi.kt    # POST /api/companion/upload multipart (tool_call_id + device_id + JPEG); used by camera tools to round-trip a photo back to the agent
│   └── PushApi.kt               # POST/DELETE /api/push/register
├── pairing/                     # HTTPS clients, phone and display stores, reminder jobs and room permissions
├── push/                        # UnifiedPush + ntfy
│   ├── PushChannel.kt                  # havencore_autonomy notification channel
│   ├── PushPayload.kt                  # @Serializable envelope + tolerant parser
│   ├── PushNotifier.kt                 # NotificationCompat builder; severity -> priority/vibration; tap PendingIntent w/ EXTRA_SESSION_ID
│   ├── PushReceiver.kt                 # MessagingReceiver — onMessage / onNewEndpoint / onRegistrationFailed / onUnregistered
│   ├── PushManager.kt                  # orchestrates UnifiedPush.register/unregister + agent register/deregister; PushUi sealed state
│   └── DeviceIdProvider.kt             # generate-or-read UUIDv4 in DataStore
├── voice/                       # default-assistant slot — see docs/voice-assist.md
│   ├── HavenAssistService.kt           # VoiceInteractionService
│   ├── HavenAssistSessionService.kt    # VoiceInteractionSessionService (factory)
│   ├── HavenAssistSession.kt           # round-trip orchestrator + silence watcher
│   ├── HavenStubRecognitionService.kt  # no-op RecognitionService (Samsung filter satisfaction)
│   ├── DefaultAssistantHelper.kt       # RoleManager wrapper
│   ├── AssistUiState.kt                # Phase enum + state
│   ├── AssistLifecycleOwner.kt         # Lifecycle/SavedState/ViewModelStore shim for ComposeView
│   ├── AssistOverlay.kt                # bottom-sheet Compose surface
│   ├── AssistVisualizers.kt            # phase-specific 120.dp hero composables
│   └── avatar/                         # VoiceTurnRunner, avatar bridge, controller and visemes
├── wakeword/                    # wall-display always-listening service — see docs/wake-word.md
│   ├── MicrophoneForegroundService.kt  # owns controller and wake hand-off to chat or avatar
│   ├── AvatarOverlayService.kt         # optional wall-display overlay
│   ├── BootReceiver.kt                 # boot path via WakeWordAutostart
│   ├── WakeWordController.kt           # Listening <-> Capturing state machine + engine lifecycle + mic hand-off; SharedFlow<Event>: ListeningStarted / Detected / Captured / Failed / Stopped
│   ├── WakeCaptureSession.kt           # post-wake AudioRecord with warm-up + retry loop (S24 silent-handoff mitigation) and Silero VAD-driven endpointing; writes wake-*.wav
│   ├── SileroVad.kt                    # ONNX wrapper for silero_vad.onnx; auto-detects split-h/c vs unified-state layouts; exposes isDegraded
│   ├── PcmWavWriter.kt                 # streaming 16-bit mono PCM-16 with patched RIFF headers
│   └── WakeWordChannel.kt              # havencore_wakeword notification channel (IMPORTANCE_LOW)
└── ui/
    ├── nav/HavenNav.kt          # NavHost + route table
    ├── today/                   # Home, devices, routines, memory, visitors and operations
    ├── studio/                  # Create, media export and playback
    ├── kiosk/                   # shared room, screensaver, voice, moon and alerts
    ├── share/                   # ShareActivity, image processing and ReviewedDrafts
    ├── settings/{SettingsScreen.kt, SettingsViewModel.kt}
    ├── history/{HistoryScreen.kt, HistoryViewModel.kt}
    ├── chat/
    │   ├── ChatScreen.kt
    │   ├── ChatViewModel.kt    # exposes micAmplitude flow for input-bar halo; reduces ChatEvent.DeviceAction by dispatching the parsed action and appending a TurnEvent.DeviceActionItem
    │   ├── ChatUiState.kt       # TurnEvent.DeviceActionItem alongside ToolPair / Reasoning
    │   ├── ResumeMapper.kt      # OpenAI messages -> Turn list
    │   └── components/
    │       ├── UserBubble.kt
    │       ├── AssistantTurnCard.kt
    │       ├── ToolCallCard.kt           # ToolCallRow
    │       ├── ReasoningCard.kt          # ReasoningRow
    │       ├── DeviceActionCard.kt       # DeviceActionRow — display arms per DeviceAction variant
    │       ├── MetricChips.kt
    │       ├── SummaryResetDivider.kt
    │       ├── AutoSpeakToggle.kt
    │       └── MicButton.kt
    ├── components/             # canonical recipes — see docs/design-system.md
    │   ├── HeroDisc.kt          # 120 dp hero + AccentDisc (32 dp inline leading icon)
    │   ├── StatusPill.kt
    │   ├── Banner.kt            # severity-driven inline status row
    │   ├── States.kt            # EmptyState / LoadingState / ErrorState
    │   ├── AnimatedSwap.kt      # phase-swap recipe (fade + rise + size)
    │   └── BottomSheetSurface.kt
    └── theme/{Color.kt, Theme.kt, Type.kt, Tokens.kt, Shapes.kt}  # Quiet Tech identity; see docs/design-system.md
```

## Backend the app talks to

The agent listens on 6002 behind nginx on 80 and 443. Check the
[server route index](../havencore/docs/api-reference.md#paired-companion-api)
and [wire contract](docs/wire-protocol.md) together when changing a route.

- `/api/companion/pairing/*` uses a dedicated HTTPS client, one-time
  invitations and origin-bound credentials. Keep personal phone and
  shared display stores separate. Check permissions again on writes,
  clear stale sensitive state and verify reported outcomes before retrying.
  Native approvals need a fresh paired review proof.
- The dashboard administers roles and pairing grants at `/api/permissions`.
  Never send a phone or display credential there.
- Create reads `/api/comfy/health` for ratios and Enhance support. An
  editable `POST /api/comfy/enhance` preview never submits a job.
- `/api/comfy/jobs` issues a distinct HTTPS grant per image job.
  `/api/tts/voices` advertises capabilities and catalog fallback.
- General UnifiedPush fan-out and private reminders use different paths.
  A `reminder_hint` triggers authenticated pickup. Posting a notification
  leaves the task open. A push UUID or chat label grants no access.

Other client calls include the following.

- `GET /api/autonomy/status`, `/api/autonomy/items`, `/api/autonomy/runs`,
  `/api/autonomy/runs/awaiting` and `/api/memory/l4/proposals` on Today
- `POST /api/vision/ask` — reviewed still image or video and an editable prompt
- `GET /api/conversations` — connectivity probe and history list
- `POST /api/conversations/{session_id}/resume` — hydrates prior
  messages in OpenAI format
- `WS /ws/chat` — text turn channel; framing gotchas in
  `docs/wire-protocol.md` (lowercase event types, no `RESPONSE_CHUNK`,
  `session_id` honored only on first frame, etc.)
- `POST /api/stt/transcribe` — multipart audio upload
- `POST /api/tts/speak/stream` — NDJSON audio and viseme events.
  Handle both one-chunk Kokoro replies and multi-chunk Chatterbox replies.
- `POST /api/companion/upload` — camera results only
- `POST /api/push/register`, `DELETE /api/push/register/{device_id}` —
  agent stores a `(device_id, device_label, endpoint)` row per
  registered device; its `NtfyNotifier` later POSTs payloads directly
  to each row's `endpoint`

The agent also emits `device_action` events on `/ws/chat` whose
companion-side handling lives in `data/DeviceAction.kt` +
`device/DeviceActionDispatcher.kt` + the `ChatViewModel` /
`HavenAssistSession` / `VoiceTurnRunner` reducers. The agent enumerates
these tools in `DEVICE_ACTION_TOOLS` in `orchestrator.py`.
The wire envelope is documented in
`docs/wire-protocol.md`.

The five wired actions split into two shapes. `set_alarm` is a
fire-and-forget Intent (`AlarmClock.ACTION_SET_ALARM`). The server
returns a tool result before Android launches the intent. There is no
confirmation from the Clock app. The four camera tools
(`take_photo`, `identify_object_in_photo`, `read_text_from_image`,
`who_is_in_view`) all share one capture-and-upload primitive: the
dispatcher launches `device/CaptureActivity.kt`, awaits the JPEG via a
per-`tool_call_id` callback, then `net/CompanionUploadApi.upload` POSTs
the bytes to `/api/companion/upload` so the agent can resolve the
matching tool-call future and feed the resulting `image_url` back to
the LLM. Each camera tool is gated by its own `companion_camera_*_enabled`
Settings toggle (`take_photo` is the master gate; the other three
require master + their own switch). `DeviceActionResult` carries
camera-only states beyond `Fired` / `Failed` / `NoHandler` /
`Unsupported`: `InProgress`, `Uploading`, `Uploaded`, `Disabled`
(toggle off), and `Cancelled` (user backed out of the camera).

When adding an action, check `modules/mcp_device_action_tools/` and
`orchestrator.py` in the sibling agent. Check its tool schema fixtures
in `../havencore/services/agent/tests/fixtures/tool_schemas/` too.
An action that waits for Android needs a pre-execution event and a
result path. Only camera calls use the pending upload registry today.
On Android, update the sealed `DeviceAction`, parser, dispatcher,
settings or permission gates, and `DeviceActionCard.kt`. Check all
three reducers, cancellation and unknown actions. Document wire
changes in `docs/wire-protocol.md`.

Each chat view model owns its socket. The assist overlay opens its own
`ChatWsSession` so the foreground
chat WS is not knocked off, but binds to the same `lastSessionId` so
voice-from-assist turns land in History next to typed and voice-in-app
turns. The authoritative source for the agent's HTTP / WS surfaces is
`../havencore/services/agent/selene_agent/api/`.

For general push the agent fans out to registered endpoints
(URLs the user's UnifiedPush distributor produced), the ntfy server
forwards bytes byte-for-byte to the distributor, the distributor
broadcasts to our `PushReceiver`. Push delivery needs no foreground
service or dedicated socket in the companion. OEM background-app limits
hit the *distributor* (ntfy app) first; battery-optimization exemption
guidance for the ntfy app lives in the Settings screen.

Use a trusted network. The app permits legacy HTTP for chat and other
unpaired routes. Browser origin checks cannot authenticate a device.
Keep credentials off those routes and MCP bearer tokens on the server.

## Reference docs

- `docs/wire-protocol.md` — WS framing + REST + STT/TTS + push payload
  gotchas. The agent source is the source of truth, but this captures
  the small set of facts that aren't obvious from skimming agent
  docstrings.
- `docs/voice-assist.md` — assist-slot architecture: overlay UI design,
  phase → visualizer mapping, auto-endpointing silence watcher, and the
  Samsung-specific gotchas (`RecognitionService` stub, role-request
  intent fallback to `Settings.ACTION_VOICE_INPUT_SETTINGS`).
- `docs/wake-word.md` — wall-display always-listening service:
  openwakeword + Silero VAD stack, ONNX asset layout, the
  `Listening ↔ Capturing` state machine, the Galaxy S24 silent-handoff
  workaround, notification narration as the on-device diagnostic
  surface, diagnostic log tags, and the personal wake window launch
  contract. Read before touching anything under `wakeword/` or the
  wake hand-off in `HavenNav` / `ChatViewModel.ingestWakeCapture`.
- `docs/avatar-overlay.md` — optional wall-display overlay, Live2D
  assets, JavaScript bridge, expressions, visemes and tablet diagnostics.
- `docs/companion-roadmap.md` records milestones and verification.
  `docs/companion-demo.html` is a simulation.
- `docs/mobile-design.md`, `docs/mobile-coverage.md` and
  `docs/kiosk-design.md` cover native screens, dashboard parity,
  room privacy, recovery and device checks.
- `docs/design-system.md` — color / typography / shape / spacing /
  motion / elevation tokens, component patterns, vibe-shift recipes,
  and the pre-merge UI checklist. Read before any UI change.

## Design system

`docs/design-system.md` is the source of truth for the look and feel.
The voice assist overlay (`voice/AssistOverlay.kt` +
`voice/AssistVisualizers.kt`) is the visual reference; every other
surface should feel like its sibling.

### Visual excellence for every change

Apply this standard whenever a change affects what someone sees or how
they interact with the app. This includes small fixes, new data or states
from backend work, notifications, icons, overlays and settings, even
outside the redesign roadmap.

- Read the [visual excellence standard](docs/design-system.md#visual-excellence)
  before implementation. Identify the primary task, affected surfaces
  and states. Design for touch, glanceability and one-handed use.
- Carry Quiet Tech through typography, spacing, distinctive iconography,
  deliberate motion and polished feedback. Review the changed surface
  alongside its neighbors. Fix regressions before handoff.
- Before reporting completion, walk the [pre-merge checklist](docs/design-system.md#pre-merge-checklist)
  for affected flows, including when no commit is requested. Inspect
  rendered results with synthetic data. Report what you visually checked,
  how you checked it and any gaps, including hardware-only checks.
  A successful build or functional test alone cannot verify appearance.

### Implementation rules for new and existing UI

- Spacing, radius, motion, elevation, hero sizes come from
  `HavenTokens` (`ui/theme/Tokens.kt`). Color comes from
  `MaterialTheme.colorScheme`. Shape comes from `MaterialTheme.shapes`.
  Type comes from `MaterialTheme.typography`. Hardcoded `dp` literals
  only inside `ui/theme/` or as one-off pixel-precise visual constants
  with a justifying comment. No `Color(0x...)` literal outside
  `ui/theme/Color.kt`.
- Before adding a new card / banner / pill / state surface, check
  `ui/components/` first — most patterns are already named. The
  canonical recipes (`StatusPill`, `AnimatedSwap`, `HeroDisc`,
  `EmptyState` / `LoadingState` / `ErrorState`, `Banner`,
  `BottomSheetSurface`) are listed in the design doc.

## Voice-friendly content

Anything the user may hear via TTS must avoid emojis and special
characters — TTS limitation enforced by HavenCore's system prompt.
Keep assistant-facing text plain. UI-only Compose strings can use any
unicode.

## Conventions

- **Commits**: Conventional Commits, mirroring the agent repo —
  `feat(chat):`, `fix(net):`, `docs:`, `chore:`. Keep co-author
  attribution accurate. Use the existing Claude trailer for Claude
  contributions. Follow the local branch workflow above.
- **No emojis in code or docs** unless explicitly requested.
- **License**: LGPL-2.1, mirroring havencore. Don't change without
  asking.
- **UI work**: read `docs/design-system.md` first — it covers tokens,
  component patterns, color roles, the pre-merge checklist, and the
  vibe-shift hooks. Adding a new screen, card, banner, pill, or state
  surface? Start there.

## Workflow gotchas

- First build on a fresh host pulls the AGP/Compose dependency graph
  (hundreds of MB). Subsequent Compose-only builds finish in <30s.
- After a device reboots, re-source `scripts/adb-env.sh` — the connect
  port rotates.
- `installDebug` requires the phone to be unlocked when the activity
  launches or lifecycle starts can cancel.
- Lint warnings about newer dep versions are advisory — pinned versions
  are the validated set; bump deliberately and re-run
  `./gradlew assembleDebug` + `./gradlew :app:lintDebug` after.
- `summary_reset` cannot be triggered manually — the agent has no
  `/summarize` endpoint. It fires on idle-timeout sweep (we send `-1`
  to opt out) or on context-size threshold. Verify the renderer
  organically over long conversations or by spoofing a frame in
  `ChatVM` for one-shot UI checks.
