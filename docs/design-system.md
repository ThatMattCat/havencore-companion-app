# Design system

The [HavenCore dashboard](../../havencore/services/agent/frontend/src/lib/theme.css)
sets the visual identity for the Android app. Use Home as the reference
for navigation, panels and actions, and the assist overlay for live
voice feedback. Preserve the phone's one-handed controls and the shared
tablet's distance-readable information.

## Visual excellence

Every user-visible change should make the primary task easy to recognize,
reach and complete. Apply this standard to the affected parts of existing
flows as well as new screens, including system surfaces and transient states.

- **Compose for the device.** Give the most important information and
  action clear visual priority. Put frequent phone controls within thumb
  reach. Adapt dense data to readable rows and progressive disclosure.
  Use tablet space deliberately and check wall displays from a distance.
- **Make Quiet Tech recognizable.** Use a clear type scale, aligned edges,
  purposeful space and consistent icon silhouettes. Reserve emphasis for
  what matters now. Inspect artwork at actual display size. Give media room
  to breathe and avoid wrapping every piece of content in an identical card.
- **Show cause and effect.** Make touch feedback immediate. Use transitions
  to explain where content went or what changed. Keep the destination,
  pending state and outcome clear. Provide equivalent cues without motion
  or reliance on color alone.
- **Finish the whole interaction.** Give loading, permission requests,
  errors and recovery the same care as the ideal state. Keep context and
  user input intact. Review the entry point, the action and the return path.

## Principles

- Use Material 3 for native controls, focus, state and touch targets.
  Take color and type from the current theme. Keep spacing, motion and
  size constants in `HavenTokens`.
- Keep all artwork and type available offline. The system can draw the
  icon before Compose loads the user's appearance settings.
- Retain the five phone tabs and keep chat and voice within thumb reach.
  Reuse the dashboard's hierarchy and visual cues on the smaller screen.

## Visual identity — Quiet Tech

### Palette

The [web theme](../../havencore/services/agent/frontend/src/lib/theme.css)
defines the dark palette. The Android light theme uses deeper violet text
on pale panels. Separate the lavender used for icons and links from the
violet fill behind white action labels.

| Role | Dark | Light | Use |
|---|---|---|---|
| `background` | `#0C0E16` | `#F6F6FC` | Canvas |
| `surfaceContainerLow` | `#10121C` | `#FCFCFF` | Navigation and screen headers |
| `surface` | `#151823` | `#FFFFFF` | Panels and composer |
| `surfaceVariant` | `#1B1F2E` | `#EDEEF8` | Raised surfaces |
| `outlineVariant` | `#282D3E` | `#DADBEA` | Panel borders and dividers |
| `onBackground` | `#F5F6FE` | `#151823` | Headings |
| `primary` | `#B7A9FF` | `#5942C2` | Links, icons, focus |
| `action` | `#6955D9` | `#6955D9` | Filled actions |
| `primaryContainer` | `#292540` | `#EAE5FF` | Selection and user bubble |
| `secondary` | `#BBC1D4` | `#535971` | Supporting text |
| `blue` | `#78BAFF` | `#155DA8` | Devices |
| `mint` | `#57DCB0` | `#006C52` | Tools and healthy services |
| `tertiary` | `#FFBD70` | `#865000` | Agenda, attention, reply |
| `error` | `#FF939D` | `#AE283F` | Failure and destructive actions |

### Dynamic color

System is the default theme. Users can choose Light or Dark independently
of Android. **Match my wallpaper** is off by default. When enabled, use
Android's matching foreground and container roles. Keep the logo, Selene
orb and the dark treatment over the cabin image consistent across themes.

### Brand glyphs

- `HavenMark` draws the untinted house and diamond from the dashboard's
  [mark.svg](../../havencore/services/agent/frontend/static/mark.svg).
  See [Android icon](mobile-design.md#android-icon) for single-color uses.
- `DashboardIcons` contains Lucide outline paths for navigation,
  destinations and common actions. Use an `AccentDisc` with a softly
  tinted rounded square behind small leading icons.
- The Selene orb in empty chat uses the dashboard's layered gradients
  above the lake. The voice halo responds to the mic. Preserve the phase label when
  animations are disabled.
- Keep the asymmetric user bubble, compact status pill and native
  bottom sheets. Use a subtle edge on panels against the canvas.

### Illustration and legibility

Use the cabin for Home, its writing desk for the newest conversation
and the lake for the quiet moments before a chat or a kiosk interaction.
`LakeBackdrop` selects the illustration from the theme background. It
has no dependency on time, weather, location or the server. Hide the
scene when the keyboard or an active conversation needs the space.

The [Kiosk header](kiosk-design.md#native-device-grid) uses a panoramic
crop of the night lake in both themes. Preserve the horizon, shade
the area behind the clock and keep the controls readable on their own
surface. The scene changes size with the header and stays still between
interactions. Respect the tablet’s Plain setting.

The Create covers use the wave, quill, flower and lens to distinguish
the four studios. Keep their labels outside the bright part of the art.
Use the dark palette for the covers and audio player in both themes.
The player draws actual samples. Keep the playhead and time visible
independently of the gradient.

Illustrations are decorative WebP resources under `res/drawable-nodpi`.
Give the action a single touch target, keep the text in Compose and
check the crop at large text sizes. Use text to explain service state,
microphone activity and pending actions.

## Theme settings

| Object | File | What it controls |
|---|---|---|
| `ColorScheme` | `ui/theme/Color.kt`, wired in `Theme.kt` | All color roles |
| `HavenTypography` | `ui/theme/Type.kt` | Font, weights, sizes |
| `HavenShapes` | `ui/theme/Shapes.kt` | Corner radius scale |
| `HavenTokens` | `ui/theme/Tokens.kt` | Spacing, motion, elevation, hero sizes |

Use the shared theme settings in screens and components.

## Color

`HavenCoreTheme` in `ui/theme/Theme.kt` selects a `ColorScheme` in
this order:

1. Dynamic color, when `dynamicColor=true` AND `SDK_INT >= 31`. The
   palette tracks the user's wallpaper.
2. `HavenDarkColors` when the selected theme resolves to dark.
3. `HavenLightColors` otherwise.

Keep the mapping to web roles in `Color.kt`. Check contrast and update
both palettes together when the dashboard changes. The Android build
uses local copies of the artwork and type and runs independently of
the server checkout.

### Role usage

| Role | When to use |
|---|---|
| `primary` / `onPrimary` | Links and high-emphasis mic control |
| `action` / `onAction` | Filled buttons and Send |
| `primaryContainer` / `onPrimaryContainer` | Selection (assist Listening pill, mic disc, user bubble) |
| `secondary` / `secondaryContainer` | Neutral / informational state (Connecting, Transcribing) |
| `tertiary` / `tertiaryContainer` | Agenda, warning, assist reply and cache hit |
| `error` / `errorContainer` | Destructive / failure state (stop button, error banner, permission missing) |
| `surface` / `surfaceVariant` | Cards and inert containers |
| `outline` / `outlineVariant` | Dividers, drag handles, OutlinedCard borders |
| `scrim` | Modal scrims. Use `MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)` — never `Color.Black.copy(...)`. |

Never call `Color(0x...)` inside a screen file. Keep Compose color values in
`ui/theme/Color.kt` and platform artwork in Android resources.

## Typography

Use the bundled DM Sans variable face through `HavenTypography`.
The normal Latin weight file from the web app's
`@fontsource-variable/dm-sans` package is unpacked to
`res/font/dm_sans.ttf`. Use 400 for body text, 500 for supporting
labels and 600 or 700 for headings and emphasis. Use Android font
fallback for other scripts. DM Sans and Lucide notices ship in
`app/src/main/assets/licenses/`.

| Style | Where it appears |
|---|---|
| `titleMedium` | Top app bar titles, screen-section headers |
| `titleSmall` | Card headers, expandable row titles |
| `bodyLarge` | Primary chat content (assistant reply, user message) |
| `bodyMedium` | Card body text, settings descriptions |
| `bodySmall` | Metadata, timestamps, secondary detail |
| `labelMedium` | Status pills, chip labels |
| `labelSmall` | Session id last-8, divider reasons, supporting metadata |

## Shapes

`HavenShapes` in `ui/theme/Shapes.kt` maps Material 3's five shape
buckets to concrete radii from `HavenTokens.Radius`:

| `MaterialTheme.shapes` | Radius | Use for |
|---|---|---|
| `extraSmall` | 6 dp | Small surfaces, summary cards |
| `small` | 10 dp | Buttons, search, leading icons |
| `medium` | 15 dp | Settings, summary tiles, composer panels |
| `large` | 19 dp | Message bubbles, transcript bubbles, expandable cards |
| `extraLarge` | 24 dp | Bottom sheet top corners |

Two off-scale shapes have explicit names because they don't fit the
buckets:

- `HavenTokens.Radius.pill = RoundedCornerShape(50)` — status pills,
  fully rounded chips.
- `HavenTokens.Radius.sheetTop` — top-only 24 dp rounding for bottom
  sheets. Equivalent to `MaterialTheme.shapes.extraLarge` constrained
  to top corners; named for callsite clarity.

Brand-identity shapes live in `HavenBrandShapes` (also in `Shapes.kt`):

- `HavenBrandShapes.UserBubble` — large radii except a small
  bottom-end nip (`xs` instead of `lg`). One of the brand glyphs
  (see "Visual identity"); the asymmetry is what distinguishes a user
  turn from an assistant card at a glance.

Read shapes from `MaterialTheme.shapes`. Keep custom geometry in the theme.

## Spacing

A 4 dp grid, six steps, in `HavenTokens.Spacing`:

| Token | dp | Use |
|---|---|---|
| `xs` | 4 | Chip gaps, divider padding, micro-spacing |
| `sm` | 8 | Default item gap, small card inner padding |
| `md` | 12 | Standard inter-element gap, content padding |
| `lg` | 16 | Card padding, screen edge margin |
| `xl` | 20 | Sheet horizontal padding, large vertical breaks |
| `xxl` | 32 | Empty-state gutter, large hero margins |

Anything that doesn't fit the scale is almost certainly off the
grid — round to the nearest token.

## Motion

Use the four interface durations in `HavenTokens.Motion`.

| Token | ms | Use |
|---|---|---|
| `Instant` | 100 | Micro-feedback (button press, tiny state nudges) |
| `Fast` | 160 | Exit transitions, small fades |
| `Standard` | 200 | Primary transitions (phase swaps, content fades) |
| `Slow` | 220 | Container size changes (`animateContentSize`) |

Use `EmphasizedDecelerate` for entries and `Standard1` for most other
tweens. Keep the mic halo linear at 100 ms. Reserve `MoonDrift` for
the kiosk moon.

### Anointed transition recipes

**Phase swap** (state machine with named phases — assist overlay's
`AnimatedContent`, history loading→loaded, settings ping result):

```kotlin
AnimatedContent(
    targetState = phase,
    transitionSpec = {
        (fadeIn(tween(HavenTokens.Motion.Standard))
            + slideInVertically(tween(HavenTokens.Motion.Standard)) { it / 4 })
            .togetherWith(fadeOut(tween(HavenTokens.Motion.Fast)))
            .using(SizeTransform(clip = false))
    },
    label = "phase",
) { state -> ... }
```

Packaged as `ui/components/AnimatedSwap.kt`; reach for it instead of
inlining the recipe.

**Container size change** (sheet growing as content swaps):

```kotlin
Modifier.animateContentSize(tween(HavenTokens.Motion.Slow))
```

Infinite animations (`ThinkingDots`, `SpeakingBars`, `MicLevelHero`
halo) are fine, but they should always be **gated by a phase**, never
left running on a screen the user is just reading. See Accessibility
below for the reduce-motion follow-up.

## Elevation

Use tonal elevation from `HavenTokens.Elevation`. A 1 dp border in
`outlineVariant` separates dashboard panels.

| Token | dp | Use |
|---|---|---|
| `Level0` | 0 | App background |
| `Level1` | 2 | Inline `Banner`, user bubble |
| `Level2` | 4 | Input bars, bottom sheets |
| `Level3` | 8 | Modal-over-content (rare) |

## Component patterns

Canonical recipes live in `ui/components/`. Before writing a new card
/ banner / pill / state surface, check this folder.

- **`HavenButton`**, **`HavenOutlinedButton`** and **`HavenTonalButton`**
  apply the shared control radius and colors to Material actions. Use
  the error pair for destructive actions.
- **`StatusPill(label, container, content)`** — pill-shaped Surface
  with label. The assist overlay's phase indicator is the canonical
  caller. Use for any "state-as-text-with-color" affordance.
- **`Banner(severity, text, icon?, actionLabel?, onAction?)`** —
  inline status row. `severity` maps to a color role (`Info` /
  `Progress` → secondaryContainer, `Warning` → tertiaryContainer,
  `Error` → errorContainer). Used for ping result, push status,
  connection state.
- **`HeroDisc(icon, discColor, iconColor)`** — 120 dp halo with a
  76 dp inner disc and 36 dp icon. Screen-level empty / error /
  explanatory surfaces; the assist overlay's terminal phases.
- **`AccentDisc(icon, discColor, iconColor, size = 32.dp, iconSize = 18.dp)`**
  — small inline leading-icon variant of `HeroDisc`. Use in card
  headers, list rows, banner-style affordances. Settings cards,
  History rows, and the default-assistant card all use it.
- **`EmptyState(icon, title, body?)` / `LoadingState()` /
  `ErrorState(title, message, onRetry?)`** — three canonical
  screen-level state surfaces. All center vertically, all use a
  `HeroDisc` for the icon. In-line errors (banners, field validation)
  belong in `Banner`, not here.
- **`AnimatedSwap(targetState, contentKey?) { state -> ... }`** —
  packaged phase-swap recipe (the spec from the Motion section). Used
  by the assist overlay's `PhaseBody`, History's loading→loaded→error
  swap, the Settings ping result, the push status.
- **`BottomSheetSurface(maxHeight = ∞) { ... }`** — assist-overlay
  surface anatomy: top-only `extraLarge` radius, `Level2` tonal
  elevation, `animateContentSize(Slow)`, drag handle. New sheets reuse
  this so they feel identical to the assist overlay.

- **`CompanionScreen`** keeps the header, scrolling content and bottom
  actions inside safe drawing insets. Its 600 dp reading width matches
  Home. Keep phone controls reachable on large screens and increase
  transcript type on a shared display.
- **`VoiceHalo`** draws the open ring and dot around the mic,
  recording stop control and playback bars. Pass a normalized level
  during recording. The phase name and action must work without motion.

### Card vs OutlinedCard vs flat row

- Filled `Card` (or `Surface`) for content the user **consumes** —
  user messages and settings sections. Assistant text spans the reading
  column with details below it.
- `OutlinedCard` for content the user **structurally interacts with**
  on its own — settings groups in other apps, single isolated
  expandable cards.
- **Flat row** for content that lives **inside** another card —
  `ToolCallRow`, `ReasoningRow` are inline expandable rows inside
  `AssistantTurnCard`, not nested cards. The parent card owns the
  visual frame; nesting cards adds noise without adding meaning.

## Accessibility

- **`contentDescription`**: if the icon is the only indication of
  state, give it a description. If a sibling `Text` already names
  the thing, `contentDescription = null` is correct (the icon is
  decorative).
- **Touch targets**: 48 dp minimum for any tap target. `IconButton`
  defaults are fine; custom shapes need explicit sizing.
- **Scrim**: `MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)`,
  not `Color.Black.copy(...)`.
- **Reduce motion**. Check `ValueAnimator.areAnimatorsEnabled()`
  before starting a repeating voice visualizer. Preserve a static symbol
  and the phase name with animation disabled.
- **User-facing strings**: always `stringResource(R.string.*)` or a
  typed sealed-class label. Never `.replace('_', ' ')` on a server
  token.

## Conventions and enforcement

Three-layer light-touch convention. No custom Lint rules, no Detekt,
no pre-commit greps — solo project, AI-assistant workflow.

1. [AGENTS.md](../AGENTS.md) directs agents here before UI changes.
   [CLAUDE.md](../CLAUDE.md) imports the shared guidance.
2. **The pre-merge checklist below** — 30 seconds to walk before
   committing UI changes.
3. **Optional CI safety net** (not yet wired): bump `lint.xml`
   severity for built-in `HardcodedText` and add a project rule for
   `Color(0x...)` literals outside `ui/theme/`.

The win condition is **"the next 50 UI changes feel like the assist
overlay,"** not "no `dp` literal ever appears outside the theme
file."

## Vibe-shift recipes

When the dashboard identity changes, start with the web tokens, brand
SVG and the phone-sized dashboard capture. Compare Home, Chat, Settings,
the voice overlay and a kiosk render across appearance settings. Keep
brand colors in `Color.kt` and system artwork in resources. Exercise
the contrast pairs in `OperationsTest` and inspect the launcher sheets.

## Known gotchas

- **Dynamic color** can pair dark icons with dark selected backgrounds
  if you use `primary` over `primaryContainer`. Use `onPrimaryContainer`.
- **Compose BOM bumps can rename M3 roles**. Pinned at
  `2024.12.01`. If you bump it, re-verify `ColorScheme` and `Shapes`
  role names — M3 has occasionally renamed between minor versions.

## Pre-merge checklist

Walk this before handing off any user-visible change. Check the affected
states and interaction paths. For shared components and theme changes,
sample their callers across the app. Record the render method, configurations
reviewed and remaining gaps. Keep private data out of screenshots.

- [ ] Compare rendered screenshots side by side using synthetic data.
      Review visual hierarchy, alignment, text wrapping, icon clarity and
      consistency with neighboring screens. Compare before and after for
      existing UI. Maintain screenshot regression coverage where available.
- [ ] Check narrow and large phones and tablet layouts, light and dark
      themes, dynamic color, large text and long labels. Check system bars,
      gesture insets and the open keyboard for clipped or hidden controls.
- [ ] Walk the main task one-handed and with TalkBack. Check contrast,
      logical focus order, meaningful labels, 48 dp touch targets and
      reduced motion. Confirm state is understandable without color.
- [ ] Exercise populated, loading, empty, partial, denied, stale, offline
      and error states where applicable. Confirm pending actions never
      look complete. Check retry, cancellation, rotation and background
      recovery for lost work or duplicate actions.
- [ ] Inspect scrolling, transitions, keyboard movement, live audio and
      media previews on hardware for dropped frames and delayed feedback.
      Explicitly flag any unverified device behavior.

- [ ] All spacing / radius / motion / elevation come from
      `HavenTokens` or `MaterialTheme.shapes`. No fresh `4.dp` /
      `8.dp` / `RoundedCornerShape(20.dp)` literals in screen files.
- [ ] All colors come from `MaterialTheme.colorScheme`. No
      `Color(0x...)` literal outside `ui/theme/`.
- [ ] Decorative icons have `contentDescription = null`; meaningful
      icons have a string. User-facing strings come from
      `stringResource`.
- [ ] No infinite animation runs without a phase gate.
- [ ] Empty / loading / error states use the canonical
      `EmptyState` / `LoadingState` / `ErrorState` (or the inline
      History implementations until they're extracted).
- [ ] Looks like a sibling of the assist overlay.
