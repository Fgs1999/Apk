#!/usr/bin/env bash
# Microdroid Linux Lab - stop a running "vm run-app" test VM safely.
#
# Android 15 ships the vm CLI without a "stop" subcommand, so the supported way
# is to terminate the foreground "vm run-app" shell process with SIGTERM.
# VirtualizationService then tears the VM down. This only targets the
# shell-owned process started by scripts/adb-run.sh; no root is required.
set -uo pipefail

ADB="${ADB:-adb}"
VM="/apex/com.android.virt/bin/vm"

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "ERROR: no ADB device in 'device' state." >&2
  exit 1
fi

echo "== Running VMs before stop =="
"$ADB" shell "$VM list" 2>&1 || true

if "$ADB" shell "$VM --help" 2>&1 | grep -qE '^\s+stop\b|^\s+shutdown\b'; then
  if [[ -n "${1:-}" ]]; then
    echo "== Using vm stop $1 =="
    "$ADB" shell "$VM stop $1" 2>&1 || true
  fi
fi

echo "== Sending SIGTERM to the 'vm run-app' process =="
"$ADB" shell "pkill -TERM -f 'com.android.virt/bin/vm run-app' 2>/dev/null || true"
sleep 2
if "$ADB" shell "pgrep -f 'com.android.virt/bin/vm run-app' >/dev/null 2>&1"; then
  echo "Process still present after 2 s; sending SIGTERM again."
  "$ADB" shell "pkill -TERM -f 'com.android.virt/bin/vm run-app' 2>/dev/null || true"
  sleep 2
fi

echo
echo "== Running VMs after stop =="
"$ADB" shell "$VM list" 2>&1 || true
echo
echo "If a VM is still listed, wait a few seconds and check 'vm list' again."
echo "The payload handles SIGTERM by exiting with code 0, which cleanly ends the VM."
