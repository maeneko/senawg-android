#!/usr/bin/env bash
# Puts a signed release where the site hands it out: <path>/releases/android/<version>/ on the server, which the API lists for
# GET /api/page/downloads/android (and the application checks for updates). Android has its own folder: its version numbers are
# not the desktop's, and releases/<version>/ belongs to the desktop.
#
#   scripts/upload-release.sh <dir with SenAWG-<v>-android.apk and its .sig> <version> [--replace]
#
# DEPLOY_HOST (default ma7ru, from ~/.ssh/config), DEPLOY_USER, DEPLOY_PORT, DEPLOY_PATH (default /opt/downloads), SSH_KEY_FILE.
# A version already on the server is not replaced without --replace: the copies that installed it would never see the new file.
set -euo pipefail

dir="${1:?usage: upload-release.sh <dir> <version> [--replace]}"
version="${2:?usage: upload-release.sh <dir> <version> [--replace]}"
replace="${3:-}"
apk="SenAWG-$version-android.apk"
[[ -f "$dir/$apk" && -f "$dir/$apk.sig" ]] || { echo "upload-release: в $dir нет $apk и $apk.sig" >&2; exit 1; }

host="${DEPLOY_HOST:-ma7ru}"
[[ -n "${DEPLOY_USER:-}" ]] && host="$DEPLOY_USER@$host"
root="${DEPLOY_PATH:-/opt/downloads}/releases/android"
ssh_cmd=(ssh -o BatchMode=yes -p "${DEPLOY_PORT:-22}")
[[ -n "${SSH_KEY_FILE:-}" ]] && ssh_cmd+=(-i "$SSH_KEY_FILE" -o StrictHostKeyChecking=accept-new)

target="$root/$version"
# Filled under a dot-name, which the site's API skips, and swapped in with one rename: nobody is sent to a half-copied folder.
partial="$root/.$version.partial"
if "${ssh_cmd[@]}" "$host" "test -e '$target'" && [[ "$replace" != "--replace" ]]; then
  echo "upload-release: $version уже на сервере — поднимите версию или добавьте --replace" >&2
  exit 1
fi
"${ssh_cmd[@]}" "$host" "mkdir -p '$root' && rm -rf '$partial'"
rsync -av --chmod=D755,F644 -e "${ssh_cmd[*]}" "$dir/$apk" "$dir/$apk.sig" "$host:$partial/"
"${ssh_cmd[@]}" "$host" "rm -rf '$target' && mv '$partial' '$target'"
echo "Выложено: /downloads/releases/android/$version/$apk"
