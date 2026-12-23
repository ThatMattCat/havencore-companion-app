# HavenCore on a shared tablet

For the HC-26 through HC-37 design, see [a dashboard for each tablet](kiosk-builder.md)
and the [offline concept](kiosk-builder.html). The checks below include the original HC-18 through HC-25 flows.

## Upgrade and recovery

HC-38 · Android and agent · 2026-12-21

Update the agent before the APK. Keep each display on its own pairing.
Check the full ID in **Owner settings** against the [server list](../../havencore/docs/companion-pairing.md#owner-commands),
especially when two tablets have the same name.

| Starting point | What to do |
|---|---|
| HC-25 room already paired | Keep the app data, trusted HTTPS origin, owner PIN and assignment. Verify the existing room first. Use **Save** for local changes and open **Choose devices**. Review the [migration draft](#dashboard-migration) in favorite order. Empty stays empty. Keep each wake source selected or change it in **Display and screensaver** first. |
| New shared tablet | [Create a PIN and pair](kiosk-guide.md#shared-room-display) with a fresh invitation. If you need alert rules, have the server owner [assign them first](../../havencore/docs/companion-pairing.md#household-alerts-hc-24). Otherwise choose the physical room in the editor. |
| Dashboard already published | Use **Edit dashboard**. The same PIN unlock covers layout and device access. Open **Choose devices** to change controls. Save portrait and landscape arrangements separately when they use different column counts. |
| Voice already enabled | Keep the pairing. After both updates, check **After Selene speaks** in [voice settings](kiosk-guide.md#ask-selene-in-kiosk). Existing single follow-up settings carry over. Repeated listening and online lookups need separate choices. |

For first publication on either path, open the [owner editor](#owner-editor).
Preview the layout and check each control, including separate level
permissions. Use **Save and lock**, then check the shared screen and
reopen the app. Publication keeps the room, owner phone, alert rules
and receiver grants. Each new camera still needs local consent.

**Avoid reassignment during recovery.** The server's `devices display`
command replaces the assignment even for the same room. It removes the
dashboard and manager, replaces alert rules and resets local options.
If a move is intentional, verify the new room, republish, relink the
owner phone and review all local choices, including audio and cameras.

| What happened | How to recover |
|---|---|
| Editor needs a server update | Keep using the legacy room until the agent supports editing. After publication an older agent cannot restore the previous grants. Restore the compatible agent and refresh. |
| Save interrupted or declined | Keep the editor unlocked and choose **Retry** if offered. It reads back the dashboard. Check the published result before submitting anything again. A conflict loads the winner. [Review a failed draft](#recovering-an-edit) only on the original revision. |
| Room offline | Reconnect Wi-Fi and check the HTTPS gateway and Home Assistant. Wait for the next room check or tap **Retry**. Readings, controls, listeners and video return only after fresh access. Verify any interrupted device change on the device before acting again. |
| Camera off after reconnect | Verify the exact ID under **Live views on this tablet**. Re-enable the view only if it is still appropriate. A removed and re-added camera needs fresh consent even if the tablet missed the removal. Older agents cannot verify continuous access across skipped revisions. |
| Display access ended | After revocation, use the local PIN and a fresh invitation, match the new pairing ID and set up the new assignment. For a lost enrollment reply, first check for and revoke any orphan pairing. |

In this synthetic recovery check, Courtyard stayed selected throughout
the outage. Garden Gate was removed and added back. Only Courtyard
resumed. The landscape stands in for video in this Android 35 render.

![A live muted Courtyard tile beside Garden Gate marked Off in Owner settings, with room audio and hands-free voice ready](mobile-design/hc37-recovered.png)

### Mounted tablet checklist

**Pending hardware verification.** Use approved equipment, synthetic
alerts and cameras pointed at test patterns. Keep the [HC-25 extended
trial](#extended-device-trial) separate. Record the builds, Android
version, orientation, text scale, elapsed time and observations without
identifiers, credentials, images of the room or voice transcripts.

- [ ] **Touch and reach.** At mounting height, test one-handed scrolling,
      swaps, all four handles, edge scrolling, Undo, preview and lock.
      Rotate and reopen. Verify gaps and both layouts. A wake tap, drag
      or preview must never operate a device.
- [ ] **TalkBack and text.** Check focus order, distinct names, units,
      state announcements, position and size controls without dragging,
      confirmation, pause, expand and return. Repeat with enlarged text,
      reduced motion, gesture bars and the keyboard open.
- [ ] **Glare and distance.** In direct light and at night, check the
      clock, small units, pending and unavailable labels, view-only
      badges, camera switches and idle brightness from across the room.
- [ ] **Latency and interruptions.** Time touch to readback, wake to
      listening, alert to display, first video frame and recovery after
      Wi-Fi loss. Interrupt a voice turn and a low-volume clip with a
      test alert. Check for a single listener and no repeated commands.
- [ ] **Decoder limits and privacy.** Compare zero, one and two muted
      feeds. Log resolution, bandwidth, stalls and dropped frames.
      Try unmuting each feed in turn, then interrupt it with room audio.
      Check that the next session starts silent after a five-minute renewal.
      Check pause, expansion, off-screen tiles, PIN entry, screensaver,
      background, removal, re-addition and revocation for residual frames,
      audio or playback without consent.
- [ ] **Heat and power.** Run each feed count for the same duration and
      brightness. Record temperature or thermal warnings, battery change
      and charging state. Disconnect and restore power, then reboot and
      unlock. Verify the locked room and the phone report. Set a stream
      limit only after reviewing measurements.

## Live camera tiles

HC-36 · Android · 2026-12-21

[Choose each camera](kiosk-guide.md#live-camera-tiles) after unlocking
Owner settings. Verify its ID before confirming. The separate
**Cameras** list shows which sources support a stream. The agent checks
advertised HLS support during selection and validates the actual playlist
when playback starts. A new editor session or a conflicting
save requires fresh confirmation of new cameras. You can resize a
published tile with just the PIN. Keep at least two rows and two columns
where the screen allows.

| Sound on for one camera | Interrupted view |
|---|---|
| ![Courtyard unmuted beside Garden Gate muted](mobile-design/hc36-day.png) | ![One stalled camera with a retry button beside a live view](mobile-design/hc36-stalled.png) |

The [paired player](wire-protocol.md#live-kiosk-cameras-hc-35) runs
only on the locked dashboard. The local switches are saved with the
assignment on this tablet. Phone appearance settings cannot enable
them. Removing a tile clears its local switch. After missed updates,
the [agent's selection history](wire-protocol.md#camera-consent-across-dashboard-revisions)
lets the tablet retain only continuously selected views. Choose a low-resolution
video source on the server because the agent offers a single rendition.
The live view includes any supported audio in that stream. Anyone at the
tablet can unmute it. Use a video-only source to keep audio private.
Expansion keeps the same player and sound setting. Other views stop
until you return. To keep camera audio from triggering a voice request,
hands-free listening pauses while a camera is unmuted. **Ask Selene**
mutes the camera before starting a voice request.

| What you see | What to do |
|---|---|
| Off in Owner settings | Unlock the display, enable that camera under **Live views on this tablet** and save. |
| Connecting | Wait for the first rendered frame. Pause cancels the view. |
| Live | The view has no playable audio track. |
| Live · Muted | Tap the speaker to listen. This mutes any other camera. |
| Live · Unmuted | Tap the speaker again to mute. Losing Android audio focus also mutes the view. |
| Live · Audio busy | The tablet could not take audio focus. Tap the speaker to try again. |
| Paused | Tap play to request a new session. Pause clears the image. Use the owner switch for a persistent opt-out. |
| Stream stalled | The stream failed or no frame arrived for 12 seconds. Check the connection and retry. If the tablet cannot decode the main feed, select the camera’s lower-resolution stream in Owner settings. |
| Snapshot only or no compatible stream | Check for HLS video with optional AAC-LC audio. The tablet never substitutes event or phone snapshots. |
| Unavailable or access lost | Check the source and display grants. Refresh the dashboard after correcting the issue. A revoked pairing needs a new invitation. |

Scrolling a tile out of view, filtering it out, leaving the dashboard,
opening the owner PIN, backgrounding the app and entering the screensaver
release playback. A changed assignment or dashboard revision closes old
sessions. A visible view rechecks its grant and local consent before
renewing. Every new session starts muted, including automatic renewals.
Cleanup releases audio focus and drops the local video surface even when
the server cannot receive the stop request.

Android 35 Robolectric renders use synthetic landscape stand-ins for
video. Separate Media3 checks fetch two synthetic fMP4 HLS feeds from
mock HTTPS. Check actual decoder output, frame clearing, glare, touch,
TalkBack, latency, bandwidth, temperature and power on the mounted
tablet with one feed and then two before choosing any stream limit.

## Requests on a published dashboard

HC-34 · Android and agent · 2026-12-20

Open **Room request** to browse devices or type. The tablet resolves
typed requests locally. [Ask Selene](#room-voice) accepts natural
speech. Both can use every published tile except cameras, even when
a filter hides it or it is off screen. The editor, personal chat,
memory and camera frames stay outside the request.

| Typed requests | Spoken choices |
|---|---|
| ![Daytime device list with real rooms and available controls](mobile-design/hc34-devices.png) | ![Two lamps with the same alias awaiting confirmation at night](mobile-design/hc34-voice.png) |

| Try typing these with your tile and room names | What happens |
|---|---|
| “Temperature here” | Shows matching readings in the tablet’s assigned room. |
| “What’s the humidity in Loft?” | Shows readings using the reported area and tile precision. |
| “Turn off Reading lamp” | Looks across rooms by tile label, device or channel. If two match, check the room and ID and tap the one you want. |
| “Turn on Porch plug in Unassigned” | Matches a device with no HA area. An unknown room never falls back to the local one. |
| “Set Breeze to 66 percent” | Proposes a supported fan speed or light brightness when the device is already on. |
| “Raise thermostat here” | Proposes one exact step within range. Display rounding never changes that step. |
| “Turn off all lights” | Reviews eligible lights across the whole selection. Add “in Loft” or “here” to narrow the list. |

In a typed request, “the lights” defaults to the tablet’s room.
An explicit “all” can group power changes for lights, switches or fans.
If two areas share the requested name, choose one exact device instead.
When you speak, Selene interprets the request, so check her choices.
Every change requires a tap. A marked list has one confirmation button
with the count. Check the [agent and tablet versions](wire-protocol.md#published-kiosk-requests-hc-34)
before use. The tablet stops on the first unconfirmed change. Check
individual devices before retrying. Confirmed changes are not rolled back.

## Owner editor

HC-31, HC-32 and HC-38 · Android · 2026-12-21

After [pairing the tablet](kiosk-guide.md#shared-room-display), one local
PIN unlock covers the whole edit. If you change screen or wake settings
first, tap **Save** to keep working. For an existing dashboard, open
**Edit dashboard**. You can change layout, header, names and reading
precision without browsing the home.

| First setup | Editing a room display |
|---|---|
| ![Tablet room selection and cross-room search](mobile-design/hc31-setup.png) | ![Night device picker with a selected lamp and an unavailable light](mobile-design/hc38-picker.png) |

1. In unlocked Owner settings, **Choose devices**
   opens the [paired editor](../../havencore/docs/companion-pairing.md#kiosk-editor-hc-27)
   and loads the catalog over HTTPS. The PIN stays local. An older agent
   may refuse the request. Update the agent and tap **Retry**.
2. On first setup choose the tablet’s room for routing. Existing tablets
   keep their room. Search by name, channel, type or room. **Unassigned**
   includes devices with no room. Filters only change what you see.
   **Select all matches** adds currently available matches as view only.
   **Clear matches** removes eligible matches from the draft. If the
   selection would exceed 64 tiles, narrow it before adding anything.
3. **Review tiles** opens [Arrange tiles](#arrange-tiles) and flags new
   controls. Select a tile and choose **Edit tile** to check its exact
   ID, give it a name, or select **Auto**, **0**, **1**
   or **2** decimals for a reading. Thermostat setpoints keep their
   exact steps. Check the [controls](#device-controls) you want this
   tablet to have. Use **Apply** to return to the draft.
4. Choose **Compact**, **Thin** or **Scenic**. **Preview** opens the
   same grid without device actions. The catalog has no live readings.
   For a new source the decimals editor labels its sample as an example
   and preview shows **After save**. **Back to editor** returns to the
   draft. **Save** checks the published dashboard and returns to Owner
   settings. You can now enable individual live views, save local options
   or edit again without another PIN. **Save and lock** checks the result
   and returns to the shared screen. **Cancel** locks and discards unsaved edits.

![A light with an explicit power control option](mobile-design/hc31-control.png)

| Review and save | Continue in Owner settings |
|---|---|
| ![Dashboard preview and separate Save and Save and lock buttons](mobile-design/hc38-save.png) | ![Verified save confirmation with the new live view still off](mobile-design/hc38-camera.png) |

### Arrange tiles

| Day | Night |
|---|---|
| ![Four columns of readings and controls with a selected light](mobile-design/hc32-day.png) | ![The selected light has four corner handles](mobile-design/hc32-night.png) |

- Drag a tile by its middle. Drop it on another tile of the same size
  to swap them. Leave a dashed cell empty to separate groups. Swipe
  in a gap or margin to scroll. While dragging, hold near the top or
  bottom of the grid to scroll in that direction.
- Tap a tile and drag any corner to resize it. The opposite corner stays
  fixed. Tiles snap to whole cells, up to six rows high. Overlapping
  neighbors move to nearby free space and keep their sizes. If there
  is no room, try a smaller size or another position.
- For precise placement, select **Edit tile** and adjust **Column**,
  **Row**, **Width** and **Height**. Counting starts at one. Choose
  **Apply** to update the draft. With a keyboard, Tab to a tile, use
  arrows to move it, Shift and arrows to resize it, or Enter to edit.
- **Undo** reverses one placement and all the neighbors it moved.
  It leaves names and permissions alone. Changing the selection of
  devices starts a new undo history. **Preview** shows the resulting
  positions with live controls disabled.

Each column count from one to four has its own layout. The tablet picks
a grid based on the available width and text size. A new width starts
with automatic placement. **Save and lock** keeps the other widths
intact. If rotating would restart the activity, save before turning
the tablet and unlock again to arrange the other layout.

### Recovering an edit

If a save fails, keep the tablet unlocked. **Retry** reads the current
dashboard without repeating the write. If the original assignment and
revision are unchanged, the editor restores the proposed tiles. Open
**Choose devices** to check changes to access. Remove unavailable tiles
or wait until they recover. A conflicting revision opens the current server
version for review and discards the old draft.

Editor expiry clears the catalog and pending camera confirmations.
While unlocked, **Choose devices** can reload it without a prompt.
Cancel, five minutes of inactivity,
activity recreation and backgrounding discard the entire edit and
relock the tablet. Resizing an open window cancels an active drag.
An interrupted publication may already have reached the server. Check
the latest dashboard after reconnecting.

## Native device grid

HC-30 · Android · 2026-12-20

A published dashboard uses a panoramic clock and one to four columns.
Tap the clock to toggle the large view. At 1120 × 700 the default
**Compact** header is 119 dp, **Thin** is 72 dp and **Scenic** is
273 dp. **Rolling hills** frames the clock with the night lake, aurora
and a moon over the mountains in both themes. The controls move up in
[Scenic](mobile-design/hc30-scenic.png) to reveal the cabin and water.
On narrow screens the actions move below the clock. **Plain** hides
the artwork. The optional Selene avatar is independent of the scene.

| Day | Night |
|---|---|
| ![Four readings above light and heating controls and view-only tiles](mobile-design/hc30-day.png) | ![The same saved grid under a moonlit sky](mobile-design/hc30-night.png) |

[Portrait at 800 × 1024](mobile-design/hc30-portrait.png) uses a separate
three-column layout. At larger text sizes the grid uses fewer columns
and grows rows to fit their labels and controls. Scroll to reach the
rest. If there is no saved grid for this width, the app places readings
in single cells and gives controls two rows. Filters temporarily pack
the matching tiles together. **All** restores saved spans and gaps.
Neither filtering nor expanding the clock changes access or saves a layout.

The owner label takes precedence over the HA device name, then the entity
name. Where names collide, the grid adds channel, measurement or area
information. A number distinguishes remaining duplicates and the preview
prompts the owner to rename them. Numeric readings use the
[measurement defaults](kiosk-builder.md#reading-defaults) or saved precision.
The thermostat keeps its exact setpoint and step. A pending change disables
controls until readback. Check the device before repeating an unconfirmed
change.

On a published tablet, open **Owner mode** with the PIN and choose
**Layout preview**. The same Compose renderer accepts the owner's draft
without a command callback. **Back to editor** returns to owner settings.
Use [Edit dashboard](#owner-editor) to change the layout.
Existing favorites stay on the [legacy screen](#room-dashboard) until
publication. A published empty selection shows the clock and no tiles.

### Device controls

HC-33 · Android and agent · 2026-12-20

In **Edit tile**, choose **On and off** for an individual light, fan or
switch. **Brightness** and **Fan speed** are separate choices on supported
devices. You can allow either level without granting power. Use **Set
temperature** for a single thermostat target. Leaving every box clear
keeps the tile view only. The legacy room list keeps its original grants.

| Published controls | Speed without power |
|---|---|
| ![Two lights and a running fan with level controls beside a switch and a view-only lamp](mobile-design/hc33-day.png) | ![Owner choosing fan speed alone in the tile settings](mobile-design/hc33-permissions.png) |

On the locked display, use the switch for power. A power-only tile also
responds to a tap anywhere on the tile. When a device is on and reporting
its level, tap the sliders icon or the **Fan speed** or **Brightness**
button on smaller tiles. Move the slider or step with the minus and plus
buttons. **Set** sends the chosen percentage once. **Cancel** sends
nothing. If the reading or access changes while choosing, reopen the
picker and check the new value.

**Checking device** leaves all device actions disabled while the agent
checks the exact device. If the state changed first, review the new
reading. If confirmation fails, check the device before trying again.
Retry after a connection loss only reloads the display. A command
already received by Home Assistant may have taken effect.

### Grid checks

Android 35 Robolectric renders in `app/build/reports/hc30/` use synthetic
devices. Compared the day and night tablets with the offline reference
using a thermostat and extra readings in the space reserved for a future
camera. Checked the thin and expanded clock, filters, preview, pending
and unconfirmed changes, long labels at 320 dp and 150% text, and a
420 dp dynamic palette with stale, unknown and unavailable devices.
Compose checks cover touch target sizes, accessible unit names and
reflow between tablet widths. Mock HTTPS covers PIN entry, inert preview,
revision-bound light and quarter-degree thermostat commands and readback.
Check TalkBack, real touch, glare, frame pacing, system bars, playback
and live Home Assistant on hardware separately.

## Dashboard migration

HC-29 · Android paired client and owner state

The tablet keeps its old favorites until an owner publishes a dashboard.
Opening owner settings seeds a draft from visible, still-authorized rows
in their saved order. Empty stays empty. A read-only light or thermostat
stays read-only. A previously hidden motion sensor or doorbell can still
wake the legacy display. Before publishing a selection without that
source, explicitly turn its wake choice off or replace it in **Display
and screensaver**. Migration never adds a hidden source to the screen.

A published display follows the server's tile order. The old local star
and arrow controls disappear. Local screen, audio, voice and alert
preferences remain tied to the assignment. The published clock-only
state is distinct from an unassigned tablet. HC-29 exercised publication
through the controller with mock HTTPS.

When the assignment or revision changes, close pending requests, discard
old voice choices and compare wake events only within the new revision.
[Typed and spoken requests](#requests-on-a-published-dashboard) use the same
authorized IDs across rooms as touch. If a
save reply is lost, reload once and compare the document. Keep controls
unavailable while offline. Rotation and backgrounding relock the owner
panel and discard its draft, catalog and temporary editor grant.

## Remote management and recovery

HC-25 · 2026-12-20 · Android main app and HavenCore agent

An owner can [assign a personal phone to a display](../../havencore/docs/companion-pairing.md#remote-display-management-hc-25).
The tablet owner opts in behind the PIN. **Room displays** on the phone
shows only assigned displays. The area and last eight characters of the
pairing ID help distinguish similar labels. Each change targets the full
ID and current grant. The [wire contract](wire-protocol.md#remote-display-management)
keeps the latest report separate from any requested settings.

| Phone list | Daytime change awaiting readback | Nighttime editor |
|---|---|---|
| ![Three displays with current, stale and missing reports](mobile-design/hc25-list.png) | ![Requested plain clock compared with the reported hills](mobile-design/hc25-queued.png) | ![Day and night levels and an unsent change to the clock delay](mobile-design/hc25-night-edit.png) |

![PIN-protected tablet settings with remote management enabled](mobile-design/hc25-consent.png)

### Recovery behavior

| Interruption | Expected behavior |
|---|---|
| Battery limit pauses charging | Keep the dashboard or dim clock awake while Android reports external power. The phone may show **Not charging**. |
| Power disconnected | Remove the stay-awake flag. Report battery and charging on the next sync. Reconnect power and wake Android if needed. |
| Network, server or HA unavailable | Hide stale room controls and stop listening. Retry room reads while resumed. After 60 seconds without reports, the phone disables editing. Check the charger, Wi-Fi and server. |
| Management sync fails after a valid room read | Keep the dashboard available on a transport failure. Show a warning in owner settings. Check the phone for the actual report. |
| Reboot, app death or screen lock | Unlock Android and open HavenCore if it is no longer visible. Load the encrypted role, lock the owner panel and fetch a fresh room before starting any opted-in listener. No background room recording or remote unlock. |
| Permission or role change | Local microphone and camera choices stay local. Replacing a management grant requires a new opt-in. Reassigning a room resets the layout and grants. Revoking the display leaves the tablet in locked setup. |

A shared display skips the personal microphone service at boot.
Android [restricts microphone services started at boot](https://developer.android.com/about/versions/15/behavior-changes-15#fgs-boot-completed).
The fullscreen window and owner PIN protect the in-app experience.
Android Home and Recents remain accessible. User-exitable screen pinning
can help avoid accidental navigation. For a dedicated managed appliance,
[lock task mode](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode)
requires an allowlist controlled by device policy. Evaluate provisioning,
a recovery administrator and maintenance access on a spare tablet before
using that option. HC-25 makes no Android policy or launcher changes.

### Local verification

The Android 35 Robolectric tests in `DisplayManagementTest` use synthetic
HTTPS responses, battery broadcasts and an encrypted store with a test key.
They exercise consent, identity mismatches, stale writes, unplugging,
the boot startup gate, a cold launch with a saved role, loading a new
controller from disk, rotation and network loss during resume. The test
caught a listener restarting from the old screen before authorization.
A new foreground session now invalidates those callbacks. The listener
stays stopped through an offline resume and starts once after recovery.
A combined `RoomAlertsTest` scenario applied brightness changes during
the idle clock, a simulated wake and spoken reply with the moon enabled,
and a doorbell camera preview. The reply and preview remained active
until explicitly stopped.

Reviewed native renders under `app/build/reports/hc25/` against the
pairing and display settings screens. Checked day and night at 390 × 844,
dynamic color at 480 × 940, a long label at 320 × 640 with 135% text
and landscape tablet consent at 1120 × 700. Compared reduced-size
Chromium views of these screens with the existing tablet settings,
idle clock and camera alert. Reviewed empty, setup, offline,
stale, queued and editable states. The button centers wrapped labels,
and a short date keeps the time legible. Status uses text as well as color.
The editor needs no keyboard. An unsent edit survives activity recreation
only for the same revision. The phone sends nothing on rotation.

The agent tests use isolated PostgreSQL schemas, simulated HA and an
in-process HTTPS client. An additional accelerated run exercised 5,760
reports (one day’s count at 15-second intervals), 24 synthetic charging
cycles and 24 acknowledged appearance changes. This measures repeated
API use. It gives no evidence of actual battery life or day-long uptime.

### Extended device trial

**2026-12-23 UTC.** The [latest update](companion-roadmap.md#implementation-handoff)
preserved both installations. Android reported the tablet awake with
HavenCore holding the screen during a charge pause at 80 percent on AC.
The system Stay awake option was off. The extended check past the
30-minute timeout, physical wake tap and day and night trial remain open.

**Initial setup on 2026-12-20** — deployed HC-25 and updated the
Android 17 phone and Android 16 tablet in place. Verified both APKs,
launcher and share targets over Wireless ADB. After installation,
opened the tablet app and checked the **Ready for setup** and **Unlock
settings** controls through Android accessibility. Verified gateway
reachability from the tablet and the TLS certificate on the server.
After local owner unlock, paired the display over HTTPS and matched
the full ID before granting read-only room access. Enabled remote
management on the server and tablet, then saved and locked. Verified
four rows with no switches, the microphone and room audio off, and
a recent report with battery, charging and screen settings in the
owner phone's server feed. Android confirmed battery operation.
The server also grants the phone permission to send to the tablet.
Recheck local receiver consent before testing playback. The phone UI,
remote edits and the following trial remain open.
Use approved devices and nonprivate test data. Record elapsed time,
Android versions, interruptions and observed recovery without identifiers.

1. Run a mounted tablet through day and night. Check glare, distance,
   touch reach, TalkBack, navigation insets, idle clock and brightness.
   Compare actual battery and charging to the phone. Leave a charge limit
   enabled past Android’s screen timeout. Check that the clock stays
   visible and the first tap returns to the dashboard. Disconnect and
   restore power with the app visible and again while Android sleeps.
2. Change one of two displays from the phone. Check both screens and
   wait for the reported values. Test opt-out, expired changes, loss
   of Wi-Fi during a send and restoration without a second write.
3. Reboot, unlock and reopen. Repeat after process death and after
   backgrounding. Verify Keystore, relocking, one foreground listener,
   wake, touch, speech interruption, optional moon sync and return to idle.
4. Try a low-volume household clip and stop. Use a synthetic doorbell,
   confirm camera consent and expiry, and interrupt an active turn.
   Check access removal while viewing. Verify private content stays off
   the display. Record dropouts, latency, audio focus and frame pacing.

## Household alerts

HC-24 · 2026-12-20 · Android main app and HavenCore agent

A foreground tablet can show a public reminder, a doorbell or a security
alert. The owner [chooses exact automations and optional cameras](../../havencore/docs/companion-pairing.md#household-alerts-hc-24)
for each room display. The [local switches](kiosk-guide.md#household-alerts-in-kiosk)
start off. Nighttime suppression starts on. The [feed](wire-protocol.md#household-alerts)
has no personal inbox, profile, recognition or conversation access.

| Day | Night |
|---|---|
| ![Doorbell with another alert waiting and a choice to view the camera](mobile-design/hc24-bell.png) | ![Synthetic entry view alongside Selene’s temperature reply and Stop reply](mobile-design/hc24-reply.png) |
| ![Security alert ahead of two other events](mobile-design/hc24-security.png) | ![Nighttime camera with no active voice reply](mobile-design/hc24-night.png) |

### Public camera activity

CAM-10d adds a separate [camera feed](wire-protocol.md#camera-alerts).
In **Owner settings → Display and screensaver**, enable room camera
activity and, separately, public snapshots. Both start off. Night hours
apply to both feeds. Only “Camera activity” appears, with **View camera**
when a [public snapshot](../../havencore/docs/companion-pairing.md#public-camera-snapshots)
has been approved on both sides. The current view can differ from the event.
There is no audio. The alert expires 45 seconds after observation. Leaving
the foreground, locking or losing access clears the image. A replacement
needs a fresh tap.

### What takes priority

| Event | While the room is busy |
|---|---|
| Security | Stop any turn and room clip. Replace the current preview immediately. |
| Doorbell | Stop room audio, recording and follow-up. Let a simple spoken answer finish with its caption and **Stop reply**. Close pending light choices without sending them. |
| Camera activity | Stop room audio and voice. Wait behind security alerts and doorbells. |
| Reminder | Wait for voice, playback and pending controls to finish. Skip the reminder if it expires first. |

A new event never opens the camera. Tap **View camera** to start an
in-memory sequence of current snapshots. A higher priority event or a
newer event of the same kind closes the preview. Returning to the older
alert requires a new tap. Stop fetching on pause, lost access or expiry.
No alert starts speech or turns on the tablet camera.

**Dismiss** or Back clears just that event. The next eligible alert
appears, or the dashboard or dim clock returns. The previous brightness
returns with the clock. A room clip stopped by an alert stays stopped.
An owner panel or text request stays private. The display checks again
when it returns to the room.

### Verification

Run the Android 35 tests with synthetic data. The Compose renders go to
`app/build/reports/hc24/`.

```sh
./gradlew :app:testDebugUnitTest --tests '*Alert*Test*'
```

- Compared wide day and night renders at 1120 × 700 with the dashboard,
  voice and idle screens, at full size and reduced for distance. Checked
  caption and Stop placement, camera shape, priority, loading and failure
  states and the PIN settings. Reviewed 800 × 1024 portrait, 480 × 900
  dynamic color and [320 × 680 dark at 130% text](mobile-design/hc24-narrow.png).
  Actions stay below the scrolling content. The icon, heading and
  controls work without motion.
- Mock HTTPS and Robolectric exercised wake, competing events, quiet
  hours, camera opt-in, revocation, failed refresh, backgrounding, an
  interrupted clip and a doorbell during speech. Isolated PostgreSQL and
  synthetic HA covered two rooms, late frames, expiry and dismissal.
- Check actual reach, viewing distance, TalkBack, rotation, insets,
  network transitions, HA camera freshness, voice and audio timing on
  a mounted tablet. No live household events were used.

## Selene’s moon

HC-23 · 2026-12-20 · Android main app

Turn on **Show Selene** under **Owner settings → Display and screensaver**.
The moon can join the idle clock even with the microphone off. A smaller,
still moon sits below the weather when a wide dashboard has space.
[Voice requests](kiosk-guide.md#ask-selene-in-kiosk) work either way.

| Day | Night |
|---|---|
| ![Small moon over the hills below the dashboard clock](mobile-design/hc23-dashboard.png) | ![Moon beside the idle clock and wake instructions](mobile-design/hc23-idle.png) |
| ![Listening with a brighter halo and Cancel](mobile-design/hc23-listening.png) | ![Selene looking up while checking a request](mobile-design/hc23-thinking.png) |
| ![Concerned expression and a prompt to rephrase](mobile-design/hc23-concerned.png) | ![Speaking with a temperature caption and Stop](mobile-design/hc23-reply.png) |

### Choosing the design

We compared three native drawings on the dashboard, idle clock and voice
panel. From left to right, the sketches show a pearl moon, a midnight
moon and an eclipse. The pearl face kept its silhouette against the dark
sky and its eyes stayed distinct at dashboard size. Its crescent and dot
echo the open ring around the microphone.

![Day and night clock studies with the three moon designs](mobile-design/hc23-concepts.png)

### Motion and privacy

[The Compose drawing](../app/src/main/kotlin/ai/havencore/companion/ui/kiosk/KioskAvatar.kt)
gets a phase, expression, normalized mic level and five vowel weights.
It has no room name, transcript, audio buffer or WebView. The personal
[wall overlay](avatar-overlay.md) still uses its separate Live2D model.

Selene drifts and blinks at rest. Her halo brightens with the microphone
level and her gaze lifts while thinking. The reply changes her eye shape
and tilt. The player’s existing [speech cues](wire-protocol.md#kiosk-voice)
drive her mouth. Missing cues leave it closed. With Android animations
disabled each phase has a still pose and audio can play without waiting
for mouth cues. The phase label, captions and controls stay in the voice
panel. Touching the moon on the clock returns to the room.

### Moon checks

Run with JDK 17. Android 35 Robolectric writes synthetic renders to
`app/build/reports/hc23/`.

```sh
./gradlew :app:testDebugUnitTest --no-parallel --tests '*RoomVoiceTest*' --tests '*RoomDashboardTest.voice*'
```

- Compared the 1120 × 700 day and night screens with the previous
  dashboard, voice assist and avatar-free flow at full and reduced sizes.
  Checked portrait at 800 × 1024, dynamic color at 480 × 900 and
  [130% text with reduced motion](mobile-design/hc23-narrow.png) at
  320 × 680. A dark dynamic primary container initially gave the moon
  pale eyes. The drawing now keeps the features dark on a light face.
- Compared timed frames for drift, blinking, five vowels, a silent gap
  and follow-up. With motion disabled, repeated frames within a phase
  matched exactly. Checked the decorative drawing has no click action.
  The phase remains a live heading and Stop retains its 48 dp minimum.
- Mock HTTPS and simulated speech covered touch and wake with the moon
  on and off, one follow-up, Stop, a late cue, return to idle, denied
  microphone access, [failed playback](mobile-design/hc23-error.png),
  retry, light confirmation, focus loss and revocation.
- Check physical distance, glare, touch reach, TalkBack, system insets,
  power use, frame pacing, wake detection, echo and lip-sync against
  real speech on the mounted tablet. No installation or live commands.

## Room voice

Paired conversations · 2026-12-23 · Android and agent

[Enable voice under the owner PIN](kiosk-guide.md#ask-selene-in-kiosk).
The dashboard places **Ask Selene** below the clock. Listening gives
the microphone priority over incoming clips. Thinking closes the mic
and shows a caption as soon as the reply arrives. Speaking starts
when the player reports playback. Stop and Back dismiss the interaction.
The answer stays visible briefly after playback.
A [playback failure](mobile-design/hc22-error.png) leaves the caption and a way to speak again.
Use **Reply** within 15 seconds to continue. With automatic follow-ups,
the microphone reopens after a short pause and waits five seconds for
speech. **Keep listening until quiet** repeats this after each reply.
The existing single follow-up preference still opens the mic only once.
Device proposals wait up to 20 seconds for a tap. **Reply** discards
the proposal. The tablet clears the conversation on Stop, Back, silence,
timeout or leaving the dashboard. It keeps no personal chat session.

| Continue the conversation | Review a brightness change |
|---|---|
| ![Reply and Back to room below a spoken answer](mobile-design/kiosk-conversation.png) | ![Current brightness and the proposed level on the confirmation button](mobile-design/kiosk-voice-review.png) |

The original HC-22 screens below show the controls without the moon.

| Day | Night |
|---|---|
| ![Room dashboard with Ask Selene below the clock](mobile-design/hc22-day-dashboard.png) | ![Night dashboard with hands-free requests enabled](mobile-design/hc22-dark-dashboard.png) |
| ![Listening with the live mic halo and Cancel](mobile-design/hc22-day-listening.png) | ![Spoken temperature caption and Stop](mobile-design/hc22-dark-reply.png) |
| ![Exact light waiting for a tap](mobile-design/hc22-review.png) | ![Idle clock listening for the wake word](mobile-design/hc22-dark-idle.png) |

Voice and the avatar have separate switches. The native controls, captions
and phase indicators work on their own. HC-23 replaced the original
in-app model with [Selene’s moon](#selenes-moon).

The [speech contract](wire-protocol.md#kiosk-voice) uses the display’s
paired origin. On updated agents Selene interprets every utterance.
The server uses only this tablet’s local favorites or
[published devices](#requests-on-a-published-dashboard), excluding cameras.
The tablet speaks the answer or shows the exact changes for review.
The owner can enable public information lookups independently of
hands-free listening. Older agents retain local phrase matching.
Changes need a tap and a verified report.
A new revision invalidates the old choice. Assignment changes clear the
voice settings. Pausing cancels the detector, recording and playback.

### Room voice checks

Run with JDK 17. The current voice renders are under `app/build/reports/hc23/`.

```sh
./gradlew :app:testDebugUnitTest --no-parallel --tests '*RoomVoiceTest*' --tests '*RoomDashboardTest.voice*'
```

- Robolectric and a mock HTTPS server exercise touch, simulated wake
  from the clock, silence, interruption, focus, single follow-up, return
  to idle, permission denial, pairing loss, late results, tap review,
  missing cues, one or two sentences and recovery without replay.
- Compared the native dashboard, voice panel, clock, assist and receiver
  at tablet size and in reduced Chromium grids. Checked 800 × 1024
  portrait, 480 × 900 dynamic color, 320 × 680 night with 130% type,
  reduced motion, long labels, phase text and 48 dp action targets.
- The paired conversation tests cover tap replies, eight turns until
  silence, the six-pair history limit, stale replies, selection changes,
  rejected proposals, a confirmed brightness change and owner settings.
  See the [moon checks](#moon-checks) for animation coverage.
- After the [rollout](companion-roadmap.md#implementation-handoff),
  confirmed the tablet's **Ask Selene** control and checked the local
  model and speech services separately with synthetic inputs.
- Verify actual microphone handoff, room noise and echo, Android audio
  focus, output routing, interruption latency, timing against live
  audio, insets, viewing distance, touch reach and TalkBack on a
  mounted tablet.

## Room audio and requests

HC-21 · 2026-12-20 · Android main app and agent

[Enable a receiver](phone-guide.md#share-a-household-announcement-or-clip)
on a phone or under the owner PIN on a shared display. A local opt-in
and an [owner grant](../../havencore/docs/companion-pairing.md#android-receivers-and-room-requests-hc-21)
are both required. The dashboard shows playback and stop beneath the
clock on wide screens and above it in portrait. An incoming clip leaves
the in-app clock, ends idle voice detection and holds off the idle timer.
The tablet shows no sender, recording name or transcript. Entering owner
settings stops reception. Voice turns take priority.

| Day | Night |
|---|---|
| ![Day dashboard with volume and stop below the clock](mobile-design/hc21-day.png) | ![Night dashboard showing room request and local playback controls](mobile-design/hc21-night.png) |

The phone’s Create preview keeps its local play button. **Choose a speaker**
opens the HA flow. **Phones and tablets** lists Android devices with their
area, role and full pairing ID. Each send starts with an empty selection.
The second step shows the entire selection, volume limit and server.
Leaving before confirmation never uploads the clip. A saved receipt
allows a status check or stop after recreation.

| Choose devices | Check each report |
|---|---|
| ![Two displays with duplicate names selected, personal phone in quiet hours](mobile-design/hc21-phone-list.png) | ![Two independent receiver reports and a stop button](mobile-design/hc21-phone-status.png) |

**Room request** uses a local set of light and temperature phrases.
An explicit room wins over the paired source. Show every matching reading
or light and require a tap on the exact light. Legacy kiosks use the
owner’s assigned favorites. [Published kiosks](#requests-on-a-published-dashboard)
resolve typed and spoken requests across their selected rooms.

### Room audio checks

Android 35 Robolectric renders use synthetic devices. Run the tests with
JDK 17. New images appear under `app/build/reports/hc21/`.

```sh
./gradlew :app:testDebugUnitTest --no-parallel --tests '*RoomAudioTest*' --tests '*SpeakerTest*' --tests '*RoomsTest*' --tests '*RoomDashboardTest*'
```

- Compared day and night at 1120 × 700 and in a reduced Chromium grid
  with the original dashboards, voice assist, Devices and Create.
  Enlarged the tablet playback status. Checked portrait, dynamic color,
  duplicate names, narrow 320 dp screens with 130% type and scrolling
  review. The compact header now keeps Kitchen on one line.
- Checked labels, selected and disabled states, 48 dp controls, status
  without animation, explicit review, mock HTTPS, quiet hours, local
  interruption, revocation and loss of contact. The player in these
  checks is a test double. No real sound or household actions.
- Verify the HTTPS gateway, Android Keystore, codec support, media
  focus and routing, gain, stop latency, lock screen, touch reach,
  keyboard and system insets, TalkBack, distance, glare and frame
  timing on physical devices. Check the mounted tablet with the local
  wake detector and Android media output in use.

## Display and screensaver

HC-20 · Clock illustrations updated 2026-12-23

The moon beside Refresh starts the same clock as the idle timer.
Touch anywhere or press Back to return. The first tap can’t reach a
room control. The lock opens the [owner controls](kiosk-guide.md#display-and-screensaver).
**Rolling hills** shows the same lake as new chat on the phone. Light
uses the dawn illustration and dark uses the night illustration. Choose
**Plain** for a solid background. The clock uses bundled art and has
no access to personal media. Wake instructions sit below the clock so
the optional moon has room beside it or below it in portrait.

| Day with touch wake | Night with local voice wake enabled |
|---|---|
| ![Clock and weather above a mountain lake at dawn](mobile-design/hc20-day.png) | ![Night clock with a microphone indicator and touch instructions](mobile-design/hc20-night.png) |

The theme follows the app. Window brightness follows the tablet’s local
hour, including time zone changes. The screenshots show the pixels before
the screen dims. Kiosk requests immersive bars and sets `FLAG_KEEP_SCREEN_ON`
while `EXTRA_PLUGGED` indicates external power. Charging can stop and
restart at a battery protection limit without interrupting the dim clock.
Unplugging releases that flag. The [phone report](wire-protocol.md#remote-display-management)
still reflects actual charging or a full battery on external power.
Pause restores window settings and closes owner panels. Kiosk never asks
to bypass the lock screen or turn the tablet on.

The timer waits for touch gestures, pending controls and active turns to
finish. Owner panels relock after five minutes even with automatic idle
off. A new assignment resets the preferences and wake sources. The
[display feed](wire-protocol.md#shared-room-display) supplies weather,
motion and doorbell activity. A network failure leaves a clock with an
offline label. Lost authorization closes the clock. Optional local voice
wake ends at detection and never opens personal chat.

### Screensaver checks

Run the Android 35 checks with JDK 17. Synthetic renders go to
`app/build/reports/hc20/` and `app/build/reports/hc19/`.

```sh
./gradlew :app:testDebugUnitTest --tests '*ScreensaverTest*' --tests '*DisplayPreferencesTest*' --tests '*RoomDashboardTest*'
```

- Compared native Robolectric day and night renders at 1120 × 700 and
  at one-third width in Chromium beside the previous and updated room
  dashboards, owner settings and voice assist. The time stands out from
  a distance. Setup text and exact device IDs are for close reading.
- Checked portrait at 800 × 1024, dynamic color at 480 × 900, night
  at 320 × 680 with 130% text, long names, both backgrounds, weather
  hidden, offline, permission denied and overlapping schedule times.
  The moon, voice switch and save action have 48 dp minimum targets.
  The optional moon responds to reduced motion. The screensaver has
  one touch action.
- Simulated charging, paused charging on AC, unknown status on USB,
  full, power loss, reconnection, pause, time zone
  changes, encrypted reload, cancellation, role changes and relocking.
  Mock HTTPS exercised authorized motion and doorbell readings,
  reconnect without replay, stale events and revocation. Injected a
  local detection and a busy voice turn. See [room voice](#room-voice) for the
  live turn state and microphone handoff.
- Check actual panel brightness, glare, viewing distance, charging,
  screen lock, system bars, keyboard, reach, TalkBack, frame pacing,
  Android permission prompts, microphone detection and real HA timing
  during the [extended device trial](#extended-device-trial).

## Room dashboard

HC-19 · 2026-12-20 · Android main app

[Set up a shared room display](kiosk-guide.md#shared-room-display) with the
[owner’s room assignment](../../havencore/docs/companion-pairing.md#shared-display-access-hc-19).
The local PIN protects settings and exit. Pair the display separately
even when a personal phone already uses the same server. Review old wall
installations before resuming their listener.

| Kitchen by day | Bedroom at night |
|---|---|
| ![Kitchen showing a clock, weather, lights, thermostat, humidity, current track and last automation run](mobile-design/hc19-day.png) | ![Bedroom showing temperature, a reading light, window state and stale and unavailable readings](mobile-design/hc19-night.png) |

The room name and actions share the [mountain banner](#native-device-grid).
The first weather favorite follows the clock. Other favorites keep the
order chosen by the owner. Light rows act as switches. Thermostats show
the setpoint and room temperature separately. An unavailable device
retains its name. Missing authorization removes the control. A pending
change keeps the previous value until a device report arrives. A lost
response hides readings, warns that the change is uncertain and retries
only reads. The space below the clock can host Selene or an event later.

### Dashboard checks

Run `./gradlew :app:testDebugUnitTest --tests '*RoomDashboardTest*'`.
The tests use synthetic data and write native Android 35 renders under
`app/build/reports/hc19/`.

- Reviewed 1120 × 700 day and night alongside the original dashboard,
  Settings, wall controls and assist. Compared them again at one-third
  width in a local Chromium sheet. The clock, switches, temperature and
  unavailable states stand out. Activity times and setup text are for
  close reading. Physical distance and glare still need a mounted tablet.
- Checked 800 × 1024 portrait, 480 × 900 dynamic color, 320 × 680 night
  with 130% text and long names, pending, offline, waiting, revoked,
  empty and locked states. Separated stacked temperature readings, kept
  the horizon below the weather and enlarged offline headings. Light
  rows expose switch state and labeled actions have 48 dp targets.
  The dashboard uses no repeating decorative animation.
- Tested two independent encrypted stores with test keys, restart,
  rate limiting, damaged storage, owner edits, cancellation, pause,
  recreation, private entry points, mock HTTPS and delayed reports.
  Test real Keystore, lock and Recents behavior, insets, keyboard,
  TalkBack, reach, frame pacing and live HA changes on hardware.

## HC-18 prototype

Design review · 2026-12-20

A guest can check the time, adjust a room light and ask how warm it is.
The display never needs to open the owner's account to do that. The clock
and room name stay prominent at a distance. At arm’s length, the whole
light row is a switch and the voice action sits near the lower edge.

**This is a debug Compose prototype.** The room, invitation, PIN, lights,
weather and voice turn are fixtures. It makes no requests and never
opens a microphone, camera or speaker. The production Kiosk uses the separate
room dashboard above. Only the older personal wall display opens History
and can resume a chat on wake.

| Day | Night |
|---|---|
| ![Kitchen with a large clock, climate readings, two lights and Ask Selene](mobile-design/hc18-day-dashboard.png) | ![Dark kitchen with labeled switches and incoming audio off](mobile-design/hc18-night-dashboard.png) |
| ![Idle clock over a pale blue horizon](mobile-design/hc18-day-idle.png) | ![Night clock, date, clear sky and touch to return](mobile-design/hc18-night-idle.png) |
| ![Listening with a sample question and Cancel](mobile-design/hc18-day-listen.png) | ![Listening with a halo and named phase at night](mobile-design/hc18-night-listen.png) |
| ![Speaking with a room temperature caption and Stop](mobile-design/hc18-day-reply.png) | ![Dark spoken reply with the assist overlay equalizer](mobile-design/hc18-night-reply.png) |

## Try the prototype

Select the debug variant in Android Studio. Open
[KioskPrototype.kt](../app/src/debug/kotlin/ai/havencore/companion/prototype/KioskPrototype.kt)
and use Interactive Mode. The fixture assumes an owner has already set a
PIN. Use **284619** in this preview only.

1. Start **Choose a role**. Choose **Companion**, open Chat, then select
   **Change mode**. Or choose **Kiosk** directly. Enter the sample PIN.
2. Choose Kitchen or Garden room. Leave all options off, then tap **Pair
   with sample invitation**. The preview simulates an approved room.
   Try the switches. Tap the moon, then touch anywhere to return.
3. Open the lock, enable just the microphone and **Save and lock**.
   Choose **Ask Selene** and **Use sample question**. Cancel during
   listening or thinking, stop a reply or wait for the dashboard.
   Incoming audio can stay off throughout.
4. Press Back at the dashboard. A wrong PIN or cancellation leaves the
   display shared. After unlocking, choose **Switch to Companion** and
   confirm. The personal view starts at Home with no restored chat.
5. Start **Existing wall display** to try the upgrade path. No previous
   voice, camera or playback preference opts the room in.

| Role choice | Review before pairing | Portrait with microphone off |
|---|---|---|
| ![Companion for one person or Kiosk for the room](mobile-design/hc18-setup.png) | ![HTTPS destination and separate choices for audio, camera and microphone](mobile-design/hc18-pair.png) | ![Garden room with incoming audio enabled and microphone disabled](mobile-design/hc18-portrait.png) |

## Role and permission decisions

| Capability | Companion | Kiosk |
|---|---|---|
| Start and return | Personal Home. Notification links can resume a thread. | Resolve the saved role before loading a screen. Open only the authorized room, or a neutral setup or recovery screen. Discard chat links, reviewed drafts and private push payloads. |
| Personal information | History, Today, memory, approvals, private reminders and media subject to their existing checks. | No personal lists, badges, notification text, spoken reminders, previous sessions, approval actions, file sharing or web dashboard. Owner settings do not reveal any of these. |
| Devices | Existing phone inventory and exact control grants. | Only the server-selected readings and actions for this display. Show state read back from the device. Hide ungranted actions. |
| Voice | Existing assistant, chat and personal voice settings. | Microphone off by default. A local opt-in plus Android permission enables touch voice. Wake word needs a further choice. No personal chat socket, assistant fallback or saved transcript. |
| Camera | Existing capture preferences and separate remote camera grants. | Tablet camera stays off. An event preview needs an active event, a room camera grant, local opt-in and a tap. A [live tile](#live-camera-tiles) needs its own published grant and local switch. |
| Playback | Personal preview or explicit speaker destination. | Incoming clips off by default. Require a receiver grant and local opt-in. Room replies are separate. Never send private audio or change destinations on failure. |
| Administration | The owner chooses the role. | Require the owner PIN for settings, mode changes and in-app exit. Back dismisses the current interaction first. Keep **Save** inside Owner settings. Relock on **Save and lock**, cancellation, backgrounding or recreation. |

### Setup for a live display

1. Choose Companion or Kiosk before connecting. For a new Kiosk, the
   owner creates and confirms a six-digit local PIN during trusted setup.
   Protect its verifier with Android Keystore, rate-limit failed attempts
   across restarts and keep the PIN out of logs and saved UI state.
   Recovery requires owner re-enrollment. A forgotten PIN cannot unlock
   personal mode. The app PIN does not lock Android Home or Recents.
2. Confirm the trusted HTTPS origin, tablet label, requested room and
   optional features. Claim a fresh, short-lived
   [owner invitation](../../havencore/docs/companion-pairing.md#shared-display-access-hc-19)
   with `display: true` and `reminders: false`. Store the origin-bound credential separately
   from the phone pairing, encrypted with Keystore. Never retry a claim
   automatically. If the outcome is uncertain, check the owner list and
   revoke any orphan before using another invitation.
3. Show the full pairing ID in owner settings. The owner confirms that ID,
   a stable Home Assistant area ID and exact allowed entities. Duplicate
   labels cannot select a device. While waiting, show no household data.
   A room change needs a new owner decision. Replace the old layout,
   permissions and media before showing the new room.
4. On loss of connectivity, hide live controls and retry reads only.
   On revocation, cancel pending work, silence playback, clear the room
   and require a fresh invitation. Keep the local role locked. Ignore
   late responses for an old pairing, assignment or role.
5. On every role switch, stop capture and playback, close sockets, discard
   pending intents, notifications and private drafts, then start a fresh
   navigation stack. Apply the same boundary at boot, in Recents and to
   background receivers, share, assist, wake and avatar entry points.
   A missing or unreadable role on a configured display must fail closed.
   A fullscreen intent cannot grant a role or unlock settings.

### Existing installations

Keep configured phones in Companion. For `wall_display_enabled`, start
the upgrade in a neutral review state. Preserve model, threshold and
avatar settings, but pause services until the owner confirms setup.
Require a fresh display pairing. A transient wake window alone must
never migrate a phone.

The [display API](wire-protocol.md#shared-room-display) enforces a
separate assignment for every pairing. The personal home grant includes
unrelated household names and activity. Never assign it to a shared
display. Keep HavenCore an outbound client.

## Prototype verification

Run the Android 35 Robolectric checks with JDK 17. The
[prototype tests](../app/src/testDebug/kotlin/ai/havencore/companion/prototype/KioskPrototypeTest.kt)
write native mdpi renders to `app/build/reports/hc18/`.

```sh
./gradlew :app:testDebugUnitTest --tests '*KioskPrototypeTest*' --tests '*CompanionNavigationTest*' --rerun-tasks
```

- Compared 1120 × 700 day and night dashboards, idle clocks and all three
  voice phases with the existing wall and assist surfaces. Lowered the
  horizon behind Cancel and Stop. Checked the static reply with animation
  disabled. The caption and phase remain readable without movement.
- Reviewed 800 × 1024 setup and portrait, 480 × 900 dynamic color and
  320 × 680 dark at 130% text. Let room chips wrap, increased contrast
  for the disabled mic and checked the scrolling setup and controls.
  Tested the dashboard buttons and light rows for 48 dp minimum targets.
  Reviewed PIN rejection, waiting, offline and revoked states.
- Exercised wrong PIN, cancellation, return from Chat, independent
  choices, activity recreation, relocking, interruption, revocation
  during speech and a late response. The tests simulate the room grant.
  A separate HTTPS mock exercises the Android display client
  against the server contract, including excessive scopes and a 401.
- In the main app, wall and wake windows now drop cold and warm
  notification links. A change between personal and shared navigation
  removes the previous back stack and closes its mock chat socket. Phone
  links and the existing wake capture path still work. Toggling wall mode
  sent listener start and stop requests and preserved the avatar choice
  and wake threshold. This does not turn legacy History into Kiosk.
- On hardware, check viewing distance and glare, touch reach, TalkBack,
  gesture and keyboard insets, frame pacing, device lockdown, Keystore,
  real permission prompts, reboot, audio isolation and live revocation.
  No installation, deployment, pairing or push delivery was performed.
