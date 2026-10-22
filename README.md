# SenAWG для Android

Клиент [AmneziaWG](https://github.com/amnezia-vpn/amneziawg-go) для проекта [SenAmnesia](https://amnesia.ma7neko.ru/):
Kotlin, Jetpack Compose, ядро — тот же `amneziawg-go`, что в десктопной версии
([SenAWG](https://github.com/maeneko/SenAmneziaWG)), собранное через gomobile.

Статус: **этап 5 из 5** — самообновление (клиентская часть готова; серверу сайта нужен `os=android`). Работают ключи `vpn://`, `.conf` и `sen://` (регистрация устройства, обновление настроек
раз в 15 минут и перед подключением, смена ключа устройства, список устройств, отвязка, отзыв; без связи с сервером ключа
его серверы работают ещё 3 дня с последнего ответа, потом не подключаются — `KEY-21`), подключение, статистика, журнал,
смена сети, плитка быстрых настроек. Ключ можно отсканировать камерой (одиночный QR и серия кодов Amnezia) или взять из фото.
В фоне: настройки `sen://` обновляет WorkManager (раз в 15 минут при сети), системе мешают остановить VPN — `START_STICKY`,
возврат туннеля воркером и запрос на исключение из экономии заряда (Настройки → Приложение → «Разрешения»). Маршрутизация (кнопка под кольцом на главном экране; пока VPN включён — только просмотр): вкладки «Через VPN» и «В обход VPN» — свой список сайтов и приложений у каждой, оба действуют сразу, плюс «Всё остальное»; кнопка «Продвинутые» открывает правила по порядку, они включаются переключателем, а пока выключены — затемнены — правила `domain:`, `suffix:`, `keyword:`, `regex:`, `ip:` по сайтам и сетям (свой DNS-перехват в движке и пересборка интерфейса VPN), `processName:` — по приложениям средствами системы (выбор из списка установленных; в «Простом» режиме приложения — отдельный список). Не поддерживаются `ruleset:`, `processPath:` и блокировка приложений. Вкладка «Профиль» (появляется, когда есть аккаунт MA7): статус и срок подписки, баланс, промокод, оплата по СБП с отслеживанием ответа администратора, покупка и уменьшение числа устройств, пополнение баланса; уведомления MA7 и системные — на главном экране; «Репорт» в журнале (сообщение, журнал за полчаса, данные об устройстве — с предпросмотром перед отправкой). Самообновление (Настройки → Приложение → «Обновления»): приложение само смотрит `/api/page/downloads/android`, скачивает `SenAWG-<версия>-android.apk` с докачкой, проверяет подпись Ed25519 тем же ключом, что у десктопа (`UPDATE_KEYS`), и отдаёт файл системному установщику; автоматически качает только вне мобильной сети, ставит — только по кнопке.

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

## Коды ошибок

Каждая ошибка, которую видит человек, — с кодом из общего с десктопом каталога (`src/shared/errorCatalog.ts` и
`docs/errors.md` в awg-test): на экране «текст КОД», нажатие копирует код; в журнал — `[КОД] текст · подробности`. Всё, чего
нет в каталоге, — `ERR-00`. Коды и тексты меняются только на десктопе; `core/errors/ErrorCatalog.kt` пишет из него скрипт:

```bash
node scripts/gen-errors.mjs          # переписать ErrorCatalog.kt (AWG_TEST — путь к awg-test, по умолчанию ~/Projects/awg-test)
node scripts/gen-errors.mjs --check  # совпадает ли он с каталогом десктопа
```

## Проверка на эмуляторе без настоящего сервера

```bash
(cd tools/testserver && go run . -gen legacy -endpoint 10.0.2.2:51820 -out /tmp/e2e)   # client.vpn, client.conf
```

`-gen` — `wireguard`, `legacy` или `2.0`; `-selftest` проверяет сам сервер. С `-sen-port 40123 -sen-host 10.0.2.2` (и `-sen-tls`
для самоподписанного сертификата с пином в ссылке) сервер заодно отвечает по `/sub/v1` и пишет `sen.link`; `/ctl/bump`, `/ctl/rekey?device=N`,
`/ctl/revoke?device=N` на том же порту меняют ответы сервера. В debug-сборке есть приёмник команд для adb
(`app/src/debug`): `adb shell am broadcast -n org.maeneko.senawg/.DebugReceiver -a org.maeneko.senawg.debug.CONNECT`
(`IMPORT --es link …`, `CONNECT`, `DISCONNECT`, `SEN_REFRESH`, `SEN_WORK`, `SEN_UNBIND`, `QR_IMAGE`, `STATE`, …). Он закрыт разрешением `DUMP`: его есть только у adb shell.

## Коммиты

Без подписи и без упоминаний Claude (`CLAUDE.md`).

## Выпуск

Тег `vX.Y.Z` (должен совпасть с `versionName`) запускает `.github/workflows/release.yml`: сборка движка и APK, подпись APK релизным ключом, подпись обновления (`scripts/sign-update.mjs`, ключ `UPDATE_SIGNING_KEY` — тот же, что у десктопных обновлений) и предварительный релиз на GitHub с `SenAWG-<версия>-android.apk` и `.sig`. Секреты репозитория: `ANDROID_KEYSTORE_BASE64`, `ANDROID_STORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`, `UPDATE_SIGNING_KEY`. Чтобы приложения нашли обновление, файл и `.sig` кладут на сайт в `/downloads/releases/<версия>/`, а `/api/page/downloads/android` отдаёт версию и путь (как для `linux`).
