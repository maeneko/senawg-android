# Traps

Mistakes already made in this repository. Each one cost a debugging session.

1. **`git commit -am` skips new files.** A commit went out without a new class and the build broke later.
   After committing, check `git show --stat HEAD` names every file you touched.

2. **A half-typed routing line used to wipe every rule.** `SettingsStore.update` runs `sanitized()`, and one
   unparsable line sent the whole routing to defaults. Now the store keeps the previous valid `routing` when
   the incoming one does not parse — do not remove that branch, and keep
   `aHalfTypedLineKeepsTheRulesThatWereThere` green.

3. **`routing.name` is not data.** The sanitizer ignores the input name and returns «По умолчанию»; the JSON
   editor hides the field; a set's name lives in `activeRoutingSet` and in `routing-profiles.json`. Do not
   "restore" the field — the desktop reads it, but on Android it is decoration.

4. **A rejected edit must not take the set out of force.** `RoutingEdit.applyManualRouting` compares the
   store's value after `update`; only an accepted change clears `activeRoutingSet`. A half-typed line once
   dropped the active set.

5. **`JsonFile` parameter order matters.** `default` is the last parameter. When it was not, a trailing
   lambda bound to `log` and every store silently logged instead of defaulting.

6. **An unreadable file must not be overwritten on read.** Reading returns defaults for the session; nothing
   is written until the person saves. `subscriptions.json` on a real phone was found as 944 NUL bytes with a
   valid size — a write that never reached the disk. Hence `fsync`, the directory sync and `<name>.bad`.

7. **A rollback to 0.9.2 wipes settings.** Its decoder cannot read arrays in `simple.sites`/`rules[].lines`
   or `block` as an object, so it falls back to defaults and the first write makes that permanent. The only
   way back is `settings.v1.bak`. Any further format change needs a backup and a both-shapes reader.

8. **`routingKey` is a contract, `androidRoutingKey` is not.** The first must match the desktop exactly or the
   goldens break. The second adds `simple.apps`, because a change of per-app rules must mark the tunnel stale.
   Editing one and forgetting the other makes the tunnel keep old rules.

9. **Rules are frozen while a tunnel is up.** `routingLocked(activeId, serviceUp)` covers the gap where the
   service is already running but `activeId` is still null; `activeId != null` alone was not enough. The
   «Конфигурация» screen and the sheet both take the combined flag.

10. **Round-tripping rules through the desktop loses `#` notes and `simple.apps`.** The desktop drops comment
    lines on read and knows nothing about Android packages. Fine for a routing bundle, not fine for a backup.

11. **Release APKs are not debuggable.** `run-as` fails, and so does reading `filesDir` from adb. Build debug
    for inspection (same key, data survives), or use the emulator.

12. **Coordinates drift.** Taps by remembered numbers hit the wrong control after a layout change, once opening
    the app picker instead of the routing chip. Always read `bounds` from a fresh dump. In the JSON editor bar
    only the icon square is clickable, not its label.

13. **Two devices are attached.** Without `-s`, adb picks one at random — the emulator and the phone have
    different layouts and different data.

14. **Not every string is in the dump.** Usage pills, key capsules and the JSON editor are drawn with
    semantics or canvas text. Verify them on a screenshot, not on `uiautomator`.

15. **`SettingsStore` writes late.** It batches writes with a 250 ms delay; `flush()` exists but production
    code never calls it, so a process death right after a change can lose it. Tests that read the file must
    flush first.

16. **Two owners of the active set.** Applying a set writes `routing` *and* the active name; a manual edit
    clears the name only when accepted; deleting the active set clears it too. Any new writer must keep all
    three in step, or the chip on the main screen lies.
