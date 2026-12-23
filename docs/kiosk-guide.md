# Using HavenCore on a shared tablet

[Build and install](../README.md#build-from-source) · [Setup](#shared-room-display) · [Voice](#ask-selene-in-kiosk) · [Cameras](#live-camera-tiles) · [Clock](#display-and-screensaver) · [Phone management](#manage-a-display-from-your-phone) · [Alerts](#household-alerts-in-kiosk)

## Shared room display

**Upgrading a paired tablet?** Keep its pairing and PIN. Update the
agent first, then update the app in place. Tap the lock to open **Owner
settings**. Choose **Edit dashboard** if you have already published a
layout, or **Choose devices** to review older favorites. Check wake sources
and controls before you publish. See [upgrade and recovery](kiosk-design.md#upgrade-and-recovery).

Open **Settings → Shared room display → Set up Kiosk** on a dedicated
tablet. You can also do this during first setup without entering a phone
server. Create a six-digit PIN. You’ll need it to open the lock, change
favorites or leave Kiosk. A lost PIN requires clearing the app’s data and
pairing again. The PIN only protects HavenCore. Android Home, Recents,
other apps and system settings remain accessible.

1. On the trusted dashboard, open [Permissions → Devices → Pair device](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#dashboard-permissions).
   The invitation works once within ten minutes. On the tablet, tap the
   lock and enter the PIN. Provide the trusted HTTPS server,
   a tablet label and the invitation. Check the destination before
   pairing. Use an updated HavenCore agent.
2. Match the full pairing ID on the server. If this new display needs
   [household alerts](#household-alerts-in-kiosk), assign them **before**
   publishing the dashboard. Open **Choose devices**. The list loads
   automatically using this tablet’s pairing. The PIN stays on the tablet.
   Choose the tablet’s physical room if unassigned. Search across rooms
   and unassigned devices. Select up to 64 tiles. New tiles start as
   **View only**.
3. Open **Review tiles**. [Drag tiles into place](kiosk-design.md#arrange-tiles)
   and pull a selected tile’s corners to resize it. **Edit tile** lets
   you set the position, size, name, decimals and supported controls.
   Choose a **Thin**, **Compact** or **Scenic** header. You can save
   different layouts for portrait and landscape when the column count changes.
   Everyone at the tablet can see these readings and use approved
   controls. Check **Preview**, then choose **Save** to continue in
   Owner settings or **Save and lock** to return to the shared screen.
   To [edit the dashboard later](kiosk-design.md#owner-editor),
   unlock **Owner settings → Edit dashboard** once with the PIN.
   **Choose devices** lets you change the selection and controls.
4. Use the [approved controls](kiosk-design.md#device-controls) to
   turn a light, fan or switch on or off, or adjust a thermostat by one
   step. Brightness and fan speed have separate permissions. While the
   device is on, tap the sliders icon, choose a level and tap **Set**.
   If verification fails, check the device. Refresh and automatic
   reconnect only read state.

Tap the clock to expand or collapse the [landscape](kiosk-design.md#native-device-grid).
Tap a category to narrow the view and **All** to restore the layout.
For typed commands, open [Room request](phone-guide.md#make-a-room-request).
“All lights” can include other rooms on the dashboard, even with a filter
active. Add “here” to limit a request to the tablet’s room.

Tablets with a [legacy room assignment](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#shared-display-access-hc-19)
can still arrange favorites with stars and arrows until the owner publishes
the first dashboard.

Kiosk keeps personal screens, chat history, tablet camera capture
and personal notifications off.
[Incoming room audio](phone-guide.md#share-a-household-announcement-or-clip) defaults off.

To retire the tablet, use the lock and confirm
**Switch to Companion**, then revoke the display pairing on the server.
See [the two tablet layouts and checks](kiosk-design.md#room-dashboard).

## Ask Selene in Kiosk

Under **Owner settings → Display and screensaver → Selene in this room**,
turn on **Allow voice requests**, then **Save and lock**. Grant Android
microphone access. Use a trusted HTTPS server with speech recognition and
speech synthesis. The tablet needs the [Silero model](wake-word.md#onnx-asset-layout)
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
device report. Use [Room request](phone-guide.md#make-a-room-request) to pick a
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
- **Show Selene** adds [a moon](kiosk-design.md#selenes-moon) to the
  idle clock and voice panel. With reduced motion, Selene holds still.
  The moon works without microphone access. Voice, captions and Stop
  work with the moon off. Kiosk needs no permission to draw over other apps.

Voice, hands-free activation, automatic follow-ups, lookups and the moon
are opt-in. Starting a request interrupts incoming room audio.
Use **Cancel**, **Stop** or Back to end a turn. **Ask again** starts
a fresh recording. If transcription or speech fails, use the
[room request menu](phone-guide.md#make-a-room-request). The dashboard returns to the
clock after its normal idle timeout.

## Live camera tiles

Anyone at the tablet can watch and unmute a live camera. Choose a
low-resolution [Home Assistant stream](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#live-kiosk-cameras-hc-35)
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
[playback and recovery](kiosk-design.md#live-camera-tiles).

## Display and screensaver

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
  check Android microphone access and the [model assets](wake-word.md#onnx-asset-layout).
- Optionally choose a room motion sensor or an automation that runs
  when the doorbell rings. The server owner must include each exact
  entity in the display’s read grant. Check the ID even if the names
  match. The room refreshes every 15 seconds. A brief motion pulse
  between checks can be missed.

## Manage a display from your phone

1. Ask the server owner to [link the display to this phone](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#remote-display-management-hc-25).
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
successful room check. See [recovery and device checks](kiosk-design.md#remote-management-and-recovery).

## Household alerts in Kiosk

The server owner can [assign household reminders, doorbells and security alerts](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#household-alerts-hc-24)
to individual displays. Only use messages and camera views suitable
for everyone in the room. Phone reminders and visitor history stay
private. Alerts are silent and require HavenCore in the foreground.

**The server’s `devices display` command replaces the room assignment.**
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

### Public camera activity

The server’s [camera alert feed](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#camera-alerts)
starts off. When available, **Show camera activity for this room** enables
silent, generic messages on this tablet. To let anyone in the room
tap for a current view, the owner must approve the camera on the server
and enable **Allow public camera snapshots** on the tablet. Both switches
start off. Night hours apply to both feeds. The image can differ from
the original event and closes when the alert expires. See
[public camera activity](kiosk-design.md#public-camera-activity).
