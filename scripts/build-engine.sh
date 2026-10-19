#!/bin/bash
# Builds the Go engine into app/libs/engine.aar (gomobile bind, arm64 + arm + x86_64, Android 8.0+).
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}
export PATH="$HOME/go/bin:$PATH"
export ANDROID_HOME=$SDK ANDROID_NDK_HOME=$NDK

command -v gomobile >/dev/null || { echo "Нужен gomobile: go install golang.org/x/mobile/cmd/gomobile@latest" >&2; exit 1; }
[[ -d "$NDK" ]] || { echo "Нет NDK в $SDK/ndk (sdkmanager --install 'ndk;29.0.14206865')" >&2; exit 1; }

# The engine must be built from the amneziawg-go release the desktop ships.
want=$(sed -n 's/.*AwgGo = "\(.*\)"/\1/p' "$ROOT/engine/mobile/version.go")
have=$(cd "$ROOT/engine" && go list -m -f '{{.Version}}' github.com/amnezia-vpn/amneziawg-go/v3)
[[ "$want" == "$have" ]] || { echo "mobile.AwgGo = $want, а в go.mod $have" >&2; exit 1; }

mkdir -p "$ROOT/app/libs"
cd "$ROOT/engine"
gomobile bind -target=android/arm64,android/arm,android/amd64 -androidapi 26 \
  -trimpath -ldflags='-s -w' -javapkg=org.maeneko.senawg -o "$ROOT/app/libs/engine.aar" ./mobile
ls -la "$ROOT/app/libs/engine.aar"
