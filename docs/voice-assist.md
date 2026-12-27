# Voice assist — overlay and slot

The default-assistant surface (long-press home / power, lockscreen, or
any `Intent.ACTION_ASSIST` invocation) opens a bottom-sheet overlay
hosted by a `VoiceInteractionSession`. The overlay handles a single
round trip — mic → STT → `/ws/chat` → TTS — and dismisses ~1.5 s after
the reply audio ends. Multi-turn assist is a future surface.

This doc covers the overlay UI, the orchestration, and the OEM gotchas
that the implementation has to compensate for.

The assistant overlay belongs to personal mode. `HavenAssistSession`
checks the display role on entry and stops when Kiosk becomes active.
[Room voice](kiosk-design.md#room-voice) uses a separate foreground
panel and the [paired conversation route](wire-protocol.md#kiosk-voice).
Users can tap **Reply**, listen for one follow-up or continue until
quiet. Closing the panel clears the recent exchanges. Kiosk never
opens the personal chat session.

## Files

- `voice/HavenAssistService.kt` — the `VoiceInteractionService`. Logs
  only.
- `voice/HavenAssistSessionService.kt` — the
  `VoiceInteractionSessionService` factory.
- `voice/HavenAssistSession.kt` — the per-invocation orchestrator.
  Owns the round-trip state machine, the `MutableStateFlow<AssistUiState>`
  the overlay observes, the mic / STT / WS / TTS calls, and the
  silence-watcher auto-endpoint.
- `voice/AssistUiState.kt` — `Phase` sealed interface
  (`Connecting` → `Listening` → `Transcribing` → `Thinking` → `Replying`
  plus `NoSpeech` / `PermissionMissing` / `Error`) and the surrounding
  data class.
- `voice/AssistOverlay.kt` — Compose surface. Scrim + bottom sheet +
  header (HavenCore + status pill) + animated phase body.
- `voice/AssistVisualizers.kt` — phase-specific hero composables, all
  sized to a 120.dp box so layout doesn't jitter across phase changes.
- `voice/HavenStubRecognitionService.kt` — no-op `RecognitionService`,
  exists purely to satisfy the Samsung Digital Assistant role-picker
  filter (see Samsung gotchas below).
- `voice/DefaultAssistantHelper.kt` — `RoleManager` wrapper +
  unconditional fallback to `Settings.ACTION_VOICE_INPUT_SETTINGS`.
- `voice/AssistLifecycleOwner.kt` — Lifecycle / SavedState /
  ViewModelStore shim so the `ComposeView` inside the session has the
  owners it expects.

## Overlay layout

The header keeps HavenCore and Close in reach above the phase pill.
The body scrolls independently. A 600 dp maximum width matches Chat
on a tablet and the sheet can grow to 80 percent of the screen height.
The surrounding scrim uses the theme scrim at 32 percent opacity.
The session window fills the screen so tapping outside dismisses it.
Taps inside the sheet stay inside.

| Phase | Visual and action |
|---|---|
| Connecting and Transcribing | Progress ring and phase name |
| Listening | Microphone inside the open halo, recent levels and Stop listening |
| Thinking | Pulsing dots, the transcript and counts of tools and actions |
| Replying | Playback bars, the transcript and the full-width reply |
| NoSpeech | Muted microphone, feedback and Dismiss |
| PermissionMissing | Microphone permission explanation and Open HavenCore |
| Error | Error disc, message and Dismiss |

The listening ring brightens above `MicRecorder.MIN_PEAK_AMPLITUDE`.
Five bars sample the same input every 150 ms. The reply bars use a
synthetic pattern only while the player reports Playing. The status pill
distinguishes preparing audio, speaking and a reply with no active audio.
With Android animators off, the halo stays steady, the level strip is
omitted and the thinking and playback indicators are static.

`AnimatedSwap` applies the standard phase transition. The sheet animates
size changes over 220 ms. Streaming playback awaits player initialization
and each queued WAV in order, including when start, audio and done arrive
in one network read. See the [HC-09 review](mobile-design.md#existing-android-screens).

## Auto-endpointing

`HavenAssistSession.launchSilenceWatcher()` polls
`MicRecorder.currentAmplitude` every 100 ms while the recorder is in
`State.Recording`:

- Once a sample crosses `MIN_PEAK_AMPLITUDE`, mark `lastSpeechAt = now`.
- After `silenceTimeoutMs` (settings-controlled) of sub-threshold
  samples since `lastSpeechAt`, stop the recorder.
- `HARD_CAP_MS = 15_000` is a safety net for "never spoke" /
  "spoke continuously" — bounds the worst case.
- The overlay's Stop listening button still works as a manual override; it just
  calls `app.mic.stop()` and the watcher bails on the recorder's
  state transition.

## Samsung gotchas

### `RecognitionService` stub

Samsung's Digital Assistant role picker filters out a
`VoiceInteractionService` whose package does not also declare a
`RecognitionService`, even when STT is proxied to a server. Pixel and
AOSP do not do this. `HavenStubRecognitionService` is a no-op that
fails every request fast with `ERROR_RECOGNIZER_BUSY`. Its sole
purpose is to satisfy that filter.

### `RoleManager.createRequestRoleIntent(ROLE_ASSISTANT)` no-op

On Samsung, the role-request intent path resolves but silently does
nothing — the system role picker never appears.
`DefaultAssistantHelper.pickerIntent()` therefore unconditionally
returns `Settings.ACTION_VOICE_INPUT_SETTINGS` so the user lands on
the Voice input settings page where the assistant can actually be
selected.

## Permission edge cases

- `RECORD_AUDIO` cannot be requested from a `VoiceInteractionSession`
  (no Activity to host the permission dialog). When the session
  starts and the permission is not granted, the overlay surfaces
  `Phase.PermissionMissing` with an "Open HavenCore" button that
  finishes the session and brings the main app forward — the user
  grants the permission there and can retry the assist invocation.
- The session reuses the foreground app's `MicRecorder`,
  `TtsPlayer`, OkHttp client, and settings. To avoid disrupting an
  open foreground chat WS, it constructs its own `ChatWsSession`.
  It binds to `voiceSessionId`, which the avatar shares and the text
  chat does not, and sends `idle_timeout: 300`. Spoken requests
  therefore have their own History row, and after five idle minutes the
  server summarises it, so a new request does not continue an old one.
  Push-to-talk inside the chat screen stays in the chat's conversation.
