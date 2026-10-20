#!/usr/bin/env bash
# The update card's whole run on an emulator, as a person sees it, against a stand-in for the site (tools/update-demo/server.mjs):
# found → downloading, slowed so the bar is seen → signature checked → «Обновить SenAWG?» → the system installs it → the app restarts.
# The current debug build goes on first, then a copy of it numbered 99.0.0 is offered, signed with a throwaway key the app is told to
# accept (debug builds only). Run it again for another go: the current build is put back over 99.0.0.
#
#   scripts/update-demo.sh [device] [bytes/s] [stall]      default emulator-5554, 2000000; stall 0.74 holds the download at 74% for good
set -euo pipefail
cd "$(dirname "$0")/.."

dev="${1:-emulator-5554}"
rate="${2:-2000000}"
stall="${3:-}"
port=8787
version=99.0.0
adb=(adb -s "$dev")
work="$(mktemp -d)"
server=
trap '[[ -n "$server" ]] && kill "$server" 2>/dev/null; rm -rf "$work"' EXIT

./gradlew -q :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk "$work/current.apk"
./gradlew -q :app:assembleDebug -PdemoVersionName="$version" -PdemoVersionCode=990000
mkdir "$work/r"
cp app/build/outputs/apk/debug/app-debug.apk "$work/r/SenAWG-$version-android.apk"

key="$(node scripts/sign-update.mjs keygen "$work/key" | sed -n 's/^Открытый (в UPDATE_KEYS): //p')"
UPDATE_SIGNING_KEY="$(cat "$work/key")" node scripts/sign-update.mjs "$work/r" --skip-app-check

# -d: back down from 99.0.0 after an earlier run (debug builds allow it).
"${adb[@]}" install -r -d "$work/current.apk" >/dev/null
# The «install unknown apps» permission the system would otherwise ask for first.
"${adb[@]}" shell appops set org.maeneko.senawg REQUEST_INSTALL_PACKAGES allow

node tools/update-demo/server.mjs "$work/r" "$version" "$port" "$rate" $stall &
server=$!
"${adb[@]}" shell am start -n org.maeneko.senawg/.MainActivity >/dev/null
sleep 3
broadcast() { "${adb[@]}" shell am broadcast -n org.maeneko.senawg/.DebugReceiver -a "org.maeneko.senawg.debug.$1" "${@:2}" >/dev/null; }
# The emulator reaches this machine as 10.0.2.2.
broadcast UPDATE_SERVER --es url "http://10.0.2.2:$port" --es key "$key"
broadcast UPDATE_CHECK
echo "update-demo: проверка запущена — смотрите «Настройки → Приложение». Ctrl+C останавливает сервер."
wait "$server"
