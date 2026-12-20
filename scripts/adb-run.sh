#!/usr/bin/env bash
# Microdroid Linux Lab - run the payload with "vm run-app" (Android 15 CLI).
#
# The command is assembled from the REAL "vm run-app --help" output of the
# connected device:
#   - Android 15 (android-15.0.0_r1) syntax:
#       vm run-app [OPTIONS] <APK> <IDSIG> <INSTANCE_IMG>
#   - --config-path assets/vm_config.json is used when supported, otherwise
#     --payload-binary-name microlab_payload.so (or the legacy --payload-path).
#   - --instance-id-file is added only when the device help lists it.
#   - Default memory: 256 MiB (override with LAB_MEM_MB, allowed 128..2048).
#   - Optional encrypted storage: LAB_STORAGE_MB=16 enables --storage.
#
# The VM runs in the foreground of this terminal. Press Ctrl+C to stop it, or
# run "bash scripts/adb-stop.sh" from a second terminal. Logs are written to
# /data/local/tmp/microlinux-lab/logs/{vm.log,console.log} and copied back to
# dist/logs/ and to the host app's external files directory afterwards.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
VM="/apex/com.android.virt/bin/vm"
VM_DIR="/data/local/tmp/microlinux-lab"
APP_REL="/sdcard/Android/data/com.microlinux.avflab/files"
PAYLOAD="$VM_DIR/Microdroid-Payload.apk"
IDSIG="$VM_DIR/payload.idsig"
INSTANCE="$VM_DIR/instance.img"
LOG_DIR="$ROOT/dist/logs"

LAB_MEM_MB="${LAB_MEM_MB:-256}"
LAB_DEBUG="${LAB_DEBUG:-full}"
LAB_STORAGE_MB="${LAB_STORAGE_MB:-0}"

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "ERROR: no ADB device in 'device' state." >&2
  exit 1
fi
if ! [[ "$LAB_MEM_MB" =~ ^[0-9]+$ ]] || (( LAB_MEM_MB < 128 || LAB_MEM_MB > 2048 )); then
  echo "ERROR: LAB_MEM_MB must be an integer between 128 and 2048 (got '$LAB_MEM_MB')." >&2
  exit 1
fi
if ! [[ "$LAB_STORAGE_MB" =~ ^[0-9]+$ ]]; then
  echo "ERROR: LAB_STORAGE_MB must be an integer number of MiB (0 disables it)." >&2
  exit 1
fi

# Always (re)push the payload and regenerate the IDSIG so the run matches the
# files in dist/.
bash "$ROOT/scripts/adb-prepare.sh"

HELP="$("$ADB" shell "$VM run-app --help" 2>&1 || true)"
if ! echo "$HELP" | grep -q -- "run-app"; then
  echo "ERROR: could not read 'vm run-app --help' from the device:" >&2
  echo "$HELP" >&2
  exit 1
fi

CMD="$VM run-app --name MicrodroidLinuxLab --mem $LAB_MEM_MB"
if echo "$HELP" | grep -q -- "--debug"; then
  CMD="$CMD --debug $LAB_DEBUG"
fi
CMD="$CMD --log $VM_DIR/logs/vm.log --console $VM_DIR/logs/console.log"

if [[ "$LAB_STORAGE_MB" != "0" ]]; then
  # "vm run-app" creates the backing file if it does not exist yet.
  CMD="$CMD --storage $VM_DIR/storage.img --storage-size $((LAB_STORAGE_MB * 1024 * 1024))"
fi

if echo "$HELP" | grep -q -- "--config-path"; then
  CMD="$CMD --config-path assets/vm_config.json"
elif echo "$HELP" | grep -q -- "--payload-binary-name"; then
  CMD="$CMD --payload-binary-name microlab_payload.so"
elif echo "$HELP" | grep -q -- "--payload-path"; then
  CMD="$CMD --payload-path microlab_payload.so"
else
  echo "ERROR: this 'vm run-app' has neither --config-path nor --payload-binary-name." >&2
  echo "$HELP" >&2
  exit 1
fi

if echo "$HELP" | grep -q -- "--instance-id-file"; then
  # run-app reads this file with read_exact; an empty (0 byte) file breaks it.
  "$ADB" shell "[ -s $VM_DIR/instance_id ] || rm -f $VM_DIR/instance_id" || true
  CMD="$CMD --instance-id-file $VM_DIR/instance_id"
fi

CMD="$CMD $PAYLOAD $IDSIG $INSTANCE"

mkdir -p "$LOG_DIR"
echo
echo "== Command to run on the device =="
echo "$CMD" | tee "$LOG_DIR/run-command.txt"
echo
echo "== Running (foreground). Press Ctrl+C here or run 'bash scripts/adb-stop.sh' to stop =="
set +e
"$ADB" shell "$CMD" 2>&1 | tee "$LOG_DIR/run-output.log"
RC=${PIPESTATUS[0]}
set -e
echo
echo "vm run-app finished (adb exit status $RC)."

# Bring logs back for the host app and for inspection.
mkdir -p "$LOG_DIR"
for f in vm.log console.log; do
  "$ADB" shell "test -f $VM_DIR/logs/$f" 2>/dev/null || continue
  "$ADB" pull "$VM_DIR/logs/$f" "$LOG_DIR/$f" >/dev/null || true
done
"$ADB" shell "mkdir -p $APP_REL/logs" 2>/dev/null || true
for f in "$LOG_DIR/run-output.log" "$LOG_DIR/vm.log" "$LOG_DIR/console.log" "$LOG_DIR/run-command.txt"; do
  [[ -f "$f" ]] || continue
  "$ADB" push "$f" "$APP_REL/logs/" >/dev/null 2>&1 || true
done

echo
echo "== Tip: probe from another terminal (UID 2000, no root) =="
echo "  CID: see dist/logs/cid.txt"
echo "  adb shell $VM_DIR/microlab-client <CID> 5000 -c probe"
echo
echo "== Payload log highlights =="
grep -hE "with CID|payload started|payload is ready|payload finished|MICROLAB|VM ended|error" "$LOG_DIR/run-output.log" "$LOG_DIR/vm.log" 2>/dev/null | tail -n 40 || true
grep -hoE "with CID [0-9]+" "$LOG_DIR/run-output.log" 2>/dev/null | grep -oE "[0-9]+" | tail -n 1 > "$LOG_DIR/cid.txt" || true
[[ -s "$LOG_DIR/cid.txt" ]] && echo "CID: $(cat "$LOG_DIR/cid.txt")"
"$ADB" push "$LOG_DIR/cid.txt" "$APP_REL/logs/cid.txt" >/dev/null 2>&1 || true

echo
echo "Logs: $LOG_DIR/{vm.log,console.log,run-output.log}"
echo "Open the host app -> VM Manager / Diagnostics and refresh to see them."
