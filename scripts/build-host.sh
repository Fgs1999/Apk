#!/usr/bin/env bash
# Microdroid Linux Lab - build the host Android application and copy it to
# dist/Microdroid-Linux-Lab.apk.
#
# Requires dist/Microdroid-Payload.apk (run scripts/build-payload.sh first).
# The Gradle build embeds these files as app assets:
#   Microdroid-Payload.apk, vm_config.json, BUILD-INFO.txt, SHA256SUMS.txt,
#   adb-prepare.sh, adb-run.sh, adb-stop.sh, adb-logs.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST="$ROOT/dist"

if [[ ! -f "$DIST/Microdroid-Payload.apk" ]]; then
  echo "ERROR: $DIST/Microdroid-Payload.apk not found. Run scripts/build-payload.sh first." >&2
  exit 1
fi

cd "$ROOT/host-app"
chmod +x ./gradlew

ARGS=(--no-daemon --stacktrace :app:assembleRelease)
if [[ "${LAB_OFFLINE:-0}" == "1" ]]; then
  ARGS+=(--offline)
fi
./gradlew "${ARGS[@]}"

APK="$ROOT/host-app/app/build/outputs/apk/release/app-release.apk"
if [[ ! -f "$APK" ]]; then
  echo "ERROR: host APK was not produced: $APK" >&2
  exit 1
fi
cp "$APK" "$DIST/Microdroid-Linux-Lab.apk"
echo "Host APK: $DIST/Microdroid-Linux-Lab.apk"
