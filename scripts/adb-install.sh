#!/usr/bin/env bash
# Microdroid Linux Lab - install the HOST app on the device and stage the
# payload files in the app's external files directory.
# Does NOT require root. Does NOT touch /data/local/tmp/microdroid/.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
PKG="com.microlinux.avflab"
HOST_APK="$ROOT/dist/Microdroid-Linux-Lab.apk"
PAYLOAD_APK="$ROOT/dist/Microdroid-Payload.apk"
APP_REL="/sdcard/Android/data/$PKG/files"

[[ -f "$HOST_APK" ]] || { echo "ERROR: missing $HOST_APK (download the build artifacts or run the build first)." >&2; exit 1; }

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "ERROR: no ADB device in 'device' state." >&2
  exit 1
fi

echo "== Installing host app ($PKG) =="
"$ADB" install -r "$HOST_APK"

echo "== Staging payload files in $APP_REL =="
"$ADB" shell "mkdir -p $APP_REL/payload $APP_REL/logs $APP_REL/scripts" || true
for f in "$ROOT/dist/Microdroid-Payload.apk" "$ROOT/dist/BUILD-INFO.txt" "$ROOT/dist/SHA256SUMS.txt"; do
  [[ -f "$f" ]] || continue
  "$ADB" push "$f" "$APP_REL/payload/" >/dev/null
done
for f in adb-prepare.sh adb-run.sh adb-stop.sh adb-logs.sh; do
  "$ADB" push "$ROOT/scripts/$f" "$APP_REL/scripts/$f" >/dev/null
done
if [[ -f "$ROOT/dist/microlab-client" ]]; then
  "$ADB" push "$ROOT/dist/microlab-client" "$APP_REL/scripts/microlab-client" >/dev/null
fi
"$ADB" shell "ls -l $APP_REL/payload $APP_REL/scripts" || true

echo
echo "Host app installed. Open 'Microdroid Linux Lab' on the phone, then run:"
echo "  bash scripts/adb-prepare.sh && bash scripts/adb-run.sh"
