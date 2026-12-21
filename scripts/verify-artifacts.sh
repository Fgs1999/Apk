#!/usr/bin/env bash
# Microdroid Linux Lab - verify build artifacts, then write
# dist/SHA256SUMS.txt and dist/BUILD-INFO.txt.
#
# Exit status is non-zero when any required artifact is missing or invalid, so
# CI never reports success for an incomplete build.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DIST="$ROOT/dist"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
BT_VERSION="${BUILD_TOOLS_VERSION:-35.0.0}"
NDK_VERSION="${NDK_VERSION:-27.2.12479018}"
PLATFORM="${ANDROID_PLATFORM:-android-35}"
BUILD_TOOLS="$SDK/build-tools/$BT_VERSION"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}"
LLVM_BIN="$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)"
HOST_APK="$DIST/Microdroid-Linux-Lab.apk"
PAYLOAD_APK="$DIST/Microdroid-Payload.apk"
LAB_VERSION="${LAB_VERSION:-0.2.0-probe}"
PAYLOAD_VERSION="${PAYLOAD_VERSION:-0.2.0-stage2-probe}"

fail() { echo "ERROR: $*" >&2; exit 1; }
need() { [[ -s "$1" ]] || fail "missing required artifact: $1"; }

for f in "$HOST_APK" "$PAYLOAD_APK" "$DIST/microlab-client" \
         "$ROOT/scripts/adb-prepare.sh" "$ROOT/scripts/adb-run.sh" \
         "$ROOT/scripts/adb-stop.sh" "$ROOT/scripts/adb-logs.sh" \
         "$ROOT/scripts/build-client.sh" \
         "$ROOT/docs/INSTALL.md"; do
  need "$f"
done

echo "== Verify Microdroid-Payload.apk =="
unzip -tq "$PAYLOAD_APK" >/dev/null
"$BUILD_TOOLS/apksigner" verify "$PAYLOAD_APK"
LIST="$(unzip -Z1 "$PAYLOAD_APK")"
echo "$LIST" | grep -qx 'lib/arm64-v8a/microlab_payload.so' || fail "payload .so missing from payload APK"
echo "$LIST" | grep -qx 'assets/vm_config.json' || fail "vm_config.json missing from payload APK"
echo "$LIST" | grep -qx 'assets/lab-exec-probe' || fail "stage-2 probe helper missing from payload APK"
if echo "$LIST" | grep -qE 'libvm_payload\.so|libc\+\+_shared\.so'; then
  fail "link-only stub or libc++_shared.so found inside payload APK"
fi
if echo "$LIST" | grep -q 'classes.*\.dex'; then
  fail "payload APK must not contain DEX code"
fi
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
unzip -p "$PAYLOAD_APK" lib/arm64-v8a/microlab_payload.so > "$TMP/microlab_payload.so"
unzip -p "$PAYLOAD_APK" assets/vm_config.json > "$TMP/vm_config.json"
grep -q '"command"[[:space:]]*:[[:space:]]*"microlab_payload.so"' "$TMP/vm_config.json" \
  || fail "vm_config.json command does not match microlab_payload.so"
ELF="$("$LLVM_BIN/llvm-readelf" -h "$TMP/microlab_payload.so")"
echo "$ELF" | grep -q 'ELF64' || fail "payload is not ELF64"
echo "$ELF" | grep -q 'AArch64' || fail "payload is not AArch64"
"$LLVM_BIN/llvm-nm" -D --defined-only "$TMP/microlab_payload.so" \
  | grep -qE '[[:space:]]T[[:space:]]+AVmPayload_main$' \
  || fail "AVmPayload_main symbol missing from payload .so"
"$LLVM_BIN/llvm-readelf" -d "$TMP/microlab_payload.so" | grep -q 'libvm_payload.so' \
  || fail "payload does not request libvm_payload.so at runtime"
if "$LLVM_BIN/llvm-readelf" -d "$TMP/microlab_payload.so" | grep -q 'libc++_shared.so'; then
  fail "payload depends on libc++_shared.so"
fi
if "$LLVM_BIN/llvm-readelf" -lW "$TMP/microlab_payload.so" | grep LOAD | grep -vq '0x4000'; then
  echo "WARN: some LOAD segments are not 16 KiB aligned" >&2
fi
unzip -p "$PAYLOAD_APK" assets/lab-exec-probe > "$TMP/lab-exec-probe"
EXEC_ELF="$("$LLVM_BIN/llvm-readelf" -h "$TMP/lab-exec-probe")"
echo "$EXEC_ELF" | grep -q 'ELF64' || fail "lab-exec-probe is not ELF64"
echo "$EXEC_ELF" | grep -q 'AArch64' || fail "lab-exec-probe is not AArch64"
echo "$EXEC_ELF" | grep -q 'DYN (Shared object file)' || fail "lab-exec-probe is not a static PIE (DYN)"
if "$LLVM_BIN/llvm-readelf" -d "$TMP/lab-exec-probe" 2>/dev/null | grep -q '(NEEDED)'; then
  fail "lab-exec-probe must be static"
fi

# Stage-2 probe strings must be present in the payload binary.
for marker in '\[PROBE2\]' 'vsock client connected' 'lab-exec-probe'; do
  grep -a -q "$marker" "$TMP/microlab_payload.so" || fail "payload is missing stage-2 probe marker: $marker"
done

echo "== Verify microlab-client (diagnostic, dynamic PIE) =="
CLIENT_ELF="$("$LLVM_BIN/llvm-readelf" -h "$DIST/microlab-client")"
echo "$CLIENT_ELF" | grep -q 'ELF64' || fail "microlab-client is not ELF64"
echo "$CLIENT_ELF" | grep -q 'AArch64' || fail "microlab-client is not AArch64"
echo "$CLIENT_ELF" | grep -q 'DYN (Shared object file)' || fail "microlab-client is not PIE (DYN)"
"$LLVM_BIN/llvm-readelf" -l "$DIST/microlab-client" | grep -q '/system/bin/linker64' \
  || fail "microlab-client has no Android linker interpreter"
"$LLVM_BIN/llvm-readelf" -d "$DIST/microlab-client" | grep -q 'libc.so' \
  || fail "microlab-client does not depend on libc.so"
# Production variant, if present.
if [[ -f "$DIST/microlab-client-prod" ]]; then
  echo "== Verify microlab-client-prod (production, dynamic PIE) =="
  PROD_ELF="$("$LLVM_BIN/llvm-readelf" -h "$DIST/microlab-client-prod")"
  echo "$PROD_ELF" | grep -q 'ELF64' || fail "microlab-client-prod is not ELF64"
  echo "$PROD_ELF" | grep -q 'AArch64' || fail "microlab-client-prod is not AArch64"
  echo "$PROD_ELF" | grep -q 'DYN (Shared object file)' || fail "microlab-client-prod is not PIE (DYN)"
  "$LLVM_BIN/llvm-readelf" -l "$DIST/microlab-client-prod" | grep -q '/system/bin/linker64' \
    || fail "microlab-client-prod has no Android linker interpreter"
fi

echo "== Verify Microdroid-Linux-Lab.apk =="
unzip -tq "$HOST_APK" >/dev/null
"$BUILD_TOOLS/apksigner" verify "$HOST_APK"
"$BUILD_TOOLS/aapt2" dump badging "$HOST_APK" > "$TMP/badging.txt"
grep -q "package: name='com.microlinux.avflab'" "$TMP/badging.txt" \
  || fail "host APK package name is not com.microlinux.avflab"
HOST_LIST="$(unzip -Z1 "$HOST_APK")"
for asset in assets/Microdroid-Payload.apk assets/vm_config.json assets/microlab-client \
             assets/adb-run.sh assets/adb-prepare.sh assets/adb-stop.sh assets/adb-logs.sh; do
  echo "$HOST_LIST" | grep -qx "$asset" || fail "host APK missing $asset"
done
unzip -p "$HOST_APK" assets/microlab-client > "$TMP/embedded-client"
cmp -s "$TMP/embedded-client" "$DIST/microlab-client" \
  || fail "host APK embeds a different microlab-client than dist/microlab-client"
unzip -p "$HOST_APK" assets/Microdroid-Payload.apk > "$TMP/embedded-payload.apk"
cmp -s "$TMP/embedded-payload.apk" "$PAYLOAD_APK" \
  || fail "host APK embeds a different payload APK than dist/Microdroid-Payload.apk"
if echo "$HOST_LIST" | grep -E '^lib/.*/(microlab_payload|libvm_payload)\.so$' | grep -q .; then
  fail "host APK must not contain the Microdroid payload libraries"
fi

echo "== Write SHA256SUMS.txt =="
(
  cd "$DIST"
  sha256sum Microdroid-Linux-Lab.apk Microdroid-Payload.apk microlab-client > SHA256SUMS.txt
  cat SHA256SUMS.txt
)

echo "== Write BUILD-INFO.txt =="
COMMIT="${GITHUB_SHA:-$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || echo unknown)}"
BRANCH="${GITHUB_REF_NAME:-$(git -C "$ROOT" rev-parse --abbrev-ref HEAD 2>/dev/null || echo unknown)}"
RUN_URL="${GITHUB_SERVER_URL:-https://github.com}/${GITHUB_REPOSITORY:-local}/${GITHUB_REPOSITORY:+/actions/runs/$GITHUB_RUN_ID}"
if [[ -z "${GITHUB_REPOSITORY:-}" ]]; then RUN_URL="local build"; fi
HOST_SHA="$(sha256sum "$HOST_APK" | awk '{print $1}')"
PAYLOAD_SHA="$(sha256sum "$PAYLOAD_APK" | awk '{print $1}')"
SO_SHA="$(sha256sum "$TMP/microlab_payload.so" | awk '{print $1}')"
CLIENT_SHA="$(sha256sum "$DIST/microlab-client" | awk '{print $1}')"
cat > "$DIST/BUILD-INFO.txt" <<EOF
Microdroid Linux Lab - build information
=========================================
Product:            Microdroid Linux Lab
Host package:       com.microlinux.avflab
Host APK:           Microdroid-Linux-Lab.apk
Payload APK:        Microdroid-Payload.apk
Payload command:    task.type=microdroid_launcher, task.command=microlab_payload.so
App version:        ${LAB_VERSION}
Payload version:    ${PAYLOAD_VERSION}
Git commit:         ${COMMIT}
Git ref:            ${BRANCH}
Build date (UTC):   $(date -u +%Y-%m-%dT%H:%M:%SZ)
Build source:       ${RUN_URL}

Toolchain (pinned)
------------------
JDK:                17 (Temurin)
Gradle:             8.11.1
Android Gradle Plugin: 8.7.3
Kotlin:             2.0.21
compileSdk:         35 (android-${PLATFORM#android-})
build-tools:        ${BT_VERSION}
NDK:                ${NDK_VERSION}
CMake:              3.22.1
Payload ABI:        arm64-v8a only (ELF64 AArch64 shared object, 16 KiB page aligned)
Payload linker deps: libvm_payload.so (provided by Microdroid at runtime), liblog.so, libc/libm/libdl

Hashes (SHA-256)
----------------
Microdroid-Linux-Lab.apk   ${HOST_SHA}
Microdroid-Payload.apk     ${PAYLOAD_SHA}
microlab_payload.so        ${SO_SHA}
microlab-client            ${CLIENT_SHA}

Signing
-------
Both APKs are signed with the experimental test key in keystore/microlab-test.jks.
This key is public and is NOT suitable for production or Play distribution.

Stage
-----
Stage 1 validated on HONOR X5c (NLA-LX3, Android 15, GenieZone).
Stage 2 probe: checks guest exec permissions (APK contents, storage, /tmp,
/dev/shm, memfd+execveat), writable dirs, AF_VSOCK port 5000 from host UID 2000,
/dev/tty* + PTY and encrypted storage persistence (--storage). Includes the
microlab-client host tool (single command mode with -c and raw TTY mode).
BusyBox shell arrives after the probe results.
EOF
cat "$DIST/BUILD-INFO.txt"

echo "== All artifacts verified =="
ls -l "$DIST"
