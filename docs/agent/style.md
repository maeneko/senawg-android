# Code style

What the code does, not what a linter would want: the repository has no formatter and no
lint step, so these rules are kept by reading the neighbours. Copy the file you are editing
before copying this page.

## Layout and naming

- Three files sit in the root package: `SenawgApp.kt` (the `Graph`), `MainActivity.kt`,
  `SenRefreshWorker.kt`. Everything else is in a subpackage: `core/` (pure Kotlin, zero
  `import android.*`), `data/` (JSON stores), `vpn/` (the only layer that talks to the
  system), `ui/{screens,components,theme,wallpaper}`.
- Files are named per **area**, not one type each: `core/config/Model.kt` holds six related
  types, `core/sen/SenStore.kt` four interfaces. A concept with its own rules gets its own
  file (`Cidr.kt` 25 lines). Large files are accepted: `RoutingRules.kt` 903 lines,
  `SenManager.kt` 780.
- Names are `<Domain><Role>` — the thing first, what it is last: `SettingsScreen`
  (Settings.kt:143), `TunnelsScreen`, `WelcomeScreen`; `PayDialog` (Pay.kt:51),
  `KeysDialog`; `RoutingSheet`, `ServerSheet` (Tunnels.kt:265,323); `LogsPanel`,
  `SettingsTabs`; `UpdateCard`, `ServerBar`, `KeyPill`. Long-lived objects are
  `<Domain>Manager` (`TunnelManager`, `SenManager`) or a plain noun (`Updater`,
  `Ma7Notices`, `NetworkMonitor`, `AutoReconnect`). A store is an interface in `core/`
  plus `<Domain>FileStore` in `data/` (`SubscriptionStore` vs `FileSubscriptionStore`); the
  concrete file stores keep the bare name (`SettingsStore`, `TunnelStore`,
  `RoutingProfilesStore`).
- Logic that does not need Compose lives in the **root of `ui/`**, not in `screens/`:
  `KeyLimits.kt` (imports `core.*` only), `RoutingEdit.kt`, `RoutingConfigLogic.kt`,
  `RoutingFiles.kt`. `RoutingConfigState.kt` is the deliberate exception — it is a
  `mutableStateOf` holder.
- Composables used by one screen stay `private` in that file (nine in `Settings.kt`);
  shared ones are public in `ui/components/`.
- `internal` is for pieces shared across files in the same layer (`PayDialog`,
  `splitApps`/`joinApps`/`withApps` in RoutingEditor.kt:219-233) and for `core` internals
  (`string()` / `integer()` in SenConfig.kt:17-28).
- `modifier: Modifier = Modifier` is the last data parameter, before trailing lambdas.
- No `@Preview` anywhere: UI is checked on a device (`docs/agent/testing.md`).

## Comments and KDoc

- Prose is English, 1–3 sentences, about **why**. Russian appears only where a UI string is
  quoted (`KeyLimits.kt:94`, `Format.kt:29`).
- House voice: `SenawgApp.kt:88` — "The app's long-lived objects: they outlive the screen,
  because the tunnel does."; `JsonFile.kt:18-28` explains the write order by what it
  prevents; `RoutingEdit.kt:7-12` explains why the rules are frozen under a live VPN.
- Cross-repository facts point at the other side inline: "(the desktop's
  components/ErrorText.tsx)" (ErrorText.kt:32), "(src/shared/types.ts)" (Model.kt:7).
- `@param` / `@return` are almost absent; one `@return` in the whole UI logic set
  (RoutingEdit.kt:21). The KDoc says the same thing in prose.
- Inline `//` marks the reason at the point of use, not the mechanism
  (`SettingsStore.kt:73-74`, `SenawgApp.kt:276`).

## Types and data

- `@Serializable data class`, and a default for every field that may be missing from a file
  or a response (`UiSettings` — 22 defaulted fields; `SenLimits.expiresAtMs = null` means
  "the server did not say").
- Reading is deliberately lenient: `appJson` = `ignoreUnknownKeys`, `encodeDefaults`,
  `explicitNulls = false`, `coerceInputValues` (`data/JsonFile.kt:13-18`). A stricter reader
  would turn an older or newer file into data loss.
- Enums that reach the wire carry `@SerialName`. Domain enums are SCREAMING (`ACTIVE`,
  `EXPIRED`); UI-only enums are PascalCase (`BtnVariant { Filled, Tonal, Danger }`,
  `View { Tunnels, Key, … }`, `RingState`).
- State is `val`-only and changes through `store.update { it.copy(...) }` — never by mutating
  a model in place.
- Collections: `List` for ordered rules, `Set<String>` where order is meaningless,
  `LinkedHashSet` / `LinkedHashMap` where deduplication must keep the first-seen order.
- Choose the narrow type: `ByteUnits`, `TrafficView`, `BlockReason` instead of strings and
  booleans.

## Errors

- Throw `AppError(ErrorCode.X)`; the message reads «КОД: текст», and `detail` goes to the
  journal only (`core/errors/AppError.kt:22-29`).
- For the log: `failureLine(e)` → `«[КОД] текст · подробности»`; for the screen:
  `ErrorText(text)`.
- The catalogue `core/errors/ErrorCatalog.kt` is **generated** from the desktop's
  `src/shared/errorCatalog.ts` by `scripts/gen-errors.mjs`. Never edit it by hand;
  `node scripts/gen-errors.mjs --check` fails on drift.

## Concurrency

- One process-wide scope: `Graph.scope = CoroutineScope(SupervisorJob() +
  Dispatchers.Main.immediate)`, passed into every manager. Stores own a private IO scope
  with a 250 ms write debounce (`SettingsStore.kt:28,60,64`). UI commands use
  `viewModelScope`; `AwgVpnService` uses local `withContext`.
- Exposing state: `private val _x = MutableStateFlow(...)` and `val x: StateFlow<T> = _x`.
  The raw upcast is the norm (`SenManager.kt:161-162`, `TunnelManager.kt:75-76`);
  `asStateFlow()` appears twice. Derived state uses `stateIn(..., SharingStarted.Eagerly)`
  and `combine(...)`.
- Locks are chosen by the kind of state: `@Synchronized` for file I/O, `synchronized(lock)`
  for in-memory maps, one `Mutex` per master key, `@Volatile` for flags read across threads.
- Anything time- or randomness-dependent takes it as a parameter — `now: () -> Long`,
  `random: () -> Double` — so tests can drive it. `jittered(intervalMs, random)` is a pure
  function because of this.
- Compose reads state only through `collectAsStateWithLifecycle()` in `AppRoot`; screens get
  values plus callbacks.

## Formatting and tooling

- `kotlin.code.style=official` is the only formatting statement in the repository
  (`gradle.properties:4`). There is no `.editorconfig`, ktlint, detekt, spotless, `lint {}`
  block or lint step in CI — nothing enforces anything.
- Line width is about 120 characters by habit (KDoc mean 96–114); nothing trims long lines,
  and some are 220–320 characters. Only `Icons.kt` is far beyond, because of path data.
- Versions are inline string literals in the build files; there is no `libs.versions.toml`,
  and no explicit `jvmTarget`.

## Tests

- `@Test fun aHalfTypedLineKeepsTheRulesThatWereThere() {` — the name is a sentence about
  behaviour, and the annotation stays on the same line as `fun`.
- JUnit4 only (`org.junit.Test`, `org.junit.Assert.*`); no `kotlin.test`. `assertThrows`
  where it fits, a small reified `assertFailsWith` where it does not.
- Fakes, never mocks: a private class beside the test, or the shared `FakeSenServer` with
  in-memory ports. Time and randomness come from the injected lambdas.
- Coroutine code is tested with `runTest` plus `advanceTimeBy` / `runCurrent`; file stores
  are tested against real temporary directories.
- Golden data lives in `app/src/test/resources/golden.json` and is compared by
  `GoldenTest`, `RoutingGoldenTest`, `SenGoldenTest`.

## Strings

- UI text is Russian, inline in the composable (448 «…» literals). `strings.xml` holds five
  entries, only because notifications need resources. There is no `stringResource(` in
  screens.
- Quotes are guillemets «…», and «ё» is used. Tone is a neutral statement of state:
  «Активен», «Нет связи», «Срок истёк», «Заблокирован».
- Counts, dates and bytes go through `core/format/Format.kt`: `plural(n, one, few, many)`,
  `formatBytes`, `formatDate`, `formatStopwatch`, `formatAgo`. Hand-written plurals are a
  defect.
- A decorative glyph gets `contentDescription = null`; a value duplicated on screen (a
  capsule) is exposed with `clearAndSetSemantics` so a reader hears one sentence.

## Known deviations

Written down because a new screen copies what it sees:

- `ErrorKind` in the generated catalogue is never read in Kotlin — it mirrors the desktop.
- Three UI strings end in «!» despite the tone rule: `Report.kt:114`, `Welcome.kt:192`,
  `Welcome.kt:228`.
- Section headers come in three styles: `// ── … ──` (79 chars, `SenManager.kt` only),
  `// ---- …` (`RoutingConfigLogic.kt` and tests), and none at all in most files.
- `asStateFlow()` is used twice while the same thing is done by raw upcast elsewhere;
  `Graph.appliedRouting` is a public `MutableStateFlow`.
- Enum casing is by layer, and `KeyState` is the exception: a UI enum in SCREAMING because
  it maps the wire `BlockReason`.
- "`ui/*Logic.kt`" is only partly true — `KeyLimits.kt` and `RoutingEdit.kt` have no suffix,
  and `UsagePills.kt` is in `ui/components/`.
- About 120 characters is the target width, but 5–10 % of lines in large screens exceed it.
