<div align="center">

# <img src="docs/screenshots/mark.svg" width="36" alt=""> HavenCore Companion

**Talk to Selene on your phone. Turn a tablet into a shared dashboard.**

The native Android app for [HavenCore](https://github.com/ThatMattCat/havencore), a self-hosted AI assistant for your home.

[Get started](#get-started) · [Phone](#on-your-phone) · [Kiosk](#shared-room-display) · [Build](#build-from-source)

<p>
  <a href="docs/screenshots/home.png"><img src="docs/screenshots/home.png" width="32%" alt="Home asks whether to turn off the studio lights after 30 minutes without motion"></a>
  <a href="docs/screenshots/new-chat.png"><img src="docs/screenshots/new-chat.png" width="32%" alt="New chat with Selene above the lake, three editable prompts and a microphone"></a>
  <a href="docs/screenshots/create.png"><img src="docs/screenshots/create.png" width="32%" alt="Create shows four ready studios for speech, transcription, image generation and visual questions"></a>
</p>

*Home, New chat and Create. All screenshots use fictional data.*

</div>

## Get started

Start your [HavenCore server](https://github.com/ThatMattCat/havencore/blob/main/docs/getting-started.md),
then [build and install the app](#build-from-source). The same APK runs on
phones and tablets with **Android 12 or later**.

- **Personal phone** — In **Connect to HavenCore**, enter your server URL and device name.
  Tap **Save**, **Test connection**, then **Open HavenCore**. You can start chatting immediately.
  [Pair this phone](docs/phone-guide.md#optional-phone-pairing) for private reminders and household access.
- **Shared tablet** — Choose **Shared room display → Set up Kiosk** during setup or in Settings.
  Create a six-digit owner PIN and [pair the display](docs/kiosk-guide.md#shared-room-display)
  with its own invitation. You can skip phone setup.

> **Keep HavenCore on a trusted network.** The dashboard has no login.
> Anyone who can reach it can change permissions. Pairing and image generation
> require HTTPS with a certificate Android trusts. Legacy chat and general
> push registration still allow HTTP and work without pairing.

To pair either device, open **Permissions → Devices → Pair device** on the
[server dashboard](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#dashboard-permissions).
Use the invitation once within ten minutes. Refresh the device list and match
the **full pairing ID** before choosing a role or granting individual permissions.

## On your phone

The studio lights are still on after 30 minutes without motion. **Today**
asks whether to turn them off. Tap **Review run** to check the lights,
the evidence and the deadline. With the right permissions, you can approve
that one run or decline it.

The [phone guide](docs/phone-guide.md) explains which features need
owner permission. Available studios depend on which services you run.

| Screen | What you can do |
| --- | --- |
| [Home](docs/phone-guide.md#home) | Check what’s next, resume a conversation or pin a shortcut from **More**. |
| [Chat](docs/phone-guide.md#chat-and-voice) | Type or use push-to-talk, interrupt replies and inspect tool results. Ask Selene to set an alarm or use the phone camera to read text, identify objects or recognize enrolled people. |
| [Create](docs/phone-guide.md#create) | Transcribe audio, generate speech or ask about a photo or video. Choose from seven image ratios, edit or undo an **Enhance** suggestion, then generate, compare and export images. |
| [Devices](docs/phone-guide.md#rooms-and-favorites) | Star favorite Home Assistant devices. Adjust lights and fans, toggle switches or type a room request, then check the reported state. |
| [Routines](docs/phone-guide.md#routines) | Manage schedules, inspect past runs and create private reminders with **Done** and **Snooze**. |
| [Memory](docs/phone-guide.md#memory) | Search episodes, trace a summary to its sources and choose which facts Selene should remember. |
| [Cameras](docs/phone-guide.md#snapshots) | Request a current snapshot from a permitted camera. |
| [Camera events](docs/phone-guide.md#recorded-events) | Browse what permitted cameras recorded, with a small picture, the verdict and who was seen. Play a clip with boxes, paths and zones drawn over it. You can only look. |
| [People and profiles](docs/phone-guide.md#people-and-profiles) | Browse enrolled people and their reference photos. Check which views are missing and add a guided photo with consent. |
| [System health](docs/phone-guide.md#system-health-tools-and-metrics) | Check services and browse tools. See model and tool timings for individual replies in **Metrics**. |

### Camera events

Someone walked up to the door and waited. **Camera events** lists what
your cameras recorded, newest first. Each row has a small picture of the
person, animal or vehicle that mattered, the verdict and its reason.
Open an event to play the clip. A box follows each subject, a line shows
where it has been and your zones are drawn faintly. The cards below say
who was seen and where they went.

<p align="center">
  <a href="docs/screenshots/camera-events-list.png"><img src="docs/screenshots/camera-events-list.png" width="32%" alt="Camera events lists Taylor at the porch door marked Notable, a cat in the yard marked No concern and an event whose recording is unavailable"></a>
  <a href="docs/screenshots/camera-events-clip.png"><img src="docs/screenshots/camera-events-clip.png" width="32%" alt="A clip paused at six seconds with a box labelled Person and Taylor, the path so far, a Yard area and a Kerb line, above chips for Boxes, Paths and Zones"></a>
  <a href="docs/screenshots/camera-events-subject.png"><img src="docs/screenshots/camera-events-subject.png" width="32%" alt="Taylor's card, highlighted in the clip, with time in view, what Taylor did, a match score, a link to the event before and a face picture"></a>
</p>

*Drawn from the app's tests. The events are invented and the clip is a drawing, not a recording.*

The owner [chooses the cameras](https://github.com/ThatMattCat/havencore/blob/main/docs/companion-pairing.md#camera-events-on-a-phone)
for each phone under **Camera events** on the Permissions page. It is
off until then. You can only look. Deleting, naming a face, correcting
an event, analysing or judging it again, notes and zones stay on the
dashboard. See
[recorded events](docs/phone-guide.md#recorded-events) for the controls.

The phone can be [notified](docs/phone-guide.md#camera-notifications)
of an event judged notable or a concern. This is off by default on the
server. The owner turns it on under Cameras, Settings, Notifications on
the dashboard, and each phone needs the owner's **Camera notifications**
permission on the Permissions page. A notification arrives at once only
with push set up (UnifiedPush, as for reminders). Without push it
appears when the app is opened. There is one notification per visit,
a locked screen shows only "Camera event at home" unless you choose
otherwise, and a tap opens the event. The bell in the Events list
shows the last seven days. Built and tested with invented data;
not yet run on a phone.

This screen replaces the visit history. The old camera rules, camera
setup and camera alerts were removed on 2026-12-24 and are not rebuilt.
It has only run in the app's tests so far, not on a phone, so
[playback of real clips is unchecked](docs/mobile-design.md#recorded-events).

### Android integrations

- **[Default assistant](docs/phone-guide.md#default-assistant)** lets you
  hold Home or Power on supported devices to ask Selene a question.
- **[Share to HavenCore](docs/phone-guide.md#share-to-havencore)** accepts
  text, a link or one photo from another app. Review the photo before
  uploading it. Your chat draft waits for you to press **Send**.
- **Room audio** lets you preview an announcement and send it to an
  [authorized speaker](docs/phone-guide.md#play-a-clip-in-a-room) or up to eight
  [phones and tablets](docs/phone-guide.md#share-a-household-announcement-or-clip)
  that have opted in and have HavenCore open.
- **[Notifications](docs/phone-guide.md#push-notifications)** use UnifiedPush
  and ntfy. General messages can reopen a chat. Private reminders go to
  the paired phone.

<details>
<summary><strong>See Conversations, Chat and Speech studio in light mode</strong></summary>

<p align="center">
  <a href="docs/screenshots/conversations.png"><img src="docs/screenshots/conversations.png" width="32%" alt="Conversations with a shortcut to continue Evening plans"></a>
  <a href="docs/screenshots/chat.png"><img src="docs/screenshots/chat.png" width="32%" alt="Selene answers a follow-up about the porch lights and shows a tool result"></a>
  <a href="docs/mobile-design/hc10-preview.png"><img src="docs/mobile-design/hc10-preview.png" width="32%" alt="Speech studio with a four-second announcement paused halfway through playback"></a>
</p>

Under **Settings → Appearance**, choose **System**, **Light** or **Dark**.
Leave **Match my wallpaper** off for the violet palette shown here.

</details>

## Shared room display

![Kiosk at 8:42 PM with temperature, humidity, power and door readings above controls for a light, fan, porch switch and thermostat](docs/screenshots/kiosk.png)

[Choose devices across rooms](docs/kiosk-guide.md#shared-room-display),
then drag and resize tiles. Each starts as **View only**. Anyone at the
tablet can use the controls you enable. The owner PIN protects settings
and the exit to Companion. Android itself stays accessible.

Kiosk keeps personal chat, History, shares and phone notifications off the
shared screen. See the [Kiosk guide](docs/kiosk-guide.md) for setup and upgrades.

### Ask Selene in Kiosk

“Could you dim the counter lights?” Selene checks the devices on this
dashboard and suggests a brightness level. **Tap to confirm** before the
lights change. You can also ask a general question and follow up while
the panel is open. Closing it clears the conversation.

<p align="center">
  <a href="docs/mobile-design/kiosk-voice-review.png"><img src="docs/mobile-design/kiosk-voice-review.png" width="49%" alt="Selene proposes dimming the counter lights from 65 to 35 percent and waits for a tap"></a>
  <a href="docs/mobile-design/hc20-day.png"><img src="docs/mobile-design/hc20-day.png" width="49%" alt="Daytime clock with weather above a mountain lake and a touch-to-return prompt"></a>
</p>

Enable [voice requests](docs/kiosk-guide.md#ask-selene-in-kiosk) in
**Owner settings**. “Hey Selene”, automatic follow-ups, online lookups
and the moon avatar are separate options. Kiosk conversations use the
server’s local model.

### Display and screensaver

Set day and night brightness. Tap the [dim clock](docs/kiosk-guide.md#display-and-screensaver)
to return to the dashboard, or let voice, motion or a doorbell wake it.
Kiosk keeps the screen on while plugged in, even at the battery’s charge
limit. To [adjust the display from your phone](docs/kiosk-guide.md#manage-a-display-from-your-phone),
link both devices on the server and allow remote management on the tablet.

### Live camera tiles

[Select and enable each stream](docs/kiosk-guide.md#live-camera-tiles) on the
tablet. Sessions start muted. Anyone there can unmute one view at a time.
Selene has no access to camera tiles. [Household alerts](docs/kiosk-guide.md#household-alerts-in-kiosk)
can show reminders, doorbells and security events.
Previews require separate permission.

## Build from source

Use **JDK 17** and **Android SDK 35**. For Kiosk voice or the older
[personal wall display](docs/phone-guide.md#wall-display-mode) with its
optional Live2D overlay, supply the [local ONNX models](docs/wake-word.md#onnx-asset-layout)
before building. Set `JAVA_HOME` and `ANDROID_HOME`, then run the Gradle
wrapper from the repository root.

```bash
./gradlew :app:assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` on your device.
See the [development guide](docs/development.md) for Android Studio,
tests and working with the server checkout.

<details>
<summary><strong>Install over Wireless ADB</strong></summary>

1. In Android **Developer options → Wireless debugging**, choose **Pair device with pairing code**.
2. Run `adb pair <host:pair-port>` on the build host. Use the address in
   the pairing dialog and enter the six-digit code when prompted.
3. Run `adb connect <host:connect-port>` with the address on the main
   Wireless debugging screen. Check the target with `adb devices`.
4. Run `adb -s <host:connect-port> install -r app/build/outputs/apk/debug/app-debug.apk`.

Wireless debugging is independent of HavenCore pairing. The
[Linux helper](docs/development.md#wireless-adb) can discover the connect port on later runs.

</details>

[Design system](docs/design-system.md) · [Wire protocol](docs/wire-protocol.md) · [Dashboard coverage](docs/mobile-coverage.md) · [Roadmap and device checks](docs/companion-roadmap.md) · [LGPL-2.1](LICENSE)
