# SenAWG для Android

Клиент [AmneziaWG](https://github.com/amnezia-vpn/amneziawg-go) для проекта [SenAmnesia](https://amnesia.ma7neko.ru/):
Kotlin, Jetpack Compose, ядро — тот же `amneziawg-go`, что в десктопной версии
([SenAWG](https://github.com/maeneko/SenAmneziaWG)), собранное через gomobile.

Статус: **этап 1 из 5** — ядро VPN. Работают ключи `vpn://` и `.conf`, подключение, статистика, журнал, смена сети, плитка
быстрых настроек. Ключи `sen://`, маршрутизация по сайтам и приложениям, профиль MA7 и самообновление — следующие этапы.

## Что внутри

| Каталог | Что |
|---|---|
| `engine/` | Go-модуль: `amneziawg-go` на дескрипторе от `VpnService`, защита сокетов, gomobile-API (`org.maeneko.senawg.mobile`) |
| `app/core/` | Чистая логика без Android: разбор `vpn://` и `.conf`, UAPI, статистика, журнал, `TunnelManager`. Тесты сверяются с эталонами десктопа |
| `app/vpn/` | `AwgVpnService`, монитор сети, проверка связи, плитка быстрых настроек |
| `app/data/` | Хранилища: туннели и настройки — JSON в формате десктопа, ключи — AES-GCM в Android Keystore |
| `app/ui/` | Экраны Compose; тема и иконки взяты с десктопа (`tokens.css`, `Icon.tsx`) |
| `tools/testserver/` | Одноразовый AWG-сервер для проверки клиента без настоящего |

## Сборка

Нужны JDK 21+, Android SDK (platform 36, NDK 29), Go 1.25+, gomobile.

```bash
go install golang.org/x/mobile/cmd/gomobile@latest golang.org/x/mobile/cmd/gobind@latest
./scripts/build-engine.sh        # engine → app/libs/engine.aar
./gradlew :app:testDebugUnitTest # тесты
./gradlew :app:assembleDebug     # отладочный APK
./gradlew :app:assembleRelease   # релизный APK (R8); подпись — из ~/.config/senawg-android/signing.properties
(cd engine && go test ./...)
```

Релизный ключ хранится вне репозитория: `~/.config/senawg-android/{release.jks,signing.properties}`. Потеряете — обновить
уже установленное приложение будет нельзя.

## Эталоны десктопа

Тесты `GoldenTest` читают `app/src/test/resources/golden.json`. Его пишет скрипт десктопного репозитория
(`scripts/dump-golden.mjs` в awg-test) из настоящего TypeScript-кода:

```bash
node scripts/dump-golden.mjs ../senawg-android/app/src/test/resources/golden.json
```

## Проверка на эмуляторе без настоящего сервера

```bash
(cd tools/testserver && go run . -gen legacy -endpoint 10.0.2.2:51820 -out /tmp/e2e)   # client.vpn, client.conf
```

`-gen` — `wireguard`, `legacy` или `2.0`; `-selftest` проверяет сам сервер. В debug-сборке есть приёмник команд для adb
(`app/src/debug`): `adb shell am broadcast -n org.maeneko.senawg/.DebugReceiver -a org.maeneko.senawg.debug.CONNECT`
(`IMPORT --es link …`, `CONNECT`, `DISCONNECT`, `STATE`, …). Он закрыт разрешением `DUMP`: его есть только у adb shell.

## Коммиты

Без подписи и без упоминаний Claude (`CLAUDE.md`).
