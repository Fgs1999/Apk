#!/usr/bin/env bash
# Microdroid Linux Lab - fetch VM logs and copy them to the host app directory.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
VM_DIR="/data/local/tmp/microlinux-lab"
APP_REL="/sdcard/Android/data/com.microlinux.avflab/files"
LOG_DIR="$ROOT/dist/logs"
mkdir -p "$LOG_DIR"

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "ERROR: no ADB device in 'device' state." >&2
  exit 1
fi

"$ADB" shell "ls -l $VM_DIR/logs 2>/dev/null" || true
for f in vm.log console.log; do
  if "$ADB" shell "test -f $VM_DIR/logs/$f" 2>/dev/null; then
    "$ADB" pull "$VM_DIR/logs/$f" "$LOG_DIR/$f" >/dev/null
    echo "Pulled $LOG_DIR/$f ($(wc -c < "$LOG_DIR/$f") bytes)"
  else
    echo "Not found on device: $VM_DIR/logs/$f"
  fi
done

"$ADB" shell "mkdir -p $APP_REL/logs" 2>/dev/null || true
for f in "$LOG_DIR/vm.log" "$LOG_DIR/console.log"; do
  [[ -f "$f" ]] || continue
  "$ADB" push "$f" "$APP_REL/logs/" >/dev/null 2>&1 || true
done

echo
echo "== Last payload lines (vm.log) =="
grep -hE "MICROLAB|payload|CID" "$LOG_DIR/vm.log" 2>/dev/null | tail -n 30 || echo "(vm.log has no payload lines yet)"
echo
echo "== Last console lines (console.log) =="
tail -n 15 "$LOG_DIR/console.log" 2>/dev/null || echo "(console.log not available)"
echo
echo "Open the host app -> VM Manager and press 'Actualizar logs' to read them."
