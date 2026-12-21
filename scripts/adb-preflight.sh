#!/usr/bin/env bash
# Microdroid Linux Lab - ADB preflight diagnostics for the target device.
# Read-only: does not modify partitions, SELinux, APEX or system properties.
# Does NOT require root.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ADB="${ADB:-adb}"
VM="/apex/com.android.virt/bin/vm"
OUT="$ROOT/dist/preflight.txt"
mkdir -p "$ROOT/dist"

if ! "$ADB" get-state >/dev/null 2>&1; then
  echo "ERROR: no ADB device in 'device' state. Connect the HONOR X5c, enable USB debugging and authorize this computer." >&2
  exit 1
fi

{
  echo "== Microdroid Linux Lab - preflight =="
  echo "Date (UTC): $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "ADB: $("$ADB" version | head -n 1)"
  echo
  echo "-- Device properties --"
  for prop in ro.product.manufacturer ro.product.model ro.product.device \
              ro.build.version.release ro.build.version.sdk ro.build.display.id \
              ro.product.cpu.abi ro.product.cpu.abilist \
              ro.boot.hypervisor.vm.supported ro.boot.hypervisor.protected_vm.supported \
              ro.hypervisor.version ro.boot.hypervisor.version \
              ro.boot.selinux ro.vendor.build.security_patch; do
    printf '%-42s %s\n' "$prop" "$("$ADB" shell getprop "$prop" 2>/dev/null | tr -d '\r')"
  done
  echo
  echo "-- Files and APEX --"
  "$ADB" shell 'for p in /dev/gzvm /dev/kvm /dev/gunyah /dev/vfio/vfio /apex/com.android.virt /apex/com.android.virt/bin/vm; do if [ -e "$p" ]; then ls -ld "$p"; else echo "MISSING: $p"; fi; done' 2>&1
  echo
  echo "-- Hypervisor node check (MediaTek GenieZone / KVM / Gunyah) --"
  "$ADB" shell 'if [ -e /dev/gzvm ] || [ -e /dev/kvm ] || [ -e /dev/gunyah ]; then echo "OK: hypervisor node present"; else echo "ERROR: no /dev/gzvm, /dev/kvm or /dev/gunyah"; fi' 2>&1
  echo
  echo "-- Features and packages --"
  "$ADB" shell 'pm list features | grep -iE "virtualization|vm" || true; pm list packages | grep -iE "com.android.virt|virtualization" || true' 2>&1
  echo
  echo "-- vm info --"
  "$ADB" shell "$VM info" 2>&1
  echo
  echo "-- vm list --"
  "$ADB" shell "$VM list" 2>&1
  echo
  echo "-- vm run-app --help --"
  "$ADB" shell "$VM run-app --help" 2>&1
  echo
  echo "-- vm create-idsig --help --"
  "$ADB" shell "$VM create-idsig --help" 2>&1
  echo
  echo "-- vm help --"
  "$ADB" shell "$VM help" 2>&1
  echo
  echo "-- Shell identity (must be UID 2000, not root) --"
  "$ADB" shell id 2>&1
} | tee "$OUT"

echo
echo "Preflight report saved to $OUT"
echo "Next: bash scripts/adb-install.sh"
