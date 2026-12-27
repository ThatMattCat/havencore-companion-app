# What should Selene take off your plate?

The [current rollout](../../havencore/docs/havencore-project.md#deployment-and-hardware-evidence)
includes [Ask Selene conversations](kiosk-guide.md#ask-selene-in-kiosk)
on Kiosk and the same APK on the personal phone. Manage paired devices
and roles on the server’s Permissions page.
The [current inventory](mobile-coverage.md) covers 21 dashboard pages.
Of 107 phone action groups, 71 are native, 14 partial and 22 open. Ten
additional groups stay on the dashboard. Dated milestone
counts below reflect the original audits. See [phone coverage](mobile-coverage.md),
[room displays](kiosk-design.md) and the [device trial](kiosk-design.md#extended-device-trial)
for remaining checks. The [original proposal](#product-direction) was
based on companion `182c309` and HavenCore `be1d824`. Its
[interactive demo](companion-demo.html) uses synthetic data offline.

The [configurable kiosk series](../../havencore/docs/havencore-project.md#configurable-kiosks)
covers HC-26 through HC-37. See the [implementation brief](kiosk-builder.md)
and [interactive tablet study](kiosk-builder.html) for device selection
across rooms, compact headers, drag and resize gestures, streaming camera
tiles and per-display access for Selene. The study uses locally generated
video. Track native work below and keep the shared board as the only queue.

## Implementation handoff

The shared board is `../havencore/docs/havencore-project.md`. The
following progress in the Android checkout supersedes the original
proposal below.

- **Spoken requests get their own conversation, 2026-12-27 UTC.** The
  assistant overlay and the avatar used the text chat's session and
  told the server never to summarise it, so a spoken greeting continued
  a conversation 40 hours old and waited six seconds while the model
  read it again. They now keep a session of their own
  (`voiceSessionId`) with a five minute idle timeout. The chat screen,
  its push-to-talk and the kiosk wake hand-off are unchanged. See
  [voice assist](voice-assist.md) and the
  [wire protocol](wire-protocol.md#idle_timeout-and-device_name-apply-on-first-frame-and-mid-stream).
  - `VoiceSessionSettingsTest` covers the two stored sessions. The
    debug build and lint passed. Of 451 unit tests two timed out, in
    `RoomsTest` and `MediaStudioTest`, and both classes passed when run
    again alone.
  - The debug build was installed on the phone and the tablet on
    2026-12-27. No spoken request was made on either afterwards, so the
    new session and its timeout are not yet seen on a device.
- **Face history and review removed, 2026-12-27 UTC.** The owner
  retired the server's older face detection history. The phone's
  **Faces** and **Review** tabs went with it, as did the label,
  correction, undo, related appearances and cleanup sheets, the
  suggested photos under Reference coverage and the "last seen" line on
  a profile. **Cameras**, **Events** and **Profiles** remain, with
  [reference coverage and guided capture](mobile-design.md#reference-coverage).
  - The app no longer calls any `detections` route or sends the gallery
    actions `approve` and `skip`. It reads only the gallery fields in the
    [wire contract](wire-protocol.md#guided-enrollment) and ignores
    `suggestions`, `can_review` and `last_seen` when a server still
    sends them. Pins saved for the two removed pages are ignored.
  - `events-list.png`, `notices-list.png`, `notices-denied.png`, the
    README's list picture and `hc16-light.png`, `hc16-night.png` and
    `hc16-people.png` were drawn again with three tabs.
    `hc16-timeline.png` and `hc16-confirm.png` were deleted.
  - The debug build and all 450 unit tests passed (475 before:
    `VisitorsTest` went from 45 tests to 20). Lint, run offline, reported
    10 warnings and no errors. [Dashboard coverage](mobile-coverage.md)
    no longer lists the dashboard's Face events and Needs review pages,
    which the server removed in the same change.
  - The debug build of `917a358` was installed on the phone and the
    tablet on 2026-12-26. It includes the camera work listed below. No
    screen was checked on either. The tests use invented profiles and a
    stand-in server.
- **Camera notifications on the phone, 2026-12-26 UTC.** The phone
  side of the server's camera event notifications, on branch
  `camera-notifications`. The server has them switched off and no phone
  holds the permission, so every route answers 403 today and the app
  shows that as its normal state.
  - A `camera_hint` carries an id only. The app fetches the
    notification over the
    [paired routes](wire-protocol.md#paired-camera-notifications) and
    posts one Android notification per visit, replaced and sounded once
    more on an escalation. Registration uses the reminder endpoint and
    its answer is the catch-up on start, foreground and a returning
    network. Opening or swiping marks it seen, with a retry job.
  - The bell on the Events list opens the last seven days, and
    Settings has a [Camera notifications](phone-guide.md#camera-notifications)
    card: the phone's switch, lock-screen content, Android's channel
    settings and the status of the permission and of push. See the
    [design notes](mobile-design.md#camera-notifications).
  - Kept on the phone: ids, times, a visit hash, a level number and
    unsent seen ids. No sentence, camera, event id or picture is
    stored or logged.
  - `events-list.png` and the README's list picture were drawn again
    because the list gained the bell.
  - The debug build and all 475 unit tests passed (440 before). An
    earlier full run had one timeout in `SpeakerTest`, which passed
    alone, and one `CameraEventsTest` run failed once in its stand-in
    server's shutdown and passed when repeated. Lint reported 46
    warnings and no errors, as before. `check-mobile-coverage.py`
    passed with one more native row, one more dashboard-only row and
    one more companion setting.
  - Not installed and not run on a device. No hint, notification, sound
    or lock screen has been seen on a phone. The tests use invented
    notifications and a stand-in server.
- **README and camera pictures, 2026-12-26 UTC.** The README describes
  [Camera events](../README.md#camera-events) and no longer says the
  removed screens will be rebuilt. Apart from one caption, no screen
  changed.
  - Drawn again from tests, because the screens had changed since:
    `events-list.png`, `events-detail.png` (it predated the overlay) and
    `events-highlight.png`, the six `hc16-*.png` (they predated the
    Events tab and the 2026-12-23 styling) and the three `hc38-*.png`
    of the Kiosk editor, from `CameraTileTest` and `RoomDashboardTest`.
    Other pictures from before that styling were left as they are.
  - `CameraEventsTest.drawnViewForTheReadme` draws the README's three
    pictures at two pixels per dp. Only there the stand-in player shows
    a picture: a drawn 32:9 view laid out to fit the invented boxes,
    path and zones. The list's pictures are now a drawing per event: the
    doorway, a yard with a cat and a yard with a car. Nothing comes from
    a camera.
  - Face events still said "Review visit crops separately in Visits", a
    screen removed on 2026-12-24. The line now points to the Events tab.
  - The debug build and all 440 unit tests passed. Lint reported 46
    warnings and no errors. `check-mobile-coverage.py` passed and every
    relative link, picture path and anchor in the edited docs resolves.
  - Not installed and not run on a device. The pictures show the layout
    with invented data. They are not evidence of playback, decoding or
    overlay alignment on real clips.
- **Small pictures in the events list, 2026-12-25 UTC.** Each row of
  [recorded events](mobile-design.md#recorded-events) leads with the
  server's small 16:9 picture of the subject that mattered, from the
  new `thumbs` field and `thumb.jpg?kind=subject`
  [parameters](wire-protocol.md#paired-camera-events), at twice the
  size from two pixels per dp. A row without `thumbs`, or whose small
  picture is answered with 400, 404 or 422, shows the first picture in
  the same slot. Pictures are kept in memory by event and version and
  dropped with the rest of the private view.
  - `CameraEventsTest` adds 5 tests: the addresses and the fallback,
    the larger size on a dense screen, one slot for three picture
    shapes, and the cache's key and its clearing on pause, lock,
    revocation, a withdrawn camera and sign-out. The pictures are the
    drawn doorway, resized.
  - `filtersByCameraLevelAndQuiet` failed now and then because it
    tapped the last node reading "No concern". Once the reloaded list
    had arrived that was a row's verdict badge and not the filter chip.
    The test now taps chips and menu choices as such and waits for the
    list first.
  - Not installed and not run on a device. Whether the picture shows
    the right subject on real events, its sharpness on the phone's
    screen and scrolling while pictures arrive are unverified. The
    event view still has no still picture and the rows draw no box.
- **Overlays on recorded events, 2026-12-25 UTC.** The event view draws
  [boxes, paths and zones](mobile-design.md#recorded-events) over the
  clip from the server's new paired
  [overlay route](wire-protocol.md#paired-camera-events), in the page
  and in full screen, with remembered layer chips and a highlight from
  each subject card. The clip plays when the overlay is missing.
  - `EventOverlayTest` adds 9 tests of the arithmetic and of the drawing
    on a bitmap. `CameraEventsTest` adds 4 screen tests that read the
    overlay's pixels at known clip times, after seeks, zoomed and in
    full screen. All paths, names and shapes are invented.
  - The viewport now lays its zoom out as soon as its size is known. In
    full screen it could stay without a size until something else
    recomposed it.
  - Not installed and not run on a device. Alignment on real clips of
    both picture shapes, smoothness while playing and the Media3
    position feed are unverified. The app has no playback speed control.
  - No Fluent boxes, no kind filter, no writes and no notifications.
- **Recorded camera events, 2026-12-25 UTC.** Added the read-only
  [Events tab](mobile-design.md#recorded-events) on the server's new
  [paired camera events](wire-protocol.md#paired-camera-events): list
  with filters and paging, Media3 playback with seek, zoom, pan and
  landscape full screen, subjects, verdict and face pictures. Private
  views close on pause, lock, withdrawal and after two minutes.
  - `CameraEventsTest` adds 21 tests with invented events and a stand-in
    player. The clip reader is checked against numbered bytes, not video.
  - Not installed and not run on a device. Decoding of the 3840 pixel
    H.264 clips, seeking through the HTTPS gateway, gestures, rotation
    and a clip on the recordings share are unverified.
  - No overlays at that point, no kind filter, no writes and no
    notifications.
- **Camera clean-up, 2026-12-24 UTC.** Removed the Camera visits, Camera
  setup and Camera rules screens, the private camera alert inbox and
  its notifications, the `camera_hint` push branch and the Kiosk's public
  camera activity feed, with their strings, tests and fixtures. The
  server removed the matching paired routes the same day. The alert
  code was specific to visits and rules. Future event notices can reuse
  the reminder path (content-free ntfy hint, then paired HTTPS pickup).
  Saved Kiosk settings that carry the removed `cameraAlerts` and
  `publicPreviews` options still load
  (`RoomAlertsTest.recordSavedWithRemovedCameraAlertOptionsStillLoads`).
  Cameras, Faces, Profiles, Review, room alerts and live tiles are
  unchanged. The CAM entries below describe removed code and keep no
  links to it. No device was changed.
- **CAM-29d, 2026-12-24 UTC.** The combined rehearsal
  used the same two generated recordings on both clients. The paired test
  read the agent responses over mock HTTPS. Media3 parsed five-second AVC
  parts and accepted seeks to 2.5, 2.6, 4.9 and 2.6 s. Failed analysis
  left a clean clip. After restart the long visit showed no label at
  +92.5 s and a tentative dog without a name at +92.6 s.
  - Set `HAVEN_CAMERA_TEST_CLIENTS` to the fresh agent export directory
    and pass `--rerun-tasks` when changing the files. The generated
    case skips without that directory.
  - JDK 17 and SDK 35 offline debug assembly passed. Lint reported
    10 warnings and no errors. Of 521 tests, 520 passed on the first
    run. A speaker redirect check timed out. All 15 speaker and 14
    recording checks passed together on rerun. The [inventory](mobile-coverage.md#cameras-and-people)
    still covers 190 route references. No app or grant changes,
    installation or household access. Physical decoding, frame release,
    resizing, interruption, touch and TalkBack remain unverified.
- **CAM-29c, 2026-12-24 UTC.** Added event recording review
  to the existing personal visit view. The phone guide,
  README, paired reads
  and [inventory](mobile-coverage.md#cameras-and-people) now cover
  clean playback, the measured path still and independent boxes and labels.
  No new permissions. Shared displays have no visit history.
  - An isolated JDK 17 and SDK 35 offline build passed debug assembly,
    lint (10 warnings outside changed files, no errors) and all 520 tests
    in 39 classes with none skipped. Four recording checks
    and nine new visit cases
    cover anchored picture times, grant changes, corrections, withdrawal,
    delayed video, older agents, lock, cancellation, offline recovery,
    unsupported playback and Media3 seeks. Inventory checked 190 routes.
  - Generated checks
    used the dashboard clip, a decoded 400 ms still and simulated frame
    callbacks. Compared light, dark and dynamic color renders at 390,
    320 and 800 dp, including keyboard actions and 200% text. Three
    earlier narrow report captures matched byte for byte. A separate
    temporary test read all 59 samples from the camera export and
    checked Media3 seek positions across the first five-second part.
  - No installation or live access. Check hardware decoding, surface
    timing, changing aspect ratios, part loading delays, TalkBack,
    one-handed touch, insets, rotation and background interruption
    separately. Combined load and recovery follow in CAM-29d.
- **CAM-29b, 2026-12-23 UTC.** Added the dashboard event player
  to [mobile coverage](mobile-coverage.md#cameras-and-people). The new
  group stays open for CAM-29c. Use the paired recording contract
  and keep the existing member clips and history-only paths available.
  Inventory update only. No Android code, build or device checks.
- **CAM-29a, 2026-12-23 UTC.** Documented recorded visit playback
  and both grant boundaries in the [inventory](mobile-coverage.md).
  An offline copy of `a7e8923` passed two Android 35 Robolectric checks.
  The existing reader ignored the new reference and preserved evidence.
  Media3 parsed the generated five-second silent AVC part and sought to
  800 ms. Path and clip interval checks passed. No production Android
  changes, installation or physical decoding check. CAM-29c owns the UI.
- **CAM-26c, 2026-12-23 UTC.** Camera visits
  updates the open report and its history row on a personal phone.
  The paired reader
  handles all five stages and another revision at the same stage.
  Counts use distinct visible object tracks. An open report checks every
  ten seconds and on **Refresh visit**. Updated the phone guide, wire
  notes and coverage inventory. Extended filters remain dashboard-only.
  - JDK 17 and SDK 35 debug assembly passed. Lint reported 46 existing
    warnings and no errors. The first run passed all 507 tests. After
    adding a manual check for path withdrawal at an unchanged version,
    505 passed, including all 71 visit cases.
    Media Studio rotation and speaker standby timed out waiting for
    Compose. Both classes passed separately without the build cache
    (14 media and 15 speaker tests). No tests skipped.
  - Mock HTTPS covered a late response, an offline refresh, separate
    grants, revocation during a read, a changed review proof, evidence
    ownership and exclusion of shared displays. A temporary test of
    `a56f5b3` read the new responses with its original visit client.
    Coverage checked 20 pages and 186 route references. See the
    server record.
  - Compared Android 35 Robolectric renders with the earlier list, detail
    and nearby evidence controls in `app/build/reports/visits/`. Reviewed
    320 dp dark at 150% and 200% text, 390 dp light and 480 and 800 dp
    personal layouts with dynamic color. Checked keyboard focus, the
    polite live region for updates and the 48 dp refresh target.
    Separated the stage from the timestamp and retained a path position
    only after checking the same anchored measurement again.
    No installation, live access, deployment or real delivery. Actual
    TalkBack, gestures, insets, decoder and playback timing need hardware.

- **Companion screenshots and guides, 2026-12-23 UTC.** The [README](../README.md)
  shows nine native screens with fictional data. Moved walkthroughs to the
  [phone](phone-guide.md), [Kiosk](kiosk-guide.md) and [development](development.md)
  guides. Updated links in the kiosk, wake-word and roadmap notes.
  - Five temporary Android 35 Robolectric tests rendered Home, New chat,
    Create and an eight-tile dashboard. The other screens came from
    existing synthetic renders. Reviewed both themes, all nine images
    and guide navigation offline in Chromium at widths from 320 to
    1280 pixels. Checked local links and server references against the
    two checkouts. No device capture, installation or live GitHub review.
  - Debug assembly and 60 focused Home, studio, grid and voice tests
    passed. Lint reported 46 existing warnings and no errors. Coverage
    checked 20 dashboard pages and 186 route references. Documentation
    and screenshots only.

- **Ask Selene conversations, 2026-12-23 UTC.** The [voice panel](kiosk-design.md#room-voice)
  sends every spoken turn to the [paired agent](wire-protocol.md#kiosk-voice)
  when supported. The current selection supplies device context.
  Proposals reuse tap confirmation and verified writes. Updated the
  [owner guide](kiosk-guide.md#ask-selene-in-kiosk), kiosk design, builder
  notes, voice assist, wake word, wire protocol, server guides and
  shared board.
  - JDK 17 and SDK 35 debug assembly passed. Lint reported no errors
    and 46 warnings outside changed files, including 36 version checks.
    After the combined run was interrupted, 496 tests across 38 classes
    passed in two batches and a rerun of all 11 phone room tests. The
    first batch timed out waiting for the pending brightness message in
    `RoomsTest.kt:194`. Dashboard coverage and changed links passed.
  - Mock HTTPS and Robolectric exercised manual replies, eight hands-free
    turns, silence, clearing recent context, denied actions, a changed
    selection during inference and a confirmed dimmer adjustment.
    Inspected tablet, portrait, dynamic color and 320 dp night renders
    at 130 percent text with reduced motion. Checked long answers,
    scrolling, owner choices, device review and retry. The server passed
    106 isolated tests with simulated HA and model output.
  - **Deployment.** Updated the [agent and dashboard](../../havencore/docs/havencore-project.md#deployment-and-hardware-evidence)
    from `20f5b4c` before installing companion `e744615` over the existing
    Android 16 tablet and Android 17 phone apps. Both installed APKs
    matched the signed debug build by SHA-256
    (`289be6812ebf93d1a9aaf7e4463adaccfcee0367f278a7a4e1e294dc41da527b`).
    Verified original app UIDs and install dates, launcher and text and
    JPEG share targets. The phone stayed in the background. Reopened
    the tablet and verified **Ask Selene**, **Room request** and
    **Owner settings** through Android accessibility. No changes to
    grants, device selection or listening settings.
  - **Live services.** The local model answered a general question and
    a follow-up, proposed the requested 25 percent brightness on a
    fictional lamp and produced no command for an unlisted device.
    The display and its readings were simulated. Streamed synthetic
    speech passed through HTTPS transcription without playback.
    No household commands or recordings. Tablet microphone handoff,
    echo, real speech timing, online providers, insets, touch reach and
    TalkBack remain unverified.

- **Kiosk power and mountain banner, 2026-12-23 UTC.** Kiosk now
  keeps the screen awake on external power through charging pauses.
  The [phone report](wire-protocol.md#remote-display-management) keeps
  its existing charging semantics. Updated the hints and [owner guide](kiosk-guide.md#display-and-screensaver).
  The [device grid and room dashboard](kiosk-design.md#native-device-grid)
  share the moonlit lake. Updated the [design guide](design-system.md#illustration-and-legibility)
  and synthetic screenshots. Plain still hides the illustration.
  - JDK 17 and SDK 35 debug assembly passed. All 489 tests in 38
    classes passed. Lint reported ten existing warnings and no errors.
    Reproduced the missing window flag with a simulated charge pause
    before the fix. Verified separate charge reporting, power loss,
    pause and touch return without a room command. Compared Android 35
    Robolectric renders for day, night, dynamic color, both orientations,
    320 dp at 150% text, the avatar, Plain, Thin, Compact and Scenic.
    Checked all 18 images in the offline Chromium preview.
  - On Android 16 the previous build held the screen while charging
    and released it when charging paused at 80% on AC. Android recorded
    a screen timeout. Updated only the tablet in place. Verified the
    installed APK against the signed build by SHA-256, retained app UID
    and original install date, launcher and share targets. Reopened the
    app and confirmed it releases the screen hold on battery. Android
    reported no external power during those post-install checks.
    During the later Ask Selene update, Android confirmed that the
    tablet held the screen awake on AC at 80 percent with charging
    paused and system Stay awake off. The full 30-minute timeout and
    physical return to the dashboard remain part of the mounted trial.
    The original power fix changed no system settings or grants.
    Check TalkBack, glare and long-term behavior during the
    [mounted trial](kiosk-design.md#extended-device-trial).
- **Lakeside installations, 2026-12-23 UTC.** Updated the Android 17
  phone and Android 16 tablet in place over Wireless ADB with the signed
  debug APK from `8ede938`. Both installed APKs matched the build by SHA-256
  (`d50de55431e1c0a7253722ae1eedfd039414382b52e0e23b99b0bcb320d31426`).
  Each device retained its app UID and original installation date and
  resolved the launcher and text and JPEG share targets. HavenCore
  resumed on the tablet and stayed in the background on the phone.
  No on-device visual review or mounted tablet trial.
- **Lakeside artwork, 2026-12-23 UTC.** [New chat and Create](mobile-design.md#chat-and-create)
  use seven bundled WebP illustrations shared with Conversations and
  the [kiosk clock](kiosk-design.md#display-and-screensaver). A prompt
  becomes an editable local draft. The desk resumes the newest thread
  by creation date. Each studio cover keeps its own availability label.
  Audio previews use measured peaks and a visible playhead. Updated the
  owner, mobile, kiosk and [design guides](design-system.md#illustration-and-legibility).
  No changes to dashboard routes, pairing, wake sources or room access.
  - JDK 17 and SDK 35 debug assembly passed. Lint had ten existing
    warnings and no errors. All 488 tests across 38 classes passed
    in four offline batches. Coverage checked 20 pages and 186 route
    references. Verified all seven illustrations in the APK and
    checked the 28-view offline gallery in Chromium.
  - Compared Android 35 Robolectric renders before and after using
    synthetic conversations and media. Reviewed day, night, dynamic
    color, 320 dp with 130% and 150% text, 390 and 480 dp phones,
    portrait and landscape tablets, voice wake, moon, offline and
    plain clock states. Aligned service labels across the grid, split
    conversation metadata and moved the wake hint off the horizon.
    Checked draft selection, editing and clearing without a send,
    history resume, waveform seeking, studio entry and touch wake.
  - No installation, live household data, audio capture or notification
    delivery. Verify TalkBack, keyboard and gesture insets, one-handed
    reach, decoding and frame timing, mounted brightness and wake
    response on hardware. The extended tablet trial remains separate.
- **HavenCore dashboard design, 2026-12-23 UTC.** The [Android icon](mobile-design.md#android-icon)
  uses the dashboard's house and diamond. Home, chat, assistant replies,
  voice and kiosk share the full-color artwork. Themed launchers and
  notifications use a transparent diamond. The [design system](design-system.md)
  maps the violet palette, DM Sans, Lucide icons, panels and controls
  to native Android components. Updated the owner and phone guides
  with the cabin on [Home](mobile-design.md#home-dashboard), shortcuts,
  chat, voice and activity captures. System remains the default, with
  light, dark and optional wallpaper colors.
  - JDK 17 and SDK 35 debug assembly passed. Lint had ten existing
    warnings and no errors. After an interrupted combined run, four
    offline batches passed all 486 tests across 38 classes. Checked
    launcher masks, small notification cutouts, text contrast, Home
    tiles and search, and opening chat without sending. The inventory
    still covers 20 dashboard pages and 186 route references.
  - Compared synthetic Android 35 Robolectric renders before and after
    across phone, voice, tablet and kiosk screens. Checked 320 dp at
    130% text, 390 dp light and dark, 480 dp with wallpaper colors,
    800 dp and landscape kiosk layouts. Stacked narrow tiles to keep
    labels legible and corrected selected text under dynamic color.
    No installation, live data or notification delivery. Real launcher
    masks, splash timing, gesture and keyboard insets, one-handed use,
    TalkBack and animation and audio timing remain hardware checks.
- **CAM-21e, 2026-12-23 UTC.** Camera visits
  adds measured movement, an accessible text timeline, in-memory
  clip seeking and explanations for individual face decisions. The
  paired reader
  rechecks the selected path, grants and recording. Kiosk remains
  excluded. Updated the owner guide, protocol and coverage inventory.
  - JDK 17 and SDK 35 debug assembly passed. Lint had ten existing
    warnings and no errors. All 485 offline tests passed, including
    60 visit tests.
    MockWebServer, Robolectric and Media3 covered old detail, multiple
    objects, missing evidence, paused withdrawal, 409, changed grants,
    invalid points, seeking within a generated clip and refusing its end.
    Coverage checked 20 pages and 186 route references.
  - Compared synthetic renders in `app/build/reports/visits/` with earlier
    detail, evidence and sequence rows. Reviewed 320 dp dark at 150% text,
    390 and 480 dp light and an 800 dp personal layout with dynamic color.
    Checked keyboard activation and slider accessibility actions. Corrected
    a wide diagram overlapping text and preserved the access-change message
    on cancellation. See server checks.
    No deployment, install, live access or notification. Real TalkBack,
    touch, hardware keyboard, decoder and clip timing remain unverified.
- **Personal phone update, 2026-12-23 UTC.** Built companion `20c3ff6`
  with JDK 17 and SDK 35. App sources match `4b80b31`. Debug assembly
  and lint passed with ten warnings. Gradle reused the passing 480-test
  result. A separate uncached run passed all 150 camera and visitor tests.
  Verified the existing package and signing certificate before an in-place
  phone update over Wireless ADB. The installed APK matched the new build
  (SHA-256 `7d4983cf947fdd09a674cd19a10e5d8c17b44ff0bb1d5693b7d8c9c0668039f5`).
  The launcher resolved. No app data reset, grant change, tablet install
  or on-device screen, media or delivery test. The temporary server
  comparison
  provided no paired visit feed. See [Cameras and people](phone-guide.md#cameras-and-people).
- **Camera first run, 2026-12-23 UTC.** The dashboard
  can list HA cameras without a worker. The [coverage inventory](mobile-coverage.md)
  keeps still administration separate from phone and kiosk access.
  Documentation only. No paired API, app, installation or device changes.
- **CAM-15b, 2026-12-22 UTC.** The [phone and kiosk release checks](mobile-design.md#camera-release-checks)
  accompany the server runbook.
  Hold at the owner's decision on private inventory. Keep server support
  ahead of client changes. Verified the retained `4b80b31` debug APK
  against the CAM-15a SHA-256 below.
  - In a disposable Git export with JDK 17 and SDK 35, ran the offline
    debug unit tests for camera setup, rules, visits, streams, tiles,
    room alerts, navigation and speakers. The first run passed 152/153.
    `householdStaleReceiverLeavesFileLocal` timed out waiting for the
    simulated receiver picker. All 15 speaker tests passed in isolation.
    The same 153 tests then passed unchanged. The cause of the first
    timeout remains open.
    Mobile coverage checked 20 pages and 181 route references.
    Documentation only. No install, physical device, household access,
    live playback or real alerts.
- **CAM-15a, 2026-12-22 UTC.** For the pinned release rehearsal,
  built debug APKs offline from `fd2d338` and the revision here with
  JDK 17, SDK 35 and the four local wake-word models. The revised APK
  SHA-256 was `c8d7cd45b12f933da19fe19f66e19695e4c858875610f1fc1dafde7d40a7e421`.
  - Two initial full runs each passed 477 of 479. Both timed out
    waiting for the Den speaker. One also missed a room preview retry,
    the other a wall listener stop. A focused run passed 100 of 102,
    missing the stop and another speaker selection.
  - Reproduced cancellation of the [wall listener](wake-word.md)
    command by clearing the outgoing settings scope during the save.
    The regression test failed before the fix. The preference write
    and service command now finish together across a role change.
    Speaker tests wait for the previous sheet to close before reopening
    the picker. This does not explain every first-open timeout. The
    room preview failure did not recur. No speaker behavior changed.
  - All 103 focused tests passed on the revised build, including 15
    speaker, 15 navigation, 18 room alert and 55 visit cases. Checked
    older agent 404s, receipt recovery and access loss with a photo
    visible or a clip playing. The full run then passed all 480 tests,
    debug assembly and lint with 10 warnings. Mobile coverage checked
    20 pages and 181 route references. Robolectric, MockWebServer and
    offline client replay only. Service intents were observed in tests.
    No installation, physical microphone, kiosk, playback or alert trial.
- **CAM-14i2, 2026-12-22 UTC.** Camera setup
  supports Shift+Arrow for 0.001 steps. Arrow keys alone still move by
  0.01. The point list, field and preview agree on 0.21, 0.199.
  Camera visits names the media type
  beside the subject number and time. Visit and face event times keep
  the day period with the clock. No route, grant or default changed.
  - [Render checks](mobile-design.md#reproduce-the-camera-and-people-review)
    used Android 35 Robolectric with synthetic HTTPS responses. Compared
    narrow dark 150% and wide light default text for setup, time,
    profile selection and cancellation. Inspected the 480 dp dynamic
    palette and checked all five destination labels at 320 dp and 200%.
    Tab moved through them in order. Enter opened Review from Faces.
    Tests measure text lines inside the controls and check focus and
    tab bounds. See the dashboard comparison.
  - Debug assembly, lint with 11 existing warnings and coverage of
    20 pages and 181 route references passed. All 131 camera tests
    passed separately (19 setup, 55 visit, 45 people and 12 rule).
    Two full reruns after the face time change lost the Gradle client.
    The direct terminal run passed all 479 tests, including speaker,
    wall mode and visit revocation. Keep the CAM-15a recheck.
    No installation, rollout, hardware, TalkBack, real keyboard or
    notification trial.
- **CAM-14i, 2026-12-22 UTC.** Camera controls
  identify the input and scope a pause to shadow processing. Check
  Camera visits for gaps, the last
  observation and review availability. Face events have a separate
  queue. Only a current inbox item
  for that camera and visit supplies an outcome. Posting is a phone
  receipt. A policy comparison sends no alert. Grants are unchanged.
  - Owner review
    passed with 19 setup, 52 visit, 45 people and 12 rule tests using
    synthetic HTTPS responses. Covered empty, offline and denied states,
    expired media, later identification, revocation, missing inputs and
    quiet hours. Narrow renders keep the destination names visible.
    See CAM-14i2 above for individual controls and focus.
  - Debug assembly and lint passed with 11 existing warnings. Mobile
    coverage checked 20 pages and 181 route references. The first full
    run passed 472 of 476. The wall listener start assertion at
    `CompanionNavigationTest.kt:197` passed alone. Three speaker picker
    waits timed out at `SpeakerTest.kt:224`, `:270` and `:280`. All 15
    speaker tests passed together on repeat. The second full run
    passed all 476 tests without code or fixture changes.
    Keep the CAM-15a recheck. No installation, hardware, TalkBack,
    rollout or real notifications.
- **CAM-14h, 2026-12-22 UTC.** Camera rules
  shows unavailable camera inputs, the affected rule and the effective
  example outcome. Retain the warning before confirmation. Saving a
  dry run cannot opt in or
  activate a camera. No inbox format or device grant changed.
  - Generated pilot verification
    passed with the compiled rule, phone inbox and display clients using
    intercepted agent responses. Debug assembly, lint with 11 existing
    warnings and coverage for 20 pages and 181 route references passed.
  - All 468 simulated tests passed on repeat, including 10 rule, 48 visit
    and 18 room alert tests. The first full run missed the wall listener
    stop intent at `CompanionNavigationTest.kt:201`. It passed alone and
    on the full rerun without edits. Keep the CAM-15a recheck. No device,
    installation, TalkBack, deployment or real alert trial.
- **CAM-14g2, 2026-12-22 UTC.** The visit analysis contract
  is available to an authorized personal phone on explicit request.
  Synthetic verification
  covered the server only. No Android control, build, installation or
  device trial. Keep ordinary visit reads independent of this work.
- **CAM-14e2, 2026-12-22 UTC.** Camera visits
  uses the paired review contract
  on eligible full crops. Reuse the people picker and receipt checks for
  labels, corrections and dismissal. Refresh the visit after saving.
  A lost receipt requires a fresh check. No automatic retry or learning.
  - Offline debug assembly and lint passed with 11 existing warnings.
    All 467 tests passed without skips, including 48 visit cases. Synthetic
    HTTPS tests exercised cancellation, labeling, correction, a lost
    response, dismissal and loss of review access before submission.
  - Reviewed API 35 renders at normal size and at 320 dp with 150% text
    in dark mode. Scrolled to confirm the corrected name. Updated the
    [coverage inventory](mobile-coverage.md). Server trials used
    generated visits.
    No installation, hardware, TalkBack or live service trial.
- **CAM-14e, 2026-12-22 UTC.** Paired visits
  check the exact decision or member and clip interval. The phone
  rechecks open evidence after transfer and during grant polling.
  Withdrawal closes the media and refreshes the timeline. No new route,
  grant or automatic recording. The compiled client read the generated
  replay
  through captured agent responses and verified the clip bytes.
  - Offline debug assembly, lint (11 existing warnings) and coverage
    (20 pages, 179 references) passed. The final full run passed all
    463 tests, including 44 visit cases, with no skips. Earlier runs
    saw timing failures in the denial, navigation and studio tests.
    The denial fixture now waits for the test clock before replying.
  - Reviewed generated API 35 renders for viewing, withdrawal, expiry
    and decoder failure. Media3 read the RGB AVC format. The simulator
    lacked a decoder, so first-frame and playback controls used simulated
    events. Device decoding and installation remain untested.
- **CAM-14a, 2026-12-22 UTC.** Camera setup
  now tests approved private RTSP roles and explains the effect of
  swapping, publishing and pausing. HA availability remains independent.
  The paired contract returns
  dimensions only. No new grant or route. See the isolated server check.
  - Offline debug assembly, lint with 11 existing warnings and 460 Android
    tests passed. All 17 setup tests
    passed again with the new Android 35 renders. Mock HTTPS checked
    role selection, clearing old dimensions and the publish warning.
    Coverage remains 20 pages and 179 route references. No device access,
    installation, household video, deployment or real delivery.
- **CAM-13b, 2026-12-22 UTC.** The owner review
  compares setup, zones, visits, face review, health and policy examples
  on the dashboard and personal phone. The [phone guide](mobile-design.md#reproduce-the-camera-and-people-review)
  now identifies file tests, shadow pause scope, legacy reviews and the
  assumptions behind rule comparisons. Runtime and wire behavior are unchanged.
  - Eight new Android 35 Robolectric checks use synthetic HTTPS, light
    800 × 1024 dp and dark 320 × 680 dp with 150% text. Compared 14
    pairs of renders. Verified keyboard nudging, focus travel, preview,
    opening health and visit detail, and canceling a label. At large
    text the camera tabs use icons alone and the visit sequence starts
    below the first screen. Physical keyboards, TalkBack, insets,
    movement and playback remain device checks. No installation or live access.
  - Debug assembly and lint passed with 11 existing warnings. All 111
    focused tests passed. Coverage checked 20 pages and 179 distinct
    route references. The first full run passed 458 of 459. A synthetic
    [kiosk preview](../app/src/test/kotlin/ai/havencore/companion/RoomAlertsTest.kt)
    captured the failure banner while Hide camera was still visible.
    All 18 room alert tests passed separately. The test now waits for
    View camera after checking that the failed frame has disappeared.
  - The second full run passed 457 of 459, including the kiosk check.
    `VisitHistoryTest.withdrawalStopsVisiblePhoto` timed out waiting for
    the denial message. All 41 visit tests passed on rerun. The existing
    wall switch test in `CompanionNavigationTest` missed the start
    assertion, then the stop assertion on the two-class rerun. It passed
    alone. Recheck both failures during CAM-15a. Neither full run was clean.
- **CAM-13a, 2026-12-22 UTC.** The production path audit
  traced the paired clients against the server. Camera visits can read
  authorized evidence. Needs review still uses legacy detections. Setup
  tests local files and pause affects the shadow worker. Shared displays
  use their own public inbox, optional HA preview and separate HLS grants.
  No app or wire changes.
  - The alert check
    found that an armed agent accepted shadow facts in isolation. Keep
    the agent's camera alert map empty outside isolated tests. The queue
    covers delivery isolation and rule preview limits.
  - Offline debug assembly and lint passed with 11 existing warnings.
    All 144 selected tests passed across VisitHistoryTest, VisitorsTest,
    CameraSetupTest, CameraRulesTest, CameraStreamTest, CameraTileTest,
    AlertPolicyTest and RoomAlertsTest. Coverage checked 20 pages, 132
    action groups and 179 route references. These simulated checks leave
    the full-suite timeout and physical trials open. No device access,
    installation or real notification.
- **CAM-12d, 2026-12-22 UTC.** The isolated release rehearsal
  exercised the current client across camera worker rollback and an older
  agent without paired visits or an alert inbox. No new wire fields,
  grants or UI changes.
  - Two new visit tests
    verified that a 404 clears visible evidence and the next refresh
    uses only the remaining camera grant. Losing a receipt, then the
    inbox, withdrew the simulated notice. On recovery the phone retried
    only the receipt. The fixture resets push settings between tests.
  - An offline OkHttp test passed paired agent responses through the
    compiled client. The same ten observations survived worker rollback.
    The phone had no sound grant and received no alarm. Health changed
    from running to paused. Checked light and dark Robolectric renders of
    history, revocation and stalled health at 390 dp and 320 dp with 150%
    text. TalkBack, physical locks, device playback and real notification
    behavior still need authorized trials. No install or device access.
  - Debug assembly and lint passed with 11 existing warnings. Coverage
    checked 20 pages, 132 action groups and 179 route references. All 39
    visit tests passed. The last full run passed 450 of 451 tests. The
    speaker selection timeout passed on its own. Earlier runs saw an
    intermittent visit timeout, a wall-mode assertion and a disconnected
    Gradle client. Both affected tests also passed on rerun.
- **CAM-12a, 2026-12-22 UTC.** Open Camera health in Camera visits
  for the selected camera. The report
  distinguishes missing readings, past observations and a current zero.
  People and sound grants control their own readings.
  - Debug assembly, lint (zero errors and 11 existing warnings) and all
    449 Android tests passed. Visit tests
    exercised HTTPS, grant changes, backgrounding, expiry and recovery.
    The compiled client decoded full, limited and expired synthetic agent
    reports. Coverage passed for 20 pages, 131 groups and 178 route references.
  - Compared Android 35 Robolectric renders in `app/build/reports/visits/`
    at 390 dp light, 320 dp dark with 150% text and 800 dp dynamic color.
    Physical navigation, TalkBack, lock behavior and timing await a device
    trial. No installation, deployment, household capture or real delivery.
- **CAM-11d, 2026-12-22 UTC.** Camera visits
  adds a private activity recap and a wildlife gallery. Browse earlier
  periods, check uncertain sightings and open source visits. Clip frames
  load only on request with separate permission.
  - Debug assembly, lint (zero errors and 11 existing warnings) and all
    445 Android tests passed. Five new visit tests
    exercised MockWebServer HTTPS, a missing frame, grant changes during
    a read, interruption and invalid responses. Compiled Android models
    also decoded synthetic agent recap and frame JSON. Coverage passed
    for 20 pages, 130 action groups and 175 route references.
  - Compared Android 35 Robolectric renders under `app/build/reports/visits/`
    for the existing list, new gallery, open frame, uncertain species
    and busy period. Checked 390 dp light, 320 dp dark with 150% text
    and 800 dp dynamic color. Physical navigation, TalkBack, lock
    behavior and performance await a device trial. No installation,
    deployment, household capture or real delivery.
- **CAM-10d, 2026-12-22 UTC.** Phone alerts
  open an unlocked visit with separately checked media. [Public camera
  activity](kiosk-design.md#public-camera-activity) uses the assigned
  display, generic text and independent owner and local snapshot consent.
  - Debug assembly, lint (zero errors, 11 existing warnings) and all 440
    Android tests passed. VisitHistoryTest
    and [RoomAlertsTest](../app/src/test/kotlin/ai/havencore/companion/RoomAlertsTest.kt)
    covered notification replacement and receipt loss, keyguard, background,
    muted playback, expiry, grant removal and unrelated displays. The
    wire contract and coverage inventory
    include 171 route references.
  - Compared Android 35 Robolectric renders under
    `app/build/reports/{visits,camera-rules,hc24}/`. Checked the list
    with and without a digest, invitation, visit detail and expired state
    at 320 dp dark with 150% text, 390 dp light and 480 dp dynamic color.
    Reviewed settings, message and current snapshot at 1120 × 700 dp in
    light, dark and dynamic color. Hardware reach, TalkBack, system bars,
    lock screen behavior and real delivery remain separate. No installation
    or device changes.
- **CAM-10b, 2026-12-22 UTC.** Camera rules
  separates personal opt-in from editing. The paired API
  returns only this phone’s grants. Editors compare synthetic cases,
  see quiet-hour suppression and verify the saved revision.
  - All 426 simulated tests passed. After shortening a duration unit,
    debug assembly, lint (11 existing warnings, zero errors) and all seven
    rule tests
    passed again. Synthetic HTTPS covered independent acceptance and
    withdrawal, cancellation, stale revision, lost reply, revoked access,
    mismatched camera, lock, background and rotation. Coverage checked
    165 distinct method and path references.
  - Reviewed Android 35 Robolectric renders of editing, timing, comparison,
    invitation, denial and conflict. Checked 390 dp light, 320 dp dark at
    150% text with a long camera ID and 768 dp with dynamic color enabled.
    TalkBack, actual keyboard and system insets, physical reach and motion
    remain hardware checks. No installation, device changes or delivery.
- **CAM-09b, 2026-12-22 UTC.** [Reference coverage](mobile-design.md#reference-coverage)
  shows missing views and photo sources. Review one suggestion or
  request one voluntary still with [separate permission](wire-protocol.md#guided-enrollment).
  Saving requires the selected face and explicit consent.
  - Debug assembly, lint (11 existing warnings, zero errors), 419 simulated
    tests and 160 route references passed. Six new [visitor tests](../app/src/test/kotlin/ai/havencore/companion/VisitorsTest.kt)
    cover consent, discard, background clearing, skip, read-only access,
    changed evidence, stale receipts and lost replies over synthetic HTTPS.
    Compared the profile before and after and checked Android 35 Robolectric
    sheets at 390 dp light, 320 dp dark with 130% text and 768 dp dynamic
    color. TalkBack, camera alignment, physical reach and motion remain
    device checks. No installation, deployment or real notifications.
- **CAM-08g, 2026-12-22 UTC.** Personal phone setup
  uses separate per-camera grants.
  Test approved files, edit profiles and shapes, compare a synthetic walk,
  publish with a fresh review, restore or pause. Shared displays stay excluded.
  - All 413 simulated Android tests passed. The 14 setup tests
    use synthetic HTTPS, including a lost reply after commit, changed grants,
    stale revision, mismatched geometry, rotation, lock and wall mode.
    After adjusting two unit labels, debug assembly, lint (11 existing
    warnings, zero errors) and the 14 setup tests passed again.
    Reviewed Android 35 Robolectric renders at 390 dp in light mode
    and 320 dp with 150% text in dark mode. No installation or hardware checks.
- **CAM-08d, 2026-12-22 UTC.** Grouped review (removed 2026-12-27)
  adds best crops, optional suggestions, individual exclusions, selected
  label or dismissal, undo and cleanup counts. Permanent deletion stays
  on the dashboard.
  - Debug assembly, lint (11 warnings, zero errors) and all 399 simulated
    tests passed. The 37 visitor tests include mock HTTPS exclusions,
    verified undo, stale batches, revocation after pause and scoped
    counts without deletion. No installation or device trial.
- **CAM-08c, 2026-12-22 UTC.** Camera visits
  adds camera selection, paged history, linked observations, face evidence
  and silent clips on unlocked personal phones. Other dashboard filters
  remain outside the paired API.
  - Debug build, lint (11 warnings, zero errors), 144 route references
    and all 395 simulated tests passed. The 20 new tests cover mock HTTPS,
    permissions, stale routes, lock, rotation, interrupted playback and
    clearing a visible still after revocation. Media3 parsed the synthetic
    AVC file. The test device lacked a decoder. A simulated first frame
    verified controls and release separately.
  - Compared Android 35 Robolectric renders with the earlier camera tabs.
    Reviewed light and dark at 390 dp, 150% text at 320 dp, dynamic color
    and a long camera ID at 480 dp, and an 800 dp personal tablet.
    Check real RGB playback, color, TalkBack, insets, touch reach and lock
    transitions on hardware. No install, live capture or notifications.

- **CAM-03d, 2026-12-22 UTC.** Review face (removed 2026-12-27)
  shows the selected crop before a label, correction, dismissal or
  separate reference addition. Activity can also undo the latest review
  after photo expiry. Only a phone with review access uses the
  v2 route. Conflicts or
  missing receipts require a fresh read. No legacy confirmation fallback.
  - Debug build, lint (11 warnings, zero errors) and all 375 simulated
    tests passed after an interrupted run. The 33 visitor tests include
    a wrong name, unexpected learning, invalid crops, a stale revision,
    a lost reply after a write, revocation and rotation. Coverage checked
    135 method and path references. The three new native groups are
    correction, reference addition and undo.
  - Compared synthetic Android 35 Robolectric renders before and after.
    Reviewed light and dark 390 dp phones, 320 dp at 130% text including
    a long name, dynamic color at 480 dp and undo on an 800 dp personal
    tablet. No install, live capture or notification. Hardware reach,
    TalkBack, keyboard and system insets and motion remain unverified.

- **CAM-01c, 2026-12-22 UTC.** Camera activity and Needs review (removed 2026-12-27)
  show separate page counts. The [paired history](wire-protocol.md#paired-cameras-and-people)
  stays readable with older agents. Identify and Ignore require explicit
  eligibility, review access and a photo that loads. Refresh rechecks
  missing photos and stale reviews.
  - Debug build, offline lint (13 warnings, no errors) and mobile coverage
    passed. All 367 tests passed on rerun after speaker and review rotation
    timeouts. The 25 visitor tests include a nine-event timeline with one
    review, older responses, failed photo loads, grant denial and recovery.
  - Compared Android 35 Robolectric renders with synthetic data for light
    and dark 390 dp phones, 320 dp at 130% text, 480 dp with dynamic color
    and an 800 dp personal tablet. Checked mixed outcomes, missing images,
    read-only detail, filters and confirmation. TalkBack, keyboard and
    system insets, reach and motion on devices remain unverified.
    No installation, live camera or real notifications.

- **Image ratios and Enhance, 2026-12-21 UTC.** [Create](mobile-design.md#image-generation-and-vision)
  discovers seven sizes and optional prompt rewriting over [HTTPS](wire-protocol.md#image-jobs).
  The server keeps square as the default. Editors support review, retry,
  discard and Undo before a separate generation request. Older agents
  with job grants keep square generation.
  - Debug build and lint passed with 47 warnings and no errors. All 363
    simulated tests passed on rerun after a speaker timeout. The 14 media
    tests include delayed replies, edits, rotation, server downgrade and
    job recovery. Reviewed Android 35 Robolectric renders with synthetic
    data on a 390 dp phone, a 320 dp night layout with 130% text and a
    900 dp tablet with dynamic color.
  - Installed the signed debug APK in place on the Android 17 phone and
    Android 16 tablet. Both installed APK hashes matched the build, the
    original install dates remained unchanged and both devices resolved
    the launcher and text and JPEG share targets.
  - Live HTTPS verification used a synthetic prompt. Enhance preserved
    the lettering and a 4:3 mobile job produced a 1152 × 864 PNG with
    the requested title. Verified grant enforcement and release. Neither
    app was in the foreground. Create interaction, keyboard, TalkBack and
    spoken requests remain hardware checks.

- **Qwen-Image 2.1, 2026-12-21 UTC** — [Create](mobile-design.md#image-generation-and-vision)
  uses the agent’s shared workflow. The sheet keeps seed and steps and
  removes the ineffective negative prompt. Older installations receive
  Qwen with the server update. See [image jobs](wire-protocol.md#image-jobs).
  - Debug build and lint passed with 47 warnings and no errors. All 11
    media tests passed with simulated Android 35 and HTTPS, including
    seed zero, step selection, job recovery and export. Reviewed the
    updated settings render. No app installation or phone test.

- **Camera sound, 2026-12-21 UTC** — The [paired stream](wire-protocol.md#playing-a-visible-tile)
  supports AVC or HEVC video with optional AAC-LC in the same fragments.
  [Live tiles](kiosk-design.md#live-camera-tiles) start muted, including
  after renewal. Anyone at the display can unmute one camera. Hands-free
  detection pauses during playback with sound.
  - The agent passed 782 isolated tests, excluding live memory review.
    FFmpeg decoded all 24 frames and 97,280 audio samples from a synthetic
    HEVC and AAC stream delivered over paired loopback HTTPS. Both tracks
    matched the source. Media3 detected AAC with volume at zero and
    audio selection disabled.
  - The debug build and lint passed with 47 warnings and no errors.
    All 360 Android tests passed on a full rerun with four workers after
    speaker picker timeouts. Tests covered muted starts, one audible
    camera, focus loss, interruption by touch requests, suspension of
    wake detection, retries and session renewal.
  - Reviewed Android 35 Robolectric renders with synthetic scenes at
    1120 × 700, 420 dp portrait and 320 dp with dynamic color and 150%
    text. Checked controls, expansion, stall recovery and owner consent.
  - Deployed the agent and updated the Android 16 tablet in place.
    The installed APK matched the signed debug build by SHA-256.
    The tablet's HEVC decoder rejected the 7680 × 2160 feed during
    initialization. The owner confirmed live playback after selecting
    the lower-resolution stream. Speaker output, audio focus, muted
    renewal and TalkBack remain hardware checks.

- **HC-38 installed, 2026-12-21 UTC** — After the agent update, installed
  the signed debug build from `0158bb8` in place on the Android 17 phone
  and Android 16 tablet. Both installed APKs matched the build by SHA-256.
  Both devices resolved the launcher and text and JPEG share targets.
  Restored the previously open tablet app. No fresh kiosk management
  report arrived during verification. Check reporting with the kiosk
  open during the [mounted trial](kiosk-design.md#mounted-tablet-checklist).
  All existing grants, including the 15 phone permissions, were unchanged.

- **HC-38 · One owner PIN unlock, 2026-12-21** — The [owner editor](kiosk-design.md#owner-editor)
  uses the tablet's existing [HTTPS pairing](wire-protocol.md#kiosk-editor-hc-27).
  The six-digit PIN stays local. **Save** keeps settings open for more
  edits and per-camera consent. **Save and lock** returns to the kiosk.
  Update the agent before installing this build on a tablet.
  - The debug build and 356 Android tests passed. Lint reported 47
    warnings and no errors. Robolectric on Android 35 and mock HTTPS
    covered migration, repeated edits, interrupted saves, retry, expiry,
    relocking and revocation. Reviewed synthetic day and night renders
    from 320 to 1120 dp wide, including 150% text on the narrow screen.
    The [picker](mobile-design/hc38-picker.png), [preview](mobile-design/hc38-save.png)
    and [camera choice](mobile-design/hc38-camera.png) show the flow.
    These checks used synthetic data. Verify touch, keyboard insets,
    TalkBack and live device behavior during the mounted trial.

- **HC-37 deployment and permissions, 2026-12-21 UTC** — Verified all
  requested runtime permissions on both devices, including camera and
  microphone while in use. Android allows overlays and background work,
  exempts both installs from battery optimization and lists HavenCore as
  the assistant. Feature switches and local consent remain separate.
  The [server update](../../havencore/docs/havencore-project.md#deployment-and-hardware-evidence)
  preserved all 15 owner phone scopes, display management, audio grants
  and the read-only room. No dashboard was published. Verify a fresh
  tablet report and use the [owner editor](kiosk-design.md#owner-editor)
  for changes to the shared controls.

- **HC-37 installations, 2026-12-21 UTC** — Rebuilt and signed the debug
  APK and updated the Android 17 phone and Android 16 tablet in place.
  After the tablet restarted, Wireless ADB needed the current address
  and port from its Wireless debugging screen. Both installed APKs matched
  the build by SHA-256. Each device resolved the launcher and the text and
  JPEG share targets. No app launch or server deployment during these
  checks. The [mounted tablet trial](kiosk-design.md#mounted-tablet-checklist)
  remains open.

- **HC-37 · Kiosk upgrade and recovery, 2026-12-21** — The
  [upgrade guide](kiosk-design.md#upgrade-and-recovery) covers existing
  and new tablets, alert setup order, interrupted saves and recovery.
  Fixed a missed-revision case where reselecting a removed camera could
  reuse local consent. Android checks [continuous selection](wire-protocol.md#camera-consent-across-dashboard-revisions)
  per camera and persists the result before playback.
  - The debug build and all 353 Android tests passed. Lint reported 47
    warnings and no errors. Robolectric and mock HTTPS covered two
    views, wake, voice interruption by a security alert, receiver
    readiness, a phone appearance change and an outage in one session.
    Only the uninterrupted view resumed. Separate tests covered clip
    playback, independent layouts, old feeds, conflicts and lost replies.
  - In havencore, 765 isolated agent tests passed on rerun, including
    a populated HC-25 schema upgrade, a second same-label tablet, racing
    saves, synthetic HA, phone edits, alerts, audio and HLS. The live
    memory consolidation test was excluded. A separate compatibility
    check replayed four synthetic agent feeds and a publication receipt
    through the Android HTTPS client, including a skipped revision and
    reopening the encrypted store.
  - Compared native 1120 × 700 day and night grids and editors with
    the offline Chromium prototype. Checked selection handles, header
    spacing, state labels, disabled controls, two views, recovery,
    portrait reflow and narrow dynamic color with enlarged text.
    The [recovery render](kiosk-design.md#upgrade-and-recovery) uses a
    synthetic landscape. No deployment, install or hardware access.
    The [mounted tablet checks](kiosk-design.md#mounted-tablet-checklist)
    and [extended trial](kiosk-design.md#extended-device-trial) remain open.

- **HC-36 · Live camera tiles, 2026-12-21** — Owners [publish each camera](kiosk-design.md#live-camera-tiles)
  separately and enable it on that tablet. Visible views play muted
  over [paired HTTPS](wire-protocol.md#live-kiosk-cameras-hc-35). The editor,
  bulk actions and Selene have no playback access. Debug build and lint
  passed with 47 warnings, including three dependency notices for the
  pinned Media3 HLS module. All 351 Android tests passed. Media3 fetched
  two synthetic feeds from MockWebServer. Segment bytes matched both
  fixtures, which FFmpeg decoded to 24 distinct frames each. Robolectric
  covered selection, local consent, resize, unrelated readings, pause,
  expansion, scrolling, stalls, late replies, expiry and cleanup on
  owner entry, screensaver, background, removal and revocation.
  Compared day and night 1120 × 700 views with the prototype and
  reviewed 420 dp portrait and 320 dp dynamic color at 150% text in
  `app/build/reports/hc36/`. Screenshots use synthetic landscapes.
  No deployment, installation or hardware checks. HC-37 covers the
  combined upgrade and recovery flows. Check live HA, decoding,
  heat, power, touch and TalkBack on hardware separately.
- **HC-35 · Live camera access on the agent, 2026-12-21** — The
  [paired stream contract](wire-protocol.md#live-kiosk-cameras-hc-35)
  requires an individual owner selection for each new camera. The agent
  passed 115 tests with isolated PostgreSQL and synthetic HA. All 24
  synthetic frames matched after loopback HTTPS delivery and decoding.
  No Android code, deployment, installation or hardware checks. HC-36
  adds tablet consent, camera selection, playback and frame cleanup.
- **HC-34 · Selene on a published dashboard, 2026-12-20** — [Typed and spoken requests](kiosk-design.md#requests-on-a-published-dashboard)
  share a local resolver for published names, real rooms, rounded readings
  and exact controls. Every change requires a tap. The [paired agent](wire-protocol.md#published-kiosk-requests-hc-34)
  checks the area and revision for each target. Bulk power stops on the
  first uncertain result. Personal chat, tools and cameras stay separate.
  The debug build and lint passed with 44 warnings. All 338 Android tests
  passed with fresh workers after a speaker picker timeout. Android 35
  Robolectric and mock HTTPS covered filtered and off-screen devices,
  duplicate labels, unassigned devices, stale choices, removal during
  speech, partial completion and recovery without replay. The agent
  passed 76 checks with isolated PostgreSQL and synthetic Home Assistant.
  Compared day and night 1120 × 700 renders with the prototype and
  previous request and voice panels. Reviewed 480 dp portrait and 320 dp
  dynamic color at 150% text in `app/build/reports/hc34/`. Live speech,
  HA, mounted touch, keyboard insets and TalkBack remain hardware checks.
  No deployment or installation. HC-35 covers camera stream authorization.
- **HC-33 · Kiosk device controls, 2026-12-20** — The [owner editor and grid](kiosk-design.md#device-controls)
  support individual fan and switch power, fan speed and light brightness.
  Speed and brightness need their own grants and an already-on device.
  Android checks the published actions and live capabilities before sending
  a single command. Only a matching newer reading confirms a change.
  The debug build and all 325 Android tests passed on a full rerun after
  a Gradle disconnect. Lint reported 44 warnings and no errors. Mock HTTPS
  and Android 35 Robolectric covered speed-only publication, power and
  level separation, 2–100 speed steps, inert preview, cancellation, lost
  replies, revocation and recovery without replay. The agent passed 88
  checks with isolated PostgreSQL schemas and simulated HA. Compared
  day and night panels at 1120 × 700 with the prototype and earlier grid.
  Reviewed pending, view-only and unavailable tiles, the owner editor,
  dynamic color with 150% text at 320 dp and a two-column 360 dp layout.
  Synthetic renders are in `app/build/reports/hc33/`. Live HA, TalkBack,
  mounted touch, insets and performance remain device checks. No deployment
  or install. HC-34 covers typed and spoken requests.
- **HC-32 · Move and resize tiles, 2026-12-20** — [Arrange tiles](kiosk-design.md#arrange-tiles)
  supports dragging, four corner handles, edge scrolling, undo, keyboard
  shortcuts and exact position and size controls. Each column count
  keeps its own rectangles. Preview and the locked display use the same
  saved positions. No change to the server contract or device grants.
  The debug build and all 317 Android tests passed. Lint reported
  44 warnings and no errors. Tests covered 6,000 randomized placements
  across four widths, swaps, gaps, displacement and validation before
  publication. Android 35 Robolectric and mock HTTPS covered gesture
  cancellation, rotation, undo, inert preview, save, readback and
  reopening after restart. Compared 1120 × 700 day and night screens
  with the offline prototype and checked portrait, dynamic color,
  150% text, empty selection and failed saves. Synthetic renders are in
  `app/build/reports/hc32/` and `app/build/reports/hc31/`. Mounted touch,
  frame pacing, TalkBack, hardware keyboard, insets and live Home
  Assistant remain device checks. No deployment or install.
- **HC-31 · Kiosk owner editor, 2026-12-20** — First setup and later
  PIN unlock share the [device picker, draft and preview](kiosk-design.md#owner-editor).
  The owner can select exact channels across rooms, review new controls
  and publish a revision. Edits to names, decimals and the header can
  use the existing display grant. HC-32 can extend the saved rectangles
  with movement and resizing.
  Debug build passed. Lint reported 44 warnings and no errors.
  Two runs hit intermittent speaker picker timeouts. All 306 tests
  passed on the final run with a fresh worker per class and four workers
  allowed through a temporary Gradle init script. The project settings
  are unchanged. Android 35 Robolectric and
  mock HTTPS covered migration, bulk limits, inert preview, failed saves,
  conflicts, lost responses, relocking and a new controller and store
  reading the published feed. Compared 1120 × 700 day and night renders
  with the offline prototype. Inspected owner settings, tile details,
  preview, recovery, dynamic color at 800 × 1024 and long labels at
  320 dp with 150% text. Live HA, TalkBack, keyboard and inset behavior,
  mounted touch and performance remain device checks. No install or
  deployment.
- **HC-30 · Native device grid, 2026-12-20** — Published displays and
  PIN-protected preview share the [Compose grid and panorama](kiosk-design.md#native-device-grid).
  Saved layouts follow column count. Clock expansion and device filters
  are temporary. Legacy favorites remain available until publication.
  Debug build and all 296 tests passed. Lint reported 44 warnings and
  no errors. Robolectric and mock HTTPS covered naming collisions,
  precision, unavailable and stale states, preview isolation, pending
  light and thermostat changes and verified, changed or unconfirmed
  readback. Compared 1120 × 700 day and night and 800 × 1024 portrait
  renders with the prototype. Reviewed owner settings, empty and offline
  screens, dynamic color and 150% text on a narrow display. Live HA,
  TalkBack and mounted touch and performance remain hardware checks.
  No install or deployment. HC-31 connects setup and the owner picker
  to the draft and preview.
- **HC-29 · Android dashboard migration, 2026-12-20** — The
  [paired clients](wire-protocol.md#android-migration-hc-29) and
  [owner draft](kiosk-design.md#dashboard-migration) support legacy
  favorites and published layouts. The encrypted store tracks the
  assignment revision. A save reloads the feed, even after a lost
  reply. A new revision invalidates outstanding touch and voice choices.
  The native grid follows in HC-30 and the owner picker in HC-31.
  The debug build and lint passed with 44 warnings. All 283 tests passed
  on the final run, including the speaker picker tests that timed out
  intermittently on earlier runs. Robolectric and mock HTTPS covered
  controller publication after PIN unlock, rejection, expiry, rotation,
  revocation, conflicts, lost replies and explicit wake-source removal.
  Compared synthetic day and night renders in `app/build/reports/hc19`
  with the prototype and neighboring settings and recovery states.
  Checked 1120 × 700 landscape, portrait, dynamic color and 320 dp at
  130% text. Hardware, live HA, TalkBack and mounted use remain open.
  No installation or deployment.
- **HC-26 through HC-28 review, 2026-12-20** — Server regression
  tests reproduced retained legacy grants and a single foreign group
  member. Publication now clears old permissions atomically and filters
  groups during selection, display and control. All 80 agent checks
  passed in a disposable container using isolated PostgreSQL schemas
  and simulated Home Assistant.
- **HC-25 deployed and installed, 2026-12-20** — The server image
  passed 120 checks. Verified live database, model, scheduler, tools,
  TLS and protected routes. Updated the Android 17 phone first, then
  the Android 16 tablet in place via Wireless ADB. Both installed
  APKs matched the signed debug build by SHA-256. Both devices resolved
  the launcher and text and JPEG share targets. Paired the tablet as
  a separate Kiosk, assigned a read-only room and enabled phone
  management after local owner unlock. Verified four dashboard rows
  and a live report in the server's owner phone feed. Sending a change
  from the phone and the extended trial remain open.
- **Audio setup, 2026-12-20** — The owner phone has speaker and
  Android audio grants. The tablet is an allowed receiver. Check the
  local receiver switch before testing. Live Cast wake, volume,
  playback and stop remain separate from Android receiver checks.
- **HC-25 verified locally, 2026-12-20** — [Room displays](kiosk-design.md#remote-management-and-recovery)
  in Phone pairing shows battery, charging, recent contact and the last
  reported screen settings. A [per-display owner grant](../../havencore/docs/companion-pairing.md#remote-display-management-hc-25)
  plus local PIN opt-in enables remote brightness, background and idle
  delay changes. Reassignment and revocation clear pending requests.
  The listener waits for a fresh room check on resume. Mock HTTPS,
  isolated PostgreSQL and Android 35 Robolectric covered power, cold
  launch, network loss, rotation, local overrides, access boundaries
  and concurrent edits. Reviewed light, dark, dynamic and large-text
  renders. The debug build, 272 Android tests and 53 agent checks
  passed. Lint reported 44 warnings and no errors.
  The [extended trial](kiosk-design.md#extended-device-trial)
  remains open, including actual reboot, OS process death and live audio.
- **HC-24 verified locally, 2026-12-20** — [Kiosk alerts](kiosk-design.md#household-alerts)
  use [per-display grants](../../havencore/docs/companion-pairing.md#household-alerts-hc-24)
  for selected HA automations. Household reminders wait for a break.
  Doorbell and security alerts take priority. Tap for refreshing camera
  snapshots during an authorized event. Local opt-ins start off.
  The debug build, 260 Android tests and 54 agent tests passed. Lint
  reported 44 warnings and no errors. Raised the unit-test heap from
  512 MiB to 1 GiB after an out-of-memory failure. Earlier runs hit
  intermittent speaker picker timeouts. The full suite passed with
  fresh workers every 12 test classes. Synthetic checks covered clock
  wake, competing alerts, quiet hours, clip and voice interruption,
  late frames, dismissal and loss of access. Reviewed both themes,
  portrait, dynamic color and large text. Check live event timing,
  camera freshness, audio, distance and TalkBack on a tablet.
  No deployment or install.
- **HC-23 verified locally, 2026-12-20** — [Selene’s moon](kiosk-design.md#selenes-moon)
  replaces the Kiosk WebView with a native Compose drawing. Show Selene
  defaults off and works independently of voice. The personal wall
  overlay still uses Live2D. No server change. Compared three designs
  in both themes. Debug build and all 245 Android tests passed. Lint
  reported 44 warnings and no errors. Robolectric and mock HTTPS covered
  reduced motion, lip shapes, missing and late cues, Stop, follow-up and
  return to idle. Check distance, TalkBack, frame pacing and live audio
  timing on a mounted tablet. No deployment or install.
- **HC-22 verified locally, 2026-12-20** — [Room voice](kiosk-design.md#room-voice)
  adds opt-in touch and hands-free requests, captions, streamed replies,
  Stop and one optional follow-up. The older wake-only switch stays
  local. Use the display’s light and temperature favorites, keep personal
  chat closed and require an exact tap for a light. HC-23 replaces
  the original in-app model. No server change.
  Debug build and all 242 Android tests passed. Lint reported 44 warnings
  and no errors. Mock HTTPS and Robolectric covered interruption,
  follow-up, focus, loss of access and idle recovery. Reviewed native
  screens in both themes and checked expressions and mouth positions
  separately in Chromium. Verify real wake, echo, audio timing, reach,
  and TalkBack on hardware. No deployment or install.
- **HC-21 verified locally, 2026-12-20** — [Room audio and requests](kiosk-design.md#room-audio-and-requests)
  let a phone share a reviewed household clip with selected foreground
  receivers. Separate owner grants and local consent protect each output.
  Devices and Kiosk use authenticated room context for light and temperature
  requests. The debug build, 223
  Android tests and 51 agent checks passed. Lint had 44 warnings and no
  errors. Earlier runs hit intermittent picker and visitor review timeouts.
  The speaker tests now use independent HTTP clients as in production.
  Reviewed synthetic day and night dashboards, phone selection, status,
  narrow and large text, dynamic color and room requests. Verify real
  codecs, focus, volume, stop, network transitions, tablet distance and
  TalkBack on hardware. No deployment, installation or live playback.
- **HC-20 verified locally, 2026-12-20** — The [fullscreen Kiosk and
  screensaver](kiosk-design.md#display-and-screensaver) keep the screen
  awake on charge. Each room assignment has an idle timeout, day and
  night brightness, background and optional wake sources. The dim clock
  returns to the room on touch, local “Hey Selene” detection or selected
  [HA events](wire-protocol.md#shared-room-display). No server change.
  The debug build and all 208 Android tests passed with `--no-parallel`.
  Lint reported 44 warnings and no errors. Two earlier runs each timed
  out opening the existing speaker picker in a different `SpeakerTest`.
  Both passed on rerun. Watch for intermittent timeouts during HC-21.
  Reviewed synthetic day and night screens at full and reduced size,
  portrait, dynamic color, narrow settings and large text. Test real
  power, dimming, wake detection, HA timing, insets, viewing distance
  and TalkBack on the tablet. No installation or deployment.
- **HC-19 verified locally, 2026-12-20** — The [shared dashboard](kiosk-design.md#room-dashboard)
  in the main Android app pairs as a display. Each tablet has an owner
  PIN, room assignment and ordered favorites. The agent filters reads
  and verifies light power and single-step thermostat changes. A separate
  [HTTPS contract](wire-protocol.md#shared-room-display) keeps the personal
  inventory off shared screens. Legacy wall installs ask for review.
  Debug build, lint (44 warnings, no errors), 192 Android tests and 71
  agent tests passed. Mock HTTPS, simulated HA and isolated PostgreSQL
  covered role changes, two encrypted layouts, delayed reports, automatic
  recovery without replay, old responses and revocation. Reviewed day
  and night dashboards, reduced-size comparisons, large text, portrait,
  dynamic color and touch targets. Check live HA, HTTPS, Keystore,
  viewing distance, glare, reach, insets, TalkBack and frame pacing on
  hardware. No installation or deployment.
- **HC-18 design, 2026-12-20** — The [interactive Kiosk prototype and role
  policy](kiosk-design.md) cover shared setup, room choice, owner PIN,
  independent permissions, dashboard, idle clock and a silent voice turn.
  These were debug fixtures. HC-18 retained legacy wall History and
  wake chat, discarded private notification links on shared displays and
  closed the previous chat on a display switch. HC-19 supersedes the
  identity-only trial with a separate display grant.
  Debug build and 173 Android tests passed. Lint reported 44 warnings
  and no errors. Robolectric and mock HTTPS covered role changes,
  revocation, socket closure, rotation, the legacy listener switch and
  cold and warm links. Reviewed day and night tablet renders, portrait,
  narrow, dynamic color, 130% text, reduced motion and 48 dp targets.
  Check distance, glare, TalkBack, keyboard, Keystore and live audio
  isolation on hardware. No installation or deployment for HC-18.
- **HC-17 installed and deployed, 2026-12-20** — [System, tools and metrics](mobile-design.md#system-tools-and-metrics)
  separates the live chat provider from vLLM health. Inspect tool inputs,
  missing servers and media checks, then review household activity,
  response times, tool use and per-device timings. A separate
  [operations grant](wire-protocol.md#operations-reports) protects the
  provider and metrics on an unlocked personal phone. The [audit](mobile-coverage.md)
  covers 18 pages and 106 action groups, with 72 native, 14 partial and
  20 open. Provider changes and live logs stay in the dashboard.
  Debug build, 159 Android tests and 64 agent tests passed. Lint reported
  44 warnings and no errors. Mock HTTPS and isolated PostgreSQL covered
  grant removal during a report, missing data, retry, rotation, expiry,
  lock and wall mode. Reviewed the synthetic app renders, chart alternatives,
  touch targets, contrast, reduced motion and large text. The deployed
  server passed 111 tests after speaker setup. Verified HTTPS and denial
  of unauthenticated operations requests at the gateway. The paired phone
  has the operations grant. Check live reports, TalkBack, reach, keyboard,
  lock and recents privacy on hardware.
- **HC-16 verified locally, 2026-12-20** — [Cameras and people](mobile-design.md#cameras-and-people)
  adds on-demand HA stills, filtered event history, profiles, reference
  photos and explicit review of unknown people. [Paired access](wire-protocol.md#paired-cameras-and-people)
  separates current snapshots by exact camera, all household history
  and permission to identify or ignore. The phone clears private views
  on pause. Zone editing, standalone profile creation and administration,
  manual enrollment, rescans and bulk cleanup stay in the dashboard.
  Debug build, 145 Android tests and 79 agent tests passed. Lint reported
  44 warnings and no errors. Mock HTTPS, simulated HA and face services
  and isolated PostgreSQL covered revocation during image fetch, photo
  ownership, competing reviews, missing images, lost responses, expiry,
  rotation and switching to wall mode. Reviewed phone and tablet renders,
  light, dark, large text and dynamic color. Verify the proxy, real frames,
  recognition, Keystore, screen privacy, keyboard and TalkBack on devices.
  No deployment or installation.
- **HC-15 verified locally, 2026-12-20** — [Routines](mobile-design.md#routines-and-decisions)
  adds an agenda, filtered activity, fresh traces, recipient tasks and
  household pause controls. [Paired access](wire-protocol.md#paired-routines)
  separates reading, scheduling, decisions and administration. Create
  private reminders and manage eligible existing schedules. Only explicit
  direct light plans with exact room grants can be approved on the phone.
  Advanced trigger, delivery and action configuration stays in the dashboard.
  Debug build, 124 Android tests and 99 agent tests passed. Lint reported
  44 warnings and no errors. Mock HTTPS, isolated PostgreSQL and simulated
  HA covered competing decisions, stale schedules, expiry, changed sensors,
  revocation, readback and recovery without replay. Reviewed both themes,
  large text, dynamic color and tablet renders. Check live proxy, HA,
  lock screen, process death, keyboard, reach and TalkBack on hardware.
  No deployment or installation.
- **HC-14 verified locally, 2026-12-20** — [Memory](mobile-design.md#memory-library)
  opens suggestions, layers, ranked search, sources and recent reviews.
  [Owner grants](wire-protocol.md#paired-memory) separate reading from
  managing household memory. Confirm proposal decisions, persistent
  additions and edits, demotion or permanent removal. Edits re-embed
  text. Home fetches only a count on paired phones. Phase changes and
  manual consolidation stay in the dashboard. Debug build, 110 Android
  tests and 46 agent tests passed. Lint reported 44 warnings and no errors.
  Mock HTTPS, isolated PostgreSQL, synthetic embeddings and disposable
  Qdrant covered stale state, revocation, rotation, cancellation, search
  and a concurrent deletion. Reviewed light, dark, narrow large-text,
  dynamic color and tablet renders. Check the live proxy, embeddings,
  Keystore, system privacy, keyboard, reach and TalkBack on devices.
  No deployment or installation.
- **Cast standby follow-up, 2026-12-20** — The [speaker picker](wire-protocol.md#speaker-output)
  offers **Wake speaker** on supported Google Cast speakers. The new
  agent and phone builds keep the clip local until volume review and a
  separate send. Simulated HTTPS and HA covered delayed wake, rotation,
  stale selection, permission changes, failures and no automatic replay.
  Reviewed Robolectric renders in light, dark, dynamic color and 130%
  text. Installed with HC-25. Check wake chime, reported volume,
  playback, stop, TalkBack, keyboard, system bars and reach on hardware.
- **HC-13 verified locally, 2026-12-20** — [Room playback](mobile-design.md#room-playback)
  starts from a finished speech preview, recording or imported clip.
  Phone playback stays local. Review an exact speaker, volume and
  server before sending the entire clip. Check status and stop the same
  clip from Create. [Speaker grants](wire-protocol.md#speaker-output)
  require direct Home Assistant speakers with reserved addresses and
  HTTPS. Music Assistant name matching and groups stay outside this flow.
  Debug build, 98 Android tests and 30 agent tests passed. Lint reported
  44 warnings and no errors. Mock HTTPS, isolated PostgreSQL and simulated
  HA covered duplicate names, delayed volume, cancellation, revocation,
  failed uploads, rotation and stop isolation. Reviewed phone and tablet
  renders, including dark, light, dynamic color and 130% text. Verify live
  routing, volume, stop, proxy addresses, codecs, Keystore, TalkBack,
  system bars, keyboard, process death and reach on devices. No deployment
  or installation.
- **HC-12 verified locally, 2026-12-20** — [Devices](mobile-design.md#rooms-and-device-controls)
  groups Home Assistant states by room. Search, filter by type, star a
  device or inspect its state and last change. The [paired HTTPS contract](wire-protocol.md#rooms-and-controls)
  requires an owner grant for the inventory and exact entity IDs for
  light, fan and switch controls. Existing phones keep their summary.
  Scenes and HA automations are view only. The app checks the returned
  state and level. Refresh after a lost response never repeats the write.
  Debug build, 89 Android tests and 21 agent tests passed. Android lint
  reported 44 warnings and no errors. Mock HTTPS, isolated PostgreSQL
  and simulated HA REST and WebSocket endpoints covered scope changes,
  revocation, unavailable devices, delayed and stale updates, rotation
  and wall privacy. Reviewed synthetic light, dark, large-text, dynamic
  and tablet renders. Check live HA and the proxy, Keystore, TalkBack,
  keyboard, insets, reach, reduced motion and process death on hardware.
  No deployment or installation.
- **HC-11 verified locally, 2026-12-20** — [Image generation and vision](mobile-design.md#image-generation-and-vision)
  are native in Create, More and pinned shortcuts. Edit generation
  settings, follow a job, compare recent images and save or share one
  PNG. The updated agent grants temporary HTTPS access to each job’s
  results. [Setup and access limits](wire-protocol.md#image-jobs)
  cover the trusted proxy and ComfyUI’s separate storage. Review camera
  or gallery media locally. Analyze sends the displayed JPEG or whole
  clip and question. Edit the response before opening an unsent draft.
  Debug build and 79 Android tests passed. Lint reported 44 warnings
  and no errors. Nine agent tests passed with mocked providers.
  Android 35 Robolectric and mock HTTPS covered consent, camera denial,
  interrupted requests, grant isolation, polling recovery, expiry, export
  and wall privacy. Reviewed light, dark, dynamic, large-text, reduced
  motion and tablet renders. Verify live providers, Keystore, camera,
  video playback, file providers, TalkBack, insets, keyboard and process
  death on hardware. No install or deployment.
- **HC-10 verified locally, 2026-12-20** — [Voice and audio playground](mobile-design.md#voice-and-audio-playground)
  brings transcription and speech generation into Create, More and Home
  shortcuts. Record or pick a clip, review it locally, transcribe on tap
  and edit the result into a script or unsent chat draft. Preview, seek,
  save and share generated audio. Drafts and cached clips stay separate
  by input and server. The [agent capability fields](wire-protocol.md#create-and-speech-capabilities)
  enable Kokoro speed or Chatterbox streaming. Legacy agents get buffered
  WAV. Voice administration and room playback stay outside this editor.
  Debug build and 68 Android tests passed. Lint reported 44 warnings and
  no errors. Four mocked agent tests passed. Android 35 Robolectric and
  MockWebServer covered permission denial, cancellation, interrupted
  recording, retries, saved state, MIME fallback, sharing, streaming and
  wall privacy. Reviewed light, dark, dynamic, large-text and tablet
  renders. Check live providers, microphone, audio routing, document and
  share recipients, TalkBack, keyboard, insets and process death on
  hardware. No installation or deployment.
- **HC-09 verified locally, 2026-12-20** — [Android screens and review](mobile-design.md#existing-android-screens)
  covers Chat, History, setup, Settings, pairing, sharing, run and memory
  sheets, voice assist and wall display. Retrying history preserves drafts.
  A late history response keeps the live turn, wake captures survive
  activity recreation without replay and speech chunks queue in order.
  Debug build and 58 tests passed. Lint reported 44 warnings and no errors.
  Android 35 Robolectric and MockWebServer covered navigation, photo
  consent, all four camera actions, mic cancellation, silence, playback
  stop and one- and two-chunk speech. Reviewed both themes, large text,
  dynamic color, disabled animations and a shared tablet layout.
  Check TalkBack, reach, keyboard, camera, audio, assistant role, live
  services and wake detection on hardware. No installation or deployment.
- **HC-08 verified locally, 2026-12-20** — [Phone Home](mobile-design.md#home-dashboard)
  brings Today, quick text and voice chat, recent conversations, device
  counts, system health, memory proposals, routines and searchable tools
  together. More searches destinations and manages local shortcuts.
  [Coverage map](mobile-coverage.md) distinguishes native screens from
  marked browser links. No new access grants or dashboard writes.
  Debug build, lint (44 warnings, no errors) and 45 tests passed.
  Android 35 Robolectric and MockWebServer covered review and return,
  conversation binding, cold and warm notification links, recreation,
  microphone denial, stale results, independent retries, server changes
  and wall exclusion. Reviewed light, dark, dynamic, large-text and
  personal tablet renders. Hardware checks remain open. No installation
  or live delivery.
- **Implemented locally** — Today with independent reads for automation
  status, agenda, pending decisions, recent runs and proposed memories.
  Run and memory sheets link to the existing dashboard. Wall displays
  keep the History landing screen.
- **Implemented locally** — share one still image or plain text, preview
  it, optionally ask the vision endpoint about the photo and bring
  reviewed text into a new, unsent chat draft.
- **HC-07 verified locally, 2026-12-20** — Reviewed the [new Android icon](mobile-design.md#android-icon)
  in light and dark Android 35 renders with round and squircle masks,
  themed icons, the splash screen and synthetic reminders. Debug build
  and 35 tests passed. Lint reported 44 warnings and no errors. Check
  launcher masks and tints, cold startup and notification appearance on
  hardware. No installation or live push.
- **HC-06 verified locally, 2026-12-20** — [Mapped all 18 dashboard
  pages](mobile-coverage.md) to native actions, permissions, contracts
  and acceptance checks. Reviewed [Home, Chat and speech studio](mobile-design.md)
  in light and dark with synthetic data, including narrow, large-text,
  dynamic color and personal tablet layouts. The interactive Compose
  prototype lives in debug sources only. Debug build, lint (46 warnings,
  no errors) and 31 tests passed. Hardware checks include one-handed
  reach, TalkBack, system insets, keyboard, rotation and audio seeking.
  No installation or server deployment.
- **HC-05 verified locally, 2026-12-20** — Private notification actions
  share Done and a 10-minute snooze with the Autonomy dashboard. Android
  persists the tap before showing pending sync. The server keeps one
  deadline per occurrence and ignores stale snoozes. Debug build, lint
  (46 warnings, no errors) and 22 tests passed. Mock HTTPS and Robolectric
  covered duplicates, persisted job reconstruction, delayed retry, expiry,
  withdrawal, revocation and wall mode. Reviewed synthetic light and dark
  Settings and notification templates, including a 320 dp notification at
  130% text and a 480 dp long message. Expand to see the full reference
  on narrow screens. Check live ntfy, actual OS process death and reboot,
  notification shade, lock screen and TalkBack on hardware.
- **HC-04 implemented locally, 2026-12-20** — Scoped private reminder
  pickup on hint and resume. The phone retries unacknowledged reminders
  within 24 hours. Wall mode skips pickup. Debug build, lint (46 warnings)
  and 18 tests passed, including mock HTTPS pickup, notification permission
  denial, private notification content and receipt. Reviewed synthetic
  390 dp light and dark pairing forms. Live ntfy and system notification
  rendering still need hardware verification.
- **HC-03 implemented locally, 2026-12-20** — Phone pairing in Settings
  confirms the HTTPS origin and identity scope. The credential stays bound
  to that origin, encrypted with Android Keystore. Wall displays and kiosk
  windows hide the controls. Legacy chat remains independent.
- **Verified locally** — the debug build succeeded. Lint reported
  46 warnings and no errors. All 18 tests passed. TLS MockWebServer and
  a test AES key covered invitation rejection, redirect and replay prevention,
  encrypted storage, reload, offline retry, revocation and local removal.
  Reviewed synthetic 390 dp light and dark Settings renders in Robolectric.
  Tested HTTP blocking, cancel and wall-display visibility. Live HTTPS,
  Android Keystore, keyboard, TalkBack, rotation and other display sizes
  still need device checks. No pairing build was installed.
- **Earlier checks** — eight
  Robolectric checks with a local test server for both themes, History,
  wall-display startup, notification navigation, offline retry, sharing
  and unsent drafts.
- **Earlier HC-17 phone installation, 2026-12-20** — ADB updated the Android 17
  phone in place. The installed APK matched the HC-17 debug build by SHA-256.
  Android resolved the launcher and both text and JPEG share intents.
  The tablet received its update with HC-25 above.
- **Device checks** — open Today in light and dark mode, return from
  Settings, disconnect and retry, test a notification on cold and warm
  launch, and check one wake capture on the wall tablet. Share a photo,
  cancel, then repeat with analysis. Confirm the draft remains unsent.
- **First tablet series complete locally** — [HC-25](#hc-25--manage-kiosks-remotely-and-verify-reliability)
  closed the first series. The [mounted tablet trial](kiosk-design.md#extended-device-trial)
  remains open after installation.
  Keep the [dashboard follow-ups](mobile-coverage.md#remaining-work)
  separate from the tablet queue.

## Native mobile redesign and full HavenCore access

The shared board owns the queue for HC-06 through HC-17. Start with
the [phone prototype and review](mobile-design.md) and [dashboard action
map](mobile-coverage.md). This brief sets the design direction and
acceptance criteria. The earlier demo illustrates individual workflows.

### Home in the first five seconds

Open to a calm, useful answer to “What needs me right now?” Give the
most important decision or upcoming event the strongest typography on
the screen. When things are quiet, use that space to resume a conversation
or a creative project. Keep the next agenda items visible below it.
Show when data was last refreshed. An unreachable server must never look
like an empty agenda.

Prototype a bottom bar with **Home**, **Chat**, **Create**, **Devices**
and **More**. Keep a voice entry point within thumb reach. Let people pin
frequent actions such as “Speak in kitchen” or “Generate image” to Home.
Use a compact home summary that opens rooms, plus a status line that opens
service health and metrics. Give memory, routines and tool discovery clear
links from the overview. More holds the full searchable destination list.
Test the labels and reach with one hand before committing to the layout.

### A visual identity people recognize

Evolve Quiet Tech around the existing voice halo. Explore a simple original
mark with a protected center and an open ring. Make it legible as a tiny
launcher silhouette. Echo its geometry in the listening indicator and
playback controls. Use motion to show a real change, such as speech becoming
a waveform or a generated image opening into a full-screen viewer.
Provide a reduced-motion equivalent.

Use editorial type scale, generous space around the primary action and
tighter rows for scannable data. Give artwork and waveforms room to fill
the screen. Reserve strong color for the active control or critical state.
Avoid a uniform grid of tiles, nested cards and desktop tables squeezed
onto a phone. Refine the shared Compose tokens and components first, then
apply them to every screen, sheet, dialog and transient state.

### What complete coverage means

In HC-06, map each web route and its individual actions to a native
destination, server contract, required permission and acceptance test.
Track implemented, missing and provider-dependent actions separately.
Record missing server capabilities on the board. A link to the web UI
doesn't count as native coverage. See the [HC-17 audit](mobile-coverage.md#audit-evidence).

| Work | Mobile experience to demonstrate |
|---|---|
| HC-06–09 · Identity, Home and existing screens | Start from a pending decision, inspect a run, return at the same scroll position and resume chat. Check the launcher, onboarding, History, Settings, pairing, sharing, notification entry, voice overlay and tablet kiosk together. |
| HC-10 · Voice and generated audio | Record or import a clip, edit its transcript, choose a voice, generate speech, scrub the waveform and export the result. Surface provider-specific controls only when supported. |
| HC-11 · Images and vision | Generate an image from a prompt, refine settings in a thumb-accessible sheet, compare results and save or share. Ask about a selected photo after reviewing exactly what will be sent. |
| HC-12–13 · Rooms and playback | Find a light by room, adjust brightness and confirm the reported state. Preview generated audio locally, select a speaker, verify its name and volume, play and stop. Show the destination before audio leaves the phone. |
| HC-14–15 · Memory and autonomy | Search memories by layer, inspect sources, review proposals, manage scheduled work and trace outcomes. Require server authorization for changes and fresh confirmation for sensitive actions. |
| HC-16–17 · Cameras, people and operations | Inspect a camera, review detections and identities, then drill into service health, connected tools and performance trends. Keep private content off shared displays by default. |

### Visual release checks for every milestone

Apply the [visual excellence standard](design-system.md#visual-excellence)
and [pre-merge checklist](design-system.md#pre-merge-checklist) to every
milestone. Record visual review evidence and outstanding device checks
in the implementation handoff. The same standard applies to future
enhancements outside this roadmap.

## Tablet kiosk and room audio

HC-18 through HC-25 follow the phone milestones. The
[shared board](../../havencore/docs/havencore-project.md#havencore-tablet-kiosk-and-room-audio)
owns their order and completion status. Apply the [visual release checks](#visual-release-checks-for-every-milestone)
to each step. Review synthetic day and night layouts at arm’s length
and from across the room. Track physical tablet checks separately.

Use one Android app with **Companion** for personal use and **Kiosk**
for shared rooms. HavenCore should run the entire tablet experience,
including the dashboard, screensaver, avatar and audio receiver.
Home Assistant remains the backend for devices, sensors and automations.
The existing [wake-to-chat window](wake-word.md) and [avatar overlay](avatar-overlay.md)
provide a starting point. The older personal wall display opens History.
Kiosk opens the assigned room. HC-13 sends clips to compatible Home
Assistant speakers. Native tablet reception begins in HC-21.

### HC-18 — Design kiosk mode and device roles

See the [role decisions, prototype and visual review](kiosk-design.md).

- Offer a mode selector during setup. Assign the tablet to a room,
  pair it with the owner’s server and show the permissions it needs.
  Keep microphone, camera and audio reception independently optional.
- Define which data and actions each role can access. Protect settings,
  mode changes and kiosk exit with an owner PIN. Keep personal history,
  memory, approvals and private reminders off shared screens and speakers.
- Prototype the dashboard, screensaver and voice interaction in both
  themes. Test switching roles, revocation and existing wall-display
  settings, including a notification link into a private conversation.

### HC-19 — Build the customizable tablet dashboard

- Let the owner choose and arrange favorites for each tablet. Show
  time, weather, household activity, room sensors, lighting and climate
  controls, plus what’s playing. Reserve space for Selene and temporary
  event or camera views. Show controls only where supported and granted.
- Compare kitchen and bedroom layouts. Verify each survives restart,
  commands reflect reported state and unavailable or stale readings are
  recognizable from a distance. Check reconnection without replaying
  commands.

### HC-20 — Manage the display and screensaver

See the [owner options, native renders and checks](kiosk-design.md#display-and-screensaver).

- Keep the fullscreen dashboard awake on external power. Offer an idle
  timeout, day and night brightness schedules, a dim clock and weather,
  chosen photos or backgrounds, and space for an optional idle avatar.
- Wake the dashboard on touch, “Hey Selene” or an authorized motion or
  doorbell event. Return to idle after the interaction ends. Test power
  loss, unplugging, night brightness and wake during an active turn.
  Distinguish leaving the in-app screensaver from waking a locked tablet.

### HC-21 — Receive audio and route requests by room

See [receiver setup and controls](phone-guide.md#share-a-household-announcement-or-clip),
[wire contract](wire-protocol.md#android-receivers) and
[rendered review](kiosk-design.md#room-audio-and-requests).

- Register opted-in kiosks and personal companions as playback targets.
  Build on pairing and [speaker output](wire-protocol.md#speaker-output).
  Keep Android an outbound client. Report availability and support
  generated speech, announcements and audio clips with local and remote
  volume, playback status and stop.
- Use the authenticated source device’s room for requests such as
  “turn on the lights” or “what’s the temperature?” Honor an explicit
  destination. Ask when room or target is ambiguous.
- Test two tablets and a phone with duplicate names, individual and
  explicitly selected multiple outputs, quiet hours, interruption,
  disconnection and revocation. Verify the other devices stay silent
  when a target fails. Never broadcast private audio.

### HC-22 — Bring Selene and voice interaction into the dashboard

See [voice setup](kiosk-guide.md#ask-selene-in-kiosk), the [speech
contract](wire-protocol.md#kiosk-voice) and [native layouts and
checks](kiosk-design.md#room-voice).

- Render Selene inside the app so the kiosk can operate without
  permission to draw over other apps. Reuse wake detection, speech
  streaming, expressions and lip-sync. Support idle presence, touch
  activation, captions and an avatar-free voice experience.
- Check transitions through listening, thinking, speaking and idle.
  Test lowering or pausing media during speech, interruption, optional
  follow-up and recovery after a failed turn. Verify that the tablet’s
  own audio does not trigger another request.

### HC-23 — Create a moon avatar for Selene

See [the three concepts, native renders and motion checks](kiosk-design.md#selenes-moon).

- Compare a few original designs on the [room dashboard](kiosk-design.md#room-voice)
  in daylight and at night. Aim for a calm, capable presence with a
  little charm. Give Selene a softly shaded floating moon, a delicate
  crescent halo, expressive luminous eyes and a small mouth. Use pearl,
  silver, midnight blue and hints of lavender.
- Replace the bundled character in the kiosk’s `KioskAvatar.kt` view.
  Start with native Compose drawing and animation. Reuse HC-22’s voice
  phases, expression cues and lip-sync. Let Selene drift and blink at
  rest, brighten as she listens and glance upward while thinking.
  Use subtle changes in her eyes and tilt for amusement or concern.
- Keep the avatar optional and off by default. Voice, captions and Stop
  must work independently. Keep room names and transcripts out of the
  avatar. Check reduced motion, missing speech cues, interruption and
  return to idle. Review expressions at tablet size and from across the
  room, and check that Selene leaves controls and captions clear.

### HC-24 — Show announcements, cameras and contextual information

See [setup](kiosk-guide.md#household-alerts-in-kiosk), the
[wire contract](wire-protocol.md#household-alerts) and
[native renders](kiosk-design.md#household-alerts).

- Deliver room-specific household reminders, doorbell alerts and
  security announcements. Show an authorized live camera or relevant
  controls alongside Selene’s response, then restore the prior display.
- Exercise a doorbell during playback, simultaneous events in different
  rooms, dismissal, quiet hours and late delivery. Confirm that expired
  or revoked views close and personal data stays off shared displays.

### HC-25 — Manage kiosks remotely and verify reliability

- Let an authorized owner phone configure each kiosk and inspect its
  battery, charging, connectivity and last contact. Verify changes reach
  only the intended display and respect local permission decisions.
- Test app and listener startup where Android permits, recovery after
  reboot, process death, network loss and a charging interruption.
  Show when manual recovery is needed. Evaluate optional Android device
  lockdown separately from fullscreen display and PIN-protected settings.
- Run an extended tablet trial covering idle, wake, voice, avatar,
  playback, camera events and remote management. Record which checks
  used hardware, which used simulation and which remain open.

## Product direction

The best test for this app is whether you can give Selene something to
remember once, put the phone away, and trust her to bring it back when you
can act on it. Sometimes the right number of notifications is zero.

## Three experiences to build towards

### Today

Open the app to **Needs you**, **Coming up**, and **Handled**. Give each
decision a reason, the evidence and its age, a deadline, and a specific
action. Keep a mic and a link to History within reach. When nothing needs
attention, let the screen be quiet.

> The shed lights are on. No motion for 30 minutes. Turn off the workbench
> and ceiling lights this once?

If someone walks back in while you are reading, withdraw the request.
If you approve, check occupancy again and verify both light states after
the command. If one light is offline, report exactly that. A tap on the
receipt opens the run that explains the decision. **Leave on** skips this
check for the evening. Neither choice gives permanent permission.

Keep **Pause automations** distinct from **Mute this phone**. One affects
the household. The other controls interruptions on a single device.

### Handle this

Share a photo of an air filter. Say “Get two of these next time I’m at
the hardware store.” Selene extracts the size and rating, shows the label
beside an editable draft, and waits for you to save. The list works
offline. A one-time arrival reminder is optional. Marking it done cancels
the reminder even if you bought the filters elsewhere.

Use the same interaction for a concert flyer, a return deadline, a
parking sign, or a screenshot of an error. Offer only the useful next
actions for that object. A flyer gets **Check conflicts** and **Draft
event**. An error gets **Explain** and **Draft issue**, with private
details highlighted for removal. A return gets **Remind me three days
before** and **Returned**.

### Rehearse a routine

> If the dryer finishes and I still haven’t opened it after 15 minutes,
> remind me once. Skip it if I already got the clothes.

Show the trigger, delay, cancellation condition, destination and expiry as
editable fields. Replay a **deterministic** rule against available sensor
history. The demo’s seven loads produce three alerts at 15 minutes and one
at 30. Mark missing history unknown. If there is no door sensor, offer a
manual **Done** button and explain what Selene cannot infer.

Offer **Try silently for a week**. Log would-be alerts with reasons,
execute no actions, and wait for explicit activation. After a real alert,
let **Too late**, **Already handled** or **Wrong place** open a proposed
rule change with the before/after counts. Only the user can adopt it.

## What can ship against the current agent?

See the [wire protocol](wire-protocol.md) for client details and the
[coverage inventory](mobile-coverage.md#remaining-work) for individual
dashboard actions still missing.

| Experience | Available now | Remaining boundary |
|---|---|---|
| Today and routines | Schedule changes, run traces, private tasks and paired decisions | Advanced editors and rehearsal need additional work. Reading a plan cannot approve it. |
| Capture and Create | Reviewed text and image shares, speech, transcription, vision and HTTPS image jobs | A shared draft stays unsent until reviewed. Tool camera uploads require a pending request. |
| Memory | Search, sources, proposals and authorized changes | Administrative jobs stay on the dashboard. |
| Devices and audio | Room controls, HA speakers and foreground Android receivers | Check volume, stop and routing on hardware. Music Assistant administration stays separate. |
| Cameras and people | Authorized snapshots, enrolled profiles with guided reference photos and read-only recorded events with playback | Kiosk sees only approved, temporary event previews. |
| System | Health, tools, provider and metrics | Redacted logs and provider switching remain open. |
| Kiosk | Assigned dashboard, clock, room voice, moon, alerts and owner phone management | Confirm remote edits and recovery during the mounted tablet trial. |

## Give the phone a specific job

Start with the least access that completes a useful task. Give each
capability its own setting, plain-language purpose, destination, last use,
and revoke control. Separate Android permission from permission to share
with HavenCore. A shared tablet gets a different policy from a personal
phone.

| Access | Example | Boundary |
|---|---|---|
| Deliberately shared content | “What did I agree to do in this message?” | Receive [Android shares](https://developer.android.com/training/sharing/receive) for text, links and individual images. Preview first. Treat external content as data, never authority to call tools. |
| Current screen on request | Hold the assistant button and say “Can I make this appointment?” | Use [assist data or screenshot callbacks](https://developer.android.com/reference/android/service/voice/VoiceInteractionSession) only for that invocation, with preview. Respect unavailable or protected screens. Fall back to sharing selected text. |
| Interruption context | A briefing waits until a call ends. A private reminder stays off the kitchen speaker. | Check existing [Home Assistant Companion sensors](https://companion.home-assistant.io/docs/core/sensors/) first if enabled. Android Auto, Do Not Disturb and next alarm may already be available. Prefer a local delivery decision over sending personal activity history. |
| Calendar and alarms | “Tomorrow’s first appointment moved up. Does my alarm still work?” | Try existing HA calendar tools first. For phone-only calendars, compute [busy intervals](https://developer.android.com/reference/android/provider/CalendarContract.Instances) locally. [Next alarm](https://developer.android.com/reference/android/app/AlarmManager#getNextAlarmClock()) is one signal, not a full alarm list. |
| Native actions | Draft an event, navigate, set a timer, open a message draft | Use [specific Android intents](https://developer.android.com/guide/components/intents-common). Leave the final send or save to the user. Report “opened” separately from “completed.” |
| Place reminders | “Show the hardware list when I arrive.” | Prefer an existing HA zone or a local one-time check with expiry. [Geofencing](https://developer.android.com/develop/sensors-and-location/location/geofencing) can be delayed and needs location access. Offer a manual list shortcut. Avoid a continuous GPS feed. |
| Selected notifications, later | Track one delivery until pickup | [Notification listener access](https://developer.android.com/reference/android/service/notification/NotificationListenerService) is broad. Start with a manual share. If enabled later, filter on the phone by app and event, exclude sensitive apps and codes, and emit only a typed change. No raw notification archive. |

Explicit shares can still contain secrets. Keep previews local until the
user chooses to send. Keep raw context out of chat history, logs and
memory by default. Check server retention before promising ephemeral
processing. A request to remember one fact should save just that fact.

## Where MCP belongs

**Keep the phone an outbound client.** The existing `mcp-tools` service
hosts modules over Streamable HTTP with per-module bearer tokens
(`mcp_http_app.py`). Keep these credentials server-side. There is little
value in running a listening server on each Android device.

1. **Android to HavenCore.** For time-sensitive events, send only a
   typed transition, event ID, observation time and expiry over a paired
   connection. Route through the existing autonomy engine after validation.
   Reuse HA and MQTT events where available. The current webhook uses a
   name as a shared secret and is unsuitable as a personal device identity.
2. **HavenCore to an active phone.** Extend `mcp_device_action_tools`
   and `orchestrator.py` with narrowly defined tools such as
   `start_timer`, `draft_calendar_event` and `open_navigation`. Offer tools
   only when that session can handle them. Register the pending request
   before sending the event. Add a general result endpoint keyed to the
   paired device, turn and request. Return denial, cancellation, expiry,
   launch, verified completion or failure. Do not wait for a camera timeout
   when the user cancels.
3. **HavenCore to an idle phone.** Store requests with a deadline and
   destination. Use UnifiedPush as a wake-up hint with an opaque ID.
   Fetch the current request over an authenticated connection, check
   permissions again, and present it for review. Deduplicate deliveries.
   Never execute a command from notification text. Reconcile when the app
   opens. Expired requests stay expired.
4. **New shared tools.** The first new MCP module worth building is
   **lists and commitments**. Let phone, tablet and voice satellites
   share `add_item`, `list_open_items`, `complete_item` and `defer_item`.
   Pick one store of record, preferably existing HA to-do lists if they
   fit. Save owner, source, due window and completion separately from
   delivery. A reminder that fired can still be unfinished. A completed
   item cancels pending reminders. Use IDs so an offline retry cannot add
   the same item twice.

### Access and outcomes after HC-25

- Keep MCP credentials on the server. The [paired API](wire-protocol.md#optional-phone-pairing)
  uses HTTPS, revocable credentials and independent grants. Chat names
  and push IDs remain labels. A phone decision requires a fresh review
  proof. Approval also requires authorized lights and fresh evidence.
- [Private reminders](phone-guide.md#private-reminders) target one
  paired recipient. General ntfy delivery still broadcasts. A receipt
  confirms posting, while Done or Snooze changes one occurrence.
  A future shared list needs its own item IDs and completion rules.

## A practical build order

Today, sharing, pairing and private reminder outcomes are implemented.
The [board backlog](../../havencore/docs/havencore-project.md#backlog-and-open-decisions)
tracks conditional routine rehearsal and voice continuity. Test the
existing Kiosk follow-up and interruption on hardware before extending
them to personal sessions. The ideas below are proposals outside the
configurable kiosk queue.

## More ways to use Selene

- **Put this back together.** Photograph a repair in stages. When you
  return to it, ask which screws came from which step and see the source
  photo. Save the parts you actually need to buy.
- **Before I forget.** Say “I lent out the drill” and get a one-time
  follow-up in two weeks. Keep loans out of permanent personal memory.
- **Brief me only on changes.** Compare the next day with yesterday’s
  plan. Surface an earlier meeting, a changed travel buffer or a failed
  automation. Skip the morning briefing if everything is as expected.
- **Help maintain HavenCore.** After a failed voice turn, offer a
  redacted incident draft with service health, timing and app version.
  Preview it locally and require a separate decision before filing it.
