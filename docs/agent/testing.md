# Testing

## Unit tests

```bash
./gradlew :app:testDebugUnitTest --rerun-tasks
```

Results: `app/build/test-results/testDebugUnitTest/*.xml`. As of 0.9.3 there are 339 tests in 32 suites.
Names are sentences about behaviour (`aHalfTypedLineKeepsTheRulesThatWereThere`), not method names.

Tests mirror the code: `core/…`, `data/…`, `ui/…`. A file with logic gets a test file; `ui/*Logic.kt` and
`ui/components/*Test.kt` cover what composables only draw.

## Golden files

`app/src/test/resources/golden.json` is generated from the desktop's real TypeScript by
`../awg-test/scripts/dump-golden.mjs`:

```bash
node scripts/dump-golden.mjs ../senawg-android/app/src/test/resources/golden.json
```

- `RoutingGoldenTest` compares `sanitizeRouting` with it, ignoring `routing.name` (Android's name is
  constant and not part of the contract).
- `core/config/GoldenTest` does the same for key parsing, `SenGoldenTest` for subscription parsing.
- `routingKey` must match the desktop line for line; `androidRoutingKey` is the Android-only variant that
  also covers `simple.apps`. Do not "fix" one without the other.
- Regenerating the file is a desktop-side change: run the script there, then copy.

## Error catalogue

`core/errors/ErrorCatalog.kt` is generated from `../awg-test/src/shared/errorCatalog.ts`:

```bash
node scripts/gen-errors.mjs          # rewrite
node scripts/gen-errors.mjs --check  # must match
```

An unknown code renders as `ERR-00`; new texts are added on the desktop side first.

## Fakes

- `FakeSenServer` speaks the `/sub/v1` protocol in tests: `configExtra` adds fields to the config answer,
  `configDelayMs` slows it down, and it can issue a second key to exercise rekey paths.
- `JvmSenCrypto` signs and verifies on the JVM, so `SenManagerTest` runs without Android.

## Device checks

Both are attached; always name the target.

```bash
A=(~/Library/Android/sdk/platform-tools/adb -s 35161FDH30034Z)   # Pixel 7 Pro, real
A=(~/Library/Android/sdk/platform-tools/adb -s emulator-5554)    # AVD senawg-api36

"${A[@]}" install -r app/build/outputs/apk/debug/app-debug.apk
"${A[@]}" shell am force-stop org.maeneko.senawg
"${A[@]}" shell am start -n org.maeneko.senawg/.MainActivity
"${A[@]}" shell uiautomator dump /sdcard/ui.xml && "${A[@]}" shell cat /sdcard/ui.xml
"${A[@]}" exec-out screencap -p > /tmp/shot.png
"${A[@]}" shell input tap 540 1300          # coordinates from the dump's bounds, never from memory
"${A[@]}" shell input keyevent 4            # back
```

`input text` handles `://`, letters and digits; a space must be written `%s`. Quotes around the argument.

What a UI dump does **not** show: the usage pills, the key capsules (both use `clearAndSetSemantics`), the
JSON editor's text, and any text drawn inside a canvas. Check those on a screenshot.

A debug build also accepts commands (see `DebugReceiver`):

```bash
"${A[@]}" shell am broadcast -n org.maeneko.senawg/.DebugReceiver -a org.maeneko.senawg.debug.CONNECT
```

Actions: `IMPORT --es link …`, `CONNECT`, `DISCONNECT`, `SEN_REFRESH`, `SEN_WORK`, `SEN_UNBIND`, `QR_IMAGE`,
`STATE`. The receiver is protected by the `DUMP` permission, which only adb shell holds.

## Release versus debug

A release APK is not debuggable: `run-as org.maeneko.senawg` fails there. To inspect `filesDir` on a real
phone, build a debug APK (same signing key, data survives `install -r`) or attach to the emulator.

## Safety

- Destructive checks (zeroing a store, broken JSON, permissions) belong on the emulator. A real phone holds
  a live key and a working tunnel.
- After a check that changed user data, put it back: settings, the traffic view, the VPN state.
- A key's `sen://` link is a live secret: do not paste it into logs, issues or test fixtures.
