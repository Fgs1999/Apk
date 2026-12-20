#!/usr/bin/env bash
# Microdroid Linux Lab - prepare the VM working directory on the device.
#
# Work directory: /data/local/tmp/microlinux-lab
# It is independent from /data/local/tmp/microdroid/<random>/ (unrelated
# diagnostic VM) and nothing outside the work directory is modified.
#
# Steps:
#   1. create /data/local/tmp/microlinux-lab and logs/
#   2. push Microdroid-Payload.apk and the helper scripts
#   3. generate the IDSIG with: vm create-idsig <apk> <idsig>
#
# The instance image (instance.img) is created automatically by
# "vm run-app" the first time it runs, using the exact CLI of the device.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
VM="/apex/com.android.virt/bin/vm"
VM_DIR="/data/local/tmp/microlinux-lab"
APP_REL="/sdcard/Android/data/com.microlinux.avflab/files"

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "ERROR: no ADB device in 'device' state." >&2
  exit 1
fi

PAYLOAD_SRC=""
for candidate in "$ROOT/dist/Microdroid-Payload.apk" ; do
  if [[ -f "$candidate" ]]; then PAYLOAD_SRC="$candidate"; fi
done
if [[ -z "$PAYLOAD_SRC" ]]; then
  # Fall back to the copy staged by the host app.
  TMP_SRC="$(mktemp)"
  if "$ADB" shell "test -f $APP_REL/payload/Microdroid-Payload.apk" 2>/dev/null; then
    "$ADB" pull "$APP_REL/payload/Microdroid-Payload.apk" "$TMP_SRC" >/dev/null
    PAYLOAD_SRC="$TMP_SRC"
  else
    echo "ERROR: Microdroid-Payload.apk not found in dist/ or in $APP_REL/payload/." >&2
    echo "       Run 'bash scripts/adb-install.sh' or open the host app once (it extracts the payload)." >&2
    exit 1
  fi
fi

echo "== Preparing $VM_DIR =="
"$ADB" shell "mkdir -p $VM_DIR/logs"
"$ADB" push "$PAYLOAD_SRC" "$VM_DIR/Microdroid-Payload.apk" >/dev/null
for f in adb-prepare.sh adb-run.sh adb-stop.sh adb-logs.sh; do
  "$ADB" push "$ROOT/scripts/$f" "$VM_DIR/$f" >/dev/null
done
# Host-side vsock client (used for the stage-2 probe and shell).
if [[ -f "$ROOT/dist/microlab-client" ]]; then
  "$ADB" push "$ROOT/dist/microlab-client" "$VM_DIR/microlab-client" >/dev/null
  "$ADB" shell "chmod 755 $VM_DIR/microlab-client"
fi
for f in BUILD-INFO.txt SHA256SUMS.txt; do
  [[ -f "$ROOT/dist/$f" ]] && "$ADB" push "$ROOT/dist/$f" "$VM_DIR/$f" >/dev/null || true
done
"$ADB" shell "chmod 644 $VM_DIR/Microdroid-Payload.apk; [ -s $VM_DIR/instance_id ] || rm -f $VM_DIR/instance_id; ls -l $VM_DIR"

echo "== Generating IDSIG with '$VM create-idsig' =="
"$ADB" shell "$VM create-idsig $VM_DIR/Microdroid-Payload.apk $VM_DIR/payload.idsig"
"$ADB" shell "ls -l $VM_DIR/payload.idsig"

echo
echo "Payload APK and IDSIG ready in $VM_DIR."
echo "Next: bash scripts/adb-run.sh"
