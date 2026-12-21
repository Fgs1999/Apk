#!/usr/bin/env bash
# Microdroid Linux Lab - build microlab-client (ARM64 host-side vsock client).
#
# Produces two ARM64 Android binaries (conventional dynamic PIE, Bionic runtime):
#   dist/microlab-client      diagnostic variant: -O0 -g, NOT stripped, stack protector
#   dist/microlab-client-prod optimized variant: -O2, stripped, stack protector
#
# The client runs on Android as UID 2000 (aShell/Shizuku or adb shell) and is
# also embedded into the host APK as the asset assets/microlab-client.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK" || ! -d "$SDK" ]]; then
  echo "ERROR: ANDROID_HOME / ANDROID_SDK_ROOT is not set or does not exist." >&2
  exit 1
fi
NDK_VERSION="${NDK_VERSION:-27.2.12479018}"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}"
LLVM_BIN="$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)"
CLANG="$LLVM_BIN/aarch64-linux-android29-clang"
READELF="$LLVM_BIN/llvm-readelf"

if [[ ! -x "$CLANG" || ! -x "$READELF" ]]; then
  echo "ERROR: NDK clang/llvm-readelf not found under $LLVM_BIN" >&2
  exit 1
fi

OUT_DIR="$ROOT/build/client"
DIST="$ROOT/dist"
mkdir -p "$OUT_DIR" "$DIST"
SRC="$ROOT/tools/bridge/microlab-client.c"

COMMON_FLAGS=(
  -Wall -Wextra -Werror=return-type
  -fPIE -fstack-protector-strong
  -pie
  -Wl,-z,max-page-size=16384
  -Wl,--build-id=sha1
)

echo "== Building microlab-client (arm64-v8a, diagnostic, dynamic PIE) =="
DIAG_OUT="$OUT_DIR/microlab-client-debug"
"$CLANG" -O0 -g "${COMMON_FLAGS[@]}" -o "$DIAG_OUT" "$SRC"
cp "$DIAG_OUT" "$DIST/microlab-client"
chmod 755 "$DIST/microlab-client"

echo "== Building microlab-client (arm64-v8a, production, dynamic PIE) =="
PROD_OUT="$OUT_DIR/microlab-client-prod"
"$CLANG" -O2 -DNDEBUG "${COMMON_FLAGS[@]}" -Wl,--gc-sections -s -o "$PROD_OUT" "$SRC"
cp "$PROD_OUT" "$DIST/microlab-client-prod"
chmod 755 "$DIST/microlab-client-prod"

check_variant() {
  local bin="$1"
  local label="$2"
  echo "== Checking $label: $bin =="
  local H
  H="$("$READELF" -h "$bin")"
  echo "$H" | grep -q 'ELF64' || { echo "ERROR: $label is not ELF64" >&2; exit 1; }
  echo "$H" | grep -q 'AArch64' || { echo "ERROR: $label is not AArch64" >&2; exit 1; }
  echo "$H" | grep -q 'DYN (Shared object file)' || { echo "ERROR: $label is not PIE (DYN)" >&2; exit 1; }
  # Conventional dynamic PIE: must request the Android linker and libc.
  "$READELF" -l "$bin" | grep -q '/system/bin/linker64' \
    || { echo "ERROR: $label has no Android linker interpreter" >&2; exit 1; }
  "$READELF" -d "$bin" | grep -q 'libc.so' \
    || { echo "ERROR: $label does not depend on libc.so" >&2; exit 1; }
  if "$READELF" -d "$bin" | grep -q 'static-pie\|TEXTREL'; then
    echo "ERROR: $label has TEXTREL or unexpected static-pie marker" >&2
    exit 1
  fi
  echo "OK: $label ELF64 AArch64 dynamic PIE with /system/bin/linker64 + libc.so"
}

check_variant "$DIST/microlab-client" "diagnostic"
check_variant "$DIST/microlab-client-prod" "production"

echo
echo "microlab-client (diagnostic): $DIST/microlab-client ($(wc -c < "$DIST/microlab-client") bytes)"
echo "sha256: $(sha256sum "$DIST/microlab-client" | awk '{print $1}')"
echo "microlab-client (production): $DIST/microlab-client-prod ($(wc -c < "$DIST/microlab-client-prod") bytes)"
echo "sha256: $(sha256sum "$DIST/microlab-client-prod" | awk '{print $1}')"

# No-arg smoke test can only run on an Android ARM64 runtime. Try qemu if present.
if command -v qemu-aarch64 >/dev/null 2>&1 || command -v qemu-aarch64-static >/dev/null 2>&1; then
  QEMU="$(command -v qemu-aarch64 || command -v qemu-aarch64-static)"
  echo "== Attempting no-arg smoke test via $QEMU =="
  set +e
  "$QEMU" "$DIST/microlab-client" >/tmp/microlab-client.out 2>/tmp/microlab-client.err
  rc=$?
  set -e
  echo "exit=$rc"
  cat /tmp/microlab-client.out /tmp/microlab-client.err
  if [[ $rc -ne 2 ]]; then
    echo "WARN: no-arg smoke test returned $rc (expected 2); Android runtime may be required." >&2
  fi
else
  echo "NOTE: qemu-aarch64 not available; skipping execution smoke test (Android ARM64 runtime required)."
fi