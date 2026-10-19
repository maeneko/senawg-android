#!/bin/bash
# Copies the DNS-routing package (helper/internal/splitdns) from the desktop repo into engine/splitdns, as it is, and writes
# which commit it came from. Go does not let one module import another's `internal`, hence a copy; the code itself is
# changed only on the desktop side, never here.
#   scripts/sync-desktop.sh            copy
#   scripts/sync-desktop.sh --check    exit 1 if the copy differs from the desktop's files
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
DESKTOP=${AWG_TEST:-$HOME/Projects/awg-test}
SRC=$DESKTOP/helper/internal/splitdns
DST=$ROOT/engine/splitdns

[[ -d "$SRC" ]] || { echo "Нет $SRC (AWG_TEST=путь к репозиторию десктопной версии)" >&2; exit 1; }
if [[ -n "$(git -C "$DESKTOP" status --porcelain -- helper/internal/splitdns)" ]]; then
  echo "В $SRC есть незакоммиченные изменения: копия не будет соответствовать коммиту" >&2
  exit 1
fi
commit=$(git -C "$DESKTOP" log -1 --format=%h -- helper/internal/splitdns)

if [[ "${1:-}" == "--check" ]]; then
  diff -r -x UPSTREAM "$SRC" "$DST" >/dev/null || { echo "engine/splitdns расходится с десктопной версией ($commit)" >&2; exit 1; }
  echo "engine/splitdns совпадает с десктопной версией ($commit)"
  exit 0
fi

mkdir -p "$DST"
rm -f "$DST"/*.go
cp "$SRC"/*.go "$DST"/
echo "$commit" > "$DST/UPSTREAM"
echo "engine/splitdns ← helper/internal/splitdns @ $commit"
