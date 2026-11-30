# Design system

The look is Material 3 with the desktop's warm palette, one screen at a time, and motion
that never washes over content. This page lists the tokens and the rules a new screen is
expected to follow; where the code disagrees with itself, the last section says so.

## Colour

- M3 roles come from hand-tuned schemes, not the framework defaults: `LightScheme` /
  `DarkScheme` in `ui/theme/Theme.kt:76-106` (light `#FAF6F0`, dark `#1A1611`, primary
  `#8B5000` / `#F4A85C`).
- Anything M3 does not name lives in `SenColors` (`Theme.kt:42-56`) and is read as
  `MaterialTheme.sen.*`: `onSurfaceMuted`, `outline`, `outlineVariant`, `surfaceBright`,
  `accentIcon`, `dangerText`, `dangerOutline`, and the `ok` / `error` / `neutral` trios
  (`Bg`, `Fg`, `Dot`), plus `scrim` and `navText`.
- Material You is opt-in and yields to a wallpaper: dynamic colour only when the person
  chose it and the API has it (`Theme.kt:183-187`); a wallpaper replaces the accents with
  its own seeds and makes surfaces translucent at `wallpaper.fade` (`Theme.kt:188-196`).
- The bottom bar picks its skin from whether the backdrop under it is dark
  (`NavSkin`, `Theme.kt:116-122`), not from the window theme — a bright wallpaper over the
  dark theme must still give readable stops.

## Shape

`PillShape = RoundedCornerShape(100.dp)` for buttons, chips, fields. `SenShapes`:
`logo 9`, `inner 16`, `card 24`, and `SenDimens.cardCorner = 28` for settings and dialog
cards (`Theme.kt:149-155`, `Dimens.kt:24`). A run of rows reads as one card: outer rows
get 16dp corners, inner rows `RectangleShape`, 2dp seams between (`setSegmentShape`,
`ui/components/SetRow.kt:58`).

## Type and spacing

- The ramp is a private helper, not M3's defaults: 28 / 20 / 17 / 16 / 14 / 13 / 12 sp,
  weights 400 and 500 only, line height ×1.2–1.4 (`Theme.kt:131-146`). In practice
  `bodySmall` and `labelSmall` carry most of the text.
- Mono (`FontFamily.Monospace`, `Mono` in `ui/components/Chrome.kt:43`) is for anything a
  person might compare or copy: addresses, keys, JSON, numbers.
- Spacing is a 4dp grid: 2 (seam), 4, 6, 8, 10, 12, 14, 16, 20, 24. A text row is 16dp
  side / 12dp vertical with `heightIn(min = 56.dp)`; a row with a hint is
  `tile + rowVPad * 2 = 72dp` (`SenDimens`, `Dimens.kt:13-55`).
- Page margins: `screenMargin()` is 16dp, 24dp from 600dp of width (`Dimens.kt:58-62`).
  There is no max content width — a tablet gets full-width cards.
- Section rhythm: a `GroupTitle` above the card, 6dp gap, cards `cardGap = 12dp` apart
  (`ui/components/Dialogs.kt:146-184`).

## Motion

`SenMotion` (`ui/theme/Motion.kt`) holds the tokens: spatial springs damping 0.8,
effects springs damping 1, durations 50–600ms, `Emphasized` easings, `fadeThroughOut`
100ms / `fadeThroughIn` 250ms, `roll()` 900ms.

House rules, all visible in code:

- **Sections cut, they do not fade.** Switching a settings tab or a main section uses
  `EnterTransition.None togetherWith ExitTransition.None` and a `snap()` size change
  (`AppRoot.kt:361-369`); a cross-fade would make two pages argue.
- **The title rolls like a drum**: the leaving line slides up and fades, the entering one
  rises from below, 300ms `Emphasized` (`AppRoot.kt:582-607`).
- **The header gives its height back** through a `NestedScrollConnection` on
  `onPreScroll`, so the list does not move twice (`AppRoot.kt:271-288`).
- Sheets and the nav use fade-through; a gesture-driven page swap is 100ms out at 0.92
  scale, then 250ms in (`ui/components/Nav.kt:139-147`).
- Growing cards use `animateContentSize(defaultSpatial())`; blocks that fold away use
  expand/shrink vertical + a fast effects spring.
- Sliders emit at most 10 values a second (`SLIDER_EMIT_MS = 100`, `Dialogs.kt:339`)
  because every value re-blurs the bar behind them.

## Shell

- Screens are an enum, not a router: `View { Tunnels, Key, Profile, Settings }`
  (`AppRoot.kt:152`). A new screen means that enum, the `BackHandler`, a branch in
  `when (shown)`, a title, a `stops` entry with a `SenIcon` and a Russian label, and the
  legacy nav's `stop(...)`.
- The header is one row: logo, title, version line, and a permanent 48dp slot for the
  page's action (`TopBar`, `AppRoot.kt:586-631`). Its body is 66dp; it collapses by being
  clipped from the top, not by shrinking.
- `PageTop` draws a 1dp hairline once the page is scrolled (`ui/components/PageTop.kt`);
  on «Настройки» the hairline sits under the tabs instead.
- The bottom nav floats over the pages: every page pads its bottom by `LocalNavInset`
  (80dp modern, `NavHeight` 88dp legacy). Modern is a capsule of stops plus a round
  settings stop; legacy is a solid `NavigationBar` with the settings tabs above the page.

## Surfaces

- **Sheet** for a short, dismissible choice list (`RoutingSheet`, `ServerSheet`,
  `skipPartiallyExpanded = true`, `surfaceContainer`, `sen.scrim`).
- **Full-screen route** for anything tall: «Конфигурация» is a
  `Dialog(usePlatformDefaultWidth = false)` with a full-size `Surface`
  (`ui/screens/RoutingConfig.kt:215-221`), because neither a long form nor a JSON editor
  fits a sheet's height. `SetEditorScreen` slides over it.
- **Dialog** for a decision: `SenDialog` caps at 480dp, 24dp padding, `cardCorner`,
  actions right-aligned in a `FlowRow` (`Dialogs.kt:67-89`).
- **Pinned footer** = `navigationBarsPadding()` + a hairline that appears only when the
  content above is scrolled; a filled block button, a text button under it.

## Components

| Component | Purpose |
| --- | --- |
| `SenButton` | `Filled / Tonal / Danger / Text`; 48dp pill, 24dp sides (16dp beside a glyph), 18dp glyph, one line, ellipsis |
| `SenIconButton` | 48dp target, 24dp glyph, `contentDescription` required |
| `SquareAction` | 48dp tonal square: rule rows, «+», the five JSON-editor tiles |
| `RoutingChip` | outlined 44dp pill under the ring; fades through on text change |
| `SetRow` | a saved routing set in the server-row dress (40dp mark, name + hint, bare glyphs) |
| `RuleListCard` | one list of rules: count, add row, five entries then «Показать все» |
| `JsonEditor` + `ActionTileBar` | mono editor, `ProblemCard`, `DirtyPill`, five tiles whose labels shrink rather than wrap |
| `UsagePills` | 28dp `neutralBg` chips at 8dp radius (not pills), mono `labelSmall` |
| `PowerRing` | 176dp, 4dp stroke: outline idle, turning arc while connecting, `okDot` up |
| `BindingsBar` / `Meter` | 6–8dp track, accent fill, `errorDot` when full, travelling segment while pending |
| `Notice` / `NoticeCard` | one-line plate, `info` tone for anything that only needs attention |
| `Fields` | 44dp pill inputs; multiline is a 16dp card from 112dp |
| `KeyField` | paste / file / QR, then a key table with «Сменить ключ» |
| `QrScanner` | full-screen black camera, 260dp frame, multi-part keys, «Из фото» |

Reuse is the rule, not a preference: routing sets borrow the server row and the 2dp-seam
segmentation (`RoutingConfig.kt:458`), key and profile capsules share one tone table
(`ui/screens/Key.kt:354-366`), and both routing editors share `AppPickerDialog`.

## Icons

`SenIcon` (`ui/components/Icons.kt:30-82`) has two renderings: legacy stroke vectors on a
24 grid at 1.75 stroke, and Material Symbols on a 960 grid for `MODERN`
(`Icons.kt:92-164`). Sizes: 24dp in tiles and icon buttons, 22dp in row marks, 20dp
inline, 18dp in buttons, 16dp in chips, 14dp in usage pills. `GitHub` and `Pulse` are
special cases and ignore the vector path.

## Accessibility

- 48dp is the target for anything pressable; some rows fall short today (see below).
- A decorative capsule says what it means for a reader that cannot see the colour:
  `clearAndSetSemantics { contentDescription = … }` on the key state, days and usage pills.
- Every icon-only control has a Russian `contentDescription`; state goes to
  `stateDescription`; roles are set (`Button`, `Switch`, `RadioButton`, `Tab`, `Checkbox`,
  `DropdownList`). A disabled switch keeps its semantics so it can explain itself.
- Text that must not jump is one line with ellipsis; a route's JSON tile shrinks its label
  instead of wrapping.

## Known deviations

Honest, because a new screen copies what it sees:

- Three card radii in use: 28 (`cardCorner`), 24 (`shapes.large` on key/profile sections
  and the server bar), 16 (`shapes.small` on notices and small tables).
- `segmentShape` is duplicated in `SetRow.kt` and `ui/screens/Tunnels.kt`.
- Some targets are under 48dp: `RowAction` and `Segmented` 40dp, `TextChip` 40dp,
  `RoutingChip` 44dp, inputs 44dp; the server bar's ping passes 36dp into a component that
  appends 48dp.
- The type comment claims nothing below 12sp, but 11sp and 10sp appear in `Key.kt`,
  `Settings.kt` and `JsonEditor.kt`.
- Sheet paddings drift by screen (12dp content vs 16dp pinned button in the routing
  sheet).
- `PAGE_OUT_MS` / `PAGE_IN_MS` are dead: page changes are a hard cut.
