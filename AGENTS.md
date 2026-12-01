# AGENTS.md — SenAWG for Android

An AmneziaWG client: Kotlin + Jetpack Compose, with the same Go engine as the desktop build, wrapped
through gomobile. The desktop app in `../awg-test` is the reference for behaviour — error texts, the
settings format and the routing rules are checked against it.

This file is the entry point for agents: where things live, what must not break, how to verify.
Details live in `docs/agent/`.

## Hard boundaries

- `engine/` is a Go module (`amneziawg-go` plus the gomobile API). Touch it only for engine work, and
  rebuild with `./scripts/build-engine.sh` afterwards — Gradle ships whatever `app/libs/engine.aar` holds.
- Secrets: the release keystore lives outside the repository (`~/.config/senawg-android/`), tunnel keys
  live in `secrets.bin` under Android Keystore. Never log them, never print them in tests, never commit them.
- Cross-repo contracts: `golden.json`, `core/errors/ErrorCatalog.kt`, the routing bundle format and
  `routingKey`. Change them only together with `../awg-test`.
- `git commit -am` misses new files. Commit with `git -c commit.gpgsign=false`, no `Co-Authored-By`,
  no mention of Claude.

## Commands

```bash
./scripts/build-engine.sh            # engine -> app/libs/engine.aar (needs gomobile)
./gradlew :app:testDebugUnitTest     # unit tests, JVM, no device
./gradlew :app:assembleDebug         # debug APK, every ABI
./gradlew :app:assembleRelease       # release APK: R8, arm64 + armeabi-v7a, signed from ~/.config/…
(cd engine && go test ./...)         # engine tests
node scripts/gen-errors.mjs --check  # ErrorCatalog.kt still matches the desktop catalogue
```

CI (`.github/workflows/ci.yml`) runs: `go test ./...` → `./scripts/build-engine.sh` →
`./gradlew :app:assembleDebug :app:testDebugUnitTest`.

## Repository map

| Path | Responsibility |
|---|---|
| `SenawgApp.kt` | composition root: `Graph` holds stores, managers, transports, `scope` |
| `MainActivity.kt`, `ui/AppRoot.kt` | entry point, header, bottom bar, screen routing, notices |
| `ui/AppViewModel.kt` | everything the screens read: tunnels, keys, notices, routing, settings |
| `core/` | pure Kotlin, no Android: key parsing, routing rules, manager state, formats, errors |
| `data/` | JSON stores in `filesDir`, `JsonFile`, `StoreHealth` |
| `vpn/` | `AwgVpnService`, network monitor, tile, APK install, HTTP transports |
| `ui/screens/`, `ui/components/`, `ui/theme/` | Compose screens, shared pieces, design tokens |
| `app/src/debug/…/DebugReceiver.kt` | adb-driven test commands (guarded by the `DUMP` permission) |
| `tools/testserver/`, `tools/update-demo/` | a local server and a fake update site |

Data flow "settings → engine": `SettingsStore` → `AwgVpnService` → `RoutingPlan`/`RouteCalc` →
`VpnService.Builder`; DNS-level rules go into the Go engine. See `docs/agent/architecture.md`.

## Data invariants

Short form; the full picture is in `docs/agent/data.md`.

- `settings.json` — `UiSettings`. `routing` is stored **nested** (`through`/`bypass`/`block` with arrays);
  the reader also accepts the old flat shape. `settings.v1.bak` is the copy taken before the first write
  in the new format.
- `routing-profiles.json` — named routing sets, kept apart from `settings.json`.
- Ready routing sets ship in `assets/routing/*.json`; `seedRoutingPresets` adds them and refreshes the ones
  behind the build's `revision` (`routingPresetRevisions` in settings), keeping the phone's own copy beside it
  as «… (прежняя)»; it never activates them, and a deleted preset stays deleted.
- `subscriptions.json` — public facts about a master key only; the account's secrets live in `secrets.bin`.
- An unreadable file is never overwritten silently: `<name>.bad` keeps the bytes, the journal gets a line,
  the main screen gets a notice.

## Verification

`docs/agent/testing.md` has the commands, the addresses and what the UI dump cannot show. In short:

1. Logic goes to `core/` or `ui/*Logic.kt` and comes with unit tests — not into a composable.
2. Device checks: emulator `senawg-api36` (`emulator-5554`), real phone `35161FDH30034Z`. Both are attached,
   so **always** pass `-s <serial>`.
3. Tap by `bounds` from `uiautomator dump`, never by remembered coordinates.
4. A release APK is not debuggable: `run-as` works on the debug build only.

## Changing things

- A test next to every change; a user-visible feature also gets a line in `README.md` (the status section).
- Version in `app/build.gradle.kts`: `versionCode = major*10000 + minor*100 + patch`.
- No leftover `Log.*`, temporary flags or commented-out code.
- A new screen follows `docs/agent/design.md` (tokens, shell, where a surface goes); the
  rest of the house style — `docs/agent/style.md`.
- UI strings are Russian and follow the tone of the existing screens: no «!», no «успешно».

## Traps

The full list is in `docs/agent/traps.md`. The expensive ones:

- `SettingsStore.update` sanitizes: a half-typed routing line must not reset `routing` (the store keeps
  the last valid value), or one keystroke wipes every rule.
- `routing.name` is neither editable nor read from a file: it is always «По умолчанию».
- `activeRoutingSet` is cleared only when the store **accepts** an edit.
- `JsonFile` takes `default` as its last parameter; otherwise a trailing lambda lands in `log`.

## Documents

| File | Contents |
|---|---|
| `README.md` | the product: features, build, release, local test server |
| `docs/agent/architecture.md` | layers, data flows, where state lives |
| `docs/agent/data.md` | files in `filesDir`, formats, migrations, backups |
| `docs/agent/testing.md` | unit tests, golden files, device checks |
| `docs/agent/design.md` | design tokens, motion, shell, component inventory |
| `docs/agent/style.md` | how code is laid out, named, commented and tested |
| `docs/agent/traps.md` | mistakes already made here |
| `docs/routing-config-ui.md` | the «Конфигурация» screens spec (long, still relevant) |
| `../awg-test/docs/` | desktop: `routing.md`, `errors.md`, `installer.md`, platform notes |
