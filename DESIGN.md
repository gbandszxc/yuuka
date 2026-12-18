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
  - Translucent tint (`#E6FFFFFF` light / `#CC262A33` dark), continuous top-to-bottom optical highlight (`#33FFFFFF → Transparent → #0A000000` light; `#1EFFFFFF → Transparent → #14000000` dark), `0.75dp` 45° Fresnel specular inner rim, outer `clipPath(Difference)` diffused shadow, plus subtle AGSL `RuntimeShader` optical sheen on API 35+ floating pills.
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

## 3. Physics Motion & Origin Continuity ("从哪来回哪去")

Three user-selectable motion presets in Settings (`Snappy` 迅捷, `Balanced` 均衡, `Gentle` 舒缓), built on Kotlin Compose `spring(...)` and exponential ease-out (`CubicBezierEasing(0.16f, 1f, 0.3f, 1f)`), honoring system `ANIMATOR_DURATION_SCALE == 0f`:

- **Snappy**: `stiffness = 780f, dampingRatio = 0.88f`
- **Balanced** (Default): `stiffness = 460f, dampingRatio = 0.84f`
- **Gentle**: `stiffness = 280f, dampingRatio = 0.86f`

Every modal overlay anchors its `TransformOrigin` to the control that summoned it (Omnibox -> address pill, Tab Switcher -> tab count pill, Menu Sheet -> menu icon, Dialogs -> contextual center).

## 4. Responsive Phone & Tablet Layout

- **Compact (`width < 600dp`)**: The 50dp top bar centers the 40dp address field and refresh button with equal vertical spacing. Home uses one transparent floating pill over the wallpaper. Web pages use a fixed 50dp bottom bar spanning the screen. Both layouts keep the same five navigation actions. Settings and manager lists use one column.
- **Expanded (`width >= 600dp`)**: Floating glass top tab strip + unified top navigation/omnibox bar, 3–4 column tab grid, master-detail two-pane Settings Hub.

## 5. UI Copy & Icon Discipline

- Zero descriptive small-text subtitles underneath headings, toggles, or plugins.
- Consistent `1.75dp` stroke rounded `ImageVector` icon family.
- Minimum `48dp` touch targets on all interactive actions.
