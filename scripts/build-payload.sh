#!/usr/bin/env bash
# Microdroid Linux Lab - build the Microdroid payload (ARM64 only) and package
# Microdroid-Payload.apk.
#
# Required environment:
#   ANDROID_HOME or ANDROID_SDK_ROOT  Android SDK (platforms;android-35,
#                                     build-tools;35.0.0, ndk;27.2.12479018,
#                                     cmake;3.22.1)
#   ANDROID_NDK_HOME                  optional, defaults to
#                                     $ANDROID_HOME/ndk/$NDK_VERSION
# Optional:
#   LAB_VERSION       payload version string (default 0.2.0-stage2-probe)
#   LAB_KEYSTORE      test keystore (default keystore/microlab-test.jks)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK" || ! -d "$SDK" ]]; then
  echo "ERROR: ANDROID_HOME / ANDROID_SDK_ROOT is not set or does not exist." >&2
  exit 1
fi
SDK="$(cd "$SDK" && pwd)"

BT_VERSION="${BUILD_TOOLS_VERSION:-35.0.0}"
PLATFORM="${ANDROID_PLATFORM:-android-35}"
NDK_VERSION="${NDK_VERSION:-27.2.12479018}"
CMAKE_VERSION="${CMAKE_VERSION:-3.22.1}"
LAB_VERSION="${LAB_VERSION:-0.2.0-stage2-probe}"

BUILD_TOOLS="$SDK/build-tools/$BT_VERSION"
ANDROID_JAR="$SDK/platforms/$PLATFORM/android.jar"
NDK="${ANDROID_NDK_HOME:-$SDK/ndk/$NDK_VERSION}"

for required in "$BUILD_TOOLS/aapt2" "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" \
                "$ANDROID_JAR" "$NDK/build/cmake/android.toolchain.cmake"; do
  if [[ ! -e "$required" ]]; then
    echo "ERROR: missing required SDK component: $required" >&2
    exit 1
  fi
done

CMAKE="$(command -v cmake || true)"
NINJA_DIR=""
if [[ -x "$SDK/cmake/$CMAKE_VERSION/bin/cmake" ]]; then
  CMAKE="$SDK/cmake/$CMAKE_VERSION/bin/cmake"
  NINJA_DIR="$SDK/cmake/$CMAKE_VERSION/bin"
fi
if [[ -z "$CMAKE" ]]; then
  echo "ERROR: cmake not found (install SDK package cmake;$CMAKE_VERSION)" >&2
  exit 1
fi
if [[ -n "$NINJA_DIR" && -x "$NINJA_DIR/ninja" ]]; then
  export PATH="$NINJA_DIR:$PATH"
fi
if ! command -v ninja >/dev/null 2>&1; then
  echo "ERROR: ninja not found (shipped with SDK package cmake;$CMAKE_VERSION)" >&2
  exit 1
fi

LLVM_BIN="$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)"
LLVM_READELF="$LLVM_BIN/llvm-readelf"
LLVM_NM="$LLVM_BIN/llvm-nm"
if [[ ! -x "$LLVM_READELF" || ! -x "$LLVM_NM" ]]; then
  echo "ERROR: NDK llvm tools not found under $LLVM_BIN" >&2
  exit 1
fi

BUILD="$ROOT/build/payload"
OBJ="$BUILD/obj"
STAGE="$BUILD/apkstage"
DIST="$ROOT/dist"
rm -rf "$BUILD"
mkdir -p "$OBJ" "$STAGE/lib/arm64-v8a" "$STAGE/assets" "$DIST"

echo "== [1/6] Configure CMake (NDK $NDK_VERSION, arm64-v8a, API 35) =="
"$CMAKE" -S "$ROOT/payload" -B "$BUILD/cmake" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM=android-35 \
  -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_LIBRARY_OUTPUT_DIRECTORY="$OBJ" \
  -DLAB_PAYLOAD_VERSION="$LAB_VERSION"

echo "== [2/6] Build payload shared library + stage-2 exec probe helper =="
"$CMAKE" --build "$BUILD/cmake" --target microlab_payload lab_exec_probe -j "$(nproc 2>/dev/null || echo 2)"

SO="$OBJ/microlab_payload.so"
if [[ ! -f "$SO" ]]; then
  echo "ERROR: payload library was not produced: $SO" >&2
  exit 1
fi
EXEC_PROBE="$OBJ/lab-exec-probe"
if [[ ! -f "$EXEC_PROBE" ]]; then
  echo "ERROR: stage-2 probe helper was not produced: $EXEC_PROBE" >&2
  exit 1
fi

echo "== [3/6] ELF checks =="
ELF_HEADER="$("$LLVM_READELF" -h "$SO")"
echo "$ELF_HEADER" | grep -q "ELF64" || { echo "ERROR: payload is not ELF64" >&2; exit 1; }
echo "$ELF_HEADER" | grep -q "AArch64" || { echo "ERROR: payload is not AArch64" >&2; exit 1; }
echo "$ELF_HEADER" | grep -q "DYN (Shared object file)" || { echo "ERROR: payload is not a shared object" >&2; exit 1; }

EXPORTS="$("$LLVM_NM" -D --defined-only "$SO")"
echo "$EXPORTS"
echo "$EXPORTS" | grep -qE '[[:space:]]T[[:space:]]+AVmPayload_main$' \
  || { echo "ERROR: AVmPayload_main symbol is not exported" >&2; exit 1; }

NEEDED="$("$LLVM_READELF" -d "$SO" | grep '(NEEDED)' || true)"
echo "$NEEDED"
echo "$NEEDED" | grep -q 'libvm_payload.so' \
  || { echo "ERROR: payload does not link against libvm_payload.so" >&2; exit 1; }
if echo "$NEEDED" | grep -q 'libc++_shared.so'; then
  echo "ERROR: payload depends on libc++_shared.so (use static libc++)" >&2
  exit 1
fi
# microdroid_launcher only links these libraries into the payload namespace.
ALLOWED_NEEDED="libc.so libm.so libdl.so libdl_android.so liblog.so libvm_payload.so libbinder_ndk.so libbinder_rpc_unstable.so"
while IFS= read -r line; do
  [[ -z "$line" ]] && continue
  name="$(echo "$line" | sed -n 's/.*Shared library: \[\(.*\)\].*/\1/p')"
  if [[ -n "$name" ]] && ! echo " $ALLOWED_NEEDED " | grep -q " $name "; then
    echo "ERROR: payload depends on non allowed library: $name" >&2
    exit 1
  fi
done <<< "$NEEDED"

# 16 KiB page size compatibility (Android 15 devices may use 16 KiB pages).
if ! "$LLVM_READELF" -lW "$SO" | grep -E 'LOAD' | grep -qE '0x4000'; then
  echo "WARN: no 0x4000 LOAD alignment found; check 16 KiB page compatibility" >&2
fi

# Stage-2 probe helper: tiny static ARM64 executable.
PROBE_ELF="$("$LLVM_READELF" -h "$EXEC_PROBE")"
echo "$PROBE_ELF" | grep -q 'ELF64' || { echo "ERROR: lab-exec-probe is not ELF64" >&2; exit 1; }
echo "$PROBE_ELF" | grep -q 'AArch64' || { echo "ERROR: lab-exec-probe is not AArch64" >&2; exit 1; }
echo "$PROBE_ELF" | grep -q 'DYN (Shared object file)' || { echo "ERROR: lab-exec-probe is not a static PIE (DYN)" >&2; exit 1; }
if "$LLVM_READELF" -d "$EXEC_PROBE" 2>/dev/null | grep -q '(NEEDED)'; then
  echo "ERROR: lab-exec-probe must be static (DT_NEEDED present)" >&2
  exit 1
fi
if ! "$LLVM_READELF" -lW "$EXEC_PROBE" | grep -E 'LOAD' | grep -qE '0x4000'; then
  echo "WARN: no 0x4000 LOAD alignment in lab-exec-probe; check 16 KiB page compatibility" >&2
fi

echo "== [4/6] Package payload APK =="
cp "$SO" "$STAGE/lib/arm64-v8a/microlab_payload.so"
cp "$EXEC_PROBE" "$STAGE/assets/lab-exec-probe"
cp "$ROOT/payload/apk/assets/vm_config.json" "$STAGE/assets/vm_config.json"
cp "$ROOT/payload/apk/assets/vm_config.json" "$DIST/vm_config.json"

"$BUILD_TOOLS/aapt2" link \
  -o "$BUILD/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/payload/apk/AndroidManifest.xml" \
  --min-sdk-version 35 \
  --target-sdk-version 35
# Store the payload uncompressed so Microdroid can map it directly.
(cd "$STAGE" && zip -0 -q "$BUILD/base.apk" lib/arm64-v8a/microlab_payload.so assets/vm_config.json assets/lab-exec-probe)

"$BUILD_TOOLS/zipalign" -P 16 -f 4 "$BUILD/base.apk" "$BUILD/aligned.apk"

KEYSTORE="${LAB_KEYSTORE:-$ROOT/keystore/microlab-test.jks}"
KS_ALIAS="${LAB_KEY_ALIAS:-microlab}"
KS_PASS="${LAB_KEYSTORE_PASS:-microlab}"
if [[ ! -f "$KEYSTORE" ]]; then
  if ! command -v keytool >/dev/null 2>&1; then
    echo "ERROR: keystore $KEYSTORE not found and keytool is not available" >&2
    exit 1
  fi
  echo "WARN: keystore not found; generating a temporary test keystore at $KEYSTORE" >&2
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$KS_ALIAS" \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Microdroid Linux Lab Test, O=Microdroid Linux Lab" >/dev/null
fi

"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v2-signing-enabled true --v3-signing-enabled true \
  --v4-signing-enabled false \
  --out "$DIST/Microdroid-Payload.apk" "$BUILD/aligned.apk"
rm -f "$DIST/Microdroid-Payload.apk.idsig"
# NOTE: the AVF IDSIG is NOT built here. It is generated on the device with
# "/apex/com.android.virt/bin/vm create-idsig" (see scripts/adb-prepare.sh).

echo "== [5/6] Verify payload APK =="
"$BUILD_TOOLS/apksigner" verify --verbose "$DIST/Microdroid-Payload.apk" >/dev/null
UNZIP_LIST="$(unzip -Z1 "$DIST/Microdroid-Payload.apk")"
echo "$UNZIP_LIST"
echo "$UNZIP_LIST" | grep -qx 'lib/arm64-v8a/microlab_payload.so' \
  || { echo "ERROR: payload APK does not contain lib/arm64-v8a/microlab_payload.so" >&2; exit 1; }
echo "$UNZIP_LIST" | grep -qx 'assets/vm_config.json' \
  || { echo "ERROR: payload APK does not contain assets/vm_config.json" >&2; exit 1; }
echo "$UNZIP_LIST" | grep -qx 'assets/lab-exec-probe' \
  || { echo "ERROR: payload APK does not contain assets/lab-exec-probe" >&2; exit 1; }
if echo "$UNZIP_LIST" | grep -qE 'libvm_payload\.so|libc\+\+_shared\.so'; then
  echo "ERROR: stub or shared STL was packaged into the payload APK" >&2
  exit 1
fi
OTHER_LIBS="$(echo "$UNZIP_LIST" | grep '^lib/' | grep -v '^lib/arm64-v8a/microlab_payload.so$' || true)"
if [[ -n "$OTHER_LIBS" ]]; then
  echo "ERROR: unexpected native libraries in payload APK: $OTHER_LIBS" >&2
  exit 1
fi

# Extracted .so inside the APK must be byte-identical to the built library.
unzip -p "$DIST/Microdroid-Payload.apk" lib/arm64-v8a/microlab_payload.so > "$BUILD/apk_extracted.so"
cmp -s "$SO" "$BUILD/apk_extracted.so" || { echo "ERROR: packaged .so differs from built .so" >&2; exit 1; }

echo "== [6/6] Payload build OK =="
echo "Payload APK: $DIST/Microdroid-Payload.apk"
echo "Payload .so sha256: $(sha256sum "$SO" | awk '{print $1}')"
