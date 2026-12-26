# HavenCore on a phone

For the current app, see [chat and Create](#chat-and-create), the [Home dashboard](#home-dashboard),
[Android icon](#android-icon) and [design system](design-system.md).
The earlier design studies and dated milestone captures below show the
app at each review.

## Original HC-06 design review · 2026-12-20

A pending decision gets the first sentence. The next two times give the
evening context. A person who only wants to talk can reach Selene without
scrolling. The [web coverage map](mobile-coverage.md) tracks native, partial
and open actions through HC-17.

These are native Compose renders of a fictional evening. No server,
microphone, real conversation or speaker is involved. The debug preview
leaves the installed navigation and release source set unchanged.

| Home | Chat | Create · Speech studio |
|---|---|---|
| ![Dark Home with a timed studio light decision and two upcoming items](mobile-design/dark-home.png) | ![Dark Chat with expandable routine details and an announcement draft](mobile-design/dark-chat.png) | ![Dark voice editor with a waveform paused two seconds in](mobile-design/dark-studio.png) |
| ![Light Home with a read-only review action and voice shortcut](mobile-design/light-home.png) | ![Light Chat with the composer beneath the conversation](mobile-design/light-chat.png) | ![Light speech studio with voice selection and phone output](mobile-design/light-studio.png) |

## Try the prototype

Select the debug variant in Android Studio. Open
[MobilePrototype.kt](../app/src/debug/kotlin/ai/havencore/companion/prototype/MobilePrototype.kt)
and start Interactive Mode on the Evening or Day preview. Disconnected
shows the narrow layout with larger text. No launcher or service is added.

1. Choose **Review run**. Inspect the timestamps and effect, then go back.
   Nothing can approve the run. Scroll until **Evening plans** is visible,
   revisit the run and return to the same position.
2. Resume **Evening plans**. Expand **Checked 2 routines**. Try the mic,
   cancel or insert a sample and edit it. Send only adds a local bubble.
3. Open **Try in speech studio**. Drag the waveform and play or pause the
   silent clock. Change the script or voice, generate a preview, cancel,
   then retry. Switch tabs with a draft in each editor. The sample phrase
   initializes the studio once. Reopening it preserves edits.
4. Use the pin to remove or restore the Home shortcut. Try **Devices**
   for the matching room and search **More** for speech. Other destinations
   show a scope note. There is no network request, export or device command.

## Decisions for implementation

| Area | Direction and rationale |
|---|---|
| Home | Lead with a decision, its evidence, time left and a single review action. With no decision, lead with the next scheduled event. When both lists are empty, resume a conversation. The prototype demonstrates the decision and empty cases. A failed source gets its own retry. Keep a cached run visibly dated and suppress its countdown. |
| Navigation | Keep Home, Chat, Create, Devices and More in that order for implementation trials. Search all sections in More. Give Create a chooser as more editors arrive. Preserve each tab's scroll and draft. Android Back dismisses a detail or voice capture first. Keep the bar below the thumb controls and hide it while typing. Confirm reach on a phone before freezing the layout. |
| Chat | Keep the question short and right aligned. Let the reply use the full reading width. Make evidence available on demand. Offer a named handoff to an editable draft, separate from any room announcement. |
| Create | Keep the script, voice and output visible together. An edit invalidates the old player. Only show applicable generation controls. Keep phone output until an explicitly selected speaker, volume and destination can be confirmed. Distinguish queued, playing, stopped and unknown. |
| Identity | Reuse Quiet Tech roles, asymmetric bubbles, accent discs, status pill, banners and phase transitions. Keep the ring for audio feedback and amber for the decision. The [Android icon](#android-icon) now matches the dashboard. |
| Access | Preserve the current wall entry and exclude the personal overview, paired controls and reviewed drafts there. The centered 800 dp preview represents a personal tablet. |
| Feedback | Use the phase transition only when the preview changes state. Keep text, elapsed time and action labels understandable at zero animation scale. Stop the clock when leaving the player. No idle motion on a settled screen. |

## Review evidence

[MobilePrototypeTest](../app/src/testDebug/kotlin/ai/havencore/companion/prototype/MobilePrototypeTest.kt)
uses a plain application, Android 35 Robolectric native graphics and mdpi
fixtures. To recreate the captures in `app/build/reports/hc06/` use JDK 17
and the Android 35 SDK.

```bash
./gradlew :app:testDebugUnitTest --tests '*MobilePrototypeTest*' --rerun-tasks
```

- **390 × 840 dp, light and dark.** Compared Home, run detail, Chat and
  speech studio side by side. Balanced the decision heading to keep
  “studio lights” together, separated the evidence lines and replaced
  the slider bar covering the waveform with a single playhead. The six
  PNGs above are the reviewed references. Tests exercise behavior and
  write renders without a pixel-diff assertion.
- **320 × 680 dp, dark at 130% text.** Shortened the date and widened
  navigation labels after Devices broke onto two lines. Reviewed cached
  and recovered Home, denied microphone and scrollable studio. At larger
  scales above 135% the bar uses named icons. Check discoverability with
  assistive technology before shipping.
- **480 × 900 dp, dynamic light.** Reviewed partial agenda failure and
  studio under the simulated system palette. **800 × 1024 dp, light.**
  Removed a duplicate resume link on quiet Home. Reviewed listening,
  cancellation and the sample text handoff. Also checked first-load
  error and added explicit text beside the loading indicator.
- **Interaction checks.** Verified return to the same scroll position,
  voice denial and cancellation, search, pinning, draft restoration from
  saved activity state, generation cancellation, retry, play, pause and
  drag to seek. A separate tap-to-seek experiment timed out in a combined
  Robolectric run. Check single taps as well as drags on a real player.
- **Still on hardware.** Check one-handed reach, TalkBack traversal,
  system bars, gesture insets, keyboard and rotation, real wallpaper
  palettes, reduced motion, frame pacing, real audio and return from
  background. Review the shared tablet separately. The captures show
  app content only. No device installation or live delivery was requested.

## Android icon

Dashboard artwork · 2026-12-23

The source is [mark.svg](../../havencore/services/agent/frontend/static/mark.svg).
`ic_haven_mark` keeps the original 40-unit paths, three violet stops and
white diamond. `HavenMark` draws it without a tint in Compose. The splash
and both launcher shapes inset the same vector on a dark background.
Themed launchers and notifications use `ic_push_small`, which cuts the
diamond out of the house so it survives single-color tinting.

| Light | Dark |
|---|---|
| ![Light splash, round and squircle launchers, lavender themed icons and black notification glyphs](mobile-design/light-icon.png) | ![Dark splash, round and squircle launchers, mint themed icons and white notification glyphs](mobile-design/dark-icon.png) |

Open each PNG at 100% for mdpi sizes. The left side shows the static
splash on the system day or night background. On the right, 48 dp
launcher samples sit above two themed versions and the 16, 22 and
24 dp notification samples. The system draws this before Compose reads
the saved appearance setting.

[AppIconTest](../app/src/test/kotlin/ai/havencore/companion/AppIconTest.kt)
uses Android 35 native graphics in Robolectric. It loads the app's
drawables and splash theme, simulates the masks and wallpaper tints,
and writes these sheets to `app/build/reports/hc07/`. It checks the
[adaptive icon safe area](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive),
matching silhouettes, at least 3:1 contrast for opaque foreground pixels
and the diamond opening at small sizes. The splash samples use
[Android's 240 and 288 dp canvases](https://developer.android.com/develop/ui/views/launch/splash-screen).

```bash
./gradlew :app:testDebugUnitTest --tests '*AppIconTest*' --rerun-tasks
```

Check real launcher masks, wallpaper tints, splash transitions, status
bar, notification shade and lock screen on hardware. The renders use
simulated masks and tints.

## Home dashboard

Dashboard styling · 2026-12-23

These captures show native Android views with synthetic MockWebServer
responses. Home uses the dashboard's [cabin](../../havencore/services/agent/frontend/static/haven.webp)
behind the first decision, next scheduled item or recent conversation.
The decision keeps its evidence and Review run action. A missing item
or stale feed shows the request time in place of a deadline. The fixed
chat controls and five tabs stay within thumb reach.

| Dark | Light |
|---|---|
| ![Decision over the cabin, four dashboard tiles and quick chat](mobile-design/hc08-dark.png) | ![The same dashboard on pale panels with violet controls](mobile-design/hc08-light.png) |

The four tiles use existing counts for Home Assistant entities, pending
memory suggestions, agenda items and available tools. A missing count
stays absent. An authorized phone opens memory review, while the legacy
LAN flow retains its suggestion sheet. Select the search icon to open
More. The page keeps its query and pins when you return.

At 390 dp the tiles form two columns. Below 328 dp of usable width
after accounting for font scale, they stack to keep long labels intact.
The 480 dp dynamic palette uses the system's selected foreground color.
The 800 dp personal layout keeps a centered 600 dp reading column.
Check the kiosk separately. Its header and tile styling follow the same
theme while its controls and pairing stay room-specific.

Also inspected the scrolled overview, pinned shortcut, offline error,
partial refresh, memory suggestions, routines, device counts, failed
device service, system health, tools, Create and microphone denial.
Chat opens the conversation list. New chat and the microphone open a
fresh conversation directly. Browser destinations identify the handoff
before the tap. HC-10 and HC-11 replaced the Create links with native editors.

[HomeDashboardTest](../app/src/test/kotlin/ai/havencore/companion/HomeDashboardTest.kt)
writes captures to `app/build/reports/hc08/`. It checks interactions and
semantics. Inspect the images manually after changes.

```bash
./gradlew :app:testDebugUnitTest --tests '*HomeDashboardTest*' --rerun-tasks
```

Check thumb reach, TalkBack order, larger system fonts, actual keyboard
and gesture insets, reduced motion, frame pacing, rotation, live audio,
server data and notification delivery on hardware. Check the shared wall
display separately. The automated wall test verifies that the app opens
History and skips the personal dashboard requests.

## Chat and Create

Illustrations and interactions · 2026-12-23

New chat shows the lake at dawn or night according to the theme. Tapping
a suggested prompt copies its exact text into the empty composer. Edit
it, send it or clear it to see the choices again. Prompts stay hidden
for existing drafts, active conversations, recording, history recovery
and wall display. The keyboard takes priority over the lake.

| New chat | Selected draft |
|---|---|
| ![Selene over the night lake with three editable prompts](mobile-design/hc08-welcome.png) | ![One selected prompt in the unsent composer](mobile-design/hc08-starter-draft.png) |

Create gives each studio an illustrated cover. Two columns become one
when fewer than 328 dp remain after accounting for margins and font
scale. A failed status still opens the editor and its recovery controls.
The [audio preview](#voice-and-audio-playground) keeps the waveform and
slider accessible together.

| Studio covers | 320 dp at 150% text |
|---|---|
| ![Four illustrated covers with service status](mobile-design/hc10-create.png) | ![Single-column layout with the image to the right of each studio label](mobile-design/hc08-create-narrow.png) |

## Existing Android screens

HC-09 · Dashboard styling updated 2026-12-23

The writing desk highlights the first conversation in creation order.
Tap anywhere on it to resume the thread. The remaining rows keep their
previews and dates. The wall display retains its compact list. New chat
stays within reach while the list scrolls.

The input, microphone and Send button share a
focus outline, with separate recording and playback controls. In Chat,
each reply leads with the answer. Tap its tool count or timing to see
the details. Pending calls and device outcomes stay visible. A failed
history load has its own Retry so the current draft stays in the composer.

| Conversations | Chat |
|---|---|
| ![Dark conversation list with a fixed New chat button](mobile-design/hc09-night-history.png) | ![Dark chat with a collapsed tool result and an unsent draft](mobile-design/hc09-night-chat.png) |

Setup starts with the server and device name. Phone pairing shows the
HTTPS destination and requested access separately. The photo preview
identifies the destination before upload. After review, shared text
opens in a fresh chat and waits for Send.

| Settings | Photo review |
|---|---|
| ![Connection and optional phone pairing above expandable device settings](mobile-design/hc09-day-settings.png) | ![A synthetic flyer, editable question and destination above Analyze photo](mobile-design/hc09-share-preview.png) |

Run and memory sheets identify the status and link to the dashboard
for decisions. The assistant keeps Close within reach even for long
responses. Chat and the assistant share the listening indicator. With
animations off, the phase label and static symbol carry the same meaning.

| Run review | Voice assist |
|---|---|
| ![A pending action and a labeled link to the dashboard](mobile-design/hc09-run.png) | ![Listening indicator and Stop listening button](mobile-design/hc09-day-listen.png) |

The [wall display](mobile-design/hc09-wake.png) starts in History, keeps
conversation text in a centered column and hides phone pairing and the
assistant setup prompt. The wake test delays history until the new reply
arrives, then recreates the activity. It checks that both turns remain
and only one voice message reaches the server.

### Reproduce the review

Android 35 Robolectric native graphics and a local MockWebServer supply
the app views and synthetic data. Compared the old and new screens with
Home at 390 × 840 dp in both themes. At 320 × 680 dp with 130% text,
adjusted composer spacing to keep words intact and moved permission
actions below long descriptions. Also reviewed setup with dynamic color
at 480 × 900 dp, the dark wall layout at 800 × 1024 dp, both review sheets,
photo consent, recording, failed resume and assistant phases with and
without animation.

```bash
./gradlew :app:testDebugUnitTest --tests '*CompanionScreensTest*' \
  --tests '*CompanionNavigationTest*' --tests '*HomeDashboardTest*' --rerun-tasks
```

Inspect the PNGs in `app/build/reports/hc09/` manually. The tests check
interactions, camera intents, uploads, cancellation and speech stream
handling. They use simulated camera results and compare the cached audio
bytes for one and two chunks. Check actual sound, Bluetooth routing,
microphone, camera, assistant role, tablet wake detection, avatar, live
services and notification delivery on hardware. Also check thumb reach,
TalkBack order, keyboard and system insets, rotation and frame pacing.

## Voice and audio playground

HC-10 · Covers and audio player updated 2026-12-23

**Create** shows transcription and speech availability separately. Open
either editor from this tab, More or a pinned shortcut. The recorder and
file picker keep independent clips, language choices and edited text.
Moving a transcript into a nonempty script asks before replacing it.
Opening a chat draft leaves the send decision in Chat.

| Record | Review a transcript |
|---|---|
| ![Light recording screen with elapsed time, Cancel and Stop](mobile-design/hc10-recording.png) | ![Dark file editor with a waveform, editable transcript and unsent draft actions](mobile-design/hc10-transcript.png) |

| Speech studio | Seek and export |
|---|---|
| ![Dark speech studio with the selected voice, WAV format and speed](mobile-design/hc10-night.png) | ![Light speech preview halfway through a WAV returned for a FLAC request](mobile-design/hc10-preview.png) |

The player uses the actual audio envelope. The bars brighten up to the
white playhead as the clip plays or the user seeks. Elapsed time stays
visible beside the playback control. The player can fall back to a time
slider when the Android decoder cannot supply samples. The format next
to the waveform describes the returned audio. Save and Share follow
that format. Changing a generation setting clears the previous player.
Only the live option begins playback without another tap. It names the
phone as the destination and offers Stop throughout generation and
playback. See [room playback](#room-playback) for finished clips.

### Reproduce the audio review

```bash
./gradlew :app:testDebugUnitTest --tests '*StudioTest' --rerun-tasks
```

[StudioTest](../app/src/test/kotlin/ai/havencore/companion/StudioTest.kt)
uses Android 35 Robolectric native graphics, synthetic sound and
MockWebServer. Inspect `app/build/reports/hc10/`. Compare Create with
the earlier browser links and the player with the HC-06 prototype.
Review both themes at 390 × 840 dp, including microphone denial,
recording, edited text and seeking. The 320 × 680 dp run uses 130%
text and covers unavailable speech, retry and cancellation. The
480 × 900 dp render shows the player after pausing. The
800 × 1000 dp dynamic palette checks phone output and streaming with
transcription offline. The reading width stays aligned with Home.

These tests simulate capture, document providers and activity recreation.
Check real microphone levels, audio focus, Bluetooth, device codecs,
audible seeking, picker and share recipients, system insets, keyboard,
one-handed reach, TalkBack, reduced motion, frame pacing and OS process
death on hardware. Live provider checks require an updated agent.

## Image generation and vision

**Create** checks the four services independently. The image and vision
rows now lead to Android editors. Both appear in More and can be pinned
on Home. The wall display keeps History.

Choose **Aspect ratio** to see the shapes and dimensions the server offers.
New drafts start square. **Enhance** asks HavenCore’s local model for a
suggestion based on the current shape. The review sheet keeps the original
visible while you edit. Try again, discard or accept the change. Undo
restores the previous prompt. Generation is always a separate action.

| Choose a frame | Review a suggestion |
|---|---|
| ![Seven ratios with square selected](mobile-design/image-ratios.png) | ![Original and editable suggested prompt with review controls](mobile-design/image-enhance.png) |

| Refine a prompt | Choose the image to export |
|---|---|
| ![Generation settings sheet with seed zero and 24 steps](mobile-design/hc11-settings.png) | ![Two synthetic landscapes with a check on the selected sunset](mobile-design/hc11-compare.png) |

A status retry checks the existing job. It leaves the prompt intact.
The gallery fits the pair across or down the screen according to the
available space and image aspect ratio. A check marks the export selection
and the caption gives its position. Tap a result for a full-screen view.
Zoom and Fit are available without a pinch gesture. See the
[image job contract](wire-protocol.md#image-jobs) for server requirements.

| Check the photo and destination | Edit the answer |
|---|---|
| ![Dark photo review with preset questions and an Analyze button](mobile-design/hc11-preview.png) | ![Answer editor with model, latency, usage and Open chat draft](mobile-design/hc11-answer.png) |

The camera and gallery give the phone one file. Review the resized JPEG
or play the entire local clip. The button names the action and the nearby
text identifies what leaves the phone. Camera permission denial preserves
the gallery path. The question and preview survive a failed request.
Opening a draft transfers only the reviewed text.

### Reproduce the image review

```bash
./gradlew :app:testDebugUnitTest --tests '*MediaStudioTest' --rerun-tasks
```

[MediaStudioTest](../app/src/test/kotlin/ai/havencore/companion/MediaStudioTest.kt)
uses Android 35 Robolectric native graphics, synthetic landscapes,
a test key and TLS MockWebServer. Inspect `app/build/reports/hc11/`.
Compare Create with its HC-10 browser links and local photo review
with the HC-09 share target. Check the settings sheet, queued state,
status retry, zoom, comparison, denial, analysis retry and draft controls
in light and dark themes. The comparison check and adaptive direction
keep both images legible and the export target clear. The 320 × 680 dp
run at 130% text shortens the prompt field to keep settings in view.
Photo review puts the question before the presets so the preview,
question, destination and Analyze button fit together at this size.
The 480 × 900 dp phone shows camera review. The 800 × 1000 dp tablet
uses dynamic color in the centered Home column. Disabling animations
leaves a static analysis indicator with a Cancel action.

The camera, playback callbacks, document export and share targets are
simulated. Verify actual camera and document providers, video decoding,
audio focus, system share grants, Keystore, OS process death, TLS proxy,
live inference, TalkBack, one-handed reach, keyboard, insets, gesture
zoom and frame pacing on hardware.

## Rooms and device controls

Open **Devices** from Home or the bottom bar. The phone groups the
inventory by room, with controls first in each room. A star beside the
device saves its entity ID for this pairing. The room and type filters
show counts across the house. Search matches names, IDs and room labels.
An unpaired phone keeps the existing summary and a link to Settings.

| Dark | Light |
|---|---|
| ![Devices in the den and kitchen with favorites, room and type filters](mobile-design/hc12-dark.png) | ![Light theme showing an unavailable outlet alongside an off fan](mobile-design/hc12-light.png) |

Tap the row to inspect the exact entity. The current reading stays
above the proposed value while you drag. Only the labeled button sends
the change. A pending request disables both controls. The phone checks
the response against the requested device, state, level and timestamp.
An incomplete response offers a read-only refresh. A mismatch shows the
actual value returned by Home Assistant.

| Review the change | Confirmed |
|---|---|
| ![Reported 35 percent and proposed 60 percent before sending](mobile-design/hc12-adjust.png) | ![Confirmed reading of 60 percent after the state check](mobile-design/hc12-confirmed.png) |
| **Different reading** | **Large text** |
| ![Warning after requesting off and receiving an on state at 25 percent](mobile-design/hc12-mismatch.png) | ![Long device name and unavailable outlet on a narrow screen](mobile-design/hc12-narrow.png) |

### Reproduce the rooms review

```bash
./gradlew :app:testDebugUnitTest --tests '*RoomsTest' --tests '*HomeDashboardTest' --rerun-tasks
```

[RoomsTest](../app/src/test/kotlin/ai/havencore/companion/RoomsTest.kt)
uses Robolectric native graphics on Android 35, TLS MockWebServer and
a test pairing key. Inspect `app/build/reports/hc12/` and the unpaired
summary in `app/build/reports/hc08/devices.png`. Compared with the old
counts-only screen, room headings separate scanning groups and labels
distinguish unavailable, unknown, on and off. After the first review,
shorter filter labels and an accessible star toggle kept all three
filters visible at 320 × 680 dp with 130% text. The brightness slider
uses a smooth track and the three-speed fan shows its discrete stops.

Reviewed 390 × 840 dp light and dark screens, 480 × 900 dp dynamic color
and the centered 800 × 1024 dp personal tablet. Also inspected the room
and type pickers, empty favorites, unavailable detail, pending, denied,
offline, partial registry, empty inventory and recovery states. The
phase text and result labels work independently of animation. The wall
display stays in History. Verify real Home Assistant integrations, TLS
proxy, Keystore, TalkBack, keyboard, gesture insets, one-handed reach,
reduced motion, scrolling and process death on hardware.

## Room playback

HC-13 · 2026-12-20

The [speech preview](mobile-design/hc10-preview.png) keeps its
waveform, phone play button and export controls. **Choose a speaker**
sits below the waveform. Opening the picker pauses the phone. Search a
long list by name or ID. Even identical names have separate rows, each
with an ID and a volume or an unavailable label. There is no default
room selection.

| Local preview | Speaker picker |
|---|---|
| ![Speech studio showing the waveform and speaker action above Save and Share](mobile-design/hc13-preview.png) | ![Two speakers with the same name, distinct IDs and volume levels](mobile-design/hc13-list.png) |

| Adjusted level | Original level |
|---|---|
| ![Speaker at 25 percent with 35 percent selected before sending](mobile-design/hc13-review.png) | ![Dark review showing the same speaker and HTTPS destination](mobile-design/hc13-dark.png) |

The review identifies the speaker, current and proposed volume and HTTPS
server. Moving the slider sends nothing. Closing the review cancels.
After sending, the close button minimizes the controls. **Stop speaker**
targets the active request. A lost response offers a status check and
keeps the stop action within reach.

| Confirmed by Home Assistant | Unconfirmed |
|---|---|
| ![Reading nook playing at a verified volume with a stop button](mobile-design/hc13-playing.png) | ![Playback status check and stop after an interrupted request](mobile-design/hc13-unknown.png) |

### Reproduce the speaker review

```bash
./gradlew :app:testDebugUnitTest --tests '*SpeakerTest' --rerun-tasks
```

[SpeakerTest](../app/src/test/kotlin/ai/havencore/companion/SpeakerTest.kt)
uses Android 35 Robolectric native graphics, synthetic WAV audio, a
test pairing key and TLS MockWebServer. The sheet renders in
`app/build/reports/hc13/` capture their own window. Compare the
390 × 840 dp light and dark screens with the previous preview, the
320 × 680 dp long name at 130% text, the 480 × 900 dp pending state
and the 800 × 1024 dp personal tablet with dynamic color. Reviewed
the permission warning and recovery controls too. Status and volume
are text labels and the controls work without animated feedback.

Check actual reach, TalkBack, insets, keyboard, reduced motion,
scrolling, physical volume, audio routing and stop latency on hardware.
Use synthetic audio with one authorized speaker and a second unselected
speaker. Check the latter stays silent even when the first disconnects.

## Memory library

Home shows the number of suggestions on an authorized phone. Opening
Memory brings the suggestion and its rationale above the three library
links. Each layer pairs its everyday name with a short explanation.
**Browse layers** stays within reach on a long list and includes Activity.
The previous suggestion sheet
remains available in the unpaired HTTP flow.

| From Home | From More |
|---|---|
| ![Light Memory page with a suggestion and layer counts](mobile-design/hc14-suggestions.png) | ![Dark Memory page with links to Episodes, Summaries and Persistent](mobile-design/hc14-dark.png) |

Select the layers before sending a query. Checkmarks show which ones
participate. Results include a score. The review sheet distinguishes
an archived episode, a surviving original and a missing source. Closing
the sheet sends no decision.

| Search | Evidence |
|---|---|
| ![Only Summaries selected and a ranked result](mobile-design/hc14-search.png) | ![Suggested memory with archived, original and missing sources](mobile-design/hc14-sources.png) |

The final review identifies the HTTPS server. Editing shows the previous
and proposed text together. Deletion describes what will be lost. A
pending change gets a progress message. Failure offers a read to check
the result.

| Edit | Permanent removal |
|---|---|
| ![Old and new fact with a save action](mobile-design/hc14-preview.png) | ![Warning that deleting a summary also removes archived text](mobile-design/hc14-delete.png) |

### Reproduce the memory review

```bash
./gradlew :app:testDebugUnitTest --tests '*MemoryTest' --rerun-tasks
```

[MemoryTest](../app/src/test/kotlin/ai/havencore/companion/MemoryTest.kt)
draws synthetic Android 35 Robolectric views directly, including the
separate sheet windows, into `app/build/reports/hc14/`. The test uses
loopback HTTPS and a temporary key. Compared the prior and current
unpaired page, light and dark 390 × 840 dp phones, 320 × 680 dp at 130%
text, dynamic color at 480 × 900 dp and an 800 × 1024 dp personal tablet.
Checked narrow labels, layer selection, sources, edit and delete sheets,
pending, empty, partial, offline, denied and stale states. The app uses
standard sheet motion and text for outcomes. Check actual keyboard and
gesture insets, one-handed reach, TalkBack, reduced motion, scrolling,
lock and recent-apps privacy on hardware.

## Routines and decisions

HC-15 · 2026-12-20

Review a pending plan first. The deadline, action and review button share
one highlighted area. The agenda below includes disabled and event-driven
work. Activity, Tasks and Engine separate run history, this phone’s private
reminders and household controls. The unpaired overview stays read-only.

| Light | Dark |
|---|---|
| ![Pending studio decision and agenda in the light theme](mobile-design/hc15-light.png) | ![The same agenda with a disabled motion watch in the dark theme](mobile-design/hc15-dark.png) |

A fresh review shows the time, rationale, exact tool arguments and the
states the server can check. The final confirmation repeats the steps.
A grant, proof or plan that is no longer current requires a new review.
The resulting trace distinguishes approval from a verified outcome.

| Run details | Confirm once |
|---|---|
| ![Proposed light change and observed state](mobile-design/hc15-review.png) | ![Single-run confirmation with exact light and requested state](mobile-design/hc15-confirm.png) |

The schedule preview compares scheduler time with the phone’s time.
After an uncertain result, Refresh reads the current state. It cannot
issue the change again.

| Schedule preview | Lost response |
|---|---|
| ![Private reminder and reviewed next occurrence](mobile-design/hc15-preview.png) | ![Warning with a refresh action above the agenda](mobile-design/hc15-uncertain.png) |

### Reproduce the routines review

```bash
./gradlew :app:testDebugUnitTest --tests '*AutomationTest' --rerun-tasks
```

[AutomationTest](../app/src/test/kotlin/ai/havencore/companion/AutomationTest.kt)
draws Android 35 Robolectric views and sheet windows with synthetic HTTPS
responses into `app/build/reports/hc15/`. Compared the earlier overview
and read-only sheet with light and dark 390 × 840 dp phones, 320 × 680 dp
at 130% text, dynamic color at 480 × 900 dp and an 800 × 1024 dp personal
tablet. Reviewed pending and settled runs, reminder tasks, schedule editing
and preview, engine controls, activity and uncertain outcomes. Shortened
the tabs and placed the add action below the count at large text sizes.
Verified scrolling to both the schedule and the decision buttons on the
narrow screen. Actions and results have text labels independent of motion
and color. Check TalkBack, reach, real keyboard and system insets, reduced
motion, screen privacy and live HA behavior on hardware.

## Cameras and people

HC-16 · 2026-12-20 · Pictures drawn again 2026-12-26

Choose a camera by name, zone or entity. Unavailable cameras remain
visible. Only opening an available row fetches a photo. Current stills
show time since receipt and a button to request another frame.

| Light | Dark |
|---|---|
| ![Camera list with two available cameras and one unavailable](mobile-design/hc16-light.png) | ![Same cameras in the dark theme](mobile-design/hc16-night.png) |

Open **Face events** or the **Faces** tab for history. The counts cover events
shown and how many need review. Filters preserve camera, status and limit
while a saved photo or linked profile is open. The directory uses initials
so searching does not fetch every photo.

**Needs review** requests up to 100 unresolved subjects independently of the
filters in **Face events**. The Review tab opens that list. History retains no-face
events and uncertain identities, including older responses without review
flags. A photo can remain viewable after review closes.

**Face events** and **Needs review** use the existing face service.
The phone measures the labels before
laying out **Cameras**, **Events**, **Faces**, **Profiles** and **Review**.
They keep this order across rows. Use Tab to move and Enter to open a
destination. **More** also lists these destinations by name.

| Current snapshot | Face events |
|---|---|
| ![Requested doorway still with receipt time and refresh](mobile-design/hc16-snapshot.png) | ![Face events with the filter row, an unmatched face that needs review and a confirmed match](mobile-design/hc16-timeline.png) |

CAM-03d adds **Review face** after opening an event. Check the selected
crop, camera, time and current name. A label changes the event without
adding a reference. A correction warns when it will retract a reference.
Choose **Add reference photo** separately in Face events. The phone shows
the current profile and asks again before using the face for recognition.
Undo shows the previous action, profile and status. It can remain
available after the photo expires.

CAM-08d shows the best available crop and photo count. Open its scene
and choose **Related appearances** to compare possible matches. Check
each box individually. Only the first starts selected. Choose an existing
profile or **Ignore selected**, check the selection again and confirm.
Use **Undo selected reviews** before the preview expires. Individual
undo remains in Face events. **Preview cleanup** shows counts for one camera
or all cameras. There is no phone delete control. See the
[paired contract](wire-protocol.md#grouped-face-review) and the synthetic
renders `groups.png`, `related.png` and `cleanup.png`.

The label sheet is below. The test below also draws the other sheets
as `correct.png`, `learn.png` and `undo.png`.

| Directory | Label a face |
|---|---|
| ![Profiles with the last sighting, or none](mobile-design/hc16-people.png) | ![Dark sheet asking to label a face as Taylor, with the crop, the selected profile and a note that no reference photo is added](mobile-design/hc16-confirm.png) |

### Recorded events

2026-12-25 · Pictures drawn again 2026-12-26 · Built and rendered from
tests. None of it has run on a phone yet: not the list, not playback
and not the overlay.

**Events** is the second tab, after **Cameras**, and **More** lists it
as **Camera events**. It needs the owner's per-camera **Camera events**
permission and shows what the camera service recorded. Nothing on the
screen changes or deletes an event.

| List | Event |
|---|---|
| ![Recorded events, each with a small picture beside its names, then a Notable verdict and its reason](mobile-design/events-list.png) | ![An event at its start with the zone shapes over the clip, the seek bar, the layer chips, the verdict and the first subject](mobile-design/events-detail.png) |

- **List.** Each card leads with a small 16:9 picture cut around the
  person, animal or vehicle that mattered, as on the dashboard's list.
  It is the server's 320 pixel picture, or the 640 pixel one from two
  pixels per dp. An event where nothing moved has no such crop, and an
  event from before the small pictures has only its first, wide
  picture. Both fill the same slot from their middle, so every row has
  one shape. Beside the picture: recognised names or what was seen,
  camera and time, objects and places. Below: the verdict badge and,
  unless the verdict is **No concern**, its reason. Newest first.
  Reaching the end loads older events. Pull down or tap refresh to
  check again. Closing an event returns to the same place. The event
  view is unchanged: it shows the clip, not a still picture.
- **Filters.** One chip each for camera and verdict, and **Nothing
  moving** to include events where nothing moved. The dashboard hides
  those by default as well. The chips stay in place while a new list
  loads.
- **Event.** The clip starts playing in a 16:9 window so there is room
  to zoom into the panorama. Pinch or double tap to zoom, drag to look
  around. One finger scrolls the page while the picture is at its
  normal size. Seek with the slider. **Full screen** turns the phone to
  landscape, hides the system bars and shows controls on a tap. Back
  leaves full screen first, then the event.
- **Below the clip.** The verdict with its reason, who decided and what
  the pictures showed. Then one card per moving subject: time in view,
  the zone sentence, the match score for a recognised person or why
  there is no name, the species and how sure for an animal, a name
  carried over from a neighbouring event, links to the events before
  and after, face pictures, and **Show from** to jump to the subject.
  Still and ignored subjects wait behind **Show still or ignored**.

| Overlay | Highlighted subject |
|---|---|
| ![A clip with a labelled box, the path so far, a faint yard area and a kerb line, above the layer chips](mobile-design/events-overlay.png) | ![The layer chips and a subject card with its colour dot, an outline and Highlighted in the clip](mobile-design/events-highlight.png) |

- **Overlay.** Over the clip, in the page and in full screen: a box
  around each moving subject with what it is and who, such as "Person ·
  Taylor", "Person · Probably Taylor" for a name carried over from a
  neighbouring event, "Car" or "Cat". No match score is drawn. Behind
  it runs the subject's path so far, along the bottom centre of its
  boxes, with a dotted bridge where two joined tracks were out of view.
  The camera's areas and lines are drawn faintly with their names, in
  the dashboard's colours, when they are the ones the event was tagged
  with.
- **In step with the clip.** The drawing follows the player's own
  position on every screen refresh, so it is right while the clip
  plays, pauses or seeks, and would be at another playback speed. The
  app has no speed control. It is placed by the same picture frame as
  the video, so it moves with a pinch and a drag, in both picture
  shapes. Line widths and label sizes are in screen units. They stay
  the same size when zoomed.
- **Layers.** Chips under the controls turn **Boxes**, **Paths** and
  **Zones** on or off. **Still or ignored** adds parked cars and
  anything inside an ignore area as dashed grey boxes. It is off at
  first, as on the dashboard. Only chips that would draw something are
  shown. The choice is remembered on the phone. In full screen the
  chips sit in the buttons' row.
- **Colours.** Each moving subject has one of eight colours by its
  place in the report. Its card carries the same colour as a dot beside
  the title. Tapping a card makes its box and path heavier and fades
  the others. Tapping it again shows all alike. A still or ignored
  subject is drawn while its card is chosen even with its layer off.
  **Show from** still seeks.
- **Accessibility.** A row's picture reads "Event picture · person"
  with the kind of subject it was cut around, or "Event picture" for a
  whole view. Each chip has its name and says "Drawn over the
  clip" or "Not drawn over the clip". A card that can be highlighted is
  a button with a selected state. The drawing itself has no TalkBack
  item. The cards hold the same facts.

| State | What the phone shows |
|---|---|
| No permission, or the last camera was withdrawn | Ask the owner to allow camera events on the dashboard Permissions page |
| Pairing revoked or rejected | Check access in Settings |
| Recordings share away | The row says so and asks for no picture. Opening it explains that it returns with the share |
| No clip kept | The report without a player. An event where nothing moved says only the report was kept |
| Camera service down | Not answering, try again shortly |
| Offline | Could not load, check the connection |
| Clip cannot be decoded | Watch it on the dashboard instead |
| Older server | This server does not offer camera events to phones yet |
| Server or camera service without the small pictures | Each row shows the middle of the event's first, wide picture |
| Server without the overlay route | The clip plays. A line says the server does not send boxes and paths yet |
| Overlay could not be loaded or read | The clip plays. A line says boxes and paths could not be loaded. Retrying the clip asks again |
| More moved than the overlay's limit | The clip plays with a line saying too much moved to draw |
| Zones redrawn since the event | Boxes and paths are drawn. A line says the zones are not shown. No **Zones** chip |
| Nothing analysed | The clip plays without chips or a note |
| Two minutes without use, not playing | The private view closes. Refresh reopens it |

Leaving the app, locking the phone or losing access closes the event
and its player. Only a rotation reopens the event at its position.
Wall-display mode never loads this screen.

```bash
./gradlew :app:testDebugUnitTest --tests '*CameraEventsTest' --rerun-tasks
```

[CameraEventsTest](../app/src/test/kotlin/ai/havencore/companion/CameraEventsTest.kt)
draws the list, event, overlay, highlighted card, denial, a 320 dp dark
view with 130% text and an 800 dp tablet into
`app/build/reports/events/`. Its events, names, paths and pictures are
invented and it plays through a stand-in player. That player shows
nothing, so the clip is black in the four pictures above. They are
`list.png`, `detail.png`, `overlay.png` and `highlight.png`. One test,
`drawnViewForTheReadme`, hands the player a drawn 32:9 view laid out to
fit the invented boxes and zones. It draws the README's three pictures
at two pixels per dp as `readme-list.png`, `readme-event.png` and
`readme-subject.png`. That view is a drawing, not a recording, and says
nothing about how the overlay sits on a real clip. It reads the overlay's
pixels at known clip times, after seeks, with layers off, zoomed and in
full screen. For the list's pictures it checks each address, the
larger size on a dense screen, the one 16:9 slot for three picture
shapes, the first picture after a 400, 404 or 422, and that pictures
are kept by event and version and dropped on pause, lock, revocation,
a withdrawn camera and sign-out.
[EventOverlayTest](../app/src/test/kotlin/ai/havencore/companion/EventOverlayTest.kt)
checks the arithmetic and the drawing on a bitmap: interpolation, the
400 ms hold, joined bridges and lapses, both picture shapes, pinch and
pan, line width under zoom and unreadable data. Check on the owner's
phone with real events: decoding of the 3840 pixel clips, seeking
through the gateway, zoom and pan, full screen and rotation, a clip on
the share, TalkBack order and screen-capture protection. For the
list, check that each small picture shows the subject the verdict is
about, that it is sharp at the phone's density, that an event where
nothing moved shows a sensible middle of its view, and that scrolling
a long list stays smooth while pictures arrive. For the
overlay, check that a box sits on a moving person at the start, middle
and end of a clip on each camera shape, again after a seek, when
zoomed in and in full screen, and that it does not trail the picture
while playing.

### Camera notifications

2026-12-26 · Built and rendered from tests with invented notifications.
None of it has run on a phone yet: no hint has been received, no
Android notification has been seen and no sound has been heard. The
server has notifications switched off and no phone holds the
permission.

A bell beside **Refresh** on the Events list opens the history of what
this phone was told about. It is an icon so that the list keeps its
room for events. **Settings** has a **Camera notifications** card on a
personal phone. Neither exists in wall-display mode.

| History | Not allowed yet | Settings |
|---|---|---|
| ![The notification history: a porch visit marked Concern and New that says Now a concern (was notable), with two more events since and the earlier Notable notification beneath, then a Notable cat in the yard and a Test](mobile-design/notices-list.png) | ![The history for a phone the owner has not allowed: a lock, Not turned on for this phone, and where the owner turns it on](mobile-design/notices-denied.png) | ![The Camera notifications card: Notify on this phone on, the lock-screen switch off, Sound and importance, the owner has allowed this phone, and a warning that push is not set up](mobile-design/notices-settings.png) |

- **Android notification.** One per visit. The title is the camera's
  name and the level, "Porch · Concern". An escalation reads "Porch ·
  Now a concern (was notable)" and replaces the visit's notification.
  The text is the verdict sentence, then "and 2 more events since"
  when later events joined the visit. The subject's small picture is
  the large icon, and there is none when it cannot be fetched. The
  time is when the event started. **Camera: concern** is a high-importance channel and
  **Camera: notable** a default one, so Android's own settings decide
  sound, vibration and Do Not Disturb. A dashboard test goes to the
  notable channel as "Test · Camera notifications". There are no
  action buttons.
- **Lock screen.** Private by default: a locked phone shows "Camera
  event at home" and nothing else. The card's second switch shows the
  whole notification instead.
- **Tap.** Opens Camera events at that event after the usual unlock. A
  deleted event or a withdrawn camera opens the list with a warning
  line. A test opens the history.
- **History.** Newest first, one card per visit. The card shows the
  level, **New** until it is seen, the camera, the home's own time,
  what changed on an escalation, the sentence, the count of later
  events and one line for each earlier notification of the visit. A
  tap opens the newest event of the visit and marks the visit seen.
  **Mark all as seen** is at the end while anything is new. Loading,
  empty, the camera service away, an older server and a rejected
  pairing each have a state. A banner says when this phone's switch is
  off or Android refuses notifications, with **Allow** to ask.
- **Not allowed yet** is the state of every phone today. It names the
  dashboard page where the owner turns it on and offers nothing to
  press, because the phone cannot grant itself.
- **Settings card.** The phone's own switch, the lock-screen switch,
  a button to Android's channel settings and two status lines: what
  the server last said about the permission, and whether a push can
  reach this phone. Without push it says notifications arrive only
  when the app is opened. Turning the switch on asks for Android's
  notification permission there, and a refusal is explained with a
  link to the system settings.

[CameraNoticeScreensTest](../app/src/test/kotlin/ai/havencore/companion/CameraNoticeScreensTest.kt)
draws these into `app/build/reports/notices/` as `list.png`,
`denied.png`, `settings.png`, `empty.png`, `settings-denied.png`,
`settings-android-denied.png` and, at 320 × 680 dp dark with 130%
text, `narrow.png`. The two cameras and the sentences are invented and
the picture is the drawn doorway.
[CameraNotificationsTest](../app/src/test/kotlin/ai/havencore/companion/CameraNotificationsTest.kt)
covers what cannot be drawn: hints, pickup, every refusal, one
notification per visit, one sound per visit and level, expiry,
catch-up, seen marks and their retry, registration and withdrawal,
channels, lock-screen visibility, a refused Android permission, what
reaches the disk and a process that dies between hint and pickup.
`CameraEventsTest` covers the tap: the event, a gone event, a
withdrawn camera, a locked phone, a tap while the app is open, a test
and the shared display.

Check on the owner's phone once the owner has switched notifications
on: that a hint arrives with the app closed and after a restart, how
long it takes, the sound and vibration of each channel, that a second
hint for the same visit does not sound again and an escalation does
once, the picture's size in the collapsed and expanded notification,
the lock screen in both settings, the unlock before the event opens,
a swipe marking it seen on the dashboard, Do Not Disturb, battery
saving and the distributor being killed, TalkBack on the history and
the card, and the dashboard's test button.

### Removed camera screens

Camera rules, camera alerts, camera setup and camera visits (CAM-08
to CAM-14) were removed on 2026-12-24 with the server's shadow camera
service. [Recorded events](#recorded-events) replace visit playback.
Rules and alerts are not rebuilt. The old
designs and review evidence remain in Git history before that date.

### Reference coverage

CAM-09b · In **More → People and profiles**, open a profile and choose
**Reference coverage**. The sheet lists missing views, counts and saved
sources. A reviewer can check one suggestion at a time. **Skip suggestion**
leaves the event and label alone. Correct a mistaken label in Face events.

With [guided enrollment](wire-protocol.md#guided-enrollment) enabled,
ask the person first. Choose a home camera and a missing angle. Request
one still, check the face and confirm permission before saving the whole
photo. Discard a poor sample. A still can be cached by Home Assistant.
The phone never opens its own camera. The synthetic renders below also
include `coverage.png`, `guide.png`, `capture.png`, `suggestion.png` and
`read-coverage.png`.

### Camera release checks

Follow the [owner approvals](../../havencore/docs/next-steps.md#owner-approved-rollout).
Record each installation and physical result separately.

1. **Personal phone.** Check the paired HTTPS origin and exact grants.
   Keep HA stills, Face events and Needs review separate. Lock, rotate,
   background and reconnect. After withdrawal, an open crop must close
   and stale links must fail. A missing route on an older server grants
   no fallback access.
2. **Shared display.** Check its own pairing, assignment and local
   switches. No private history, review or phone notices. Test
   [live tiles](kiosk-design.md#live-camera-tiles) separately from
   [room alerts](kiosk-design.md#household-alerts).
   Verify muted startup, one audible view, opt-out, interruption and
   revocation. After removal and reselection require fresh consent.
3. **Stop or switch back.** If access survives revocation or a private
   view appears on a display, close the view, stop playback and withdraw
   affected access on the server. Recheck old links, current permissions
   and assignment after recovery. Never restore stale app state to
   recover a grant or resend a missed notice.

### Reproduce the camera and people review

```bash
./gradlew :app:testDebugUnitTest --tests '*VisitorsTest' --rerun-tasks
```

[VisitorsTest](../app/src/test/kotlin/ai/havencore/companion/VisitorsTest.kt)
draws Android 35 Robolectric activities and sheet windows into
`app/build/reports/hc16/`. All profiles, events and JPEGs are synthetic.
The six pictures above are `light.png`, `night.png`, `snapshot.png`,
`timeline.png`, `people.png` and `confirm.png`.
Reviewed More, the camera list and detail, denial, event history, filters,
the profile gallery, identity review and ignore confirmation. Compared
390 × 840 dp light and dark, 320 × 680 dp with 130% text, 480 × 900 dp
dynamic color and an 800 × 1024 dp personal tablet. Replaced ambiguous
filter labels with explicit camera and status summaries. At large text
the tabs retain their names and omit the decorative icons. Standard sheet
motion and text feedback require no looping animation.

Check real system and keyboard insets, TalkBack order, one-handed reach,
motion settings, large camera frames, lock transitions and system
screen-capture protection on devices. The tests inspect the window flag
and lifecycle with a simulated keyguard.

## System, tools and metrics

HC-17 · Dashboard styling updated 2026-12-23

System health answers two different questions. Can the agent reach its
vLLM server? Which provider is handling chat? In this example the probe
timed out while a different provider was selected. The catalog keeps
reconnecting servers visible even when they have no registered tools.
Opening an input list makes no request.

| System health | Tool inputs |
|---|---|
| ![Model timeout, active provider and three tool server states](mobile-design/hc17-system.png) | ![A missing server, required and optional inputs, and a disconnected group](mobile-design/hc17-tools.png) |

Metrics leads with today’s count and two weeks of activity. Each point
on the curve represents one day. Expand the date list for exact values,
including days with no recorded turns.
Missing activity gets a retry notice. The seven-day figures use the
whole week. Device averages below them use the smaller recent sample.

| Light | Dark |
|---|---|
| ![Today’s count, two weeks of daily points and seven-day response times](mobile-design/hc17-light.png) | ![Same counts and timing report in the dark theme](mobile-design/hc17-night.png) |

| Dates at 130% text | Turn breakdown |
|---|---|
| ![Dates paired with counts on a narrow phone](mobile-design/hc17-narrow-dates.png) | ![Unattributed turn with model time, tool time, iterations and cache tokens](mobile-design/hc17-turn.png) |

### Reproduce the operations review

```bash
./gradlew :app:testDebugUnitTest --tests '*OperationsTest' --tests '*HomeDashboardTest' --rerun-tasks
python3 scripts/check-mobile-coverage.py
```

[OperationsTest](../app/src/test/kotlin/ai/havencore/companion/OperationsTest.kt)
uses Android 35 Robolectric native graphics, synthetic device labels and
a loopback TLS server. It writes renders to `app/build/reports/hc17/`.
Compared the earlier System and Tools views with the changed screens,
including long descriptions, search, provider failure, denial, partial
data and retry. Checked 390 × 840 dp light and dark, 320 × 680 dp at
130% and 150% text, 480 × 900 dp with dynamic color and an 800 × 1024 dp
personal tablet. The loading view now names the report even when the
spinner is stationary. The access screen keeps a single next action.

### Cross-app visual and accessibility review

Inspected side-by-side sheets of the synthetic HC-07 through HC-17
renders. These cover launcher masks, Home and More, cold setup, chat and
history, voice and wall states, Settings, sharing, all four studios,
rooms, playback, memory, routines, camera and person review, and the
operations screens. Compared the new screens at their rendered sizes.
Reviewed the [action inventory](mobile-coverage.md#audit-evidence)
against the current web and Android controls.

- The chart has a text alternative for every point. Dates and counts,
  input names and requirements, and timing labels and values share
  accessibility nodes. Expandable rows announce state and action.
- Checked 48 dp targets for the new disclosures and compact navigation.
  Verified contrast of the report text roles against both brand palettes
  and simulated dynamic light and dark palettes at 4.5 to 1 or higher.
  Exercised the full ten-tool and 50-turn report with animation disabled.
- Checked loading, empty, unavailable, permission, retry and expired
  states, refresh after rotation or backgrounding, simulated lock and
  switching to wall mode during a slow response. The basic dashboard
  still works without an operations grant.

Hardware checks remain open. Walk the routes one-handed with TalkBack
and a real keyboard, check focus after expansion, system bars, gesture
insets, wallpaper colors, screen capture protection, locked recents and
frame pacing. Verify live provider changes, audio, camera, launcher and
notification surfaces separately. The local review used no personal device.
