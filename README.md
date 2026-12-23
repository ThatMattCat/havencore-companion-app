# HavenCore Companion App

Android companion to [HavenCore](https://github.com/ThatMattCat/havencore) —
the self-hosted AI smart-home assistant.

Choose **Companion** for a personal phone or [**Kiosk**](#shared-room-display)
for a shared tablet. Use the same APK. Kiosk has its own pairing and
keeps personal History closed. For server setup, see the
[owner guide](../havencore/docs/companion-pairing.md) in the sibling
HavenCore checkout.

For setup, open **Permissions → Devices → Pair device** on the trusted
HavenCore dashboard. Enter the one-use invitation within ten minutes.
Refresh the dashboard and match the full pairing ID before assigning a
role or editing individual permissions. The dashboard has no login.
Keep it on a trusted network. See [phone pairing](#optional-phone-pairing)
and [tablet setup](#shared-room-display) for the separate device steps.

## Features

- **Home** on phones, with Today, recent chats, memory suggestions,
  routines, Home Assistant counts, [service health, searchable tools and metrics](#system-health-tools-and-metrics).
- **[Routines](#routines)** for schedules, private reminders, activity and
  one-time decisions with separate owner grants.
- **[Memory](#memory)** for searching layers, inspecting sources and
  reviewing changes on an authorized phone.
- **[Cameras and people](#cameras-and-people)** for current snapshots,
  detection history, profiles and face review.
- **Devices** for rooms, favorites and owner-authorized light, fan and
  switch controls on a paired phone.
- **Create** for transcription, speech and image generation, and
  questions about photos or short videos. Choose from seven image ratios
  and optionally review, edit or undo a local **Enhance** suggestion. [Play a clip in a room](#play-a-clip-in-a-room)
  with a separate speaker grant or [send to Android receivers](#share-a-household-announcement-or-clip).
- **Share to HavenCore** for selected text, links or one still image.
  Review the result before sending it to chat.
- **Text chat** over `/ws/chat` with a conversation list and resume.
- **Push-to-talk voice** in chat over `/api/stt/transcribe` and
  `/api/tts/speak/stream`.
- **The Android default-assistant slot** via `VoiceInteractionService`:
  long-press home / power, lockscreen, or any `Intent.ACTION_ASSIST`
  invocation opens a bottom-sheet overlay that runs one round trip
  (mic → STT → `/ws/chat` → TTS) and dismisses ~1.5 s after the reply
  audio ends. The overlay auto-endpoints on silence, with a Stop
  button as a manual override.
- **[Shared room display](#shared-room-display)** for a tablet. Arrange
  approved readings, lights, fans, switches, thermostats and media
  under a separate pairing and owner PIN. Set day and night brightness
  and choose how the room wakes from a dim clock. Optionally
  [talk with Selene](#ask-selene-in-kiosk) and control devices on this tablet,
  [show household alerts](#household-alerts-in-kiosk) or enable
  [live camera tiles](#live-camera-tiles).
- **Legacy personal wall-display mode** (off by default) — a
  foreground microphone service that runs an on-device "hey selene"
  wake-word detector (openWakeWord + Silero VAD endpointing). On
  detection it captures the user's request, opens chat in a fullscreen
  window, transcribes, and sends. Use only on a personal device.
- **Inbound push notifications** via [UnifiedPush](https://unifiedpush.org/)
  with a self-hosted ntfy distributor. Push payloads carry an optional
  `session_id`; tapping a notification deep-links to that thread in
  History.
- **Device-side actions**: when the agent's LLM calls a device-targeted
  MCP tool, the agent emits a `device_action` event on `/ws/chat` and
  the app fires the matching native flow — scheduling an alarm, taking
  a photo, etc. See [Device actions](#device-actions) below.

In Companion, typed messages, push-to-talk and the assistant overlay
can share a History row through the same `session_id`. In Kiosk,
[Ask Selene](#ask-selene-in-kiosk) keeps a separate conversation
only while the voice panel is open.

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

## Build

Standard Android: open in **Android Studio Hedgehog or newer** (ships
JDK 17 and SDK), or `./gradlew assembleDebug` with `JAVA_HOME` (JDK 17)
and `ANDROID_HOME` set. Output APK lands at
`app/build/outputs/apk/debug/app-debug.apk`.

## Day-to-day dev loop — Wireless ADB from a Linux build host

The primary workflow: build on a Linux server, push to the phone (or
the docked wall-display tablet) over Wireless ADB on the LAN.
`scripts/adb-env.sh` handles environment setup and device discovery;
source it once per shell.

### One-time pairing (Android 11+)

Wireless debugging only authorizes ADB. Use [phone pairing](#optional-phone-pairing)
or [shared display setup](#shared-room-display) for HavenCore access.

1. Device → Settings → Developer options → **Wireless debugging** → On
2. Tap **Pair device with pairing code** (the modal — _not_ the main
   screen's IP & Port; those are different). Note the pair `host:port`
   and 6-digit code.
3. From the build host:
   ```bash
   adb pair <pair-host:port>   # then enter the 6-digit code
   ```

Pairing persists across reboots; you only repeat it if the device is
wiped or the server's adb keys change. Repeat for each device you want
to target (the phone, the wall-display tablet, etc).

### Each shell session

```bash
source scripts/adb-env.sh                                     # PATHs + mDNS-discover + adb connect
./gradlew installDebug                                        # build + push
adb shell am start -n ai.havencore.companion/.MainActivity    # launch
adb logcat | grep -i 'havencore\|ChatWs\|ChatVM\|MicRec\|TtsPlay\|Voice:VIS\|Voice:Sess\|Push:Recv\|Push:Reg\|Push:Api\|DeviceAction\|CaptureActivity\|WakeWord'   # tail logs
```

The _connect_ port (separate from the pair port) rotates every time
Wireless debugging is toggled or the device reboots. The helper script
auto-discovers it via mDNS — no need to hardcode.

If more than one device is paired, the script lists them by product
model and asks you to pick one in interactive shells, then disconnects
the unselected transports so `installDebug` doesn't bail with "more
than one device/emulator". Non-interactive shells fall back to the
first mDNS match; pin the target explicitly with `PHONE_HOST` if that
matters. The same override unblocks mDNS-blocked networks:

```bash
PHONE_HOST=10.0.0.115:39961 source scripts/adb-env.sh
```

### Build host toolchain

The helper script assumes:
- JDK 17 at `/home/matt/.local/jdk/jdk-17.0.19+10`
- Android SDK at `/home/matt/.local/android-sdk` (platform-tools,
  `platforms;android-35`, `build-tools;35.0.0`)
- Gradle 8.10.2 (also fetched by the wrapper)

Adjust paths in `scripts/adb-env.sh` if your install lives elsewhere.

## In-app

On first launch, enter your server URL and device name in **Connect to
HavenCore**. Choose **Save**, then **Test connection** to check the saved
address. Choose **Open HavenCore** to continue. Pairing is optional.
Configured phones open to **Home**. Kiosk opens the assigned room.
Legacy personal wall displays and wake windows keep **History**.

For the dashboard's violet theme, open **Settings → Appearance**, choose
**Dark** and leave **Match my wallpaper** off. **System** follows Android
by default. The [house and diamond](docs/mobile-design.md#android-icon)
keeps its colors in the app. Android can tint the launcher and notification
versions. All illustrations and DM Sans are bundled in the APK.

**Today** leads with a decision, an upcoming item or a recent conversation.
Tap **Review run** to see the plan. An authorized phone can act on
eligible requests. Older agents show an estimated deadline.
Pull down or tap Refresh to check for changes. Home also refreshes when
you return. Warnings identify missing or stale information. Each service
can be retried separately.

- **New chat** opens an empty composer. Tap a prompt below the lake
  to put it in the composer, edit it and tap **Send** when ready.
  The microphone starts voice chat after permission. Stop recording
  to transcribe and send.
- **Chat** opens Conversations. Tap **Continue** on the desk illustration
  to resume the most recently created thread or choose an earlier one.
- The four Home tiles open **Devices**, **Memory**, **Agenda items**
  and **Tools**. When suggestions are waiting, tap **Suggested memories**
  to review them. **Agenda items** opens Routines.
- **Devices** shows Home Assistant counts. With [room access](#rooms-and-favorites),
  open a room, filter by type or search across the house.
  **Routines** shows the schedule, decisions, recent activity and counts
  by trigger. **Memory** shows suggestions for review.
- Tap the search icon on Home or open **More** to find a destination.
  Use the pin beside a result to put a shortcut on Home. On Home, move
  a shortcut to the top or unpin it.
  Changing the server clears these shortcuts.
- **Create** shows four illustrated studios. Each cover names its tool
  and shows the current service status. Tap anywhere on the cover to
  open it. **System health** and **Tools** are read-only in the app.

### System health, tools and metrics

Open **System health** from Home or More to check the agent, database,
model server and tool connections. A failed vLLM check can appear
alongside a working chat provider. Scroll to check each media service.
**Tools** searches by server, name or description. Expand a tool’s inputs
to see which fields it requires. Browsing never runs a tool.

For the active chat provider and **Metrics**, pair over HTTPS and ask the
owner for [operations access](../havencore/docs/companion-pairing.md#operations-access-hc-17).
This grant covers activity across the household. Expand **Daily counts
by server date** for exact dates and counts. Below the seven-day timings,
check the top tools and the latest 50 turns by device. Tap a turn to see
model time, individual tool timings and cache use.

These reports clear when you leave and expire after two minutes. Refresh
to check access and read again. Provider changes and logs stay on the
private dashboard.

### Routines

A paired phone needs [automation access](../havencore/docs/companion-pairing.md#automation-access-hc-15)
on the same trusted HTTPS server. Unpaired phones keep the earlier
read-only overview. Wall displays stay in History.

- **Agenda** leads with pending decisions and includes disabled and
  event-triggered schedules. With management access, select an item to
  see the available changes. Preview the next scheduled time on the
  phone and server before saving. **New reminder** targets this phone.
  Leave **Only the next occurrence** checked for a one-time reminder.
  Use the dashboard to configure triggers, delivery and action policies.
- **Activity** filters recent runs by kind, status and trigger. Open a
  run to inspect its steps and reported results. **Tasks** shows this
  phone’s unexpired reminders, including completed and snoozed tasks.
- **Engine** shows the scheduler time zone, hourly limit and event
  counts. Pausing requires an admin grant and affects the entire home,
  including snoozed reminders.

**Review run** never approves a plan. Decision access allows declining
new requests. Approval additionally requires a supported on, off or
brightness plan and [room access](#rooms-and-favorites) for each exact
light. Check the targets, evidence and deadline. Only listed conditions
are rechecked. Confirm once and inspect each result. Some steps can
succeed before another fails. After a timeout, refresh the schedule or
trace before considering another action.

### Memory

Open **Memory** from Home or More. On a paired HTTPS phone, Home asks
only for the suggestion count. The owner can grant [memory access](../havencore/docs/companion-pairing.md#memory-access-hc-14)
to an existing pairing. Read access includes the whole household library.
Only grant it on a private phone. Unpaired HTTP setups keep the earlier
read-only suggestions on the trusted network.

**Browse layers** opens episodes, summaries, persistent facts and activity.
Enter a query, select the layers to search and tap **Search**. Open a
summary to see its sources. Some episodes may have been archived inside
the summary or may no longer be available.

With permission to manage memory, review a suggestion and choose whether
to keep it in context or leave it as a summary. You can add and edit
persistent facts or move them back to summaries. Deleting a summary
also deletes its archived source text. Check the server and the change
before confirming. If the result is uncertain, refresh before trying again.
Changing the agent phase and starting a consolidation run stay in the
dashboard.

### Cameras and people

Use an unlocked personal phone paired to the same HTTPS server. Ask the
owner for [camera or people access](../havencore/docs/companion-pairing.md#camera-and-people-access-hc-16).
The phone camera permission and chat camera settings are separate.

- Open **Devices → Cameras** or search **More** for **Cameras**. Tap a
  camera to request one still. The timer shows when it arrived. The
  camera may supply an older frame. Request a new snapshot to check again.
- Open **Face events** (the **Faces** tab) for saved face service
  detections. Filter by camera, review status and count. Open the
  photo or follow a match to **Profiles**. The
  people grant includes history and photos from every household camera,
  even those outside the current snapshot list.
- With review permission, open **Review** for unmatched faces. Open an
  event and tap **Review face**. Check the selected face before saving
  a label. Leave an ambiguous face unassigned. Ignoring keeps the event
  in Face events.
- In **Face events**, open a named event to correct or remove a wrong name.
  A correction can withdraw a reference and affect related matches.
  Labels never add a reference. To use the face for future recognition,
  review the current match and confirm **Add reference photo** separately
  when available. **Undo last review** restores the previous label or
  removes an added reference. It leaves created profiles in place.
- In **Camera visits**, check the sequence, coverage gaps and
  [visit reviews](docs/mobile-design.md#camera-visits). Only a current
  phone inbox entry for that camera and visit can show a recorded
  alert outcome. An empty inbox leaves delivery unknown.
- Choose **Show object paths** to follow one subject or read the text
  timeline. Breaks mark missing movement. Open a permitted silent clip
  first to seek it by point. No recording is needed for the diagram.
- [Camera setup](docs/mobile-design.md#camera-setup) controls shadow
  processing. Face capture continues after a pause and existing routines
  can still send alerts. Use [Camera rules](docs/mobile-design.md#camera-rules)
  to compare examples. Saving preferences, opting in and activating
  delivery on the server are separate steps.

Leaving the app closes the photo and discards any pending selection.
If a result is uncertain, refresh history before acting again. These
screens stay off wall displays. Use the private dashboard for camera
zone changes, profile administration, rescans and bulk cleanup.

### Rooms and favorites

Use the same trusted HTTPS server for the app and [phone pairing](#optional-phone-pairing).
Ask the owner to grant room access to the exact pairing ID. The
[server guide](../havencore/docs/companion-pairing.md#room-access-hc-12)
covers read access to all Home Assistant states and permissions for
individual controls. Existing pairings can be upgraded in place.
Without access you can still see the dashboard counts.

Open **Devices** from Home or the bottom bar. Search by room, device name
or entity ID. Tap the star beside a device to add it to this phone’s
**Favorites**. Tap the row to check the ID, reported state and last change.
Scenes and automations are view only. Unknown and unavailable devices
have no controls.

For an authorized light, switch or fan, choose **Turn on** or **Turn off**.
For a dimmable light or adjustable fan, move the slider and tap the button
showing the proposed percentage. Closing the sheet before you tap discards
the edit. The app checks what Home Assistant reports. If confirmation
fails, refresh and review the device before trying again. The app never
replays a command on refresh.

### Create audio on your phone

1. Open **Create → Transcribe audio**. Record up to ten minutes or pick a
   single audio file up to 24 MiB. Listen locally and optionally enter a
   language code. **Transcribe** sends the clip to the displayed server.
2. Edit the transcript and choose **Open chat draft** or **Use in speech
   studio**. Both leave the text unsent. You can also start with a blank
   script in **Create → Speech studio**.
3. Choose a voice and enter up to 4,000 characters. The studio shows
   speed on Kokoro and live playback on Chatterbox when the agent reports
   support. Older agents offer buffered WAV. Your choice leaves the
   household voice unchanged.
4. **Generate speech** sends the script to HavenCore. Tap Play or drag
   the waveform to listen. **Generate and play** starts streaming on this
   phone. Save the finished audio to a document or share it with an app
   you choose. Editing the script or voice clears the preview.

Recording and file drafts are separate. Leaving the recorder stops the
microphone. Drafts belong to this Android task and server. Temporary
clips can be evicted from cache, so save audio you want to keep.

### Play a clip in a room

The preview button always uses this phone’s media output. To play the
whole clip elsewhere, open **Speech studio** after generation or
**Transcribe audio** after recording or choosing a file. You can skip
transcription. Tap **Choose a speaker** and check the name and exact
device ID. If a supported Google Cast speaker shows **Standby**, select
it and tap **Wake speaker**. It may chime. The phone waits for the
speaker’s current volume and keeps the clip local. **Refresh speakers**
checks the list again if the speaker takes longer to wake.

Review the volume, then tap **Send and play** to upload the full clip to
the displayed server. The speaker keeps the selected volume. Closing the
picker before sending keeps playback local.

The [owner setup](../havencore/docs/companion-pairing.md#speaker-playback-hc-13)
requires a paired HTTPS phone and an individually authorized Home Assistant
speaker with a fixed address and direct HTTPS audio support. Room access
alone grants no playback. Supported clips are WAV, MP3, M4A, FLAC, Ogg
audio and AAC up to 24 MiB, subject to the speaker’s codecs.

**Queued** means the request was accepted. **Playing** means the speaker
fetched audio and Home Assistant reported the same clip and volume.
Use **Stop speaker** to stop that clip. Closing the controls leaves room
playback running. Reopen **Controls** in Create to check or stop it.
If playback or stop is unconfirmed, **Check playback** reads its status
without resending. Check the physical speaker before trying again.
A failed request never switches to another speaker or starts the phone.

### Share a household announcement or clip

A paired phone can send generated speech, a recording or a supported
audio file to selected Android phones and tablets. Keep private audio
on the phone. Anyone near a receiver may hear playback.

1. Ask the server owner to [grant the exact pairing IDs](../havencore/docs/companion-pairing.md#android-receivers-and-room-requests-hc-21).
   Keep HavenCore open on the receiving device. In **Settings → Phone
   pairing** or the tablet’s **Owner settings → Display and screensaver**,
   enable **Receive room audio**. On the tablet, **Save and lock**.
2. Check the receiver’s Android media output, volume and local clip limit.
   Quiet hours run from 10 PM until 7 AM by default. Leave the switch off
   for all incoming audio if the room should always stay silent.
3. On the sending phone, open **Create**. Generate an announcement in
   **Speech studio** or select a clip in **Transcribe audio**. Tap **Phones
   and tablets** below the preview. Check each room and pairing ID. Review
   up to eight selected devices and choose a clip volume. Tap **Share
   household clip** only when the whole recording is safe to share.
4. Check the report for each device. Use **Stop selected devices** or
   the stop button on a receiver. Plus and minus adjust that receiver’s
   playback up to the requested level. Android’s media volume stays unchanged.

Each device starts independently. Losing one never selects a replacement.
Leaving the receiving app, losing its connection or entering quiet hours
stops playback. Closing the sending app does not stop other devices.
If the result is unclear, check the receivers before sending again.

### Make a room request

In **Devices** or on the Kiosk dashboard, tap the speech bubbles by
Refresh. Choose a light or temperature request, or type one such as
“Turn off the lights in Kitchen”. A phone uses its owner-assigned room
unless you specify another. A legacy kiosk uses its room favorites.
Check the room and device before confirming a change. The menu never
opens a personal chat or microphone.

On a [published kiosk](docs/kiosk-design.md#requests-on-a-published-dashboard),
you can also tap a device name to check its state. Try “Turn off Reading
lamp in Loft”, “Set Breeze to 66 percent” or “Raise thermostat here”.
Use the names on your dashboard. A filter only changes the grid.
“Turn off all lights” includes eligible lights in **every room on this
dashboard**. Add “here” to limit it to the tablet’s room. Review the
marked devices before tapping to confirm.

### Generate an image

Open **Create → Generate image**. Describe the scene and put any lettering
in double quotes. **Aspect ratio** starts at 1:1. Choose a different frame
before using **Enhance** so the local AI can compose for that shape.

**Enhance** sends the draft to your HavenCore server and opens a suggestion
you can edit, retry or discard. **Use enhanced prompt** accepts your edits.
Tap **Undo** to restore the original. On older servers you can still generate
square images without these controls.

**Generation settings** lets you repeat a seed (including zero) or set
1 to 100 steps. Blank fields use 25 steps and a random seed.

**Generate** sends your prompt and settings to the displayed server. You
can return to the editor later to check progress. **Retry** on a status
error checks the same job. **Stop checking** drops the phone’s link to
the job. The server can still finish it. If submission itself was
unconfirmed, another tap on Generate may start a second job.

Tap an image to zoom. Use the arrows to browse up to twelve recent
results. **Compare** marks the selected image with a check. Save or
share exports just that image as a PNG. Save important results promptly.
Server access lasts up to an hour and the phone cache is temporary.

Generation requires the updated [agent and trusted HTTPS setup](docs/wire-protocol.md#image-jobs).
Keep ComfyUI and the dashboard on a trusted network. The image service
can retain prompts and files independently of the phone’s access.

### Ask about a photo or clip

In **Create → Ask about an image or clip**, choose **Camera** or **Gallery**.
Preview a still up to 16 MiB or play a supported MP4 or WebM up to 24 MiB.
Choose a suggested question or write your own. **Analyze** sends the
question with the displayed JPEG or the entire original clip, including
any audio and metadata. Check the destination first. Video support depends
on the phone and model. You can edit the answer and open an unsent text
draft in chat. This editor is separate from camera tools requested in chat.

**Share to HavenCore** appears in the Android share sheet on installs
with this build. On a configured phone, share text or a link (up to
32,000 characters), or one still image (up to 16 MiB and 64 megapixels).
For images, review the preview and question, then tap **Analyze photo**
to send a resized JPEG to your configured HavenCore server. The original
file name and EXIF metadata stay on the phone. Check the pixels for
anything private before uploading. Close the preview to cancel before
upload. After analysis, edit the response just like shared text. **Open
chat draft** starts a new chat and leaves the text unsent. This flow
requires no gallery-wide permission and is disabled in wall-display mode.

1. **Settings** keeps connection and phone pairing at the top.
   Expand the rows under **On this device** to change appearance, select
   a default assistant, adjust silence detection or manage camera tools,
   wall mode and notifications. Save address changes before testing.
2. **History** lists recent conversations with their summary, time,
   message count and device when available. Pull down or tap Refresh.
   Choose a row to resume it, or **New chat** at the bottom to start
   fresh. If earlier messages fail to load, Retry keeps your draft.
3. **Chat** shows the session suffix on the phone. Expand the details
   below a reply for tool results, reasoning and timing. Device outcomes
   stay visible. The speaker switch controls automatic playback of
   replies to typed messages. Voice replies always play. Tap Stop during
   playback to silence it or tap the microphone to interrupt with
   another question. While recording, Stop transcribes and sends what
   you said. Cancel or Back discards the recording and keeps typed text.

### Optional phone pairing

In **Settings → Phone pairing**, choose **Pair this phone**. Ask the owner
for the trusted HTTPS server address and a fresh one-time invitation.
Review the full destination and device label before tapping **Pair**.
Cancel discards the invitation locally. New pairings request identity and
reminder access. Chat and general push registration work independently.

For private reminders, enable push and allow notifications. Give Selene
the exact pairing ID for the reminder. Check **Private reminders** in Permissions
and reopen the app with push enabled. Older identity-only clients may
need to pair again to enable local pickup. The
agent needs REMINDER_NTFY_ORIGIN configured for immediate hints. Open
the app after reconnecting to pick up missed reminders within 24 hours.
The private delivery setting does not hide your original chat.

Expand a private notification to choose **Done** or **Snooze 10 min**.
Swiping it away leaves the task open. If the phone is offline, the
notification shows that the change is pending. The ten minutes start
when the server accepts the change. Done cancels any snooze for this
occurrence. Later occurrences of a recurring schedule still run.

On the trusted dashboard, open **Autonomy → Private reminders** and
match the short reference in the expanded notification. You can finish
a snoozed task there. The dashboard shows timing and status while the
reminder text stays on the paired delivery path. Open the app after an
outage to clear notifications changed elsewhere.

The server guide in `docs/companion-pairing.md` in the HavenCore checkout
explains how to issue invitations, list devices and revoke access.
Match the full pairing ID when labels repeat. If enrollment is interrupted,
check that list and revoke any orphaned entry before using a new invitation.

**Check access** contacts the original pairing server even if you change
the chat URL. Retry after an outage. A rejected credential is cleared.
**Forget** removes the local pairing only. Ask the owner to revoke it on
the server as well. Shared displays and wake windows hide phone pairing controls.

### Default-assistant slot

Once HavenCore is set as the default assistant in **Settings → Apps →
Default apps → Digital assistant**, a long-press of home / power (or
any `Intent.ACTION_ASSIST` invocation, including from the lockscreen)
opens a bottom-sheet overlay that captures one mic utterance,
transcribes it, sends it over the same `/ws/chat` socket, plays the
reply, and dismisses ~1.5 s after the audio ends. Single round trip
per invocation. The session reuses the chat's `session_id`, so an
assist turn shows up at the top of History next to the typed and
voice-in-app turns.

The overlay auto-endpoints on silence: a watcher polls the mic peak
amplitude every 100 ms, and once the level has stayed below the
speech threshold for the configured silence timeout (**Settings → Voice**), the recorder stops automatically. A 15 s
hard cap bounds the worst case for "never spoke" / "spoke
continuously." The **Stop listening** button in the overlay is still there as a
manual override.

See `docs/voice-assist.md` for the overlay anatomy, phase →
visualizer mapping, and OEM gotchas (Samsung's role-picker filter
needs a `RecognitionService` stub; the role-request intent is
unreliable on Samsung, so the helper falls back to
`Settings.ACTION_VOICE_INPUT_SETTINGS`).

### Shared room display

**Upgrading a paired tablet?** Keep its pairing and PIN. Update the
agent first, then update the app in place. Unlock **Owner settings**
and start at **Choose devices**. Check the saved favorites, wake sources
and controls before you publish. See [upgrade and recovery](docs/kiosk-design.md#upgrade-and-recovery).

Open **Settings → Shared room display → Set up Kiosk** on a dedicated
tablet. You can also do this during first setup without entering a phone
server. Create a six-digit PIN. You’ll need it to open the lock, change
favorites or leave Kiosk. A lost PIN requires clearing the app’s data and
pairing again. The PIN only protects HavenCore. Android Home, Recents,
other apps and system settings remain accessible.

1. Tap the lock and enter the PIN. Provide the trusted HTTPS server,
   a tablet label and a fresh invitation. Check the destination before
   pairing. Use an updated HavenCore agent.
2. Match the full pairing ID on the server. If this new display needs
   [household alerts](#household-alerts-in-kiosk), assign them **before**
   publishing the dashboard. Open **Choose devices**. The list loads
   automatically using this tablet’s pairing. The PIN stays on the tablet.
   Choose the tablet’s physical room if unassigned. Search across rooms
   and unassigned devices. New tiles start as **View only**.
3. Open **Review tiles**. [Drag tiles into place](docs/kiosk-design.md#arrange-tiles)
   and pull a selected tile’s corners to resize it. **Edit tile** lets
   you set the position, size, name, decimals and supported controls.
   Everyone at the tablet can see these readings and use approved
   controls. Check **Preview**, then choose **Save** to continue in
   Owner settings or **Save and lock** to return to the shared screen.
   To [edit the dashboard later](docs/kiosk-design.md#owner-editor),
   unlock **Owner settings → Edit dashboard** once with the PIN.
   **Choose devices** lets you change the selection and controls.
4. Use the [approved controls](docs/kiosk-design.md#device-controls) to
   turn a light, fan or switch on or off, or adjust a thermostat by one
   step. Brightness and fan speed have separate permissions. While the
   device is on, tap the sliders icon, choose a level and tap **Set**.
   If verification fails, check the device. Refresh and automatic
   reconnect only read state.

Tap the clock to expand or collapse the [landscape](docs/kiosk-design.md#native-device-grid).
Tap a category to narrow the view and **All** to restore the layout.
Tablets with a [legacy room assignment](../havencore/docs/companion-pairing.md#shared-display-access-hc-19)
can still arrange favorites with stars and arrows until the owner publishes
the first dashboard.

Kiosk keeps personal screens, chat history, camera capture and notifications off.
[Incoming room audio](#share-a-household-announcement-or-clip) defaults off. To retire the tablet, use the lock and confirm
**Switch to Companion**, then revoke the display pairing on the server.
See [the two tablet layouts and checks](docs/kiosk-design.md#room-dashboard).

#### Live camera tiles

Anyone at the tablet can watch and unmute a live camera. Choose a
low-resolution [Home Assistant stream](../havencore/docs/companion-pairing.md#live-kiosk-cameras-hc-35)
with H.264 or H.265 video and optional AAC-LC audio. The tablet receives
both tracks even when muted. Use a video-only source if audio must stay
private. Doorbell previews and phone snapshots have separate permissions.

1. Open **Choose devices → Cameras** in the unlocked editor.
   Check the exact camera ID and confirm **Add live view**
   for each camera. **Select all matches** skips cameras.
2. Go back to the device list, choose **Review tiles**, then position
   and resize the tiles. The editor and preview hide video. Choose
   **Save** to return to Owner settings.
3. Under **Live views on this tablet**,
   enable each view you want and choose **Save and lock**. New views
   start off. Each playback session starts muted. HavenCore does
   not record them or give Selene access.

Tap the speaker to unmute or mute a camera with audio. Only one camera
can play sound at a time. Expanding the view keeps the current sound
setting. Pausing, retrying, leaving the dashboard or renewing the
five-minute session resets it to muted. Hands-free listening pauses
while camera sound is on. Tap **Ask Selene** to mute the camera and ask.

Tap the pause button to clear a view or the expand button to enlarge it.
If a stream stalls, check the source and tap retry. **Snapshot only**
means the camera cannot supply live video. To stop automatic playback,
turn off that view in Owner settings. To revoke access, remove the tile
under **Choose devices** and save. If a camera was removed and added
again, confirm its ID and enable it again on the tablet. See
[playback and recovery](docs/kiosk-design.md#live-camera-tiles).

#### Display and screensaver

Kiosk runs fullscreen. Swipe from an edge to reveal the system bars.
Keep HavenCore open and the tablet plugged in. Kiosk keeps the screen
on even when a battery limit pauses charging at 80%. You can leave the
limit enabled. On battery, Android can put the tablet to sleep.
Touch dismisses the in-app clock. If Android turns the screen off,
wake and unlock the tablet separately.

Tap the moon to try the dim clock. Touch anywhere to return. To change
the defaults, tap the lock, enter your PIN, open **Display and screensaver**
and choose **Save and lock** when finished.

- Choose 1, 5, 15 or 30 minutes or **Manual only**. The default is five
  minutes. **Rolling hills** puts a moonlit lake across the dashboard.
  Tap the device grid’s clock to expand the mountain view and tap again
  to return. The screensaver shows the lake at dawn in the light theme
  and under the stars in the dark theme. Choose **Plain** to hide the
  artwork. The clock uses your first weather favorite while connected.
- Day starts at 07:00 at 70% brightness and night at 22:00 at 20% by
  default. Adjust either start hour and level in local time. The clock
  uses half that level. Android’s brightness setting stays unchanged.
- **Wake with “Hey Selene”** is off by default. Allow microphone access
  after saving. The connected screensaver listens locally and stops at
  detection. It never saves or sends an utterance. If unavailable,
  check Android microphone access and the [model assets](docs/wake-word.md#onnx-asset-layout).
- Optionally choose a room motion sensor or an automation that runs
  when the doorbell rings. The server owner must include each exact
  entity in the display’s read grant. Check the ID even if the names
  match. The room refreshes every 15 seconds. A brief motion pulse
  between checks can be missed.

#### Manage a display from your phone

1. Ask the server owner to [link the display to this phone](../havencore/docs/companion-pairing.md#remote-display-management-hc-25).
   The phone can see the display label, area and pairing ID.
2. On the tablet, enter the PIN and open **Display and screensaver**.
   Enable **Allow remote management** and choose **Save and lock**.
   The switch starts off. It shares battery, charging, last contact
   and screen settings with the assigned phone.
3. On the paired phone, open **Settings → Phone pairing → Room displays**.
   Check the area and ID suffix, select a display and adjust day or
   night brightness, screensaver delay or background. Tap **Send** and
   wait for the next report. A pending request expires after two minutes.
   Voice, cameras, audio, schedules, room controls and the PIN stay local.

**Not charging** can mean the battery reached its charge limit while
the tablet is still plugged in. Kiosk stays awake in that case.
Keep HavenCore open on the tablet. After one minute without a report,
the phone shows **No recent contact** and disables edits. Check power,
Wi-Fi and the server. After a reboot or Android lock, unlock the tablet
and reopen HavenCore. The room and opted-in listener resume after a
successful room check. See [recovery and device checks](docs/kiosk-design.md#remote-management-and-recovery).

#### Household alerts in Kiosk

The server owner can [assign household reminders, doorbells and security alerts](../havencore/docs/companion-pairing.md#household-alerts-hc-24)
to individual displays. Only use messages and camera views suitable
for everyone in the room. Phone reminders and visitor history stay
private. Alerts are silent and require HavenCore in the foreground.

**The server command for alert rules replaces the room assignment.**
It clears a published dashboard, phone management and local choices.
If the rules are already correct, leave them in place. To turn alerts
on or off locally, use the switches below.

1. On the tablet, tap the lock, enter the PIN and open **Display and
   screensaver**. With an alert grant, turn on **Show alerts for this room**.
2. **Pause alerts at night** starts on. It pauses all three kinds during
   the display’s night schedule, initially 10 PM to 7 AM. Room audio
   has its own quiet hours.
3. If a camera is assigned, optionally enable **Allow camera previews**.
   Choose **Save and lock**. Anyone here can tap **View camera** during
   an authorized alert. The tablet shows refreshing snapshots. The
   capture time depends on the camera. **Hide camera** closes the view.
4. **Dismiss** or Back clears the current alert on this tablet. A newer
   run of the same automation replaces the old one. Alerts expire 45
   seconds after the automation runs. After the last alert, the room
   dashboard or dim clock returns.

Security alerts stop voice and room playback immediately. A doorbell
interrupts incoming audio and listening. A simple spoken answer can
finish alongside the preview. Use **Stop reply** to cut it short.
Reminders wait for a break. A doorbell set up for both wake and alerts
uses the alert schedule while alerts are enabled. The tablet cannot
wake Android or guarantee that every alert arrives.

#### Ask Selene in Kiosk

Under **Owner settings → Display and screensaver → Selene in this room**,
turn on **Allow voice requests**, then **Save and lock**. Grant Android
microphone access. Use a trusted HTTPS server with speech recognition and
speech synthesis. The tablet needs the [Silero model](docs/wake-word.md#onnx-asset-layout)
for touch voice and the three wake models for hands-free use.

If you already use voice, update the agent first and the tablet in
place. Keep the current pairing, room and PIN. When the room is online,
**After Selene speaks** in the voice settings confirms that the agent
supports conversations. Older agents still use the limited room phrases.

Tap **Ask Selene** and speak naturally when **Listening** appears. Try
“Why does the moon look bigger near the horizon?” and then “How can I
check that?” Tap **Reply** within 15 seconds to keep talking. The tablet
keeps the last six exchanges in memory while the panel is open. Anyone
nearby can hear the answer. **Back to room** ends the conversation.
Personal chat, History and saved memories stay separate.

Try “Could we make it a little darker in here?” Selene can see the
readings and allowed actions for this tablet’s devices, including
other rooms on the dashboard. Selene cannot access camera tiles. Check the
device, room and proposed change, then tap to confirm. Wait for the
device report. Use [Room request](#make-a-room-request) to pick a
device yourself. If Selene picks the wrong target, tap **Reply** to
discard the proposal and clarify. Unconfirmed proposals expire after
20 seconds.

- **Ask with “Hey Selene”** starts a request from the dashboard or
  dim clock. Detection stays local. Speech after detection goes to the
  server. Leave this off for touch requests only. The older **Wake with
  “Hey Selene”** switch just returns from the clock.
- **After Selene speaks** defaults to **Wait for a tap**. Choose
  **Listen for one follow-up** or **Keep listening until quiet** to
  reply without touching the tablet. Start speaking within five seconds.
  Silence ends the conversation. Device proposals always wait for touch.
- **Allow online lookups** lets Selene send search terms to the server’s
  available public search, weather, Wikipedia and Wolfram services.
  Leave this off for local answers. Kiosk uses the local model even
  if personal chat uses a hosted provider.
- **Show Selene** adds [a moon](docs/kiosk-design.md#selenes-moon) to the
  idle clock and voice panel. With reduced motion, Selene holds still.
  The moon works without microphone access. Voice, captions and Stop
  work with the moon off. Kiosk needs no permission to draw over other apps.

Voice, hands-free activation, automatic follow-ups, lookups and the moon
are opt-in. Starting a request interrupts incoming room audio.
Use **Cancel**, **Stop** or Back to end a turn. **Ask again** starts
a fresh recording. If transcription or speech fails, use the
[room request menu](#make-a-room-request). The dashboard returns to the
clock after its normal idle timeout.

### Wall-display mode

The older personal mode can open History. An upgrade with this setting
enabled pauses the listener and asks for review. Choose Kiosk in shared
spaces. Resume the old listener only on a trusted device.

A second voice surface for the docked-tablet scenario: a foreground
microphone service that continuously listens for "hey selene"
on-device (no audio leaves the device until a detection fires), then
captures the user's request, opens chat in a fullscreen window, and
sends the transcript on the same `/ws/chat` socket. Toggle in
**Settings → Wall-display mode → Enable wall-display mode**; off by
default so phone users get the unchanged behavior. Drop the four ONNX
files (`embedding_model.onnx`, `melspectrogram.onnx`,
`wakeword/hey_selene.onnx`, `wakeword/silero_vad.onnx`) into
`app/src/main/assets/` before flashing — without them the service
logs `Failed at engine_start` and stops itself.

The persistent notification narrates each phase
(`Listening for 'hey selene'` → `Detected (score=…)` → `Captured Xms`
→ `Failed at <stage>: …`), so the easiest way to debug a missed wake
is the notification shade rather than `adb logcat`.

The wake-word stack uses [openWakeWord](https://github.com/dscripka/openWakeWord)
(`xyz.rementia:openwakeword:0.1.3` Android bindings) with a
custom-trained "hey selene" classifier, and
[snakers4/silero-vad](https://github.com/snakers4/silero-vad) for
post-wake end-of-utterance detection. The classifier ONNX bakes a
Sigmoid as its final op, so the lib's threshold compare operates
directly in probability space (default 0.420).

See [`docs/wake-word.md`](docs/wake-word.md) for the full
architecture, the Galaxy S24 silent-handoff workaround, diagnostic
log tags, and the fullscreen personal wake window.

### Avatar overlay (wall-display tablet only)

The optional Live2D avatar defaults **off**. With the overlay enabled
and draw-over-other-apps permission granted, Mao floats over Home
Assistant during a wake turn. Touches pass through to Home Assistant.
The overlay dismisses after about eight seconds of inactivity.

Lip-sync and facial expressions have been verified on the Lenovo Tab
M11. The avatar still appears semi-transparent on that tablet. See
[`docs/avatar-overlay.md`](docs/avatar-overlay.md) for diagnostics.

### Device actions

Some user requests are best satisfied by an Android Intent or a
device-side capability rather than a server-side tool — setting an
alarm, taking a photo for the LLM to look at. The agent enumerates
its device-targeted tools in a `DEVICE_ACTION_TOOLS` set; whenever
the LLM calls one, the orchestrator emits a `device_action` event on
`/ws/chat` alongside the normal `tool_call` / `tool_result` pair, and
the app fires the corresponding native flow.

Currently wired:

| Action                      | What it does                                            | Native surface                                         |
|-----------------------------|---------------------------------------------------------|--------------------------------------------------------|
| `set_alarm`                 | Schedule an alarm in the user's Clock app               | `AlarmClock.ACTION_SET_ALARM` (silent, `EXTRA_SKIP_UI`)|
| `take_photo`                | Capture a photo and hand it back to the LLM             | `CaptureActivity` → `POST /api/companion/upload`       |
| `identify_object_in_photo`  | Photo + vision-model identification (optional `hint`)   | Same camera flow, server-side vision chain             |
| `read_text_from_image`      | Photo + OCR                                             | Same camera flow, server-side OCR chain                |
| `who_is_in_view`            | Photo + face recognition against the enrolled gallery   | Same camera flow, server-side face-rec chain           |

The chat screen shows the device outcome alongside the reply, with
the matching tool call in the details. The assist overlay shows the
action count during its Thinking phase and lets the LLM's reply
play out via TTS. For `set_alarm`, the agent sends the request to
Android without waiting for Clock to confirm the alarm. The four camera
variants share one capture-and-upload primitive: the dispatcher
launches the device camera, the user takes the shot, and the JPEG is
POSTed to the agent's `/api/companion/upload` keyed by the
`tool_call_id` so the agent's awaiting future resolves with the
resulting `image_url`.

**Permissions and toggles.** The alarm action requires
`com.android.alarm.permission.SET_ALARM` (a normal-permission grant on
install). The camera actions require the runtime `CAMERA`
permission. Settings exposes one master camera switch (gating
`take_photo`, the underlying primitive) and three per-tool switches
(`identify_object_in_photo`, `read_text_from_image`,
`who_is_in_view`), all default ON; turning any off causes the
dispatcher to short-circuit with `Disabled` before launching the
camera.

Adding a new device action means: define the MCP tool agent-side, add
it to `DEVICE_ACTION_TOOLS`, and on the app side add a new
`DeviceAction` sealed-class variant + dispatcher branch + display row
in `DeviceActionCard.kt`. Wire format and the camera-capture flow are
documented in [`docs/wire-protocol.md`](docs/wire-protocol.md).

### Push notifications

General notifications fan out through UnifiedPush. A payload with a
`session_id` opens that chat when tapped. [Private reminders](#optional-phone-pairing)
use a content-free hint and fetch details over paired HTTPS. For immediate
hints use an ntfy topic on the server's configured `REMINDER_NTFY_ORIGIN`.
[Kiosk alerts](#household-alerts-in-kiosk) use the display's room assignment.

#### One-time setup

1. **Install the ntfy Android app** from
   [F-Droid](https://f-droid.org/en/packages/io.heckel.ntfy/), the
   Play Store, or `https://ntfy.sh/app`.
2. **Point ntfy at your server** — open the ntfy app, set Default
   server URL to your self-hosted instance (e.g. `https://ntfy.lan` or
   `http://10.0.0.x:8585`), or leave it pointing at the public
   `https://ntfy.sh` for testing.
3. **Exempt ntfy from battery optimization** — Android Settings →
   Apps → ntfy → Battery → **Unrestricted**. The ntfy app holds the
   long-lived socket to the ntfy server; aggressive OEM background
   limits (especially Samsung One UI) will silently kill it
   otherwise. Optionally do the same for HavenCore as
   belt-and-suspenders.
4. **In HavenCore Settings → Notifications**, flip Enable
   notifications. Approve the `POST_NOTIFICATIONS` permission prompt
   on Android 13+. Status flips from `Awaiting endpoint` to `Ready` in
   ~1 s — the masked endpoint URL is visible underneath.

#### What's wired

For general notifications the agent fans out push payloads to each registered device's
endpoint; the ntfy server forwards bytes byte-for-byte to the ntfy
app on the phone, which broadcasts to HavenCore's `PushReceiver`.
Severity maps to notification priority: `none` / `info` → default,
`warn` → high + short vibration, `alert` → high + long pulsing
vibration. System Do-Not-Disturb is respected.

The wire format and the `session_id` deep-link contract are
documented in [`docs/wire-protocol.md`](docs/wire-protocol.md).

## Configuration

Use a trusted network and a hostname with a certificate Android trusts.
Pairing and mobile image jobs require HTTPS, even over a VPN. Each
image job gets its own grant. The app still permits HTTP for legacy
chat and general push. Keep those services and the dashboard private.
Pairing protects only the routes that check credentials.

See [`docs/wire-protocol.md`](docs/wire-protocol.md) for the WS
framing and event-shape gotchas the app builds on,
[`docs/voice-assist.md`](docs/voice-assist.md) for the assist-overlay
architecture, [`docs/wake-word.md`](docs/wake-word.md) for the
wall-display / wake-word architecture, and
[`docs/design-system.md`](docs/design-system.md) for color /
typography / shape / motion tokens and component patterns.

## Continuing work across repositories

For work across both repositories, open [HavenCore.code-workspace](HavenCore.code-workspace)
with the two checkouts side by side. The [active queue](../havencore/docs/next-steps.md)
holds current work and handoff instructions. The [shared board](../havencore/docs/havencore-project.md)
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
`python3 scripts/next-step.py` to pass the first unchecked coding item,
its description and section guidance to the new chat. The camera run
continues one verified commit at a time until the coding queue ends,
work pauses or a decision is needed. Live rollout is separate.
The launcher keeps normal Codex approval settings and
opens a single session when work is queued. An empty queue ends the
launcher without starting a chat. Let the current step finish before starting another.

## Roadmap

The [shared rollout record](../havencore/docs/havencore-project.md#deployment-and-hardware-evidence)
covers the latest agent, phone and tablet builds, including Ask Selene
conversations. The dashboard and phone support measured visit paths.
New camera processing remains off. See the [camera plan](../havencore/docs/camera-integration.md).
The [implementation handoff](docs/companion-roadmap.md#implementation-handoff)
separates local checks from hardware evidence. The
[mounted kiosk checks](docs/kiosk-design.md#mounted-tablet-checklist),
[extended tablet trial](docs/kiosk-design.md#extended-device-trial)
and [dashboard gaps](docs/mobile-coverage.md#remaining-work) remain open.
The [interactive demo](docs/companion-demo.html) uses sample data.

Longer-term possibilities include the following.

- **Multi-turn personal voice** — the assistant overlay still handles
  one round trip. [Kiosk](#ask-selene-in-kiosk) can already continue
  by tap or listen after each reply until the room goes quiet.
- **Lock-task / true kiosk pinning** for the docked-tablet scenario.
  The legacy wake window uses fullscreen and show-when-locked flags.
  Shared Kiosk protects settings inside the app. Neither pins Android
  to HavenCore.
- **Todo / shopping list** — pending the agent-side `todo.*` MCP
  tools.
- **Wider access controls** for legacy chat and dashboard routes.

## License

LGPL-2.1 — matches the upstream HavenCore repo.
