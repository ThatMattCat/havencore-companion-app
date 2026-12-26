# Wire protocol — the gotchas

Check the [agent route index](../../havencore/docs/api-reference.md#paired-companion-api)
and `../havencore/services/agent/selene_agent/api/` alongside the Android
`net/` and `pairing/` clients. Use separate credentials for personal
phones, shared displays and individual image jobs.

## Optional phone pairing

See the [server contract](../../havencore/docs/companion-pairing.md).
A separate HTTPS client sends the invitation once to
`POST /api/companion/pairing/enroll` and the returned bearer credential
only to the same origin under `/api/companion/pairing/` for identity
(`GET me`), reminders, memory, automations, rooms, speakers, Android receivers, display management, cameras, people and operations. All use
Authorization headers. No redirects, automatic enrollment retries or
logging interceptors. New phone enrollments include `"reminders":true` for the
`identity` and `reminders` scopes. The server owner can separately grant
memory, automations, rooms, speakers, Android receivers, display management, cameras, people and operations.

The [dashboard Permissions page](../../havencore/docs/companion-pairing.md#dashboard-permissions)
can change grants individually or through a linked role. Existing
pairings start with individual grants. The app continues using paired
HTTPS endpoints. It never sends credentials to the dashboard management
API. Recheck access on each operation. The server can withdraw reminders,
remove a target, end an editor session or revoke the entire pairing.
Roles do not change Android permissions, the kiosk PIN or local opt-ins.

An opaque `{"type":"reminder_hint"}` triggers the same check as resuming
the phone app. With push enabled outside wall mode, `POST reminders?snapshot=true`
sends the UnifiedPush URL or null in `endpoint`. The response includes
current deliveries, including those with `posted: true`. Preserve their
existing notifications without alerting again. Withdraw absent deliveries
only after a successful read. Post new notifications locally with secret
visibility, tagged by delivery `id`. Send `DELETE reminders/{id}` after
posting. This receipt leaves the occurrence open.

An immutable action on a notification with a `task_id` queues a persisted
Android job. Only the pairing, task and delivery IDs and action are stored.
The job rechecks pairing, push and wall mode, then sends
`POST reminders/{task_id}` with `{"action":"snooze","delivery_id":"…"}`
or the same body with `"done"`. Network failures retry with system backoff.
401, 403 and 404 stop retries. A 200 reports current state. Done is final
for that task. Snooze consumes one delivery, so a late retry cannot postpone
or dismiss the replacement notification. See the server guide for expiry
and the separate dashboard access rules.

An Android Keystore AES key protects the origin, identity and credential
together with GCM in app-private storage excluded from backup. A 401
on an identity check removes the local pairing. Other check failures
keep it for manual retry. Never attach either secret to chat or push.

## Shared room display

[Display enrollment and owner grants](../../havencore/docs/companion-pairing.md#shared-display-access-hc-19)
use the same HTTPS origin checks and one-shot invitation transport as
phone pairing. Send `{"label":"Tablet","reminders":false,"display":true}`.
Require exactly `["identity","display"]`. A separate Keystore key protects
the local PIN verifier, failed attempts, display credential and ordered
favorites in a file excluded from backup. No personal credential is sent.

- `GET /api/companion/pairing/display` returns `pairing_id`, `assignment`,
  `area_id`, `room` and `entities`. A new assignment UUID invalidates the
  saved layout and outstanding commands. Only the first weather favorite
  moves into the clock. An empty selection stays empty. See
  [publication](#kiosk-publication-hc-28) for revision and layout fields.
- A one-shot `POST` to the same path carries `assignment`, `entity_id`,
  `expected_updated`, the published `revision` and one [device action](#display-controls-hc-33). The result contains
  `outcome` and a reported `entity`. Confirm only a matching ID, value,
  newer timestamp and `confirmed` outcome. Stale or missing measurements
  and read-only rows have no controls. Never replay a POST.
- Refresh on resume and every 15 seconds while foregrounded. Clear the
  room on pause, transport errors, 403 or 409. A 401 also removes the
  credential and layout. Keep the role locked. Polling can take up to one
  interval plus the request timeout to notice a change in access.

The [in-app screensaver](kiosk-design.md#display-and-screensaver) uses the
same authorized snapshots. No wake command, push payload or extra grant
is needed. Store optional wake choices with the encrypted layout. They
can be independent of the visible favorites. Reassignment resets both.

- For the selected `binary_sensor` with `kind=motion`, require an off to
  on change and a new `triggered` timestamp (HA `last_changed`). For the
  selected doorbell `automation`, require an enabled automation with a
  new `triggered` timestamp (HA `last_triggered`). A first run can use
  the previous `updated` as its baseline.
- Compare consecutive available readings for the same pairing, assignment
  revision and ID. Ignore missing, stale, future or malformed times and events
  30 seconds old or older. Keep the agent, HA and tablet clocks in sync.
  The first snapshot after a gap only establishes a baseline. An offline
  clock hides the weather and stops listening. No event unlocks settings
  or starts a conversation.

### Remote display management

All paths below are relative to `/api/companion/pairing/`. An
[owner grant](../../havencore/docs/companion-pairing.md#remote-display-management-hc-25)
adds an opaque UUID in `management` on `GET display`. Missing or null
means no management. The local switch stores that UUID with the encrypted
layout. A new grant always starts off.

- After a foreground dashboard read with a grant, the display bearer
  sends `POST display/report` with `assignment`, `grant_id`, optional
  `battery` (0–100), `charging` (charging or plugged in at full charge)
  and `reported`. A plugged-in tablet with charging paused reports
  `charging: false` and keeps Kiosk awake locally. Unknown power values
  are null. With the switch off,
  all three report values are null, clearing health and any pending
  change. Responses must match the display’s `pairing_id`, assignment
  and grant. Persist a non-null `pending` appearance only while opted
  in and the original local preferences still match.
- A personal bearer reads `GET displays`. Only its grants appear. Along
  with IDs, label and HA area ID, each row has a server-stamped
  `last_contact`, `online` (report less than 60 seconds old), power,
  `reported`, `pending` and opaque `revision`. This measures recent
  foreground sync. Android sleep, loss of network or a failed dashboard
  read can all interrupt it. Refresh every 15 seconds while viewing.
- Send one `POST displays/{pairing_id}` with `assignment`, `grant_id`,
  `revision` and `settings`. The agent checks the exact phone, target,
  assignment, grant, revision, recent contact and absence of an active
  request in one update. HTTP 202 queues the change for up to two minutes.
  A 409 requires a new read. Never retry a phone write automatically.
- The only allowed settings are `idle_minutes` (0, 1, 5, 15 or 30),
  `hills` (boolean), `day_level` and `night_level` (10–100). Zero means
  manual idle. The display can pick up an unexpired request again
  against the same baseline. A changed report clears the request and
  advances the revision. Compare the reported values with the request
  before confirming. Local edits can supersede it. A 401 clears the
  tablet pairing, while 403 or 409 sends it back to assignment checks.

### Household alerts

[Owner rules](../../havencore/docs/companion-pairing.md#household-alerts-hc-24)
belong to one display assignment. The display snapshot adds `alerts`
and `alert_camera` flags, both false by default. An automation already
in the read list can have `alert_source: true`. While alerts are enabled,
skip the slower doorbell wake check for that source, including at night.

- Use `/api/companion/pairing/display/{assignment}/alerts` with the
  display bearer. Poll by GET two seconds after the previous read
  while the room is online, resumed and opted in. Skip owner settings,
  the room request editor and quiet hours. Require matching `pairing_id`
  and `assignment`. Each of up to eight `events` contains a UUID `id`,
  `kind` (`security`, `doorbell`, `reminder`), public `message`, boolean
  `camera`, `triggered_at` and `expires_at`. The event carries no camera
  address, automation ID, personal record or credential.
- Check both trigger and current time against the local night schedule.
  Drop future, expired or malformed events. Schedule expiry independently
  of network traffic. The maximum lifetime is 45 seconds from trigger.
  Sort by security, doorbell, reminder, then newest first. The next
  read replaces the entire list. Failure hides it and retries after
  five seconds. A 401, 403 or 409 also requests a dashboard refresh.
- A separate PIN setting and a tap enable `GET {id}/frame` relative
  to the feed. Refresh two seconds after a successful image. Each
  request has a four-second timeout. Use the bounded JPEG decoder
  (8 MiB, sampled to 2048 pixels on the long side). Keep frames only
  in memory. Drop the preview on failure, interruption, lost access,
  pause or expiry. A new event or return requires a fresh tap.
- Dismiss locally first, then `POST {id}/dismiss`. Repeated requests
  cannot dismiss a newer occurrence. The server records the trigger
  time per rule. A lost receipt suppresses the event in this process
  until expiry, so it could return after process death. No personal
  inbox action, push delivery or speech request is involved.

### Kiosk voice

Kiosk reuses the existing speech routes on the display’s exact HTTPS
origin. These are ordinary agent services, so keep the gateway private.
Send no display bearer or personal settings to either endpoint. Disable
redirects and connection retries. The authenticated display feed supplies
all room data and remains the sole route for device changes.

- After an opted-in activation, capture at most ten seconds of mono 16 kHz
  WAV. POST speech to `/api/stt/transcribe` with multipart `file`,
  `language=en` and `response_format=json`. Drop silence locally. Remove
  the temporary WAV after the attempt, including cancellation. A later
  capture clears leftovers from a process crash.
- If `GET /display` advertises `voice_chat: true`, send every transcript
  to [`POST /api/companion/pairing/display/conversation`](../../havencore/docs/api-reference.md#kiosk-conversations) with the display
  bearer, no editor token and no retries. Send `assignment`, `revision`,
  `selection` (up to 64 non-camera IDs), `question` (up to 1,000 characters),
  `history` (last six question and answer pairs) and `online` (local
  owner opt-in for public queries). Keep history only in the active panel.
  Never use personal chat, saved messages or a session ID. Only agents
  without the flag use the original local room resolver. On a failed
  conversation request, show the error. Never replay it through another
  resolver or a personal chat session.
- Verify `pairing_id`, `assignment` and `revision` on the reply.
  Expect either plain `answer` text (up to 480 characters) or a list of
  proposed `commands` and a `together` flag. Rebuild each command using
  current readings, allowed actions, area and timestamp. Discard the
  proposal if any check fails. A tap sends the ordinary
  [display commands](#published-kiosk-requests-hc-34). Never interpret
  answer text as an action. See the [server contract](../../havencore/docs/companion-pairing.md#ask-selene-conversations).
- POST the spoken answer or local review prompt to `/api/tts/speak/stream`.
  Check WAV sequence, byte limit and final sentence count. With the
  optional avatar, associate each sentence with its matching cues before
  queuing it and shift cues by `offset_ms` for the playback clock.
  Missing cues leave the mouth closed. Stop on error without rerouting.
- Losing the display, changing assignment or leaving the foreground
  cancels the turn. The display poll interval above still applies.
  The screensaver’s local wake-only choice never authorizes a recording.

## Paired cameras and people

Use only the [paired HTTPS endpoints](../../havencore/docs/companion-pairing.md#camera-and-people-access-hc-16)
under `/api/companion/pairing`. The ordinary dashboard and phone camera
upload paths have separate access rules. No LAN fallback or image URLs.
The [dashboard overview](../../havencore/docs/api-reference.md#dashboard-camera-overview)
and its per-camera still settings are dashboard-only. Enabling a still
there never adds a paired camera or permits a kiosk stream.

- `camera_read` lists granted HA entities via `GET cameras`. A tap calls
  `GET cameras/{entity}/snapshot`. Show time since receipt. The source
  does not guarantee capture time. Refresh discards the old photo first.
- `people_read` grants household-wide history. Use `GET detections` with
  camera, state and limit. Full history includes activity without a usable
  face. `unknowns=true&limit=100` requests open reviews with a current photo.
  Load `GET detections/{id}/snapshot` only in detail. A 410 means the photo
  is unavailable. `GET people` returns photo counts and the last named
  sighting, including confirmations. `GET people/{id}` adds notes and photo
  metadata. Fetch a reference via `GET people/{id}/images/{image_id}`.
- CAM-01b adds `outcome` (`identified`, `unknown`, `no_face`, `uncertain`),
  `quality_reason`, `snapshot_available` and `review_eligible` to each event.
  The outcome describes capture. Use the current person and review state
  for later confirmations. A missing label alone cannot establish a new
  visitor. CAM-01c keeps older responses readable in Face events. The legacy
  zero-quality, null-confidence signature with no person can indicate
  no usable face. Missing eligibility never enables Identify or Ignore.
- Needs review counts only open (`auto` or `pending`), unlinked `unknown`
  events with both `review_eligible` and `snapshot_available` true. Face events
  counts this subset within its filtered page. Skip explicitly unavailable
  images. A failed photo load removes the event from the local review count
  until retry or refresh. A queue action also requires a decoded
  subject crop from the versioned preview.
- `people_review` enables the page's `can_review` flag. CAM-03d uses
  [versioned review](#versioned-detection-review) for changes. The previous
  `POST detections/{id}/review` route accepts reject or confirm. Legacy
  confirm may train immediately and remains available for older clients.
- CAM-03a rescan controls stay on the trusted dashboard. A rescan can
  confirm an open event while the phone is displaying it. Refresh after
  a 409. Neither people grant authorizes a maintenance job.

`VisitorSession` belongs to one resumed screen. Check the keyguard,
active pairing, wall setting and origin before requests. Request
`FLAG_SECURE`, cancel reads and clear the session on pause, and close the
view two minutes after a list loads. Decode JPEGs up to 8 MiB in memory,
sampling large frames down to a 2048-pixel long edge. No file export,
persistent cache, saved identity selection or automatic review retry.

### Guided enrollment

CAM-09b uses `GET` and `POST people/{id}/gallery/v1` under
`/api/companion/pairing` on a personal phone. See the [server contract](../../havencore/docs/api-reference.md#guided-enrollment).
Pairing and identity scopes stay unchanged.

- People read returns `person_id`, `images`, source counts in `cameras`,
  `coverage`, `missing`, `can_review`, `suggestions` and `capture_cameras`.
  Match the open profile and reference IDs. The seven coverage keys are
  `front`, `left`, `right`, `day`, `ir`, `outdoor` and `hat`. Missing
  photos and suggestions do not count.
- Review unlocks suggestions. Use the selected detection ID for a
  [fresh v2 preview](#versioned-detection-review). Match the person,
  name, revision and review state. Require a decoded crop and
  `add_reference`. POST `action: skip` with `detection_id` and
  `expected_revision` to drop only the suggestion. With consent, POST
  `action: approve` with `detection_id` and a nested v2 `command` to
  add that one face. Check the full v2 receipt including a new reference ID.
- Guided capture also requires `people_enroll` and the chosen HA snapshot
  grant. Only these exact camera entities appear in `capture_cameras`.
  With permission, POST `action: capture` with a fresh `sample_id` UUID,
  `camera` and boolean `hat`. Check the echoed `action`, `person_id`,
  sample and camera. Decode `crop_jpeg` up to 512 px. Display the source,
  selected face and `conditions`. Keep the opaque 64-hex `proof` in memory
  through `ttl_seconds` (at most 60).
- Repeat the sample ID and camera with `action: discard` or, only after
  separate consent to store the full image, `action: save_reference`
  and the proof. Check the echoed fields and new `reference_id`.
  Expiry, backgrounding or dismissal clears local state. The service
  expires pending samples even when discard cannot reach it. Refresh
  after a conflict or uncertain write. No automatic retries.

### Grouped face review

CAM-08d uses the [face service contract](../../havencore/docs/services/face-recognition/README.md#grouped-reviews)
through `/api/companion/pairing` on personal phones. Keep the same
foreground, lock, origin, no-store and grant checks as single reviews.

- `GET detections?limit=100&unknowns=true&grouped=true` requires
  `people_read`. The timeline includes `cameras`, `can_review` and
  one open event per subject. Each adds `group_revision`, `revision`,
  `appearances` and optional `thumb_jpeg` (base64, maximum 128 pixels
  per side). Limit JSON to 8 MiB. Omit filters in grouped mode.
- Only with `people_review`, `GET detections/{id}/related/v1?group_revision=…`
  returns `token` and one to eight `items` with ID, camera, timestamp,
  state, revision, evidence ID and crop. Verify the first against the
  open event and check every crop. Retain in memory for this view only.
  Tokens expire after two minutes and are bound to the phone and event.
- `POST detections/{id}/related/v1` takes `{token, items:[{id, command}]}`
  with one [v2 command](#versioned-detection-review) per included event.
  Use a distinct request UUID per event. Apply one existing label or
  dismiss, then check the ordered receipt array. Undo with the same
  token, each receipt revision and request ID as `undo_request_id`.
  No new profiles, training or automatic retries. After a conflict
  or lost reply check Face events. Individual undo remains available there.
- `POST detections/cleanup/v1` also requires `people_review`. Send
  `scope` of `rejected` or `all_unknowns` and optional `camera`.
  Verify scope and camera and show `events`, `ignored`, `no_face` and
  `snapshots` totals. Only dashboard administration can delete.

### Versioned detection review

The phone follows the [server contract](../../havencore/docs/services/face-recognition/README.md#versioned-detection-review).
Both requests require the
existing `people_review` grant and the paired HTTPS client. Never send
credentials to the dashboard or fall back from a label to legacy confirm.

- `GET detections/{id}/review/v2` returns `id`, `revision`, `review_state`,
  `person_id`, `person_name`, `embedding_contributed`, allowed `actions`,
  `crop_jpeg` (base64, up to 512 pixels per side), opaque `evidence_id`
  and optional `undo`. Display the decoded crop before acting. An undo-only
  response can have null evidence and crop.
- `POST detections/{id}/review/v2` takes a new UUID `request_id`, integer
  `expected_revision` and one `action`. Send the preview's `evidence_id` for
  `label`, `correct`, `dismiss` or `add_reference`. Label and correct take
  exactly one existing `person_id` or new `name`. Dismiss takes neither.
  Only add_reference trains and requires the current `person_id`.
  For `undo` send `undo_request_id` from `undo.request_id` instead of the
  evidence or target. Preview `undo.action`, previous `review_state`,
  `person_id` and `person_name` before confirmation. Undo never retrains.
- Check `id`, `request_id`, `action`, next `revision`, `review_state`,
  `person_id`, `person_name`, `embedding_contributed`, `reference_id`,
  `removed` (withdrawn reference count) and `undo_request_id`. Refresh on
  409, 410 and uncertain results. Only the identical request from the
  same phone can recover a current receipt. Never automatically resubmit.
  Clear private state on grant loss, exit or interruption.

The current app sends a one-shot POST on confirmation. An uncertain or
stale result clears the form and requires a list refresh. The app keeps
no request for replay. Reopen a named event in Face events to correct it or
add a reference. Ignored events can check for undo. Read-only phones
cannot request the crop. A missing v2 route leaves history readable.

## Removed camera features

The paired visit history, camera rules, camera setup and camera alert
routes were removed from the server and this app on 2026-12-24, with the
shadow camera service that fed them. That covers `visits/*`,
`camera-rules*`, `camera-setup*`, `camera-alerts*` and
`display/{assignment}/camera-alerts*` under `/api/companion/pairing`.
Playback returned on 2026-12-25 as [paired camera events](#paired-camera-events).
The `camera_hint` push type returned on 2026-12-26 with a new meaning, for
[paired camera notifications](#paired-camera-notifications). The old
rules and alert screens are not rebuilt. [Household alerts](#household-alerts) and
[current snapshots](#paired-cameras-and-people) are unchanged.

## Paired camera events

Read-only. Six `GET` routes under `/api/companion/pairing/camera-events`
on the paired HTTPS origin, with the pairing's bearer credential. The
server's [reference](../../havencore/docs/api-reference.md#paired-camera-events)
has every field and status. `EventApi` is the only client.

| Request | Use |
|---|---|
| `GET camera-events?camera=&level=&quiet=&before=&limit=` | One page, newest first. `next` is the `before` of the next page |
| `GET camera-events/{event}` | The event view: verdict, video size and subjects |
| `GET camera-events/{event}/thumb.jpg?kind=subject&size=&v=` | List picture, asked for as a row scrolls into view. Without the query it is the first picture as saved |
| `GET camera-events/{event}/video.mp4` | The clip, read in byte ranges by the player |
| `GET camera-events/{event}/faces/{name}.jpg` | One saved face picture of a subject |
| `GET camera-events/{event}/overlay` | What to draw over the clip: boxes, paths and zone shapes |

- **Grant.** The owner picks cameras per phone under **Camera events**
  on the dashboard Permissions page. `GET /me` does not list it, so the
  app asks for the list and reads 403 `event_access_required` as "not
  granted". The list's `cameras` are the cameras this phone has. They
  fill the camera filter.
- **Ids.** An event id is `YYYYMMDD-HHMMSS-<camera>`. The app checks
  ids, camera ids and face names against fixed patterns before they go
  into a path, and drops a page whose rows are outside its `cameras`.
  The app builds every URL itself. No reply carries a URL.
- **Filters.** The app sends `camera`, `level` (`concern`, `notable`,
  `none`, `unknown`) and `quiet`. It sends `quiet=false` unless
  **Nothing moving** is on. The server also takes `kind`. The app does
  not use it yet. An unknown parameter gets 422.
- **Errors.** `detail` is one of `event_access_required`, `not_found`,
  `storage_unavailable`, `camera_unavailable`, `camera_error` and
  `range_not_satisfiable`. Any other text is ignored. 401 means the
  pairing is gone. 403 clears the screen. 503 `storage_unavailable`
  means the recordings share is away and differs from 503
  `camera_unavailable`. An HTML reply means a server without these
  routes. A list row with `available: false` asks for no picture.
- **Pictures.** A row with `thumbs` asks for
  `thumb.jpg?kind=subject&size=1&v=<thumbs.v>`, and for `size=2` on a
  screen of two or more pixels per dp. That is a 16:9 crop around the
  subject that matters, 320 or 640 pixels wide. With `thumbs.shows:
  "wide"` the same address answers with the whole view, which the row
  crops to its 16:9 slot. `thumbs.label` words the picture for TalkBack.
  A row without `thumbs` asks for `thumb.jpg` alone, the first picture
  as saved. So does a row whose small picture was answered with 400,
  404 or 422, the answers of a server that does not take the
  parameters. No other refusal is asked again. A `v` that is not 8 to 32 hex
  characters never goes into an address. The row is then treated as
  having no `thumbs`.
- **Picture cache.** Answers are `private, no-store`, the requests say
  `no-store` and the client has no HTTP cache. The list keeps at most
  40 decoded pictures in memory, each under its event id and
  `thumbs.v`. A refreshed list with another `v` drops the old picture
  and asks again. All of them go when the screen pauses, which locking
  the phone does, on a 401 or 403, when the pairing is removed, when
  the filter changes and after two minutes without use. Nothing is
  written to disk.
- **Clip.** `has_video: false` means no clip was kept and the app never
  asks for one. Otherwise Media3 reads through `EventClip`, one ranged
  request per open (`Range: bytes=N-`), with the credential added by the
  paired client. Media3 sees only a placeholder name. A 200 with the
  whole clip is accepted and skipped to the position. 416 exactly at the
  end is an empty read. The server ends a transfer when access is
  withdrawn. The reopen then gets 403 and the player closes.
- **Clock.** A subject's `start_ms` and `end_ms` are on the clip's
  clock. **Show from** seeks there. Overlay times are on the same
  clock, so the player's position needs no offset.
- **Overlay.** Asked for once per opened event with a clip, beside the
  clip and never before it. The clip does not wait for it. `subjects`
  match the report's subjects by `id`. A subject the report does not
  list is not drawn. `order` picks one of eight colours for a moving
  subject. Still and ignored subjects are grey. A moving subject has
  `pieces` of points `[t, x0, y0, x1, y1]`, with `t` in clip
  milliseconds and the box as shares of the picture from 0 to 1. The
  app draws a straight line between two points of a piece, keeps the
  last box of a piece for 400 ms, and draws no box between pieces. A
  piece with `gap: "joined"` gets a dotted bridge from the piece
  before. `gap: "lapse"` continues the solid path. A still subject has
  one `box` for `start_ms` to `end_ms`. Points that are malformed, out
  of order or outside 0 to 1 are skipped or clamped. `zones.areas` and
  `zones.lines` are drawn only when `zones.state` is `current`. The app
  accepts gzip and refuses a reply over 512 kB.
- **Overlay fallbacks.** The clip plays in every case. `state:
  "too_large"` shows "Too much moved in this event to draw its boxes
  and paths". `zones.state: "changed"` shows that the zones were
  redrawn after the event. A 404 without one of the fixed `detail`
  codes, or an HTML reply, means a server from before this route and
  shows an update note. Any other failure shows "Boxes and paths could
  not be loaded". Retrying the clip asks again. 401 and 403 clear the
  screen like any other read.
- **Privacy.** Nothing is cached or written to disk. Pictures, the
  report and the player are dropped on pause, lock, revocation, a
  withdrawn camera and after two minutes without use while not playing.
  The window is secure. Wall-display mode and an origin other than the
  paired one load nothing.
- **Not in the contract.** No writes and no live frame. The overlay
  carries no detector scores, track ids, join evidence or area ids.

## Paired camera notifications

A personal phone can be told when a recorded event is judged notable or
a concern. The server decides who is told and when. It is **off by
default on the server**, and each phone needs the owner's **Camera
notifications** permission. Until both are on, every route below
answers 403 `notify_access_required`, which the app shows as the normal
state. The server side is described in the server repository's
`docs/api-reference.md` (camera notifications).

- **Routes.** All under `/api/companion/pairing`, HTTPS, the device
  bearer, `Cache-Control: no-store`, no redirects.
  - `POST camera-notifications` with `{"endpoint": "<url>"}` or
    `{"endpoint": null}` registers or withdraws where hints go. It
    answers `{"notifications": [...], "push": true|false}`: what this
    phone has not seen and may still show, newest first. `push` is
    false when the address is not on the server's push origin or was
    withdrawn.
  - `GET camera-notifications?limit=50` lists the last seven days for
    the history. `GET camera-notifications/{id}` returns one.
  - `POST camera-notifications/seen` with `{"ids": [...]}` is the only
    write. Nothing else about an event can be changed from a
    notification.
- **Fields the app reads.** `id`, `kind` (`first`, `escalation` or
  `test`), `visit`, `event`, `camera`, `camera_name`, `started_at`,
  `level`, `previous_level`, `sentence`, `more`, `thumb`, `created_at`,
  `expires_at` and `seen_at`. A row without a valid `id`, `created_at`
  or `expires_at`, or with an unknown kind or level, is dropped and the
  rest are used. `thumb` is used only when it is the paired
  `camera-events/{event}/thumb.jpg?kind=subject&size=1&v=<version>`
  address of the row's own event. Any other address is ignored, so a
  picture never comes from another host.
- **Hint.** `{"type":"camera_hint","id":"<uuid>"}` arrives through
  UnifiedPush like a [reminder hint](#optional-phone-pairing). The app
  trusts none of it: it asks `GET camera-notifications/{id}` with the
  paired credential. A hint with another type, without a lowercase UUID
  or for an id already handled does nothing. A 404 for the hinted id
  runs the catch-up instead.
- **Registration and catch-up.** The app posts its endpoint when the
  app starts, when it comes to the foreground, when a network returns,
  and whenever the pairing, the UnifiedPush endpoint, the alerts switch
  or this phone's camera-notification switch changes. The endpoint is
  the same one reminders use. It is `null` while alerts are off or
  UnifiedPush is not set up, so the server sends no hint and the answer
  still brings what was missed. Turning this phone's switch off, and
  **Forget** on this phone, post `null` before anything is cleared.
- **One notification per visit.** The Android tag is a hash of the
  pairing id and `visit`, with one fixed id. An `escalation` replaces
  the posted notification of its visit and alerts once more. Sound and
  vibration happen at most once per visit and level: a later row alerts
  only if its level is above the highest this phone already alerted for
  on that visit. When a catch-up brings several, only the gravest and
  then newest makes a sound. A row past `expires_at` is never posted
  and stays in the history. `more` above zero adds "and N more events
  since".
- **Android.** Channel `havencore_camera_concern` (high importance) or
  `havencore_camera_notable` (default importance, also used for tests,
  which are titled "Test"). The title is the camera's name and the
  level in words, the text is `sentence`, the time is `started_at`, and
  the picture is the row's `thumb` fetched over the paired route, or
  none. Visibility is private with the public text "Camera event at
  home" unless the phone's lock-screen switch is on. The notification
  is local only and is not bridged to a watch.
- **Tap, swipe and seen.** A tap opens Camera events at `event` after
  the usual unlock. If the event answers 403, 404 or 410 the list
  opens with "That event is no longer available". Opening, swiping
  away, opening its row in the history and **Mark all as seen** queue
  the id on disk and post it to `seen`, together with the earlier ids
  of the same visit that the notification replaced. A failed post is retried by a
  persisted job that waits for a network, and at the next catch-up.
- **Refusals.** 401 cancels every camera notification and clears the
  ledger. 403 cancels every camera notification. 404, 405, 501 or an
  HTML reply on registration means a server from before these routes.
  After any of these, hints are ignored until the app is next opened or
  comes to the foreground, when it asks once more. 422, 502, 503, a timeout and
  unreadable JSON change nothing and are tried again at the next
  catch-up. After each successful registration any posted camera
  notification that the answer no longer lists is cancelled. That
  covers a deleted event, a withdrawn camera and an expired row.
- **What stays on the phone.** One file in the no-backup directory,
  `camera-notices.v1`: the pairing id and, per notification id, its
  created and expiry times, the visit hash, the level as a number and
  whether it alerted, plus the ids of seen marks not yet sent. No
  sentence, camera, event id or picture is written to disk or to the
  log. Those live in memory and in the posted notification. The file
  and all posted camera notifications are cleared on revocation, on
  **Forget** and when another pairing replaces this one.
  Wall-display mode registers nothing, posts nothing and cancels what
  is posted.
- **Not in the contract.** The phone cannot choose levels, cameras or
  quiet hours, cannot snooze and cannot ask for a test. Those are on
  the dashboard under Cameras, Settings, Notifications.

## Paired routines

[Owner grants and request contract](../../havencore/docs/companion-pairing.md#automation-access-hc-15)
apply under `/api/companion/pairing`. On a matching paired phone, Home
uses `GET automations` for all routine summaries and `GET memory/count`
for suggestions. Never retry a failed grant on the LAN routes. The
Routines screens and sheets hide on pause and request screen protection.
Wall displays skip Home.

- `automation_read` allows the agenda, pending list, engine status,
  event counts, filtered `GET automations/runs` and detail. Activity
  refreshes every 15 seconds while visible. `GET reminders` uses the
  original recipient scope and leaves push registration untouched.
- `automation_manage` enables the returned item actions and a new
  private reminder for this recipient. Preview with `POST automations/forecast`.
  Send the reviewed UTC time, original revision and action once via
  `POST automations/change`. Pause and resume require `automation_admin`
  and the current engine revision.
- `POST automations/runs/{id}/review` returns a fresh trace. A pending
  run can include a single-use proof for an `automation_decide` phone.
  Measure remaining lifetime against server time, capped at 90 seconds.
  Drop proof on pause. Recheck on return. Only after explicit confirmation
  send `approved` and `proof` to `POST automations/runs/{id}/decide`.
  A decline-only review includes a blocking reason. Never send a browser
  Origin or extract tokens from notification links.

No automatic retries or redirects. Validate action, target and outcome.
When the reply is missing or mismatched, refresh state. Never restore a
confirmation from saved instance state. A 409 also requires fresh review.

## Paired memory

See [owner grants and the request contract](../../havencore/docs/companion-pairing.md#memory-access-hc-14).
The server must match the pairing’s HTTPS origin. `GET memory/count`
returns only a count for Home. The app fetches entries inside Memory
with `POST memory`, supplies a specific entry and revision to
`POST memory/sources` and sends a single confirmed change to
`POST memory/change`. Query text stays in the body. The client
rejects redirects, unexpected layers and mismatched receipts. Reads
are cancelable. A refresh after a lost write always reads.

Only unpaired HTTP clients use the legacy suggestion feed. Denied or
revoked access on the paired route never retries through the dashboard.
Wall mode skips both. Memory hides on pause and reloads on resume.
A review survives rotation only when the entry revision and grant still
match. Leave Memory to discard private drafts. Search terms, source
text and confirmations stay out of saved instance state.

## Rooms and controls

[Owner grants and agent contract](../../havencore/docs/companion-pairing.md#room-access-hc-12)
apply only to the private phone flow. The configured server must match the
stored HTTPS origin. Both `GET` and `POST /api/companion/pairing/home` use
the dedicated pairing client. The legacy summary never receives a credential.

GET requires `home_read`. Group the single snapshot by `area_id` and filter
locally by type, name, room or entity ID. A missing registry sets
`areas_available` false. Keep this separate from unassigned entities.
Favorites use pairing and entity IDs. No room inventory is stored on disk.

POST needs an explicit grant for the exact entity. Echo `updated` in
`expected_updated`. Check `controllable`, `power_control`, `dimmable`
and `speed_control` before enabling actions. Only set an explicit on or off
state. Optional `brightness_pct` (light) or `percentage` (fan) requires on.
The agent checks the live device before dispatch, then reads it back.
Android requires `confirmed`, matching ID, state and requested level, and
a newer update time. A mismatch shows the actual report. A failed request
pauses writes until a new snapshot arrives. A 401 or 403 clears the
inventory from view. Never follow a redirect or automatically retry a write.

## Android receivers

Use the [receiver grants](../../havencore/docs/companion-pairing.md#android-receivers-and-room-requests-hc-21)
and the existing origin-bound pairing client. All paths below are relative
to `/api/companion/pairing/receivers`. Sender and receiver use their own
bearer credentials. Nothing here consumes a push, chat or reminder ID.

- **Discovery.** GET the base path for the sender’s allowed destinations.
  Match UUIDs. Show offline, busy and quiet separately. Only available
  rows have a revision and volume ceiling. No automatic selection.
- **Send.** Re-read and compare every selection before the single POST
  to `/{play_id}` with a fresh UUID, matching repeated `target` and
  `revision` parameters, `volume` and explicit `household=true`. Send the
  reviewed binary clip with its audio MIME type, subject to the HC-13
  formats and 24 MiB limit. One to eight distinct receivers must all
  qualify. Display every recipient and limit. The lowest ceiling wins.
- **Receive.** While opted in and resumed, POST `/receive` with a fresh
  foreground session UUID, display assignment if applicable, local limit,
  quiet state, current play ID, phase and actual clip level. Poll every
  two seconds when idle and every 750 ms during playback. A six-second
  lapse invalidates availability. The server checks both grants and the
  exact live session. It never reroutes to a new session or another player.
- **Start.** A fetch instruction permits one POST to
  `/{play_id}/fetch?session=…` on the selected device. Prepare the bytes
  in memory. Report ready and require a fresh play instruction before
  starting. Never replay a download. Unclaimed audio expires after 12
  seconds. A session lasts at most ten minutes per clip. Agent restart
  discards pending work. Local quiet hours, loss of focus or authorization,
  network failure and leaving the foreground stop playback.
- **Check and stop.** GET `/{play_id}` for per-device reports. POST
  `/{play_id}/stop` once to cancel pending fetches and request stop for
  each active receiver. A receiver acknowledges stop on its next poll.
  A missing report leaves playback unconfirmed. Reopen controls to check
  status without resending. A playing report measures the app’s gain,
  independent of Android media volume or audibility.

**Room requests** use the paired phone inventory’s optional `source_area`
or a display’s assigned area. An explicit area name or ID takes priority.
Show matches and require one exact tap for a change. No match in the
requested area leaves all devices alone. Phone light requests add
`expected_area` and, for implicit local requests, `local_room=true` to the
existing home command. The agent checks current HA membership and any
inferred source room before dispatch. Legacy displays use assignment-bound
HC-19 commands. See [published requests](#published-kiosk-requests-hc-34)
for cross-room kiosk behavior. Keep personal chat outside this flow.

## Speaker output

See [owner setup and playback semantics](../../havencore/docs/companion-pairing.md#speaker-playback-hc-13).
The dedicated pairing client uses `/api/companion/pairing/speakers` on the
configured HTTPS origin with a separate `speakers` grant. A room snapshot,
chat name or push ID cannot authorize playback. The phone never sends
a player URL, an HA token, the original filename or a free-form player
name. Legacy `/tts/announce` does not provide these checks.

- GET lists `entity_id`, `name`, integer `volume` and opaque UUID
  `revision`. Missing volume or revision blocks playback. An optional
  `wake_revision` with a null play revision offers a separate standby
  action on supported Google Cast speakers. Older clients keep these
  rows disabled. Loading, refreshing and selecting a row are read-only.
- **Wake speaker** sends an empty POST `/wake` with `entity_id` and
  `revision` set to the wake UUID. The receiver may chime. The agent
  waits for a fresh idle or on report with verified volume and mute
  state. Android requires the same entity and name, a valid volume and
  a new play revision before showing the volume slider. A failed wake
  offers a read-only refresh. The clip stays local throughout wake.
- After **Send and play**, Android rereads the list and matches the
  entire entry before uploading. A server or pairing change or wall
  mode blocks access.
- POST `/{play_id}` sends one raw audio body up to 24 MiB with query
  parameters `entity_id`, `revision` and `volume` (1–100). This uploads
  the completed file, including for streamed speech. The owner-selected
  HA speaker downloads from a separate short-lived, address-bound URL.
- GET `/{play_id}` checks status. POST `/{play_id}/stop` has an empty body.
  Compare the response’s `entity_id` and `play_id` with the selected target
  and phone-generated UUID. Require matching volume for `queued` and
  `playing`. Only `cancelled` or `stopped` confirms stop. A lost response,
  wrong ID, mismatched level or unknown outcome cannot confirm playback.
- No write follows redirects or retries. The saved receipt can
  resume status checks after recreation. The clip, picker and send action
  are never restored for automatic delivery. Status checks pause when
  leaving the audio screens and Create. The local preview, chat, assist,
  reminders and wall display never inherit a room destination.

## WS `/ws/chat`

### Discriminator field

The agent dispatches inbound frames on `data.get("type") == "session"`
(see `chat.py` near line 268). Our `HavenJson` config sets
`encodeDefaults = false`, which means a Kotlin default-valued field is
omitted from the encoded JSON. Without `@EncodeDefault` on
`SessionFrame.type`, the discriminator silently disappears and the agent
treats the frame as a no-op (no session bind). All `SessionFrame`s must
serialize `"type":"session"`.

### Event type strings are lowercase

The orchestrator emits `"thinking"`, `"tool_call"`, `"tool_result"`,
`"reasoning"`, `"metric"`, `"done"`, `"error"`, `"summary_reset"`,
`"session"`, `"device_action"`, `"avatar_state"`. Not the
upper-snake-case constants (`THINKING`, etc.) used inside the
orchestrator code. Match the lowercase wire form on `@SerialName`.

### No `RESPONSE_CHUNK`

An earlier draft of the protocol listed `RESPONSE_CHUNK` as part of the
event taxonomy. The agent does not emit it. The full assistant text
arrives in a single `done.content` field. A "Thinking…" spinner covers
the latency until `done` lands. Do not write a streaming text renderer
expecting chunks.

### `session_id` is honored only on the first frame

Re-binding to a different session mid-stream is silently ignored
(`chat.py` near line 268: "session_id is honored only on the first
frame"). The reconnect supervisor caches the last-seen `session_id` so a
non-clean reconnect can re-bind the same conversation; an explicit
session change requires opening a new WS.

### `idle_timeout` and `device_name` apply on first frame _and_ mid-stream

Unlike `session_id`, these two fields update the orchestrator each time
they appear. We send them on the opening frame only. The sentinel
`idle_timeout: -1` means "never auto-summarize while idle" — without it,
the agent's idle sweep will summarize and reset a phone session after
the configured window.

### Client → server message frame is `{"message":"..."}`

Plain envelope, no type field. The agent's main path treats anything
without `"type":"session"` as a user message (`chat.py` near line 273:
`user_message = data.get("message", "")`).

### `device_action` event

The agent can ask the device to perform a native action (set an alarm,
take a photo, etc.). The orchestrator emits a `device_action` event in
addition to the normal `tool_call` / `tool_result` pair when the LLM
invokes a device-targeted tool — the pair stays as the server-side
breadcrumb, the new event is what the device acts on.

```json
{
  "type": "device_action",
  "action": "set_alarm",
  "args": { "hour": 7, "minute": 0, "label": "Standup" },
  "id": "<tool_call_id>",
  "device_id": "<device name from session>"
}
```

- `action` is the tool name (matches the corresponding `tool_call.tool`).
- `id` ties the event back to the `tool_call.id` so the UI can
  correlate the action card with the tool-call card. For camera
  variants this field is **load-bearing**: it is the key the agent uses
  to correlate the eventual `/api/companion/upload` POST back to the
  in-flight tool-call future. May be null only for fire-and-forget
  intents like `set_alarm`.
- `device_id` carries the session's editable device name. The agent
  sends the event on the socket running the turn. This field gives
  neither proof of identity nor a way to reach a different device.
  Push registration uses a separate UUID.

Wired actions and their `args` shapes:

- `set_alarm` — required `hour` (0–23) and `minute` (0–59); optional
  `label` (string) and `days_of_week` (list of 1=Sun … 7=Sat for
  repeating alarms). Fire-and-forget native intent.
- `take_photo` — optional `reason` (string, short user-facing
  rationale supplied by the LLM, e.g. "to identify the plant"); the
  reason surfaces in the chat card. Triggers the camera-capture flow
  below.
- `identify_object_in_photo` — optional `hint` (string narrowing the
  identification, e.g. "plant", "bird"); same camera-capture flow as
  `take_photo`, the agent does the vision chaining after the upload
  lands.
- `read_text_from_image` — no `args`. Camera-capture flow; the agent
  OCRs the JPEG.
- `who_is_in_view` — no `args`. Camera-capture flow; the agent runs
  face recognition against its enrolled gallery.

```json
{
  "type": "device_action",
  "action": "take_photo",
  "args": { "reason": "to identify the plant" },
  "id": "<tool_call_id>",
  "device_id": "<device name from session>"
}
```

The companion app's `parseChatFrame` lists `device_action` in
`knownEventTypes`; an old client receiving an unknown action name
(future `set_timer`, etc.) renders an inert "(unsupported)" card and
keeps going. Older clients without `device_action` support ignore the
event entirely via the existing `ParsedFrame.Unknown` path.

Permissions: `set_alarm` requires `<uses-permission
android:name="com.android.alarm.permission.SET_ALARM"/>` (a normal
permission, granted at install) to fire the intent silently with
`EXTRA_SKIP_UI=true`. The four camera variants require the runtime
`CAMERA` permission, granted on first use.

### Camera-capture flow

For `set_alarm`, the MCP result precedes the `device_action` event.
Android reports intent dispatch locally. The server receives no
acknowledgement from the Clock app. The four camera tools use a
different sequence.

1. The LLM calls a camera tool. The agent orchestrator emits
   `device_action` with the tool call ID, then waits for a matching
   upload in the agent process. The standalone MCP server cannot
   complete this flow.
2. The companion's `DeviceActionDispatcher` matches the variant via
   `DeviceAction.fromEvent`, checks the master camera toggle plus the
   per-tool toggle in Settings, then launches `CaptureActivity` (a
   transparent `ComponentActivity`) with the `tool_call_id` as an
   extra. The activity invokes the device camera via
   `ActivityResultContracts.TakePicture()` against a `FileProvider`
   URI under the app's `cacheDir`.
3. On capture success the activity writes the JPEG to
   `cacheDir/photos/<tool_call_id>.jpg` and routes back to the
   dispatcher via a `tool_call_id`-keyed callback registry. Cancel /
   failure routes through the same callback.
4. The dispatcher POSTs the bytes to `/api/companion/upload` with
   `tool_call_id` (and the optional `device_id`). The agent stashes
   the file, mints an `image_url`, and resolves the future. The MCP
   tool's response then propagates back to the LLM exactly as if it
   had been an ordinary tool result. The dispatcher deletes the cache
   file regardless of upload outcome.

The dispatcher returns a `DeviceActionResult` to the chat reducer at
each stage so the chat card can surface progress: `Disabled` (master
or per-tool toggle off, capture never fired), `Cancelled` (user backed
out of the camera), `Failed(reason)` (camera launch error or upload
failure), `Uploaded` (server acknowledged, future resolved). The
intermediate `InProgress` / `Uploading` states exist for UI animation
hooks.

### `avatar_state` event

The agent drives the Live2D avatar's facial expression with an
`avatar_state` event. The orchestrator emits it at most once per turn,
immediately before `done`, when the assistant's final reply carried an
inline `<<EXPRESSION:...>>` sentinel (the agent parses the sentinel out
and strips it from the reply text server-side — it is never spoken).

```json
{
  "type": "avatar_state",
  "expression": "happy"
}
```

`expression` is one of a fixed enum — `neutral`, `happy`, `sad`,
`surprised`, `thinking`, `concerned`, `playful`. The agent already
collapses an unrecognized value to `neutral`, and `ChatEvent.AvatarState`
defaults the field to `neutral` if it is absent.

`VoiceTurnRunner` is the consumer: it routes the event to
`AvatarController.setExpression`, which latches the value and overrides
the phase-derived expression for the rest of the overlay session, so the
face the model picked carries through the Speaking phase. The chat screen
and the slim assist overlay have no Live2D rig, so they accept the event
(it is a known type, not `ParsedFrame.Unknown`) and ignore it. The frame
is independent of the viseme mouth channel — visemes drive Mao's vowel
params, `avatar_state` drives the `.exp3.json` expression.

### `summary_reset` is out-of-band

The agent's session pool delivers `summary_reset` events between or even
during turns via a per-session notification channel
(`session_pool.py:343`). The reducer must not assume reset events
correlate with the active turn — append a `SummaryResetMarker` to the
turn list and keep going.

## REST

### Home and Today on phones

`TodayApi` queues up to five concurrent Today reads first. The remaining five
sources refresh independently so a slow Home Assistant or model probe
does not block the agenda. The table covers LAN requests. Paired phones use the [protected routes](#paired-routines) above.

| GET path | Response fields used |
|---|---|
| `/api/autonomy/status` | Engine state, time zone, hourly and deferred runs, MQTT connection |
| `/api/autonomy/items` | `items` with `enabled` and a non-null `next_fire_at` for the upcoming list |
| `/api/autonomy/runs/awaiting` | `runs` awaiting confirmation, including decisions older than the recent window |
| `/api/autonomy/runs?limit=20` | `runs` with status, timestamps, summary and optional `action_audit` |
| `/api/memory/l4/proposals` | Unpaired HTTP only. `proposals` with text, proposed time and rationale |
| `/api/conversations?limit=5&offset=0` | Latest saved rows, deduplicated by session ID for resume |
| `/api/status` | Agent session counts, database, vLLM probe and MCP states. Display only known failure categories |
| `/api/tools` | Search names and descriptions in `tools_by_server`. Show top-level parameter names and required flags only |
| `/api/ha/entities/summary` | `domains` with `active` and `total` entity counts |
| `/api/autonomy/events/summary` | Only `runs_last_24h_by_source`. Ignore webhook and topic details |

An unavailable endpoint maps to a missing section. Only a successful
response can establish an empty list. Match runs by ID. When concurrent
reads disagree, a settled run takes precedence over a pending copy.
Use `decision_deadline` when provided. For older runs with a matching
`agenda_item_id`, estimate the deadline from
`triggered_at` and `config.confirmation_timeout_sec` (default 300 seconds),
as in the agent's timeout sweep. The run status comes from the agent.
Suppress the estimate on stale data.

If all five Today reads fail, only reuse the last Today snapshot in memory
for the same server and mark it stale. Other sources retain their own last
good timestamp. Wall displays skip Home and continue to read History.
Legacy approvals stay in the dashboard. No memory statistics, consolidation
history, metrics, device controls or private media are fetched by Home.
See [Auth and transport](#auth-and-transport).

### Operations reports

System health reads the configured, connected, disconnected, reconnecting
and failed MCP lists and per-server counts from `GET /api/status`. A live
connection takes precedence over an old failure. The vLLM probe can report
`reason` of `timeout`, `connection`, `rejected` or `probe_failed`. Unknown
or missing codes use a generic label. Never display `error` or failure map
values. The four studio health requests run independently on this page.
An image service can be online without HTTPS job support.

The following GETs under `/api/companion/pairing/operations` require the
[owner grant](../../havencore/docs/companion-pairing.md#operations-access-hc-17)
`operations_read`. Do not request them in the Home refresh or fall back
to `/api/metrics`, `/api/system/llm-provider` or `/ws/logs`.

- `provider` returns the running provider, model and nullable `since`.
  The saved provider can differ from the live one after a fallback.
- `metrics` returns `summary`, `tools` and `turns`. A null section means
  its query failed. An empty list is a successful read. Summary covers
  seven rolling days. `per_day` contains 14 consecutive database dates
  ending today. Preserve dates as written. Only turn timestamps convert
  to local time. A null cache rate means no read or write tokens. A zero
  rate means that there were writes but no reads.
- Tools rank the ten most called over seven days. Group the latest 50
  turns by device label locally. Unnamed turns share a separate group.
  A label can repeat across devices. It confers no authority. Never
  request session IDs, messages, arguments, results or logs for this view.

A 401 rejects the pairing, 403 denies the grant, 404 can indicate an
older agent or proxy and 503 indicates an unavailable report. Discard
private results on refresh, pause, exit or expiry after two minutes.
Keep the window secure and data out of saved state and disk caches.

### `POST /api/conversations/{session_id}/resume`

Returns OpenAI-format `messages` (list of `{role, content, tool_calls?,
tool_call_id?}` objects). Tool-using assistant turns split into
`role:"assistant"` (with `tool_calls` array) plus one `role:"tool"` per
result. The `arguments` field on each tool_call is a JSON-encoded
**string**, not a nested object — `ResumeMapper.parseArgs` parses it.

OkHttp rejects a null body on POST, and the agent ignores the body — so
send `"".toRequestBody("application/json".toMediaType())`.

### `GET /api/conversations`

One row per **flush**, not per logical session. Each summary reset
creates a new flush row. We list flushes as-is and trust the user's
session_id tap to resume the right one.

### No manual `/summarize` endpoint

`summary_reset` triggers internally on idle-timeout sweep
(`session_pool.py:340`) or context-size threshold
(`orchestrator.py:241`). There is no `POST .../summarize`. Test the
renderer organically or by spoofing a frame.

## STT / TTS

### Create and speech capabilities

The owner phone checks `GET /api/stt/health` and `GET /api/tts/health`
independently. The HC-10 agent adds `fallback` and `capabilities` to
`GET /api/tts/voices`. A fallback catalogue is synthetic and cannot
enable generation. Use `voices[].id` and the effective `default`.
The capability object contains `provider`, `speed`, `streaming`,
`cloning` and `preview_formats`. The studio intersects those formats
with `formats` and its playable set (WAV, FLAC and Ogg Opus). Missing
capabilities give buffered WAV without optional controls. Cloning,
voice deletion and household defaults remain administrative operations.

Only studio requests set `force_voice: true` with a selected voice.
Chatterbox streams omit format and speed. Require ordered PCM16 WAV
chunks and a matching final sentence count before exposing the joined
file. Save and share use the actual response MIME type. The studio
does not redirect or automatically retry uploads and generation.

### `POST /api/stt/transcribe`

Multipart upload, field name `file`, optional `language` and
`response_format` form fields. Proxies the bytes to the upstream
Whisper service; accepts WAV, MP3, M4A (AAC-in-MP4), FLAC, OGG, and
WebM/Opus. Read `text` from JSON. Language is optional in the response.
The studio sends `language=auto` when blank. Omitting the field uses
the server's configured language. Only an explicit Transcribe tap
uploads the reviewed clip. The chat and assist flows retain their
existing automatic submission behavior.

**Whisper hallucinates on silent / very short clips.** A recording with
no real speech does not produce empty `text` — it produces a confident
fake string drawn from common YouTube subtitle credits ("Thank you",
"Thanks for watching", "Subtitles by ..."). The empty-text response is
rarer than the hallucinated one. Client-side gating lives in
`MicRecorder.State.Stopped.hasSpeech()` (duration ≥ `MIN_DURATION_MS`
**and** peak amplitude ≥ `MIN_PEAK_AMPLITUDE` from `getMaxAmplitude()`
polling); both `ChatViewModel.transcribeAndSend` and the assist path
call it before invoking `SttApi.transcribe`. Re-calibrate
`MIN_PEAK_AMPLITUDE` against ambient noise if quiet speech is being
false-gated.

### `POST /api/tts/speak/stream`

Chat, assist, the avatar and [Kiosk](#kiosk-voice) use this path.
`TtsStreamApi` decodes
newline-delimited JSON events. Handle `start`, base64 WAV `audio`,
optional `visemes`, and `done` or `error`. Viseme timestamps are
chunk-local. Apply `offset_ms` for playback. The agent can return a
single chunk with Kokoro or multiple chunks with Chatterbox.

### `POST /api/tts/speak`

JSON body `{ text, voice?, format?, speed?, model? }`. The buffered
`TtsApi` client defaults to `voice="Olivia"`, `format="mp3"` and
`speed=1.0`. Both endpoints honor the agent's runtime voice override.
Returns the audio blob with the **upstream's** Content-Type — libsndfile
may silently downgrade an unsupported requested format (e.g. mp3) to
WAV, so the response header is the source of truth, not the requested
`format`. Empty/whitespace text rejected with 400.

### Image jobs

Use an HTTPS origin trusted by Android. Forward `/api/comfy/health`,
`/api/comfy/enhance` and `/api/comfy/jobs` including subpaths through a proxy that overwrites
`X-Forwarded-Proto` with the incoming scheme. Configure Uvicorn to trust
only that proxy, as for [phone pairing](../../havencore/docs/companion-pairing.md#https-prerequisite).
The default HTTP setup cannot enable this flow. Disable body and bearer
logging. Keep the agent, dashboard and direct ComfyUI port on a trusted
network. Job creation still trusts that network. ComfyUI keeps its own
history and outputs. The agent’s access expiry does not purge those.

1. Require `GET /api/comfy/health` to report healthy and
   `job_grants: true`. Without HTTPS job grants only editing is available.
   The optional `aspect_ratios` list supplies the picker with objects like
   `{"ratio":"4:3","width":1152,"height":864}`. The [shared sizes](../../havencore/docs/services/text-to-image/README.md#aspect-ratios)
   are 1:1, 4:3, 3:4, 3:2, 2:3, 16:9 and 9:16. Omit `aspect_ratio`
   for the square default, including on older agents. If a restored ratio
   is unavailable, require a fresh choice before submitting.
   When `enhance: true`, the optional `POST /api/comfy/enhance` takes
   `prompt` (1–4,000 characters) and optional `aspect_ratio`. Send no bearer
   or generation settings. The response contains only an editable `prompt`.
   Accepting or discarding it never queues an image. On error or cancellation
   keep the original. An unknown ratio returns 422 on either POST.
2. `POST /api/comfy/jobs` takes a required `prompt` and optional
   `aspect_ratio`, `seed` and `steps` (1–100). The agent uses the same Qwen-Image 2.1
   workflow as chat and the dashboard, with a random seed and 25 steps
   by default. The server still accepts `negative_prompt` from older
   apps but it has no effect. A 202 returns `job_id`, `status` pending and a
   single-job `access_token`. The phone encrypts the token with an
   Android Keystore key and binds it to origin and job ID. This grant
   is independent of device pairing. Never replay a submission.
3. Send that token only as a bearer on the same HTTPS origin.
   `GET /api/comfy/jobs/{job_id}` reports pending, done or error and
   `elapsed_ms`. Resume checks by ID. A 401, 403 or 404 ends tracking.
   The agent holds at most 32 jobs in one process for up to one hour.
   Restart and eviction invalidate grants. Authorized
   `DELETE /api/comfy/jobs/{job_id}` revokes access to the agent copy.
   Stop checking on the phone just forgets the job. Neither operation
   interrupts the worker.
4. For done jobs require each returned URL to match
   `GET /api/comfy/jobs/{job_id}/outputs/{index}` in array order.
   The agent keeps these files outside its public static mount.
   Android accepts up to 12 PNGs, each up to 24 MiB, 8 MP and 4096 px
   per edge. It re-encodes decoded pixels for local save and share.
   No redirects, static /outputs fallback, or arbitrary URL fetches.

### `POST /api/vision/ask`

An Android share starts in `ShareActivity`. After preview and explicit
confirmation, `VisionApi` sends multipart `file` (a resized JPEG) and
`prompt` to the configured server. Read the JSON `response` field as
editable text. No tool ID or chat session is required. A one-use ID
lets the main activity retrieve a reviewed draft in memory. Opening a
draft does not send the chat message.

Create checks `GET /api/vision/health` independently. The camera and
document picker reuse the share target’s still decoder. Only the bounded,
metadata-free JPEG preview goes into the request. For MP4 or WebM, play
and upload the same local copy, up to 24 MiB, including all tracks and
metadata. Disable Analyze until preview preparation succeeds. Each upload
and retry requires its own tap. Model, latency and usage counts are
optional. Cancel stops waiting and cannot recall an upload already sent.

### `POST /api/companion/upload`

Multipart upload (`MultipartBody.FORM`) used by all four camera
device-action variants to deliver the captured JPEG back to the agent.

Form fields:

- `tool_call_id` (string, required) — the same id the agent supplied
  in the `device_action` event's `id` field. Keys the upload to the
  awaiting tool-call future on the agent.
- `device_id` (string, optional) — the user's `device_name` setting,
  included only when non-blank.
- `file` (required) — the JPEG bytes (MIME `image/jpeg`).

Response:

```json
{ "ok": true, "image_url": "...", "expires_at": 1735689600.0 }
```

The companion's `CompanionUploadAck` exposes `imageUrl` and
`expiresAt`. The client uses 60 s call/read/write timeouts to absorb
the multipart upload plus the server-side handoff to the future.

## Push

### Registration

`POST /api/push/register` with snake-case JSON:

```json
{
  "device_id": "<uuid>",
  "device_label": "Matt's S24",
  "endpoint": "https://ntfy.example.com/UPxxxxxxxxxxxx",
  "platform": "android"
}
```

Idempotent upsert on `device_id`. The companion app generates the
UUIDv4 once on first push-enable and persists it in DataStore
(`push_device_id`) — a fresh ID requires the user to clear app data or
toggle push off/on through a future explicit reset path. `device_label`
is the existing `device_name` setting.

`DELETE /api/push/register/{device_id}` — 200 on success, 404 treated
as success client-side. Best-effort on disable; if the LAN is down,
the agent row goes stale and the agent's pruner cleans it up
eventually (out of scope for this app — handled in the agent repo).

### Push payload envelope

UnifiedPush distributors deliver a single byte buffer (≤ 4096 bytes)
containing the agent's JSON envelope. The companion app decodes with
`ignoreUnknownKeys = true` so additive agent changes don't require an
app release.

```json
{
  "v": 1,
  "type": "autonomy_brief" | "anomaly" | "reminder" | "act_confirm" | "ad_hoc",
  "title": "Selene",
  "body": "<= 3000 chars",
  "session_id": "<uuid>" | null,
  "severity": "none" | "info" | "warn" | "alert"
}
```

- `v` is the schema version; the receiver tolerates unknown fields but
  may drop unknown `v` values.
- `type` is a surface category for future per-channel splitting; v1
  routes everything through the single `havencore_autonomy` channel.
- `severity` maps to `NotificationCompat` priority/vibration:
  `alert`/`warn` → HIGH + vibration; `none`/`info` → DEFAULT. Respects
  system DND (no bypass in v1).
- `body` over 3000 chars is truncated agent-side to leave room inside
  the 4 KB UnifiedPush envelope cap.
- `session_id` is opaque; the app does not validate before using it as
  a deep-link parameter (the chat screen's cold-resume path 404s
  gracefully if the session is gone).
- Two types carry no content and never become a notification by
  themselves. `reminder_hint` runs the paired reminder check and
  `camera_hint` with an `id` runs the
  [camera notification pickup](#paired-camera-notifications). A
  `camera_hint` without a valid id, and any other type with neither a
  title nor a body, is ignored.

### Tap-through

Notifications carry a `PendingIntent` (`FLAG_IMMUTABLE` +
`FLAG_UPDATE_CURRENT`) targeting `MainActivity` with
`Intent.FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP` and
`session_id` as a string extra (`PushNotifier.EXTRA_SESSION_ID =
"session_id"`). The PendingIntent's request code is
`sessionId.hashCode()` so concurrent pushes for distinct sessions
don't collapse.

`MainActivity` reads the extra in both `onCreate` (cold-launch) and
`onNewIntent` (warm), feeding it into a `MutableStateFlow<String?>`.
`HavenNav` opens History below `chat?sessionId=<sid>` and clears the
flow. Back returns to History. Wall displays and fullscreen wake windows
consume the link without opening the thread. Switching between personal
and wall navigation drops the old back stack.

A push without `session_id` foregrounds the app to whatever route was
last shown (no nav change).

### Distributor agnosticism

The companion app calls `UnifiedPush.register(ctx, INSTANCE_DEFAULT)`
and `UnifiedPush.unregister(ctx, INSTANCE_DEFAULT)` — the connector
library handles distributor selection (the user's saved choice via
`UnifiedPush.saveDistributor`). The endpoint URL the distributor
returns via `onNewEndpoint` is self-contained — the agent stores it
verbatim and POSTs payloads to it. There is no `NTFY_BASE_URL` env var
on the agent and no ntfy URL field in the companion app; the user
configures their server URL inside the ntfy app.

`MessagingReceiver` callbacks run on the binder thread; `onMessage`
posts the notification synchronously (no network), and the lifecycle
callbacks (`onNewEndpoint` / `onRegistrationFailed` / `onUnregistered`)
use `goAsync()` + `Dispatchers.IO` to stay inside the broadcast's
~10-second window while round-tripping to the agent.

## Auth and transport

The agent uses an HTTP origin allowlist and a WebSocket origin guard
(`selene_agent/utils/origins.py`). Native clients can connect without an
Origin header. The app assumes a trusted network and
`network_security_config.xml` permits cleartext to any host. There is
no general per-device authentication for legacy chat and dashboard
calls. Use trusted HTTPS for [phone pairing](#optional-phone-pairing),
[display pairing](#shared-room-display) and [image jobs](#image-jobs).
Never attach a pairing credential to a legacy or image job request.

Individual endpoints can require additional proof. For example,
`POST /api/autonomy/runs/{run_id}/confirm` requires a confirmation token
from native clients. Neither the awaiting list nor run details return
the token. Treat the notification link as sensitive.

## Kiosk editor (HC-27)

HC-38 uses the paired display HTTPS bearer under `/api/companion/pairing`.
After local PIN unlock, **Choose devices** sends `POST /display/editor`
with an empty body. Never transmit the PIN or a PIN-derived value.
The agent trusts the paired display to enforce local unlock. A new session
replaces any existing one and clears staged cameras. Keep the returned
`editor` and ISO `expires_at` in memory. Send `X-Display-Editor` with
`/display/catalog` and JSON `{}` or `{"search":"lamp"}` (120 characters
maximum). Search ignores case. The response includes an `areas` ID-to-name
map and an `entities` array. Key by entity_id, group by nullable device_id,
and display name, device_name, area_name, device_class and unit when present.
A null area_id means unassigned. Check available and [actions](#display-controls-hc-33)
(empty for read-only). These describe capabilities only.

Clear the session, catalog and staged cameras on lock, expiry or denial.
Never log the credentials. The grant is bound to the pairing ID and
origin. On exit or pause, discard late replies and send a best-effort
`DELETE /display/editor` with the display bearer and `X-Display-Editor`.
A 204 closes only the matching session. After submission release the
session when the write and readback finish. If cleanup is interrupted,
the agent expires the session after 15 minutes. Reopening the list
while unlocked needs no prompt. Older clients can still supply their
one-use `X-Setup-Code` header. A failed legacy exchange never opens a session.

The [Android picker](kiosk-design.md#owner-editor) fetches the complete
catalog once per session. Search, room and type filters run locally.
Bulk selection adds exact, currently eligible IDs with empty actions.
The client rejects the entire addition if it would exceed 64 tiles.
Each supported action has its own control choice. The catalog contains
no live values.

## Kiosk publication (HC-28)

Use the paired display bearer over HTTPS under /api/companion/pairing.
POST /display/dashboard takes assignment (UUID or null before assignment),
area_id (existing routing area or the initial HA area), revision (zero
before publication) and dashboard in the [version 1 format](../../havencore/docs/companion-pairing.md#dashboard-storage-hc-26).
Send X-Display-Editor for first publication and any entity or action
change. Presentation edits with identical access need only the tablet
bearer. Success returns pairing_id, assignment, revision and dashboard.
On 409 reload and check editor authority. Never replay a stale draft.

GET /display retains the room envelope and adds revision and dashboard.
Zero and null mean legacy. A published empty tiles list stays empty.
Entities follow tile order across rooms. Live rows can include area_id,
area_name, device_name and device_class. Missing or excluded targets
show unavailable. Keep labels and precision separate from raw values.
POST /display requires the current revision alongside assignment and
expected_updated after publication. Omission means legacy revision zero.

### Android migration (HC-29)

The paired client accepts older feeds without either new field. It
checks the pairing and assignment, validates tile order against the live
rows and rejects controls outside the document. The encrypted store
remembers the latest revision per active assignment. A lower revision
cannot restore legacy access, even after process death.

Unlocking prepares an in-memory draft. Only a deliberate publication
sends it. A layout-only edit can omit the editor grant when the entity
and action map stays identical. After a write, including a lost reply,
read the feed again. Confirm only a matching assignment (or initial
assignment), area, next revision and document. Discard a conflicted draft
and never resend the POST. See [recovery and wake choices](kiosk-design.md#dashboard-migration).

HC-31 keeps the attempted document in the unlocked editor while checking
the outcome. It drops the editor grant and catalog on submission. After
a failed read, retry only the GET. If the pairing, origin, assignment
and revision are unchanged, the owner can review a failed draft and
authorize a new save. A conflict or changed assignment loads a fresh
draft. Closing the editor clears the attempted document. After verified
success, **Save** returns to unlocked Owner settings with a new draft.
**Save and lock** returns to the shared dashboard.

## Display controls (HC-33)

For a published tile, save any subset of its catalog `actions` without
duplicates. Adding or removing grants needs a fresh editor session.
The locked feed and adjustment response include only actions currently
usable on the exact ID. They may be a subset of the saved list.
`controllable` means the live list is nonempty. Older responses with
only the boolean can authorize just light power or thermostat target.
Reject a live action outside the document, including on readback.

For kiosk lights and fans the agent uses the state Home Assistant
reports even when HA sets `assumed_state`. Treat these tiles like any
other light or fan. A matching readback confirms HA's state. Physical
feedback may be unavailable. Unknown and unavailable entries still
cannot be added.

| Action field on `POST /display` | Domain | Value |
|---|---|---|
| `power` | light, fan, switch | Explicit boolean. Fan support depends on direction. |
| `brightness` | light | Integer percent from 1 to 100 for dimmable lights |
| `speed` | fan | Integer percent for one supported step |
| `target` | climate | One reported step within the single target range |

Send exactly one field alongside `assignment`, `revision`, `entity_id`
and `expected_updated`. Legacy assignments keep just light power and
thermostat target. A level change requires an already-on device with
a known level. Read `brightness` or `speed` as a percentage. For
`speed_count` from 2 through 100, use integer division of step number
times 100 by count, starting at step one. A three-speed fan accepts
33, 66 and 100. Never send zero to turn a device off.

An unsupported combination or step returns 422. Missing grants and
groups return 403. Changed capabilities or timestamps return `changed`
without dispatch. On a 409 reload the revision. After dispatch the
agent reads the exact device again. Android checks the reported value,
newer timestamp and `confirmed` outcome, including an on state for levels.
Discard the picker on changed rows, backgrounding or loss of access.
Recover an uncertain write with GET only. See the
[agent checks](../../havencore/docs/companion-pairing.md#display-controls-hc-33).

## Published kiosk requests (HC-34)

Resolve typed input locally against the current paired `GET /display`
document and readings. [Kiosk voice](#kiosk-voice) uses the same
selection for conversation. Neither path gets camera or editor access.

Each confirmed change uses the [same action contract](#display-controls-hc-33)
with an extra `expected_area` string. Send the reviewed HA area ID,
or the empty string for unassigned. The server checks membership before
dispatch and after readback. A mismatch returns 409. Omitting the field
retains ordinary touch behavior. Update the agent first. An older strict
parser may reject the new field. Never retry without the guard.

An explicit bulk power request produces a fixed list of
eligible IDs. Send one POST at a time against the reviewed assignment,
revision and individual timestamps. Stop at the first changed, denied,
failed or unconfirmed result. Earlier changes may stand. Discard
choices and follow-ups on a new revision, assignment or lost access.
After conflict, reload with GET only. See the [agent contract](../../havencore/docs/companion-pairing.md#published-kiosk-requests-hc-34).

## Live kiosk cameras (HC-35)

This is the [agent contract](../../havencore/docs/companion-pairing.md#live-kiosk-cameras-hc-35)
for the [HC-36 Android player](kiosk-design.md#live-camera-tiles). All paths here are relative to
`/api/companion/pairing`. Require the paired HTTPS origin and display
bearer on every request. Phone snapshots, event frames, the appearance
manager and ordinary dashboard access grant no live view.

### Selecting one camera

1. With the [editor header](#kiosk-editor-hc-27), send
   `POST /display/catalog` with `{"cameras_only":true}` and optional
   `search`. Keep this list out of bulk selection. Require an exact
   `camera.*` ID, `available`, `camera_mode` of `stream` and
   `actions:["stream"]`. A reported stream still needs an HLS check.
   Label `snapshot_only` and `unavailable` explicitly. Never poll snapshots.
2. After individual owner confirmation, send `POST /display/cameras/select`
   with the same editor header and `{"entity_id":"camera.gate","revision":0}`.
   Use the current revision, zero before first publication. Success echoes
   the selection after a capability check. This opens no player. Repeat
   only for each new camera the owner chose.
3. Save through [dashboard publication](#kiosk-publication-hc-28). Each
   camera tile needs `actions:["stream"]`, at least two rows and at least
   two columns where possible. Omit a tile to revoke it. An editor is
   required for additions and removals. Closing or replacing the session
   or publishing successfully clears staging. On conflict, reload and
   confirm new choices again. Retained cameras can be resized without
   reselecting them.

The locked feed carries `camera_mode` on each camera row. The live
control list stays empty and `controllable` stays false. The saved
`stream` permission is used only by the player. Keep cameras out of
`POST /display`, typed and spoken requests, model inputs and recording.

### Camera consent across dashboard revisions

HC-37 adds an optional integer `stream_since_revision` to each camera
row in `GET /display`. It is the earliest revision from which the agent
can verify continuous selection on this assignment. The agent updates
it atomically with publication. It is absent from editor input, catalog
entries and playback requests. It grants no access by itself.

Keep an existing local opt-in only for the same pairing, assignment and
published camera ID. Compare the field to the last revision saved **on
the tablet** before updating that revision. For example, a tablet that
last saw revision 3 and reconnects at 5 can keep a view selected since
1. A camera selected since 5 needs a new local opt-in. A missing source
can still carry this field but cannot play while unavailable.

If the field is present, require a value from 1 through the previous
local revision to retain consent. If an older agent omits it, retain
only on an unchanged revision or a single advance. A larger gap could
hide a removal and reselection. Persist the resulting switches before
starting playback. Continue rejecting older dashboards.

### Playing a visible tile

After local opt-in on the locked display, send `POST /display/streams`
with the exact `assignment` UUID, integer `revision`, `entity_id` and
`local_opt_in:true`. The tablet owns the consent check. Validate the
returned `stream_id` UUID and UTC `expires_at`. Discard replies for a
changed or hidden tile. Sessions last at most five minutes. Opening the
same camera on the same tablet replaces its previous session.

Start muted at `GET /display/streams/{stream_id}/master.m3u8`. Resolve
only relative filenames in the same directory. Apply the same bearer to
every playlist, initialization file, segment and key. Disable redirects,
logging and disk caching. The server supports single-rendition fMP4 HLS
with whole segments, AVC or HEVC video and optional AAC-LC (`mp4a.40.2`)
in the same fragments. The initialization file must match the advertised
tracks. Audio-only feeds and separate audio renditions are rejected.
The player never receives an HA URL or credential.

The published stream grant covers both tracks. Muting controls local
output. Audio bytes still arrive with the video. Each player starts at
zero volume with audio selection disabled, including on retry and renewal.
Enable sound for one live view only after a local tap and an Android
audio focus grant. Release focus on mute or stop. Focus loss mutes
without automatic resume. Expansion keeps the same player. Never
persist the unmuted state or route camera audio to Selene or a room
receiver. Suspend hands-free detection while the camera is audible and
mute it before a [touch-activated voice request](#kiosk-voice).

Stop playback and clear frames immediately on pause, removal, owner
entry, screensaver, backgrounding, changed assignment or revision, lost
consent, expiry or access failure. Send `DELETE /display/streams/{stream_id}`
to release the session (204). Local cleanup must work offline. Before
reopening, verify the tile is still visible, authorized and opted in.

On 401 or 403 clear access. On 409 reload the dashboard. A missing
resource (404) or ended session (410) invalidates the player. A 422 with
`detail` of `snapshot_only` or `unsupported` means no compatible live view.
Show a stalled or unavailable state on upstream failure (502 or 503).
Never retry through the event, phone or unpaired routes.

Android stores consent per camera in the encrypted display settings.
The player sends no local settings to the phone. Media3 sees a virtual
directory with an in-memory data source. Only the master filename and
the agent’s 32-character lowercase hexadecimal resource names with
`.m3u8`, `.mp4`, `.m4s` or `.key` extensions can reach the paired
transport. A fresh visible session checks the assignment, revision
and consent again, including after expiry. A late successful opening
receives a stop request even if the tile has already closed.
