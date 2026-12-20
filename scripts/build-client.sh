#!/usr/bin/env bash
# Microdroid Linux Lab - build microlab-client (ARM64 host-side vsock client).
#
# Output: dist/microlab-client (static PIE, AArch64, 16 KiB page aligned).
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
OUT="$OUT_DIR/microlab-client"

echo "== Building microlab-client (arm64-v8a, static PIE) =="
"$CLANG" -Os -Wall -Wextra -Werror=return-type \
  -fPIE -fstack-protector-strong \
  -static-pie \
  -Wl,-z,max-page-size=16384 \
  -Wl,--build-id=sha1 \
  -s \
  -o "$OUT" "$ROOT/tools/bridge/microlab-client.c"

ELF="$("$READELF" -h "$OUT")"
echo "$ELF" | grep -q 'ELF64' || { echo "ERROR: microlab-client is not ELF64" >&2; exit 1; }
echo "$ELF" | grep -q 'AArch64' || { echo "ERROR: microlab-client is not AArch64" >&2; exit 1; }
echo "$ELF" | grep -q 'DYN (Shared object file)' || { echo "ERROR: microlab-client is not PIE (DYN)" >&2; exit 1; }
if "$READELF" -d "$OUT" 2>/dev/null | grep -q '(NEEDED)'; then
  echo "ERROR: microlab-client is not static (DT_NEEDED present)" >&2
  exit 1
fi
if ! "$READELF" -lW "$OUT" | grep -E 'LOAD' | grep -qE '0x4000'; then
  echo "WARN: no 0x4000 LOAD alignment in microlab-client" >&2
fi

cp "$OUT" "$DIST/microlab-client"
chmod 755 "$DIST/microlab-client"
echo "microlab-client: $DIST/microlab-client ($(wc -c < "$DIST/microlab-client") bytes)"
echo "sha256: $(sha256sum "$DIST/microlab-client" | awk '{print $1}')"
