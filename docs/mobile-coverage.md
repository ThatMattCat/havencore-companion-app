# Dashboard coverage on Android

Updated 2026-12-26 after the dashboard's People pages gained filters, selection and bulk actions, which the phone does not have,
and after camera notifications were added to the dashboard and the phone.
The 23 dashboard pages cover 137 action groups. The phone comparison
covers 127 groups with 82 native, 15 partial and 30 open. There are 10 dashboard-only groups.
Count the 6 Android extras and 10 companion settings separately. Each row describes an action group, which
can include several controls.

See the [screen review](mobile-design.md) and [remaining work](#remaining-work).
Offline prototypes do not count toward native coverage.

- [Home, Chat and History](#navigation-and-daily-use)
- [Speech, transcription, image generation and vision](#create)
- [Devices, memory and routines](#home-assistant-and-household-activity)
- [Cameras, profiles and detections](#cameras-and-people)
- [System and metrics](#operations)
- [Android settings](#companion-settings-and-entry-paths)

See [shared room displays](kiosk-design.md) for the tablet editor, controls,
live cameras and device trials. Phone management of a tablet's appearance
and [Android audio receivers](wire-protocol.md#android-receivers) have
separate grants.

The CAM-10d paired camera alert routes for phones and rooms were removed
on 2026-12-24.

## How to read the map

- **Web** identifies administration reserved for the trusted dashboard.
- **Yes** means the action exists in `app/src/main`. **Part** names what is still
  missing. **Open** needs a native implementation, even when a web link, chat
  tool or low-level HTTP client already exists. **Extra** marks mobile work outside the current dashboard.
- Paths are relative to `/api` except `/ws` and `/outputs`. **Depends** names
  the provider or integration required beyond the agent itself. **Gap** marks
  missing server behavior. Availability and native status are independent.
- **Local** stays on this phone. **LAN** uses the existing trusted-network
  contract (Internet permission, no runtime grant). **Read**, **Change** and
  **Admin** describe the access the phone should require for sensitive data,
  mutations and household-wide operations. These are design requirements.
  Today's general dashboard routes do **not** enforce those paired roles.
  Require a server grant for the specific resource and operation over HTTPS
  before enabling them. Keep equivalent routes and media under the same policy.
  Reserve private content for an unlocked personal device.
- **Proof** needs fresh approval authority for that run. **Recipient** means
  the paired HTTPS phone with `reminders` scope. `identity` alone cannot
  authorize either action. Never substitute an Origin header, device name,
  notification text or registration ID. Keep MCP credentials server-side.
- **Mic** adds Android `RECORD_AUDIO` on explicit use. **Pick** needs a single
  user-granted content URI and review before upload. **Export** needs a chosen
  document destination or temporary share grant. Neither needs broad storage
  access. **Camera** means phone capture with permission. Viewing a remote
  camera requires server access only. **Notify** adds `POST_NOTIFICATIONS`
  on Android 13+ for alerts, separate from the underlying account permission.

For every protected operation test denial, revocation and shared-display
exclusion. For every write test cancellation and a timeout after dispatch.
Reconcile before retrying an uncertain result. A local tap is never a receipt.

## Navigation and daily use

### `/` · Home · HC-08

The five phone tabs and searchable More list cover the dashboard destinations.
People opens the parent directory for individual profiles. Browser shortcuts
are marked explicitly and do not count toward the native actions below.
Wall displays retain History. See the [HC-08 renders](mobile-design.md#home-dashboard).

The web dashboard now offers page search, a compact sidebar, a phone menu,
and shortcuts to the matching History save and device type. Its composer
opens Chat when empty and sends a typed message on submission. The web
activity chart uses the same daily counts as the Metrics page.
These are new ways to reach existing action groups. The phone keeps its
own navigation and paired Metrics access.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Switch sections → bottom bar or More | Local routing | Local | Find all 18 shared pages or their parent flows, Back restores the prior scroll and query |
| Yes | Check agent, model, database and connected/failed MCP servers → System health | `GET /status` | LAN | Show a failed server and last good refresh independently of chat |
| Yes | Open quick chat → Chat | `WS /ws/chat` | LAN | From Today open a fresh turn without sending text |
| Yes | See total and per-server tools → Tools | `GET /tools` | LAN | Counts match groups, empty differs from failed |
| Yes | Recent five → History → resume | `GET /conversations?limit=5&offset=0` | LAN | Resume the selected session from the latest five saves |
| Yes | Inspect layer counts, proposal count, L4 budget and latest consolidation → Memory | `GET /companion/pairing/memory/count`, `POST /companion/pairing/memory` | Read | Home fetches only the count. Open Memory for stats and Activity for the latest review |
| Yes | Engine, agenda and reactive counts → Routines | `GET /autonomy/status`, `GET /autonomy/items`, `GET /autonomy/events/summary` | LAN | Show trigger totals independently of the agenda, omit bindings and topic names |
| Yes | Active/total entities by domain → Devices | `GET /ha/entities/summary` · Depends on HA | LAN | Unavailable HA never reads as zero active lights |
| Extra | Pin or unpin a frequent action (implemented) | Local per device and server | Local | Reorder or remove without firing the action, clear on server change |

### `/chat` · Chat · HC-09

See the [Android screen review](mobile-design.md#existing-android-screens)
for Chat, History, Settings, sharing and the wall display. The coverage
table tracks each dashboard action separately.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Type, send, see session and connection, retry → composer | `WS /ws/chat` session then message | LAN | First frame binds the session, reconnect retains unsent text without duplicating the turn |
| Yes | Inspect thinking, errors, tools, reasoning and timing → turn details | `WS /ws/chat` events | LAN | Expand paired call/result by ID, handle missing metrics and failed tools |
| Part | Read formatted replies, follow links and expand summary resets → transcript | `WS /ws/chat` done and summary_reset | LAN | Android shows plain text and inline summaries. Add safe links and expandable reset text |
| Yes | Start new session → History, New chat | New `WS /ws/chat` | LAN | Old messages remain in History, first frame omits previous session ID |
| Open | Clear visible messages → chat menu | Local only | Local | Next turn uses the same session, no delete request |
| Yes | Start/stop recording, transcribe and send → mic | `POST /stt/transcribe` then `WS /ws/chat` · Depends on STT | LAN + Mic | Denial leaves keyboard usable, silence sends nothing |
| Yes | Toggle persistent auto-speak, interrupt playback → voice control | `POST /tts/speak/stream` · Depends on TTS | LAN | Speak new replies once, handle single and multi-chunk output, never replay history |

### `/history` · Chat → History · HC-09

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Part | List by timestamp, device and message count, previous/next → history rows | `GET /conversations?limit=50&offset=0` | LAN | Web pages by 20. Android loads the first 50. Page past 50 including two saved rows of the same session |
| Open | Select saved row, switch summary/raw view, expand reasoning → transcript detail | `GET /conversations/{session_id}?id={flush}` | Read | Use the exact saved row, hide unavailable summary toggle, keep raw content off shared screens |
| Yes | Resume → Chat | `POST /conversations/{session_id}/resume`, `WS /ws/chat` | LAN | Bind returned session and render hydrated messages, handle a missing session |
| Open | Confirm deletion of one saved row → row menu | `DELETE /conversations/{session_id}?id={flush}` | Change | A mismatched pair returns 404, other saves survive |
| Open | Confirm delete all → history settings | `DELETE /conversations` | Admin | Explain that live sessions can save again, cancel sends nothing, refresh count |

## Create

### `/playgrounds` · Create · HC-10–11

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Check each service, enter a playground and return → Create chooser | `GET /stt/health`, `GET /tts/health`, `GET /vision/health`, `GET /comfy/health` · Depends on each service | LAN | Check each independently. Image generation also needs HTTPS job grants |

### `/playgrounds/stt` · Create → Transcribe audio · HC-10

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Choose file, set language or auto, transcribe → import | `POST /stt/transcribe` multipart file, language, response_format · Depends on STT | LAN + Pick | Cancel sends nothing. Retry preserves language and clip |
| Yes | Record, show timer, stop, replay and transcribe → recorder | Same `POST /stt/transcribe` · Depends on STT | LAN + Mic | Reuse chat capture, release mic on interruption, support replay without sending chat |
| Yes | Inspect transcript, elapsed time and errors → result editor | Response text and local timer | Local | Keep file and recording results separate, edit into an unsent draft |

### `/playgrounds/tts` · Create → Speech studio · HC-10 and HC-13

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Browse voices, aliases, bundled/user labels, formats and default → voice picker | `GET /tts/voices` · Depends on TTS | LAN | Check health separately, reject fallback and read capability flags. Legacy agents get buffered WAV |
| Yes | Edit script, choose voice, buffered mode, format and speed, generate → preview | `POST /tts/speak` with force_voice for testing · Depends on engine | LAN | Selected voice bypasses global default only here. Honor actual response MIME even on format fallback |
| Yes | Play, pause, scrub, inspect latency, download → player and Save | Returned audio bytes, local player | Local + Export | Seeking keeps time in sync. Save correct extension and allow cancelled export |
| Yes | Choose streaming mode, listen, inspect first-audio latency, chunk count and duration, stop → live preview | `POST /tts/speak/stream` NDJSON · Depends on engine | LAN | Chatterbox streams sentences. Stop cancels the queue. Kokoro uses buffered generation |
| Open | Set and clear household voice override → voice management | `POST /tts/voices/default` with ID or null | Admin | Confirm global impact, reload effective default and override separately |
| Open | Name and upload a reference clip → add voice | `POST /tts/voices/upload` multipart name/file · Depends on Chatterbox | Admin + Pick | Review consent and WAV/FLAC/OGG file, disable on Kokoro (501), reload after success |
| Open | Delete a user voice → voice menu | `DELETE /tts/voices/{name}` · Depends on Chatterbox | Admin | Bundled voices protected, deleting active override restores engine default |
| Part | Select speaker or enter name, text, voice and volume → Output | Android uses `GET /companion/pairing/speakers` and `GET /tts/voices`. Web uses `GET /tts/players` | Read | Choose an exact HA speaker and verify current volume. Music Assistant-only players and free-form targets remain outside Android |
| Part | Speak to device → confirm destination | Android sends reviewed audio to `POST /companion/pairing/speakers/{play_id}`. Web uses `POST /tts/announce` | Change | Verify the playback ID and volume. The native path requires direct HA playback. Music Assistant announcement ducking and resume remain web only |
| Extra | Share preview, route generated or imported audio, check volume and stop → Output | Implemented with [paired HTTPS playback](wire-protocol.md#speaker-output), status and stop | Export or Change | Phone stays default. Stop reaches only the selected clip. Loss of routing never redirects audio |

### `/playgrounds/comfy` · Create → Generate image · HC-11

The web dashboard uses `POST /comfy/generate`, `GET /comfy/status/{job_id}`
and static `GET /outputs/{filename}`. Android uses [HTTPS job grants](wire-protocol.md#image-jobs)
for the results of its own submissions. Browsing general server media
still needs authorized reads.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Enhance and review → editable suggestion | `GET /comfy/health`, `POST /comfy/enhance` | HTTPS | Preserve the original on failure or discard. Accept, undo and retry without submitting an image |
| Yes | Edit prompt, pick aspect ratio, set seed and steps → generation sheet | `POST /comfy/jobs` · Qwen-Image 2.1 | HTTPS | Reject empty prompt. Omit blank fields and preserve seed zero |
| Yes | Submit once, monitor queue, elapsed time and errors → job detail | `GET /comfy/jobs/{job_id}` · Depends on in-memory job registry | Job grant | Resume polling by ID, handle 404 after eviction/restart without resubmitting. No percent or cancel API |
| Yes | Browse results and open full size → viewer | `GET /comfy/jobs/{job_id}/outputs/{index}` | Job grant | Bind to origin and job, reject redirects and public URLs, preserve selection on close |
| Extra | Compare, save or share selected image → viewer | Local PNG | Export | Save and share only the selected result with a temporary read grant |

### `/playgrounds/vision` · Create → Ask about a photo or clip · HC-11

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Choose and preview image, replace or clear → media review | Local URI | Pick or Camera | Preview a resized still. Cancel sends no bytes |
| Yes | Choose and play a video → media review | Local URI, then same ask endpoint · Depends on video-capable model | Pick | Preview MP4 or WebM up to 24 MiB before upload. Reject unplayable clips |
| Yes | Describe, flag unusual details, read text, identify objects, edit prompt and Ask → review | `POST /vision/ask` multipart file and prompt · Depends on vision | LAN + Pick or Camera | Preserve question after failure. Upload only on Analyze |
| Yes | Inspect answer, model, latency and usage → result | Vision response | Local | Tolerate absent counts and open edited text as an unsent draft |

## Home Assistant and household activity

### `/devices` · Devices · HC-12

The dashboard uses `GET /ha/entities/summary`, `GET /ha/entities`,
`GET /ha/automations` and `GET /ha/scenes`. Android keeps the summary
for everyone and uses one [paired inventory](wire-protocol.md#rooms-and-controls)
for detail. Counts in the type filter cover the full snapshot. The web
filters include state text and Active only. The phone also supports
filtering by area and favorites.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Browse totals, filter by type, name or ID → Types and search | `GET /companion/pairing/home` | Read | Switch filters locally without a previous request overwriting results |
| Yes | Inspect friendly name, ID, state and last change → device sheet | Same GET | Read | Fall back to ID and distinguish climate, unavailable, unknown and off |
| Yes | Inspect automation state and last trigger → Automations | Same GET | Read | Show never triggered independently of disabled, separate from agent routines |
| Yes | List scenes → Scenes | Same GET | Read | Empty differs from 503. Scene activation stays unavailable |
| Extra | Room search, favorites, light brightness, switch power and fan speed (implemented) | Same GET and `POST /companion/pairing/home` | Read + per-entity Change | Star by ID, verify the reported level, show mismatches and recover after a lost response without replay |

### `/memory` · More → Memory · HC-14

[Paired memory](wire-protocol.md#paired-memory) uses HTTPS. The paired routes below
cover all household memories.
Reads and changes use Qdrant. Search, add and edit also use embeddings.
Only unpaired HTTP phones retain the older read-only proposal feed.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Inspect layer sizes, persistent token estimate and proposal count → overview | `POST /companion/pairing/memory` | Read | Distinguish unavailable counts from zero |
| Part | Check phase and start time → Activity | `POST /companion/pairing/memory` activity | Read | Learning and operating switches remain dashboard admin actions |
| Yes | Search L2/L3/L4, clear → ranked results | `POST /companion/pairing/memory` search, q, tiers, limit 25 | Read | Require at least one tier, show score, cancel stale results |
| Yes | Expand or close episodes, page forward/back → L2 | `POST /companion/pairing/memory` L2 | Read | Restore cursor and handle last short page |
| Yes | Delete episode → L2 row | `POST /companion/pairing/memory/change` delete | Change | Confirm permanent loss and refresh counts |
| Yes | Page through consolidated memories → L3 | `POST /companion/pairing/memory` L3 | Read | Previous and next stay independent of L2 |
| Yes | Show and close sources from results or L3 → review sheet | `POST /companion/pairing/memory/sources` | Read | Handle archived or missing sources and restore selection |
| Yes | Delete summary → L3 row | `POST /companion/pairing/memory/change` delete | Change | Warn about archived text and verify disappearance. Resolve pending suggestions first |
| Yes | List persistent context, enter text and importance, add → L4 | `POST /companion/pairing/memory` L4 and `POST /companion/pairing/memory/change` add | Read + Change | Reject blank, verify a single new entry and updated estimate |
| Yes | Remove from persistent context → L4 row | `POST /companion/pairing/memory/change` demote | Change | Explain demotion, confirm in L3 |
| Extra | Edit persistent entry → L4 editor (implemented) | `POST /companion/pairing/memory/change` edit | Change | Re-embed edited text and preserve tags. Legacy dashboard PATCH still updates only payload |
| Yes | Inspect proposed fact and rationale → Today, suggested memories | `POST /companion/pairing/memory` proposals | Read | No decision request on read or dismiss |
| Yes | Approve promotion → proposal sheet | `POST /companion/pairing/memory/change` approve | Change | Verify L4 membership, handle concurrent rejection |
| Yes | Reject promotion → proposal sheet | `POST /companion/pairing/memory/change` reject | Change | Verify retained L3 entry, no L4 addition |
| Yes | Inspect consolidation runs → Activity | `POST /companion/pairing/memory` activity | Read | Last 20 memory reviews, filtered by kind before limiting |
| Open | Run consolidation now → dashboard only | `POST /memory/runs/trigger` | Admin | Requires separate authority over the scheduler |

### `/autonomy` · Home → Routines · HC-15

See [owner grants](../../havencore/docs/companion-pairing.md#automation-access-hc-15).
Unpaired phones retain the LAN overview.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Inspect engine state, hourly cap, deferred count and MQTT → Engine | `GET /companion/pairing/automations` | Read | Show freshness independently from engine state |
| Yes | Pause or resume household scheduler → Engine | `POST /companion/pairing/automations/change` | Admin | Confirm household scope, compare revision and refresh |
| Yes | Browse schedule, kind, trigger, level, enabled, last and next → Agenda | `GET /companion/pairing/automations` | Read | Include disabled and reactive items, hide private text and bindings |
| Part | Start a new item, inspect help, save or cancel → editor | `POST /companion/pairing/automations/forecast` and `POST /companion/pairing/automations/change` | Change + Recipient | Preview one-shot or recurring reminder to this phone. Other kinds need the dashboard |
| Part | Edit, save or discard → editor | `POST /companion/pairing/automations/change` | Change | Name and cron only. Preserve kind, delivery and unknown config. Private and reactive entries excluded |
| Yes | Enable or disable one item → schedule details | `POST /companion/pairing/automations/change` | Change | Use only permitted actions, reject stale revisions. Act items allow disable only |
| Yes | Delete item → schedule details | `POST /companion/pairing/automations/change` | Change | Confirm name, remove deferred work and retain past runs |
| Yes | Run now → schedule details | `POST /companion/pairing/automations/change` | Change | Confirm real effects on eligible entries. Honor quiet hours and rate cap. Refresh after timeout |
| Yes | Inspect pending actions and recent runs → Today | `GET /companion/pairing/automations` | Read | Deduplicate IDs without authorizing actions |
| Yes | Inspect current trace → run details | `POST /companion/pairing/automations/runs/{run_id}/review` | Read | Recheck on resume, show step results and deadline |
| Part | Approve or decline → confirmation sheet | `POST /companion/pairing/automations/runs/{run_id}/decide` | Proof | Decline a pending plan. Approve only supported direct lights with exact room grants. Reject competing and expired answers |
| Part | Follow runs and reconnect → Activity | `GET /companion/pairing/automations/runs` | Read | Foreground polling and resume catch final states. No paired live stream |
| Part | Inspect MQTT topics, webhook bindings and last-day counts → Engine | `GET /companion/pairing/automations` | Read | Counts and connection only. Keep binding details on the dashboard |
| Yes | Filter history by kind, status and trigger → Activity | `GET /companion/pairing/automations/runs` | Read | Combine and clear filters, include explicit warmup and empty results |
| Yes | Refresh private task status and deadline → Tasks | `GET /companion/pairing/reminders` | Recipient | Unexpired recipient history only, no registration side effects |
| Yes | Done or Snooze 10 minutes → reminder detail | `POST /companion/pairing/reminders/{task_id}` | Recipient | Verify delivery ID and reconcile notification state |
| Part | Choose voice, speaker and volume, announce → Create → Output | Web reuses `GET /tts/voices`, `GET /tts/players`, `POST /tts/announce` | Read + Change | Same direct HA playback and Music Assistant limits as Speech studio. Scheduled delivery is a separate editor setting |

#### Agenda editor settings

The remaining full editor settings below describe dashboard behavior. Based on
`AgendaForm.svelte` and `ReminderTimePicker.svelte`. The web form cannot
select a paired phone even though the agent accepts private reminders.

| Web setting → editor section | Fields and dependencies | Acceptance check |
|---|---|---|
| Name, level, kind, explanations and enabled → basics | name, autonomy_level (observe, notify, speak, act), kind, enabled | Validate allowed combinations. Inspect help without changing values |
| Cron presets or manual expression → schedule | schedule_cron, server time zone | Reject invalid cron and show local and scheduler times across DST |
| Easy In, At, Every or manual cron → reminder time | Relative amount/unit, date/time, frequency, weekday or custom days, presets and one-shot | Round-trip edits without turning one-shot into recurrence, reject past times |
| MQTT or webhook → trigger | trigger_spec topic and JSON payload match or webhook name | Reject malformed JSON. Switching modes clears obsolete trigger and next fire |
| Quiet hours and event limit → delivery rules | Start/end, defer/drop and event rate | Test overnight range, deferred vs dropped and burst limit |
| Reminder → message | Title, body, Signal/HA push/speaker, recipient override, personalization and one-shot | Preview recipient and personalization, keep private channel separate |
| Watch → condition | Body template, HA push/Signal, recipient, severity, entity/state and minimum duration | Validate duration and preserve template placeholders |
| Routine → prompt and delivery | Prompt, tools override, HA push/Signal/speaker, recipient or device, voice and volume | Reject tools outside level and confirm speaker destination |
| Model watch → assessment | Subject, entities, memory count, severity floor, cooldown, notify channel, recipient or speaker, voice and volume | Preserve zero values and check notification and cooldown independently |
| Act → allowed actions and confirmation | Prompt, allow-list, confirmation switch and timeout, strict execution, Signal/HA push and recipient | Require act level and server enablement, show blocked or expired run |
| Briefing, anomaly sweep or memory review → built-in job | Common fields and system config | Preserve seeded config and skip unrelated editors |

## Cameras and people

Native requests below use [paired HTTPS](wire-protocol.md#paired-cameras-and-people)
under `/api/companion/pairing`. Current snapshots require exact camera grants.
Directory, gallery and event access covers household history. Review needs
a further grant. Open rows refer to private dashboard routes under `/api`.

The server removed the shadow camera service on 2026-12-24, with the
dashboard Camera visits page and the Setup, Health and Calibration tabs.
The paired visit, camera setup, camera rule and camera alert routes and
the matching Android screens were removed the same day. Playback was
rebuilt on 2026-12-25 on the camera worker's events: a phone with the
per-camera **Camera events** permission reads them through the
[paired event routes](wire-protocol.md#paired-camera-events). Rules and
alerts are not rebuilt. Every change to an event stays on the dashboard.

### `/cameras` · Devices → Cameras · HC-16, CAM-08e–g and CAM-12a–b

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Part | Inspect camera, linked sensor, availability and zone → list | `GET /companion/pairing/cameras` | Read | Unavailable and unmapped cameras are distinct. Zone suggestions stay in the dashboard |
| Open | Assign or edit zone and optional display label → camera editor | `PUT /cameras/{entity:path}/zone` | Change | Encode entity, enable Save only for changes, refresh that mapping |
| Open | Clear assignment by saving a blank zone → remove mapping | `DELETE /cameras/{entity:path}/zone` | Change | Confirm cleared mapping, camera survives |
| Web | Browse all HA camera entities and enable, request or disable dashboard stills individually | `GET /cameras/overview`, `PUT /cameras/{entity}/preview`, `GET /cameras/{entity}/snapshot` | Dashboard | No media on discovery or enable. Phone snapshots and display streams keep their own grants |
| Part | Browse recorded events on the Events tab: small picture of the subject that mattered, camera, time, what was seen, names, verdict and reason, hide events with nothing moving, playback with seeking, boxes, paths and zone shapes over the clip with layer chips, each subject's zone sentence, identity, species and links to neighbouring events, saved face pictures → Cameras → Events | `GET /companion/pairing/camera-events`, `GET /companion/pairing/camera-events/{event}`, `GET /companion/pairing/camera-events/{event}/thumb.jpg`, `GET /companion/pairing/camera-events/{event}/video.mp4`, `GET /companion/pairing/camera-events/{event}/faces/{name}.jpg`, `GET /companion/pairing/camera-events/{event}/overlay` | Read | Per-camera grant, off by default. Test denial, a withdrawn camera during playback, revocation, lock, the share away and an event without a clip. Check a box on a moving person at the start, middle and end of a clip on each picture shape, after a seek, zoomed and in full screen, and that the clip plays when the overlay is missing. The phone filters by camera and verdict, not by kind, and reaches the worker's newest 500 events. It has no Fluent boxes and draws zones only while they are the ones the event was tagged with. No live frame |
| Web | Change recorded events on the Events tab: watch the live frame, re-analyse, judge again, answer "Was this right?", correct an event (what the verdict should have been, "Yes, NAME" or "Not NAME" on a person, what an animal is or that it is none) and take a correction back, filter the list to "Corrected by you", edit notes, delete, and name a saved face to add it to an enrolled or new person's gallery | Dashboard relay to the camera worker under `camera-events`, plus the people routes below | Dashboard | Real camera data only. Naming needs an explicit choice, shows the face service's refusal reason and stores nothing on a check. Not available on phones. A phone reads the corrected level, name and kind on the Events tab and is not told that they are the owner's; something the owner called no animal arrives as the kind `object`, which the app words from the label itself ("object" on a row, "Object" on its card) |
| Web | Draw property lines and zones on a camera's picture on the Zones tab (areas with a kind, lines with an inside), save them and re-tag stored events. The Events tab shows the shapes over playback and where each subject went | Dashboard relay to the camera worker under `camera-events` (`cameras/<id>/zones`, `cameras/<id>/retag`, `events/<id>/retag`, `retag`) | Dashboard | Real camera data only. Shapes mark and count, they never hide video. Drawing and re-tagging are not available on phones. A phone shows the saved shapes over a clip through the row above |
| Yes | Be told on this phone of an event judged notable or a concern: one Android notification per visit, replaced when the visit is judged more serious, tap to open the event, seen on open or swipe, and the last 7 days behind the bell on the Events tab → Cameras → Events | `POST /companion/pairing/camera-notifications`, `GET /companion/pairing/camera-notifications`, `GET /companion/pairing/camera-notifications/{id}`, `POST /companion/pairing/camera-notifications/seen` | Read + Notify. HTTPS device bearer and the owner's per-phone Camera notifications permission | Off by default on the server. The hint carries an id only and content is fetched over the paired route. Test 401, 403 `notify_access_required`, a deleted event, a withdrawn camera, a duplicate hint, an escalation, expiry, catch-up without push and the shared-display exclusion. Nothing but ids, times and a visit hash is stored. Not yet run on a phone |
| Web | Turn camera notifications on or off, choose levels, cameras, quiet hours and limits, read the decisions, replay stored events and send a test notification → Cameras → Settings → Notifications | `GET /camera-notify`, `PUT /camera-notify/settings`, `GET /camera-notify/decisions`, `GET /camera-notify/events`, `POST /camera-notify/replay`, `POST /camera-notify/test` | Dashboard | Stays on the dashboard. The phone has only its own switch, lock-screen choice and Android channels. The per-phone permission is the row under `/permissions` |
| Extra | Open current camera view (implemented) | `GET /companion/pairing/cameras/{entity}/snapshot` | Read | Show receipt age and unknown capture time. Clear on pause and never substitute an event photo |

The dashboard's Cameras page became four pages on 2026-12-25. The rows
above still count their action groups once. The three headings below say
which of those rows each new page holds.

### `/cameras/live` · dashboard only

One watched camera's newest picture, its sensors and **Record 15 s now**.
These belong to the "Change recorded events" row under `/cameras`. The
phone's own current view is the Extra row there.

### `/cameras/zones` · dashboard only

The editor of the "Draw property lines and zones" row under `/cameras`.
The phone only reads the result on an event.

### `/cameras/settings` · Devices → Cameras for the list, the rest dashboard only

The Home Assistant camera list with its locations and dashboard stills:
the first four rows under `/cameras`. Also the watched cameras, the
household notes and the storage state, which belong to the "Change
recorded events" row and stay on the dashboard. Its Notifications
section is the "Turn camera notifications on or off" row under
`/cameras`. What a phone receives is the "Be told on this phone" row
there.

### `/people` · More → People · HC-16

All People routes depend on the face-recognition service. Protect both
metadata and bytes. Use server IDs, never display names, for existing people.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Switch profiles, events and review, inspect counts and access → directory | `GET /companion/pairing/people`, `GET /companion/pairing/people/{person_id}` | Read | Use IDs for selections. Missing photos leave profiles usable |
| Part | Show primary thumbnail and last seen → directory row | `GET /companion/pairing/people` | Read | Directory uses initials with last detection. Load photos only on opening a profile |
| Part | Enter name and create → new profile | `POST /companion/pairing/detections/{event}/review/v2` | Change | Create while labeling or correcting an event. Standalone creation remains on the dashboard |
| Open | Search by name, filter by access level and by profiles with or without reference photos → directory filters | `GET /face/people` | Read | Filter the loaded directory on the phone. Each choice shows the count it would leave with the other filters as they are. Keep the filters on return from a profile |
| Open | Select several profiles and set one access level → selection bar | `POST /face/people/bulk/v1/access` | Admin | No paired access. One confirmation that says who changes from what and who has the level already. At most 100 IDs a request and a result per profile. A refused profile stays selected with its reason |

### `/people/[id]` · People → Profile · HC-16 and CAM-09b

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Inspect metadata and gallery, enlarge and close photo → profile | `GET /companion/pairing/people/{person_id}`, `GET /companion/pairing/people/{person_id}/images/{image_id}` | Read | Show source, quality, time and primary. Handle unavailable bytes |
| Yes | Inspect coverage, missing views and saved sources → Reference coverage | `GET /companion/pairing/people/{person_id}/gallery/v1` | Read | Match profile and image IDs, distinguish approved, automatic and unavailable references |
| Yes | Guide a new photo and preview, discard or approve it → profile | `POST /companion/pairing/people/{person_id}/gallery/v1` | Change | [Guided enrollment](wire-protocol.md#guided-enrollment), face review and exact HA camera grants. Separate consent, expiry and receipt checks |
| Yes | Review a suggestion, skip or approve one selected face → profile | `GET /companion/pairing/detections/{event}/review/v2`, `POST /companion/pairing/people/{person_id}/gallery/v1` | Change | Check the crop, source, identity and revision. Skip preserves the detection. Only approval adds a reference |
| Open | Change unknown/resident/guest/blocked access and notes → edit | `PATCH /face/people/{person_id}` | Admin | Confirm access change and verify saved values |
| Open | Choose reference photo, optionally make primary and upload → enrollment | `POST /face/people/{person_id}/images` | Change + Pick | Review identity and image together, handle low quality and rejection |
| Open | Set primary → gallery | `POST /face/people/{person_id}/images/{face_image_id}/set-primary` | Change | Exactly one primary after refresh including directory thumbnail |
| Open | Remove image → gallery | `POST /face/people/{person_id}/images/bulk/v1/delete` with one ID | Change | Confirm the exact photo and what recognition rests on afterwards, reload when last image disappears |
| Open | Filter the gallery by photo quality and source → gallery filters | `GET /face/people/{person_id}` | Read | Filter the loaded gallery on the phone, with a count beside each choice. The primary photo cannot be selected |
| Open | Select reference photos and delete them together → selection bar | `POST /face/people/{person_id}/images/bulk/v1/delete` | Admin | No paired access. One confirmation that says how many photos remain and warns when none would. At most 100 IDs a request and a result per photo. A protected or failed photo stays selected with its reason |
| Open | Delete person → profile settings | `DELETE /face/people/{person_id}` | Admin | Confirm identity, inspect cleanup counts, remove cached thumbnails and return to list |

### `/people/detections` · People → Face events · HC-16, CAM-01c and CAM-03d

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Filter by camera, state and limit, refresh → timeline | `GET /companion/pairing/detections` with camera, state and limit | Read | Test auto, confirmed, rejected, pending and all, with 20/50/100/200 rows |
| Yes | Inspect time, match, confidence, quality, estimates, snapshot and linked profile → event detail | `GET /companion/pairing/detections/{event}/snapshot`, `GET /companion/pairing/people/{person_id}` | Read | Count only eligible rows on this page. Preserve no-face, uncertain, ignored and confirmed history. Skip unavailable photos and restore filters |
| Yes | Correct a wrong match or remove its name → review face | `GET /companion/pairing/detections/{event}/review/v2`, `POST /companion/pairing/detections/{event}/review/v2` | Change | Check the crop, previous name and target. Withdraw a linked reference without learning the replacement |
| Yes | Add reference photo → separate confirmation | `POST /companion/pairing/detections/{event}/review/v2` with add_reference | Change | Require the offered action and current profile. Check the returned reference ID |
| Yes | Undo last review → restore previous state | `POST /companion/pairing/detections/{event}/review/v2` with undo | Change | Inspect previous identity and state. Undo can remain available after expiry. Never retrain |
| Open | Filter by outcome, person, quality and days, with a count beside every choice → filter chips | `GET /face/detections/facets/v1`, `GET /face/detections` with outcome, person_id, min_quality, captured_after and captured_before | Read | One choice per group. Each count leaves out its own group. Changing a filter clears the selection. A service without facets shows no counts |
| Open | Select everything shown, then everything that matches the filters → selection | `GET /face/detections/matching/v1` | Admin | No paired access. At most 5,000 keys, each with its revision. Say when the list was cut. A manual change ends "all that match" |
| Open | Delete the selected events → one confirmation | `POST /face/detections/bulk/v1/delete` | Admin | No paired access. Only events without a name are deleted; say how many named ones are kept. At most 200 a request, a result per event, stop on a lost reply and keep the rest selected |
| Open | Label or ignore the selected open faces → review dialog | `POST /face/detections/bulk/v1/preview`, `POST /face/detections/bulk/v1/review` | Admin | No paired access. Show every crop and allow leaving any out. A preview, a command bound to it and a receipt per face, at most 25 a request. A new profile is created by the first label that succeeds. No reference is added |
| Open | Undo the reviews of the selected faces → selection bar, or Undo on a result | `POST /face/detections/bulk/v1/preview`, `POST /face/detections/bulk/v1/review` with undo | Admin | No paired access. Say how many labels and ignores are taken back and skip faces without a review. Never retrain |

### `/people/unknowns` · People → Needs review · HC-16, CAM-01c, CAM-03a, CAM-03d and CAM-08d

Both clients use [versioned review](wire-protocol.md#versioned-detection-review)
and [grouped review](wire-protocol.md#grouped-face-review). The phone needs `people_review`. The dashboard uses its
separate trusted LAN routes. On a conflict or lost reply, close the form
and refresh before choosing again. Legacy confirmation can train the
gallery and is never a fallback.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Browse and refresh best crops, inspect metadata, enlarge and dismiss → snapshot | `GET /companion/pairing/detections?unknowns=true&grouped=true&limit=100`, `GET /companion/pairing/detections/{event}/snapshot` | Read | Require explicit eligibility and a current photo. Changing an open event requires the selected crop and review access. Older responses allow history only |
| Yes | Select existing person or enter new name → save label | `GET /companion/pairing/people`, `POST /companion/pairing/detections/{event}/review/v2` with label | Change | Check the selected crop, submit one ID or name and verify no reference was added |
| Yes | Ignore → review row | `POST /companion/pairing/detections/{event}/review/v2` with dismiss | Change | Check the selected crop and confirm first, refresh queue, retain event in history |
| Yes | Related appearances → select events, label or ignore and undo | `GET /companion/pairing/detections/{event}/related/v1`, `POST /companion/pairing/detections/{event}/related/v1` | Change | Check every included crop and receipt. Exclude any event. No group enrollment. Clear stale or revoked previews |
| Yes | Preview cleanup → counts | `POST /companion/pairing/detections/cleanup/v1` | Change | Choose ignored or all unlinked events and camera scope. No phone deletion token |
| Open | Preview a rescan, follow progress, cancel, resume or apply matches → job detail | `POST /face/admin/rescan-unknowns/preview`, `GET /face/admin/rescan-unknowns`, `GET /face/admin/jobs/{job_id}`, `POST /face/admin/jobs/{job_id}/cancel`, `POST /face/admin/jobs/{job_id}/resume`, `POST /face/admin/jobs/{job_id}/apply` | Admin | No paired access. Preview leaves reviews and references unchanged. Check totals, stale reviews and recovery by reading job status. Stop polling on exit |
| Open | Select faces in the queue and label, ignore or delete them together → selection bar | `POST /face/detections/bulk/v1/preview`, `POST /face/detections/bulk/v1/review`, `POST /face/detections/bulk/v1/delete` | Admin | No paired access. The same checks as on Face events. Filter the loaded queue by quality, camera and days first. A refused face stays selected with its reason |
| Open | Clear ignored → cleanup | `POST /face/detections/cleanup/v1/apply` scope rejected | Admin | Confirm scope, verify row/file totals, retain unreviewed events |
| Open | Delete all unlinked activity → cleanup | `POST /face/detections/cleanup/v1/apply` scope all_unknowns | Admin | Include no-face and unreviewed activity in the previewed scope, confirm once with the previewed totals and abort on mismatch |

## Operations

### `/system` · More → System health, Tools and Settings · HC-17

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Inspect agent, model probe, database, MCP counts and failures → System health | `GET /status` | LAN | Show fixed failure categories, reconnects and configured servers missing from the live list. Never display raw exceptions |
| Yes | Inspect provider, model and change time → System health | `GET /companion/pairing/operations/provider`. Web uses `GET /system/llm-provider` | Read | Use the live provider even if the vLLM probe fails. Only show a change time for matching saved state |
| Open | Switch vLLM or Anthropic → confirm global provider | `POST /system/llm-provider` · Depends on valid configured provider | Admin | Warn before moving future turns off-host. Keep OpenAI disabled, reload prior selection on failure |
| Yes | Save local device name → Settings, Connection | Local DataStore, device_name in `WS /ws/chat` | Local | Subsequent sessions use phone label, no effect on pairing or push IDs |
| Yes | Search and inspect tools by server, name and description → Tools | `GET /tools` and `GET /status` | LAN | Search long descriptions and missing servers, flag disconnected groups, inspect input names and required fields without executing anything |
| Open | Connect, follow, scroll away, filter by text/logger/level, pause, resume or clear → Logs | `WS /ws/logs` and local display buffer | Admin | Gap in authorized redacted feed. Bound buffer, reconnect visibly, clear local view only and disconnect on exit |

### `/system/ui` · dashboard only

A reference page of the dashboard's shared buttons, chips, dialogs and
toasts with invented data. It is not in the navigation, calls no route and
has nothing for the phone.

### `/metrics` · More → Metrics · HC-17

Android uses one read-only `GET /companion/pairing/operations/metrics` on
entry, resume or refresh. The table lists the corresponding web reads.
See the [paired contract](wire-protocol.md#operations-reports) for grant,
null sections and privacy rules. Only the browser uses the legacy routes.

| Native | Web action → phone | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Check daily turns, 7-day average turn/LLM, p95 and cache rate → overview | `GET /metrics/summary?days=7` | Read | Keep missing cache data distinct from a zero rate |
| Yes | Inspect 14-day chart and individual day values → activity | Same summary per_day | Read | Expose point values without hover, preserve dates and distinguish unavailable history |
| Yes | Compare tool frequency and latency → top ten | `GET /metrics/top-tools?days=7&limit=10` | Read | Verify counts and average duration, handle empty tools |
| Yes | Inspect recent turns and aggregate by device → turn list and device breakdown | `GET /metrics/turns?limit=50` | Read | Show timing, iterations, tool and cache details when present, keep unattributed group and label sample size |

### `/permissions` · Dashboard administration

The [owner guide](../../havencore/docs/companion-pairing.md#dashboard-permissions)
describes the trusted network requirement. There is no dashboard login.
These requests reject Authorization headers. Android redeems an invitation
through paired enrollment and uses the resulting permissions. Managing a
tablet from a phone does not grant access to the dashboard API.

| Native | Web action | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Web | Find devices, revoked pairings, roles and members | `GET /permissions` | Dashboard | Match full IDs, keep revoked devices read-only |
| Web | Create a pairing invitation | `POST /permissions/invite` | Dashboard | Show the code once, refresh after enrollment |
| Web | Assign roles or edit individual grants and targets | `GET /permissions/catalog`, `PUT /permissions/devices/{uid}` | Dashboard | Review removals, confirm each new stream and refresh on conflict. Setup and history use independent lists of exact service IDs. Removing a history camera clears its clip and sound targets |
| Web | Create, update or delete a role | `POST /permissions/roles`, `PUT /permissions/roles/{role_id}`, `DELETE /permissions/roles/{role_id}` | Dashboard | Check propagation and preservation of individual grants on deletion |
| Web | End kiosk editor access | `DELETE /permissions/devices/{uid}/editor` | Dashboard | Invalidate the editor while keeping the pairing |
| Web | Revoke a pairing | `POST /permissions/devices/{uid}/revoke` | Dashboard | Deny paired access and leave general push and chat independent |

## Companion settings and entry paths

The dashboard has no dedicated Settings route. Its device name, provider,
voice defaults, auto-speak, phase and automation settings are mapped above.
These Android controls and entry paths also need regression checks.

| Native | Surface and action | Contract | Access | Acceptance check |
|---|---|---|---|---|
| Yes | Connect, test, save address and label | DataStore, `GET /conversations` | LAN | First launch opens setup, failed probe is recoverable |
| Yes | Pair, cancel, retry, check or forget | `POST /companion/pairing/enroll`, `GET /companion/pairing/me` | HTTPS invitation then device bearer | Verify scope and origin, no secret in logs. Local forget does not revoke server record |
| Yes | Set system/light/dark and dynamic color | DataStore | Local | Change live and retain on restart |
| Yes | Choose default assistant, adjust silence timeout and use voice | Assistant role, STT, chat and TTS | Mic, Bluetooth connect for routing where granted | Cancel role selection, check denied mic, silence, playback interruption and return to app |
| Yes | Enable camera tools, capture or cancel, send result | `WS /ws/chat` device_action, `POST /companion/upload` | Camera + master and per-tool toggles | Verify photo, identify, read text and who is in view separately. Cancel uploads nothing |
| Yes | Set an alarm from chat | Clock intent | SET_ALARM | Report launch or missing handler, never claim verified creation |
| Yes | Enable alerts, inspect setup help, disable, follow chat notification | UnifiedPush, `POST /push/register`, `DELETE /push/register/{device_id}` | Notify + distributor | Check denial and cold/warm taps. Registration grants no approval rights |
| Yes | Camera notifications on this phone: on or off, details on the lock screen, link to Android's channel settings, status of the owner's permission and of push | DataStore, `POST /companion/pairing/camera-notifications` | Notify + paired HTTPS | Off withdraws the hint address and posts nothing. Lock screen stays hidden by default. Check the denied Android permission, the not-allowed and no-push status lines and that wall mode shows no card |
| Yes | Enable wall listening, adjust threshold, review battery exemption and optional avatar timeout | Foreground mic service, wake capture, overlay | Mic, optional battery exemption and draw-over-apps grant | Defaults off, reject private drafts and pairing on wall, test wake and denied overlay fallback |
| Yes | Share text or still, edit, analyze optionally and open draft | Local share, optional `POST /vision/ask` | Local or Pick + LAN | Nothing sent on preview. Consume reviewed draft once without auto-send |

## Remaining work

The rows marked **Part** and **Open** form the follow-up queue. These
groups cover all 45 rows. Each row above keeps its acceptance check.

| Area | Partial | Open | Next work |
|---|---:|---:|---|
| Chat and History | 2 | 4 | Android can add formatted replies, links, expandable resets, local clear and paging. Both repos need grants for exact saved rows and single or bulk deletion. |
| Speech and announcements | 3 | 3 | Add voice administration with consent and scoped defaults, uploads and deletion. Resolve Music Assistant targets, interruption and resume before enabling additional routes. |
| Memory | 1 | 1 | Add separate authority for phase changes and manual consolidation. Keep the phone read and manage grants separate. |
| Routines, excluding announcements | 5 | 0 | Complete the editor settings above, authorize binding reads and live events, and verify each additional actuator before supporting more approvals. |
| Cameras and people | 4 | 20 | Cover the kind filter and older pages for recorded events, zone suggestions and changes, directory thumbnails, standalone creation, profile and reference photo administration, rescans and bulk cleanup. The People lists' filters, selection and bulk actions (access level, photo delete, label, ignore, undo and delete of face events) need lists on the phone and paired grants: the bulk routes refuse paired phones. |
| System | 0 | 2 | Gate provider switching on separate admin authority and explicit off-host consent. Build a bounded, authorized, redacted log stream before exposing logs. |

## Audit evidence

The original HC-17 review compared page controls, shared components, form bindings and requests
with the corresponding Android screens and clients. Rechecked the six
mobile additions and nine settings rows separately. Availability still
depends on providers, pairing and owner grants. Hardware checks remain
in the [visual review](mobile-design.md#system-tools-and-metrics).

- History uses 20 web rows and 50 Android rows. Both can resume a session.
  The browser also selects or deletes a particular saved row by flush ID.
- The shared speaker component appears in both Speech and Autonomy.
  Both rows reflect the same direct HA restriction. A configured recipient
  in an agenda item is separate from an immediate announcement.
- Paired approvals cover only eligible direct light plans. Broader dashboard
  decisions keep the row partial. The private task widget is mapped to
  recipient history and outcomes.
- The dashboard reports the configured provider. Android reads the running
  provider and shows vLLM probe health separately. Only safe failure
  categories cross into the UI. OpenAI is a disabled option on the web.

### Dashboard routes for paired features

The Android columns above give the corresponding paired routes where available.
The dashboard calls the following routes directly.

| Web area | Reads | Changes |
|---|---|---|
| Memory and phase | `GET /agent/phase`, `GET /memory/stats`, `GET /memory/l2`, `GET /memory/l3`, `GET /memory/l3/{id}/sources`, `GET /memory/l4`, `GET /memory/l4/proposals`, `GET /memory/runs`, `POST /memory/search` | `POST /agent/phase`, `DELETE /memory/l2/{id}`, `DELETE /memory/l3/{id}`, `POST /memory/l4`, `DELETE /memory/l4/{id}`, `POST /memory/l4/proposals/{id}/approve`, `POST /memory/l4/proposals/{id}/reject`, `POST /memory/runs/trigger` |
| Routines and reminders | `GET /autonomy/status`, `GET /autonomy/items`, `GET /autonomy/events/summary`, `GET /autonomy/runs`, `GET /autonomy/runs/awaiting`, `WS /ws/autonomy/runs`, `GET /autonomy/reminders` | `POST /autonomy/pause`, `POST /autonomy/resume`, `POST /autonomy/items`, `PATCH /autonomy/items/{id}`, `DELETE /autonomy/items/{id}`, `POST /autonomy/trigger/{id}`, `POST /autonomy/runs/{id}/confirm`, `POST /autonomy/reminders/{task_id}` |
| Cameras and people | `GET /face/cameras`, `GET /face/people/{id}/gallery/v1`, `GET /cameras`, `GET /face/people`, `GET /face/people/{id}`, `GET /face/face_images/{id}/bytes`, `GET /face/detections`, `GET /face/detections/{id}/snapshot`, `GET /face/detections/{id}/review/v2`, `GET /face/detections/{id}/related/v1`, `POST /face/detections/cleanup/v1` | `POST /face/people/{id}/gallery/v1`, `POST /face/detections/{id}/related/v1`, `POST /face/people`, `POST /face/detections/{id}/review/v2`. The remaining admin requests are in the open rows above. |

## Repeat the audit

Run `python3 scripts/check-mobile-coverage.py` with both checkouts in
place. It checks route headings, method and path references, table
structure and totals. Review behavior, payloads and permission boundaries
manually when controls change.

The original HC-17 comparison used server `be1d824` and companion
`182c309`. The update covers server `f86ec66` and companion `e5a2340`. In `../havencore/services/agent` compare every
`frontend/src/routes/**/+page.svelte` with the headings above. Inspect
`+layout.svelte`, route-local forms, `lib/components`, `lib/stores/chat.ts`,
`lib/api.ts` and direct fetch calls. Check methods, payloads and access in
`selene_agent/api` and mounts in `selene_agent.py`. An API route alone is
not evidence of a web action. For example, memory purge, camera enrollment
and URL analysis are absent from the audited controls.

Compare the [native navigation](../app/src/main/kotlin/ai/havencore/companion/ui/nav/HavenNav.kt),
[clients](../app/src/main/kotlin/ai/havencore/companion/net),
[pairing](../app/src/main/kotlin/ai/havencore/companion/pairing) and
[settings](../app/src/main/kotlin/ai/havencore/companion/ui/settings)
with each row. Promote a row only after exercising its acceptance check.
Log unimplemented controls and missing authorization on the shared board.
