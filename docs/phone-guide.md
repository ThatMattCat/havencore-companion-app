# Using HavenCore on your phone

[Build and install](../README.md#build-from-source) · [Pairing](#optional-phone-pairing) · [Notifications](#push-notifications) · [Chat](#chat-and-voice) · [Create](#create) · [Devices](#rooms-and-favorites) · [Routines](#routines) · [Memory](#memory) · [Cameras](#cameras-and-people) · [System](#system-health-tools-and-metrics)

## Connect to HavenCore

On first launch, enter your server URL and device name in **Connect to
HavenCore**. Choose **Save**, then **Test connection** to check the saved
address. Choose **Open HavenCore** to continue. Pairing is optional.
Use a trusted network. The dashboard has no login, and general chat
can work without a device credential. Use the same trusted HTTPS
address for chat and pairing to access household features.
For a shared tablet, follow the [Kiosk guide](kiosk-guide.md) instead.

## Optional phone pairing

1. On the trusted server dashboard, go to **Permissions → Devices → Pair device**.
   The invitation is private, single-use and valid for ten minutes.
2. On the phone, open **Settings → Phone pairing → Pair this phone**.
   Enter the HTTPS address and invitation. Check the destination and
   label before tapping **Pair**. Cancel discards the invitation locally.
3. Refresh the dashboard and match the **full pairing ID**. New phone
   pairings request identity and private reminders. The owner can
   [assign a role or individual permissions](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#dashboard-permissions).
   Check the exact devices and actions before saving. If pairing was
   interrupted, check the list and revoke any orphaned entry before retrying.

**Check access** contacts the original pairing server even if you change
the chat URL. Retry after an outage. A rejected credential is cleared.
**Forget** removes the local pairing only. Ask the owner to revoke it on
the server as well. Shared displays and wake windows hide phone pairing controls.

### Push notifications

General [UnifiedPush](https://unifiedpush.org/) notifications can reach
every registered endpoint. Use household-safe content. Tap a message
that includes a conversation ID to open that thread. Private reminders
use a content-free hint and fetch details over paired HTTPS.
[Kiosk alerts](kiosk-guide.md#household-alerts-in-kiosk) use a separate feed.

1. Install the [ntfy Android app](https://f-droid.org/en/packages/io.heckel.ntfy/)
   and set its default server to your self-hosted ntfy instance.
2. In Android **Settings → Apps → ntfy → Battery**, allow unrestricted
   background use so ntfy can stay connected.
3. Open **HavenCore → Settings → Notifications**, turn on **Enable
   notifications** and accept the Android notification prompt if shown.
   Look for **Ready** and a masked endpoint. See the
   [server setup and troubleshooting guide](https://github.com/ThatMattCat/havencore/blob/main/docs/integrations/companion-app.md#setup-walkthrough).

Android Do Not Disturb settings apply. See the [push protocol](wire-protocol.md#push)
for priorities, registration and tap behavior.

### Private reminders

[Enable push](#push-notifications) and allow notifications. Check
**Private reminders** in Permissions and reopen the app. When asking
Selene for a private reminder, specify the exact pairing ID. Your
original chat stays visible in History. Older identity-only clients
may need to pair again.

For immediate hints, use an ntfy topic on the agent’s configured
`REMINDER_NTFY_ORIGIN`. Open the app after reconnecting to pick up
missed reminders within 24 hours.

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

## Home

**Today** leads with a decision, an upcoming item or a recent conversation.
Tap **Review run** to see the plan. An authorized phone can act on
eligible requests. Older agents show an estimated deadline.
Pull down or tap Refresh to check for changes. Home also refreshes when
you return. Warnings identify missing or stale information. Each service
can be retried separately.

- The four Home tiles open **Devices**, **Memory**, **Agenda items**
  and **Tools**. When suggestions are waiting, tap **Suggested memories**
  to review them. **Agenda items** opens Routines.
- Tap the search icon on Home or open **More** to find a destination.
  Use the pin beside a result to put a shortcut on Home. On Home, move
  a shortcut to the top or unpin it.
  Changing the server clears these shortcuts.

For the dashboard's violet theme, open **Settings → Appearance**, choose
**Dark** and leave **Match my wallpaper** off. **System** follows Android
by default. The [app icon](mobile-design.md#android-icon)
keeps its colors in the app. Android can tint the launcher and notification
versions. All illustrations and DM Sans are bundled in the APK.

## Chat and voice

- **New chat** opens an empty composer. Tap a prompt below the lake
  to put it in the composer, edit it and tap **Send** when ready.
  Allow microphone access to use push-to-talk.
- **Chat** opens Conversations. Tap **Continue** on the desk illustration
  to resume the most recently created thread or choose an earlier one.
- Open **History** to see summaries, message counts, devices and times
  where available. Pull down to refresh. If a conversation fails to
  load, **Retry** preserves your unsent draft.
- Expand a reply to inspect tool calls, reasoning and timings. Device
  actions show their outcomes beside the reply.
- Use the speaker switch to read replies to typed messages aloud.
  Voice replies play automatically. Tap **Stop** during playback or
  tap the microphone to interrupt with a new question. While recording,
  **Stop** transcribes and sends. **Cancel** or Back discards the
  recording and keeps any typed text.

### Default assistant

Choose HavenCore under **Settings → Default assistant** or in Android’s
**Default apps → Digital assistant**. Invoke it with the assistant
gesture your device supports, such as holding Home or Power. The
overlay handles one request and speaks the answer, then closes. It can
reuse your personal chat session, including when invoked from the lock
screen on supported devices.

Adjust the silence timeout in **Settings → Voice**. The overlay stops
listening after silence or 15 seconds. Tap **Stop listening** to finish
sooner. See the [voice assistant guide](voice-assist.md) for device-specific setup.

### Device actions

Selene can ask Android’s Clock app to set an alarm. Check Clock to verify
it. Android accepts the request without reporting whether the alarm was saved.

Under **Settings → Camera tools**, **Allow photo requests** controls all
camera actions. Separate switches allow object identification, text
reading and recognition of enrolled people. The switches default on.
Android camera permission is also required. When the camera opens,
confirm a shot to upload the JPEG to the server or cancel to send nothing.
These [actions](wire-protocol.md#camera-capture-flow) are independent of
[household camera access](#cameras-and-people).

## Create

Each of the four covers shows its service status. Tap a cover to
open the studio. If one service is offline, you can still use the others.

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

The [owner setup](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#speaker-playback-hc-13)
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

1. Ask the server owner to [grant the exact pairing IDs](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#android-receivers-and-room-requests-hc-21).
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

### Generate an image

Open **Create → Generate image**. Describe the scene and put any lettering
in double quotes. **Aspect ratio** starts at 1:1. The current server also
offers 4:3, 3:4, 3:2, 2:3, 16:9 and 9:16. Choose the frame before
using **Enhance** so the local AI can compose for that shape.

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

Generation requires the updated [agent and trusted HTTPS setup](wire-protocol.md#image-jobs).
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

### Share to HavenCore

Choose **HavenCore** from the Android share sheet on a configured phone.
Share text or a link (up to 32,000 characters), or one still image
(up to 16 MiB and 64 megapixels).
For images, review the preview and question, then tap **Analyze photo**
to send a resized JPEG to your configured HavenCore server. The original
file name and EXIF metadata stay on the phone. Check the pixels for
anything private before uploading. Close the preview to cancel before
upload. After analysis, edit the response just like shared text. **Open
chat draft** starts a new chat and leaves the text unsent. This flow
requires no gallery-wide permission and is disabled in wall-display mode.

## Rooms and favorites

Use the same trusted HTTPS server for the app and [phone pairing](#optional-phone-pairing).
Ask the owner to grant room access to the exact pairing ID. The
[server guide](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#room-access-hc-12)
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

### Make a room request

In **Devices** or on the Kiosk dashboard, tap the speech bubbles by
Refresh. Choose a light or temperature request, or type one such as
“Turn off the lights in Kitchen”. A phone uses its owner-assigned room
unless you specify another. A legacy kiosk uses its room favorites.
Check the room and device before confirming a change. The menu never
opens a personal chat or microphone.

On a [published kiosk](kiosk-design.md#requests-on-a-published-dashboard),
you can also tap a device name to check its state. Try “Turn off Reading
lamp in Loft”, “Set Breeze to 66 percent” or “Raise thermostat here”.
Use the names on your dashboard. A filter only changes the grid.
“Turn off all lights” includes eligible lights in **every room on this
dashboard**. Add “here” to limit it to the tablet’s room. Review the
marked devices before tapping to confirm.

## Routines

A paired phone needs [automation access](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#automation-access-hc-15)
on the same trusted HTTPS server. Unpaired phones have a read-only overview.

- **Agenda** leads with pending decisions and includes disabled and
  event-triggered schedules. With management access, select an item to
  see the available changes. Depending on the item, you can edit its name
  or schedule, enable, disable, delete or run it now. **Run now** can
  operate real devices. Preview the next scheduled time on the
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

## Memory

Open **Memory** from Home or More. On a paired HTTPS phone, Home asks
only for the suggestion count. The owner can grant [memory access](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#memory-access-hc-14)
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

## Cameras and people

Use an unlocked personal phone paired to the same HTTPS server. Ask the
owner for [camera or people access](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#camera-and-people-access-hc-16).
The phone camera permission and chat camera settings are separate.
Camera rules, camera setup and camera alerts were removed on 2026-12-24
with the server's shadow camera service and are not rebuilt.
[Recorded events](#recorded-events) replace the old visit history.

### Snapshots

- Open **Devices → Cameras** or search **More** for **Cameras**. Tap a
  camera to request one still. The timer shows when it arrived. The
  camera may supply an older frame. Request a new snapshot to check again.

### Recorded events

Ask the owner to turn on [**Camera events**](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#camera-events-on-a-phone)
for this phone on the dashboard Permissions page and to choose the
cameras. It is separate from snapshots and from people access. This
screen has run in the app's tests only, not yet on a phone. The
[open checks](mobile-design.md#recorded-events) list what is unverified.

- Open **Devices → Camera events** or the **Events** tab, or search
  **More** for **Camera events**. The newest event is first. Each card
  shows a small picture of the person, animal or vehicle that mattered,
  who or what was seen, the camera, the time and the verdict. Scroll
  down for older events. Pull down to check for new ones.
- Use the chips to show one camera or one verdict. Turn on **Nothing
  moving** to include events where nothing moved. Those keep a report
  but no clip.
- Tap an event to play it. Pinch or double tap to zoom into the wide
  picture and drag to look around. Drag the slider to seek. Tap **Full
  screen** to turn the phone sideways. Tap the picture there to show or
  hide the controls.
- Over the clip, a box follows each person, animal or vehicle that
  moved, with its name when it was recognised. "Probably" before a name
  means it was carried over from a neighbouring event. A line shows
  where it has been so far. Dots mark a stretch where it was out of
  view. The household's zones are drawn faintly. Use the **Boxes**,
  **Paths** and **Zones** chips to hide any of these. **Still or
  ignored** adds parked cars and things in ignored areas. The phone
  remembers your choice. The same chips are in full screen.
- Below the clip, read why the event got its verdict and what each
  person, animal or vehicle did. The dot beside a title is the colour
  of that subject's box. Tap a card to make its box and path stand out
  and tap it again to show all alike. **Show from** jumps to that
  subject. Follow **Open the event at** to the event just before or
  after.
- A line under the controls says when boxes and paths are missing, for
  example on a server that does not send them yet. The clip still
  plays.
- "The recordings share is unavailable" means the event is stored on
  the household's network storage, which is off or unreachable. It opens
  again when the storage returns.
- If the phone cannot play a clip, watch it on the dashboard.

You can only look. Deleting, naming a face, correcting an event,
analysing or judging it again, answering "Was this right?", notes and
zones stay on the dashboard. The view closes when you leave the app or
lock the phone, and after two minutes without use unless a clip is
playing.

### Camera notifications

HavenCore can tell this phone when a recorded event is judged
**Notable** or a **Concern**. It is off by default on the server, and
nothing arrives until the owner has done both of these on the dashboard:

1. Turned notifications on under **Cameras**, **Settings**,
   **Notifications**, and chosen the levels, cameras and quiet hours
   there.
2. Turned on **Camera notifications** for this phone on the
   **Permissions** page. The phone also needs **Camera events** for
   the cameras concerned, or a tap has nothing to open.

On the phone, open **Settings**, **Camera notifications**:

- **Notify on this phone** is on by default. Off stops this phone from
  being told and removes what is posted, whatever the owner allowed.
- **Show the sentence and picture on the lock screen** is off by
  default. A locked phone then shows only "Camera event at home". Turn
  it on to see the camera, the level, the sentence and the picture
  without unlocking.
- **Sound and importance** opens Android's own settings for the two
  channels, **Camera: concern** and **Camera: notable**. Change the
  sound, silence one or turn one off there.
- The status lines say what the server last answered: allowed or not
  for this phone, and whether a push can reach it.

A push needs [alerts](#push-notifications) switched on with a
UnifiedPush distributor, as for reminders. Without it, or when the
status says the server did not accept the push address, notifications
arrive only when you open the app. Android 13 and later also ask for
permission to show notifications. If you refused, the card says so and
links to the system settings.

Each visit has one notification. If the same visit is judged more
serious later, its notification is replaced and alerts once more.
"and 2 more events since" counts later events of the same visit. A
notification for an event older than a day is not posted.

Tap a notification to unlock and open that event in
[recorded events](#recorded-events). If the event was deleted, or the
owner withdrew that camera, the list opens and says "That event is no
longer available". Opening or swiping a notification marks it as seen
on the server.

The bell at the top of the Events list shows the last seven days:
level, camera, time, the sentence and a small picture, with earlier
notifications of the same visit beneath the newest. The list comes
from the server each time, so it is there with or without push. "Not
turned on for this phone" there means the owner has not allowed it
yet. A dashboard test is titled **Test** and opens nothing.

The phone stores no sentence and no picture. See
[what stays on the phone](wire-protocol.md#paired-camera-notifications).

### People and profiles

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
- Review related appearances together, excluding uncertain images.
  You can preview cleanup counts on the phone. Bulk deletion and
  rescans stay on the server dashboard.
- Under **People and profiles → Reference coverage**, inspect missing
  angles and suggested photos. For [guided enrollment](mobile-design.md#reference-coverage),
  ask the person first. Choose a permitted home camera, check the still
  and approve saving it separately.

Leaving the app closes private media. Refresh history after an uncertain
result before acting again. The dashboard handles camera-to-room mapping,
profile administration and bulk maintenance. Shared displays have their
own [live views](kiosk-guide.md#live-camera-tiles).

## System health, tools and metrics

Open **System health** from Home or More to check the agent, database,
model server and tool connections. A failed vLLM check can appear
alongside a working chat provider. Scroll to check each media service.
**Tools** searches by server, name or description. Expand a tool’s inputs
to see which fields it requires. Browsing never runs a tool.

For the active chat provider and **Metrics**, pair over HTTPS and ask the
owner for [operations access](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#operations-access-hc-17).
This grant covers activity across the household. Expand **Daily counts
by server date** for exact dates and counts. Below the seven-day timings,
check the top tools and the latest 50 turns by device. Tap a turn to see
model time, individual tool timings and cache use.

These reports clear when you leave and expire after two minutes. Refresh
to check access and read again. Provider changes and logs stay on the
private dashboard.

## Wall-display mode

The older personal mode can open History. An upgrade with this setting
enabled pauses the listener and asks for review. Choose Kiosk in shared
spaces. Resume the old listener only on a trusted device.

**Settings → Wall-display mode → Enable wall-display mode** turns on the
legacy foreground microphone service. It listens locally for “Hey Selene”,
then records the request, opens personal chat in a fullscreen window
and sends the transcript. Supply the [four ONNX files](wake-word.md#onnx-asset-layout)
before building. Watch the persistent notification for the listening,
detection and recording stages. See the [wake-word guide](wake-word.md)
for threshold tuning, boot behavior and troubleshooting.

### Avatar overlay

The optional Live2D avatar defaults **off**. With the overlay enabled
and draw-over-other-apps permission granted, Mao floats over Home
Assistant during a wake turn. Touches pass through to Home Assistant.
The overlay dismisses after about eight seconds of inactivity.

Lip-sync and facial expressions have been verified on the Lenovo Tab
M11. The avatar still appears semi-transparent on that tablet. See
[avatar setup and known issues](avatar-overlay.md) for diagnostics.
