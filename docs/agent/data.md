# Stored data

Everything lives in `filesDir`, all of it JSON through `data/JsonFile.kt` unless said otherwise.

| File | Owner | Contents |
|---|---|---|
| `settings.json` | `SettingsStore` | `UiSettings`: routing, active set name, units, traffic view, dismissed notices, wallpaper settings, update preferences |
| `settings.v1.bak` | `SettingsStore` | the file as it was before the first write in the nested routing format |
| `routing-profiles.json` | `RoutingProfilesStore` | named routing sets |
| `subscriptions.json` | `SubscriptionStore` | master keys, public facts only |
| `accounts.json` | `SubscriptionStore` | MA7 logins (a login with an access token replaces the same one without) |
| `tunnels.json` | `TunnelStore` | tunnels, including `source` for a key's servers |
| `secrets.bin` | `SecretStore` | tunnel keys, preshared keys, master-key auth keys — AES-GCM, key in Android Keystore |
| `devices.json` | `DevicesFileStore` | cached device lists per key, for the «Ключ» screen |
| `ma7.json` | `Ma7FileStore` | the MA7 profile and payment state |
| `wallpaper.json` | `WallpaperStore` | chosen wallpaper, palette, blur |

## JsonFile guarantees

- A write goes to `<name>.tmp`, is flushed and `fsync`-ed, moved atomically, then the directory is synced.
- An unreadable document is **never** silently replaced: the first copy of the bytes is kept as
  `<name>.bad`, a line goes to the journal, and `StoreHealth` shows a notice on the main screen.
- If the main file is broken but `<name>.tmp` decodes, the temp file becomes the real one — that is the
  remains of a write killed mid-flight.
- Reading never writes. Defaults are for the current session only until something is saved.

`JsonFile(file, serializer, what: String? = null, log: ((String) -> Unit)? = null, default: () -> T)` —
`default` is last on purpose: a trailing lambda must not land in `log`.

## settings.json

`UiSettings` is sanitized on every `SettingsStore.update`: the routing goes through `sanitizeRouting`, the
rest through `sanitized()`. If the routing does not parse (a half-typed line), the store keeps the previous
valid value, so neither the tunnel nor the file ever sees an invalid plan.

- `routing` is stored nested: `simple {kind, sites[], apps[]}`, `through {sites[], apps[]}`,
  `bypass {sites[], apps[]}`, `block {sites[]}`, `final`, `rules[{name, action, lines[], enabled}]`.
  The reader also accepts the flat shape (`proxy`/`direct`/`block` as text, `sites`/`lines` as text) and
  always returns the nested one.
- Whole-line `#` comments are kept as list entries; they are not rules and do not count towards limits.
- `processName:` lines in text lists are lifted into `apps`.
- `routing.name` is constant («По умолчанию»): the sanitizer ignores whatever the input says. The active
  set's real name lives in `activeRoutingSet`, not inside `routing`.
- `routingUnread` is `true` after reading a routing that could not be parsed; the file keeps those bytes
  until the person saves new rules. The «Конфигурация» screen shows a notice while it is set.
- `settings.v1.bak` is written only when the file on disk is the true old shape and no backup exists yet.

## routing-profiles.json

`{version: 1, active: string|null, items: [{name, savedAt, routing}]}`. Names are trimmed, at most 40
characters, unique case-insensitively. `replace` keeps the item's position; renaming the active set moves
the active name with it; a dangling `active` reads as `null`. A file from a newer `version` reads as empty
rather than guessing.

Sets that ship with the application are read from `assets/routing/*.json` (one file per preset, e.g.
`routing/rossiya.json` for «Россия»), each with a `revision` inside and the same number in
`ROUTING_PRESETS`. `seedRoutingPresets` adds a set the phone does not have, and refreshes one whose
recorded revision is behind the build's — the settings keep `routingPresetRevisions` (name → revision).
When the rules on the phone differ, they are kept beside the new set as «… (прежняя)» rather than
dropped. A set the person deletes stays deleted: its revision is still recorded, so a new build of the
same revision does not bring it back, and a set already at this revision is not even read. A broken or
missing asset is logged. A seeded set is never activated by itself — `routing` and `activeRoutingSet`
stay as they were.

## subscriptions.json

`Subscription`: `id`, `linkId = sha256(signPub || secret)`, `name`, addresses, TLS pin, `signPub`, device
number, `lastTs`, `appliedRev`, `endpoints`, `status`, `checkedAt`, `tunnels` (server id → tunnel id and
PSK hash), `limits`, `login`. **No secrets**: the auth key is in `secrets.bin` under `sen-<id>`, the link's
secret is not stored at all (which is why a `sen://` link cannot be re-emitted from the app).

`limits` may be absent: `{expiresAtMs, limitBytes, usedBytes, blocked}`; the server sends them only for a
limited key, and `used_bytes` can move without a new `rev`.

## Rules

- New state goes through `JsonFile`, not through raw `File` writes.
- Never put a secret into `settings.json`, `tunnels.json` or `subscriptions.json`.
- A format change needs: a reader that takes both shapes, a backup before the first write, and tests with
  a real file of the previous version (`app/src/test/resources/settings-0.9.2.json` is the pattern).
- An older build cannot read arrays in `routing`: rolling back to 0.9.2 wipes the settings, and the only
  way back is `settings.v1.bak`.
