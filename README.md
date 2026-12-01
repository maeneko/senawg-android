# SenAWG for Android

Another AmneziaWG client for Android — master keys, routing sets and a tunnel that keeps itself current.
Routing sets: the default rules, a built-in Russia set and your own — with import from a file.
A blocked key, the subscription running out and a payment reach the tray while the app is closed: a 15-minute poll, no FCM.

## Requirements

Android 8.0 (API 26) or newer. Building needs JDK 21+, Android SDK 36 with NDK 29, Go 1.25+ with gomobile.

## Building

```shell
./scripts/build-engine.sh        # engine → app/libs/engine.aar, once and after engine changes
./gradlew :app:assembleRelease
```

The version lives in `app/build.gradle.kts` (`versionCode = major·10000 + minor·100 + patch`).
Signing reads `~/.config/senawg-android/signing.properties`; without it the release build is unsigned.

Tests: `./gradlew :app:testDebugUnitTest`.

## Used libraries

- [amneziawg-go](https://github.com/amnezia-vpn/amneziawg-go) — the engine, wrapped in `engine/` and bound with gomobile
- [Jetpack Compose](https://developer.android.com/compose) and [Material 3](https://m3.material.io) — the UI
- [haze](https://github.com/chrisbanes/haze) — the frosted bar over the wallpaper
- [CameraX](https://developer.android.com/media/camera/camerax) and [ML Kit](https://developers.google.com/ml-kit) — QR scanning
- [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) — the stores, shared in shape with the desktop app

## License

GPL-3.0-only — see [LICENSE](LICENSE).

## Docs

`AGENTS.md` — for agents and newcomers: boundaries, commands, invariants, traps.
`docs/agent/` — architecture, data, testing, design, style.
