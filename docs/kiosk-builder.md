# A dashboard for each tablet

**Implementation brief · HC-26 through HC-37** · [Shared queue](../../havencore/docs/havencore-project.md#configurable-kiosks) · [Try the offline concept](kiosk-builder.html) · [HC-25 tablet behavior](kiosk-design.md)

The shared board owns task order and completion. The sections below
describe the design across multiple steps. The browser prototype is
the visual reference. Record native implementation and test evidence
in the [companion roadmap](companion-roadmap.md#implementation-handoff).

Give each tablet a saved dashboard. Its physical room can still help route
audio, alerts and requests like “here”. The owner chooses exactly what
goes on the screen, even when those devices have no room in Home Assistant.

| Night | Day |
|---|---|
| ![A narrow moonlit landscape above four readings, four controls and a courtyard preview](mobile-design/kiosk-night.png) | ![Daytime view of the same display with the controls in the same positions](mobile-design/kiosk-day.png) |

Open the HTML file locally. Start in **Owner mode → Arrange tiles**.
Try **Choose devices → Start empty** for setup or **Load sample** to
restore the example in the editor. The clock, readings, controls, owner
unlock and Selene requests are simulated. Layouts save in this browser
when local storage is available. No network requests, camera access or
microphone calls are needed.

### More room for devices

**Compact** is the default. At 1120 × 700 it uses 119 px instead of the
original 273 px. The same eight devices now fit alongside a 2 × 4 camera.
Tap the clock to expand the panorama and tap again to return. Choose
**Thin** for a 72 px strip or **Scenic** for the original height. Owner
mode saves the preferred header with the layout. Tapping the clock only
changes the current view.

### Try the grid

![An editable grid with the light selected and four corner handles](mobile-design/kiosk-grid.png)

- Drag a tile to a new cell. Drop it on a tile of the same size to swap
  them. Leave a cell blank if you want space between groups.
- Tap a tile and pull any blue corner. The opposite corner stays fixed.
  The grid snaps the width and height to whole cells and moves displaced
  tiles into nearby free space. **Undo** reverses a layout change.
- For exact placement, choose **Edit tile** and set column, row, width
  and height. Arrow keys move the focused tile. Shift and an arrow resize
  it. Enter opens its settings.
- Use **Preview** to check the locked view. **Back to editor** returns
  to the draft. **Save and lock** publishes it in the demo. **Cancel**
  discards the draft.

The prototype keeps separate positions and sizes for grids with one to
four columns. A new grid starts from a suitable default. Changing a
tile's name or permissions affects every grid. The included sample
uses a single cell for a reading and two vertically stacked cells for a
full control. A camera needs at least two rows and two columns where
available. Height is capped at six rows. Test these limits on the tablet
before adopting them in Compose.

## What an owner does

1. **Choose devices.** After pairing, search the home by device, type
   or room. Include unassigned devices. Show the main function first.
   If one device reports temperature, humidity and battery, let the
   owner pick any combination. A bulk selection expands to the current
   eligible IDs. Future additions stay out until selected.
2. **Arrange tiles.** Mix readings, camera previews and controls on one
   grid. Set the tile name, position, dimensions and precision. Provide
   direct placement controls alongside drag and resize gestures.
   New devices start as **View only**. Offer
   **Allow control** only for supported actions the owner may grant.
3. **Preview and save.** Preview uses the same renderer as the locked
   screen with writes disabled. Show the total visible and controllable
   and highlight any new controls. **Save and lock** publishes one
   revision. Cancel keeps the previous one. A failed save keeps the draft
   available for review while unlocked.
4. **Edit later.** Unlock Owner mode on the tablet to reopen the same
   editor. Keep the PIN, screensaver, voice, camera and receiver settings
   independent. Adding a light must leave the owner's phone connected.

For example, a kitchen tablet can show **Living Room Light 1**, **Bedroom
Fan** and **Front Door**. The first can switch, the second can report speed
and the third can report open or closed. Selecting the door sensor never
authorizes the lock.

## Visual direction

Use a quiet, panoramic clock scene that changes with the day. Leave room
for the optional Selene moon and the existing alert and voice panels.
Reserve the lower, easy-to-reach area for direct controls. Give a lit
bulb a warm halo and rays, a running fan a blue three-blade silhouette
and a switch a distinct rocker. Show words and levels as well as color.
Animate a change briefly and let the surface settle. Keep positions
stable as values change. Offer a compact clock when space is tight.

Reflow on rotation and large type. Keep the most important tiles
first and scroll the rest. A filter temporarily narrows the view. Removing
a tile in the editor changes the saved selection. Explain that difference
in Owner mode. Keep filters, scrolling and the screensaver from changing
permissions.

Use an optional local label, then the owner's [Home Assistant device
name](https://contributors.home-assistant.io/core/integrations/device-registry/),
then a meaningful entity name. Preserve numbers such as the 1 in
**Living Room Light 1**. Use the measurement or channel only where needed
to distinguish siblings. Show technical IDs in the owner's detail view.
Prompt for a distinct label if two devices still look alike.

## Reading defaults

Use one formatter for tiles, the editor, the clock, captions and spoken
answers. Localize numbers and units and speak unit names. Use the
measurement class and unit together. A percent sign alone cannot
distinguish humidity from battery or a dimmer level.

| Measurement | Auto | Example |
|---|---|---|
| Ambient or outdoor temperature, relative humidity | Whole | 72°F, 46% |
| Battery, brightness, fan percentage, CO₂, illuminance | Whole | 84%, 640 ppm, 310 lx |
| Power in W, pressure in hPa | Whole | 435 W, 1014 hPa |
| Wind speed, rainfall in mm, voltage | Up to one | 7.3 mph, 0.6 mm, 119.8 V |
| Current, power in kW, energy in kWh, rainfall in inches | Up to two | 0.08 A, 1.26 kW, 5.31 kWh, 0.03 in |
| Thermostat setpoint | Preserve the actual target and supported step | 21.5°C for a half-degree step |
| Other numeric measurements | Use a supplied precision hint when available, otherwise up to two | 2.35 |

Offer **Auto / 0 / 1 / 2** per numeric reading with an immediate preview.
Auto trims trailing zeros. Keep tiny nonzero values distinguishable from
zero, for example **<0.01 kW**. Preserve precision on controls even when
rounding ambient readings. [Home Assistant also separates display precision
from sensor state](https://contributors.home-assistant.io/core/entities/sensor/).
Never use rendered text in commands or thresholds. Keep unknown,
unavailable and stale states explicit and disable their controls.

## How to build it

### 1. Give the display a separate dashboard revision

In legacy mode, the [server](../../havencore/services/agent/selene_agent/api/displays.py)
limits most reads and all writes to one area. The [owner editor](kiosk-design.md#owner-editor)
can now publish a selection across rooms. Reusing
[`assign_display`](../../havencore/services/agent/selene_agent/utils/device_registry.py)
for a tile change would replace the assignment and clear management and
alert rules. Keep that operation for real reassignment.

Store a versioned dashboard under the pairing and assignment, with an
independent revision. Keep an ordered list of exact entities, permitted
actions and tile settings. Publish atomically against the last revision.
Return a conflict for stale saves and let the owner review changes.
Keep the layout schema small enough to migrate.

| Data | Responsibility |
|---|---|
| Pairing, assignment and physical area | Identify the tablet and preserve routing, management and local consent |
| Published dashboard and revision | Define selected entities, approved actions, preferred header, label, precision and grid rectangles by column count |
| Live readings | Supply current state, real area, class, unit, valid steps, availability and update timestamp |
| Owner draft | Hold unsaved edits and a preview. Clear private catalog data on lock or expiry |

Start existing tablets in legacy mode. Have the updated client offer the
current visible favorites in saved order, intersected with the latest
authorized rows. Preserve read-only status and an intentionally empty
selection. Never activate previously filtered grants or infer a new
target by name. Keep compatibility until the owner saves. Preserve
existing motion and doorbell wake choices separately from dashboard and
voice access, or ask before removing a dependency.

### 2. Authorize setup and edits

HC-38 updates the original brief. Unlock Owner settings with the
local PIN. Use the display pairing to open a short-lived editor session
for this tablet. Keep the catalog out of the shared screen and the
appearance-only phone grant. Allow purely visual edits of known tiles
behind the PIN without a new catalog request.

Build a searchable owner catalog from the existing HA registries and
states. Group by device but approve exact entities. Include unassigned
entities, show unavailable ones clearly and explain unsupported actions.
Review the existing 64-entity cap before promising whole-home bulk
selection. Never silently truncate. Restrict the locked feed to the
published selection. Keep private phone data, cameras and alert sources
under their existing separate permissions.

### 3. Render the same layout in preview and on the wall

Keep the native Compose shell and extract the tile grid from
[`RoomDashboard.kt`](../app/src/main/kotlin/ai/havencore/companion/ui/kiosk/RoomDashboard.kt).
Resolve each entity through a registry keyed by domain and measurement
class. Each entry supplies an icon, supported sizes, value formatter,
accessible description and supported interactions. An unfamiliar type
gets a safe read-only fallback. A new tile should require a renderer and
tests without another dashboard screen or a new permission model.

Start with readings and existing light and thermostat controls. Add
individual fan and switch power through explicit display support on
both sides. The [phone implementation](../../havencore/services/agent/selene_agent/api/rooms.py)
already handles capability checks for those domains. Keep power, fan
speed and brightness as distinct actions. Exclude groups that could
operate unselected devices. Preserve fresh-state checks and readback.
Show pending, changed and unconfirmed results without automatic retries.

Keep the layout logic independent of Compose. Store integer rectangles
in grid cells and use the tile ID as the stable key. Compute each drag
from the starting layout so that reversing direction restores displaced
neighbors. Cancel on interruption, support edge scrolling and commit one
undoable change on release. Validate bounds, minimum spans and overlaps
on save. Keep placement changes separate from device actions.

### 4. Add camera tiles

Choose **Courtyard** and **Garden Gate** individually in the prototype.
Each plays a
muted, locally generated [video stream](https://developer.mozilla.org/en-US/docs/Web/API/HTMLCanvasElement/captureStream)
with a sample time display. Pause or expand the tile. In the editor a
still illustration takes its place. A real camera is never opened.

![The thin header above two simultaneous sample streams](mobile-design/kiosk-dual.png)

HC-25's [alert route](../../havencore/services/agent/selene_agent/api/display_alerts.py)
returns an authorized snapshot for a particular event. An always-visible
camera requires its own permission and delivery path.

1. Require explicit per-display, per-camera permission and local opt-in.
   Tell the owner that anyone at the screen can watch and unmute the view.
   Exclude cameras from bulk grants. Keep recording, recognition and
   Selene's access to camera media off. Alert permissions stay separate.
2. Check the target camera's actual stream capability. For compatible
   sources, start with [Home Assistant Stream](https://www.home-assistant.io/integrations/stream/)
   and the [Media3 HLS module](https://developer.android.com/media/media3/exoplayer/hls)
   matching the app's pinned version. Proxy playback through HavenCore
   over HTTPS. Authorize every playlist, segment and key request for the
   paired display, dashboard revision and camera. Keep upstream credentials
   and camera URLs on the server. Label snapshot-only sources explicitly.
3. Start a muted low-resolution stream only for a visible tile. Allow a
   local tap to [unmute one camera](kiosk-design.md#live-camera-tiles).
   Reuse the player on expansion. Stop and clear frames on pause, removal,
   expiry, revocation, backgrounding, screensaver or owner entry. Mark
   stalls explicitly. Measure latency, bandwidth, decoder limits and
   heat with one and two feeds before setting a simultaneous stream limit.

### 5. Give Selene the same boundaries

The [local resolver](../app/src/main/kotlin/ai/havencore/companion/ui/kiosk/DashboardRequest.kt)
serves [typed requests](kiosk-design.md#requests-on-a-published-dashboard)
and voice on older agents. Use each tile's
actual area and name. If two lights match, ask which one. A request for
“all lights” can only include approved lights on this dashboard.

With [paired voice conversations](wire-protocol.md#kiosk-voice), the
tablet sends the last six exchanges from the open panel with each
question. The server derives permitted names, readings and actions
from the authenticated display and current selection. Selene can
suggest a change from that list. Keep unrestricted home tools, personal
history and memory out of the turn. The model's list helps it interpret
the request. [Enforce authorization on every request](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html#validate-the-permissions-on-every-request)
in the server, including the exact target and action immediately before
dispatch. Retain explicit confirmation for spoken changes.

Reject old revisions immediately on the server. When Android receives a
change or loses access, discard stale readings, pending choices and
follow-ups. Test two tablets with different selections, duplicate names,
unassigned devices, removed targets during speech, revoked grants during
a write, interrupted saves and recovery without replay.

## Evidence so far

Reviewed the offline study in Chromium with synthetic data, including
1120 × 700 night, 1280 × 800 day, 800 × 1024 portrait, a narrow phone and
320 × 680 with enlarged text. Exercised search, bulk choice, empty and
unavailable states, labels, precision, view-only access, preview,
cancellation, save, reload and removal from Selene's sample choices.
Chromium checks covered mouse, keyboard and simulated touch placement,
all four resize corners, undo, independent layouts on rotation and
header preferences. A further 800 randomized placements across four
grid widths stayed in bounds without overlaps. Two synthetic streams
continued through a light change. Checks covered pause, expansion and
track shutdown on entry to the editor. For the implemented
[native grid](kiosk-design.md#native-device-grid), [owner editor](kiosk-design.md#owner-editor),
[placement controls](kiosk-design.md#arrange-tiles), [device controls](kiosk-design.md#device-controls),
[live camera tiles](kiosk-design.md#live-camera-tiles) and
[upgrade and recovery](kiosk-design.md#upgrade-and-recovery), see the
[native checks](companion-roadmap.md#implementation-handoff). The
[mounted tablet checklist](kiosk-design.md#mounted-tablet-checklist)
tracks outstanding hardware measurements.
