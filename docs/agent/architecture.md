# Architecture

Four layers, dependencies point inwards. Android types never appear in `core/`.

```
ui/  ──►  AppViewModel  ──►  core/            (pure Kotlin, unit-testable)
 │                              ▲
 └──►  data/  ──────────────────┘
vpn/  ──►  core/ + data/        (the only place that talks to Android system APIs)
```

## Composition root

`SenawgApp.kt` builds one `Graph` for the process: `scope` (application-lifetime coroutines), the stores
(`SettingsStore`, `TunnelStore`, `SubscriptionStore`, `RoutingProfilesStore`, `SecretStore`, `Ma7FileStore`,
`WallpaperStore`), the managers (`TunnelManager`, `SenManager`, `Ma7Notices`, `Updater`), the transports
(`HttpSenTransport`, `HttpMa7Transport`, `HttpUpdateTransport`) and the log. Screens never create stores.

## State and UI

- `AppViewModel` exposes `StateFlow`s and commands. It owns `RoutingConfigState` (the draft of the two
  «Конфигурация» tabs) and the auto-reconnect series.
- `AppRoot` draws the header, the bottom bar and the notices, and switches screens on `View`.
- A screen gets data and callbacks, nothing else. Rules that need tests live in `ui/*Logic.kt`
  (`RoutingConfigLogic`, `RoutingEdit`, `KeyLimits`, `UsagePills`) as pure functions.

## Flow: connect

UI → `TunnelManager.start(id)` → VPN permission → `AwgVpnService` → `ServiceBackend` (gomobile) →
`RoutingPlan` (`parseRouting` → `unsupportedRules` → `resolveRouting`) → `RouteCalc.builderRoutes` →
`VpnService.Builder` (`addAllowedApplication`/`addDisallowedApplication` for per-app rules). Process-name
rules are stripped before the engine sees them: the Go matcher has no process table, the system does it.
`NetworkMonitor` reports changes; `TunnelManager.networkChanged()` re-establishes the tunnel.

## Flow: master key

`SenManager` registers a device from a `sen://` link, keeps the tunnels the key describes current, and
tracks the plan:

- poll every 15 min per key, jittered ±10 %, reconciled once a minute;
- `pollNow(reason)` is throttled to one request per key per 60 s (resume, network back);
- `refresh` de-duplicates in-flight requests; `beforeConnect` waits up to 15 s for one, then does its own;
- `REKEYED` reconnects; `APPLIED`/`PENDING` do not;
- `limits` (end, traffic, block reason) are patched even when `rev` did not change.

## Flow: routing configuration

`SettingsStore` sanitizes on every update and keeps the last valid `routing` if the incoming one does not
parse. `RoutingProfilesStore` keeps named sets. A screen edit goes through `RoutingEdit.applyManualRouting`,
which clears `activeRoutingSet` only when the store accepted the change and drops the set in the profiles
file. Applying a set writes `routing`, sets the active name and reconnects if a tunnel is up.

While a tunnel runs the routing is read-only (`routingLocked(activeId, serviceUp)`), because rules are
compiled when the tunnel starts. The stale-routing notice plus `AutoReconnect` (60 s, at most 3 attempts,
quiet for 120 s after a success) stays as a safety net for edits that still slip through.

## Flow: notices

Three sources merge into `AppNotice`: MA7's notice centre (`Ma7Notices`, refreshed every 5 min, on resume
at most every 2 min), the app's own state (revoked key, stale routing, store problems from `StoreHealth`),
and confirmations. Dismissed ids live in `UiSettings.dismissedNotices`; MA7 ids carry the login, never the
token.

## Flow: update

`Updater` states: idle → checking → available → downloading (pausable, resumes with `Range`) → ready →
installing. `UpdateSource` fetches `/api/page/downloads/android`, verifies the Ed25519 signature of the
manifest with the desktop's key, downloads with resume, and `ApkInstaller` hands the file to the system
installer. Automatic download only off mobile networks; the install is always a tap.

## UI conventions

- `SenButton` (48 dp, full pill, `BtnVariant.Text` for links), `SenIconButton` (48 dp), `SenIcon` for every
  glyph — legacy and Material Symbols variants both exist.
- Spacing from `SenDimens` and `screenMargin()`; corners from `PillShape` and `MaterialTheme.shapes`.
- Colour from `MaterialTheme.sen` tokens; no hard-coded hex.
- A value shown as a capsule is drawn with `clearAndSetSemantics`: it will not appear in a UI dump.
