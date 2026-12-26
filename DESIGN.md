# Yuuka Design System

## 1. Visual Direction: Optical Liquid Glass × Precision Millennium Blue

Inspired by **ColorOS 17** luminous glass depth, **modern Telegram Android** floating pill navigation, and **Hayase Yuuka** (Millennium Science School precision sapphire blue `#2563EB` & halo cyan `#38BDF8`).

- **L0 Canvas**:
  - Light: Luminous cool mist `#F3F5F9` with subtle dual radial ambient light (`#1838BDF8` top-left, `#122563EB` bottom-right).
  - Dark: Comfortable **graphite slate** `#181A1F` (never pure `#000000`) with muted ambient glow (`#1C3B82F6` top-left, `#121D4ED8` bottom-right).
- **L1 Surface & Cards**:
  - Light: `#FFFFFF` crisp elevated card, `#EAEFF6` sunken field, `#D8E0EB` hairline divider.
  - Dark: `#22252C` primary card, `#2A2E37` elevated control, `#1E2128` sunken input well, `#2E3440` hairline divider.
- **L2 Optical Liquid Glass (Floating Capsules, Sheets, Dialogs, Menus)**:
  - Translucent tint (`#E6FFFFFF` light / `#CC262A33` dark), continuous top-to-bottom optical highlight (`#33FFFFFF → Transparent → #0A000000` light; `#1EFFFFFF → Transparent → #14000000` dark), `0.75dp` 45° Fresnel specular inner rim, plus subtle AGSL `RuntimeShader` optical sheen on API 35+ floating pills.
  - `yuukaGlassShadow` draws only outside the glass outline. Circles, capsules and simple rounded rectangles use a shaded outer stroke. Other shapes and devices without shader support use a shadow painter clipped with `ClipOp.Difference`. Disabled circle buttons, switches and slider thumbs omit the shadow.
  - Use `yuukaGlassLayer` when fading glass with a shadow. Share the elevation with the shadow and calculate motion from the supplied content size so the extra drawing space preserves layout and gesture coordinates.
  - Modal backdrop blur (`Modifier.blur(18.dp)`) applies strictly to underlying content when an overlay/tab switcher/sheet is open.

## 2. Color Tokens (`YuukaTokens.kt`)

| Role | Light | Dark (Graphite Slate) |
| --- | --- | --- |
| `canvas` | `#F3F5F9` | `#181A1F` |
| `surface` | `#FFFFFF` | `#22252C` |
| `surfaceElevated` | `#F8FAFC` | `#2A2E37` |
| `surfaceSunken` | `#E8EDF5` | `#1D2026` |
| `glassTint` | `#E0FFFFFF` | `#CC252932` |
| `glassStrong` | `#F2FFFFFF` | `#E8232730` |
| `textPrimary` | `#111827` | `#ECEFF4` |
| `textSecondary` | `#525E71` | `#A5B0C0` |
| `textMuted` | `#8491A3` | `#748091` |
| `accent` | `#2563EB` | `#639BFF` |
| `accentSecondary` | `#0EA5E9` | `#38BDF8` |
| `accentSoft` | `#1A2563EB` | `#24639BFF` |
| `success` | `#16A34A` | `#4ADE80` |
| `warning` | `#D97706` | `#FBBF24` |
| `danger` | `#DC2626` | `#F87171` |

## 3. Physics Motion, Navigation Transitions & Origin Continuity ("从哪来回哪去")

### 3.1 Motion Presets & Spring Tokens (`YuukaMotion.kt`)

Three user-selectable motion presets in Settings (`Snappy` 迅捷, `Balanced` 均衡, `Gentle` 舒缓), built on Compose `spring(...)` and exponential ease-out (`CubicBezierEasing(0.16f, 1f, 0.3f, 1f)`), honoring system `ANIMATOR_DURATION_SCALE == 0f` by returning `snap()`:

- **Snappy**: `stiffnessMultiplier = 1.65f, dampingBase = 0.88f`
- **Balanced** (Default): `stiffnessMultiplier = 1.0f, dampingBase = 0.84f`
- **Gentle**: `stiffnessMultiplier = 0.62f, dampingBase = 0.86f`

Shared structural spring tokens:
- `pageSlideSpring(visibilityThreshold)`: `DampingRatioNoBouncy`, `stiffness = 480f * stiffnessMultiplier` (`0.002f` threshold in `RouteNavigator`).
- `sheetExpandSpring()`: `dampingRatio = 0.88f`, `stiffness = 500f * stiffnessMultiplier`, `visibilityThreshold = 0.005f`.
- `sheetCollapseSpring()`: `DampingRatioNoBouncy`, `stiffness = 500f * stiffnessMultiplier`, `visibilityThreshold = 0.005f`.

### 3.2 Unified Route Stack & Hierarchical Transitions (`RouteNavigator.kt`, `AppRoutes.kt`, `MainActivity.kt`)

- **Single stack authority**: All full-screen pages (including compact-width `AppRoute.SettingsDetail(category)`, `AppRoute.OpenSourceCredits`, `AppRoute.AdBlock`, and `AppRoute.HelpFaq`) live on `RouteNavigator.stack`. Secondary full-screen stacks and `PredictiveBackHandler` inside `ui/screens/*.kt` are forbidden.
- **Per-entry immutable `RouteTransitionStyle`** (bound at push time, never global):
  - `Menu` (Tools menu / Quick Dial / notification / top-bar shortcut over `Browser`): symmetric enter, exit, and predictive-back (`translationX = +0.72w * p`, `scale = 1 - 0.06p`, `alpha = 1 - p²`) over the live `BrowserWorkspace`.
  - `Settings` (Settings root → category → shared subpages, or Plugin Center → AdBlock): opaque right-to-left push / left-to-right push-off (`translationX = +w * p` with elevation shadow while `0 < p < 1`) over the recessed lower layer (`translationX = -0.24w * (1 - p)` parallax + `14% * (1 - p)` black scrim).
- **Shared-entry rule**: Pages reachable from both Tools menu and Settings (`Userscripts`, `Bookmarks`, `Plugins`, `History`, `Downloads`, `AdBlock`) inherit `RouteTransitionStyle` from the caller and always pop back to the exact previous stack entry (`Browser` vs level-2 `SettingsDetail`).
- **Composition slot stability & predictive back**:
  - Render all active route layers inside ONE `Box` in `RouteLayerHost` keyed by `key(entry.id)` + `SaveableStateProvider(entry.id)`. Never split idle vs predictive back across `if/else` branches or `AnimatedContent`.
  - Lock initial progress synchronously via `pendingInitialProgress` before `launch` to prevent 1-frame flashes.
  - Predictive-back commit continues smoothly from current `progress` to `1f`; cancel rebounds smoothly from current `progress` to `0f` on the outer `CoroutineScope` (never the cancelled handler coroutine). A 0-event system back (3-button nav) delegates to animated `pop(animate = true)`.
  - Internal screen `BackHandler`s (e.g. folder navigation in `BookmarksScreen`) must gate on `enabled = backEnabled && ...` where `backEnabled = isInteractiveTop`, and `onBack` callbacks must route through `navigator.popIfTop(entry.id)`.

### 3.3 Anchored Floating Sheets (`GlassAnchoredOverlay`, `GlassAnchoredSheet`, `GlassAnchoredReveal`)

Every modal overlay anchors its `TransformOrigin` to the control that summoned it (Omnibox → address pill, Tab Switcher → tab count pill, Menu Sheet → menu icon, Dialogs → contextual center).

- **Single coupled progress**: `GlassAnchoredOverlay` (used directly by `TabSwitcherOverlay`, `OmniboxOverlay`, and `ReaderOverlay`, and wrapped by `GlassAnchoredSheet` for `BrowserMenuSheet`, `DevToolsSheet`, and `MediaSnifferSheet`) and scrim-less `GlassAnchoredReveal` (used by `GlassToastPill` and `FindInPageBar`) drive scale, X/Y offset, scrim alpha, backdrop blur, and smoothstep `sheetAlpha` (stays `1.0` across `progress` `1.0..0.42`, smoothly fades over `0.42..0.0`) from ONE `Animatable<Float>`. Never decouple `fadeOut(ExpoOut)` from `scaleOut(spring)` via `AnimatedVisibility`.
- **Zero-cooldown click-through**: Never use `Modifier.clickable(enabled = false)` on dismissing overlays or `delay(...)` close timers. When `visible == false` (or `onDismiss == null`), omit the scrim's `.clickable` entirely and replace the live overlay subtree with a zero-pointer-node `Spacer` drawing a `rememberGraphicsLayer()` snapshot via `drawLayer`.
- **Anchor stability**: Keep browser chrome (`PhoneBottomDock`, `PhoneTopAddressBar`, `TabletTopChrome`) mounted at its resting position behind the blurred scrim of all six anchored overlays (`BrowserMenuSheet`, `TabSwitcherOverlay`, `OmniboxOverlay`, `DevToolsSheet`, `MediaSnifferSheet`, `ReaderOverlay`), so `chromeModalOpen = dialogModalOpen` and rapid reopen has zero slide-in dead zone.

### 3.4 Zero-Flash Screen Data State

Any repository state that changes vertical layout or row counts inside a route screen (e.g. `PasswordStore.states`, `notificationAccess`, `settings`) must be exposed as an eagerly-shared `StateFlow` (`SharingStarted.Eagerly`, or hoisted above `RouteLayerHost`), never collected as a cold IO `Flow` with a layout-collapsing fallback value.

### 3.5 New Screen / Sheet Conformance Checklist

1. Declare new full-screen routes in `AppRoutes.kt` and handle them exhaustively in `MainActivity.kt` inside `RouteLayerHost` using `navigator.popIfTop(entry.id)`.
2. Root every new `*Screen` composable with `.yuukaCanvasBackdrop()` and `GlassTopBar(...)`; pass `backEnabled = isInteractiveTop` to any internal `BackHandler` and never add `PredictiveBackHandler` inside `ui/screens/`.
3. Push Browser-origin entries with `RouteTransitionStyle.Menu` and Settings/subpage-origin entries with `RouteTransitionStyle.Settings`.
4. Build anchored floating sheets on `GlassAnchoredSheet` with a caller-owned `Animatable<Float>` progress when coupling backdrop blur, without `delay(...)` close timers or `clickable(enabled = false)`.
5. Expose layout-affecting screen state as `StateFlow` (`SharingStarted.Eagerly`) and run `.\dev.ps1 lint` + `.\dev.ps1 test` before committing.

## 4. Responsive Phone & Tablet Layout

- **Compact (`width < 600dp`)**: The 50dp top bar centers the 40dp address field and refresh button with equal vertical spacing. Home uses one transparent floating pill over the wallpaper. Web pages use a fixed 50dp bottom bar spanning the screen. Both layouts keep the same five navigation actions. Settings and manager lists use one column.
- **Expanded (`width >= 600dp`)**: Floating glass top tab strip + unified top navigation/omnibox bar, 3–4 column tab grid, master-detail two-pane Settings Hub.

## 5. UI Copy & Icon Discipline

- Zero descriptive small-text subtitles underneath headings, toggles, or plugins.
- Consistent `1.75dp` stroke rounded `ImageVector` icon family.
- Minimum `48dp` touch targets on all interactive actions.
