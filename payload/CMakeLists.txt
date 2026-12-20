cmake_minimum_required(VERSION 3.22.1)
project(microlab_payload LANGUAGES C CXX)

# Microdroid Linux Lab - guest payload (stage 1: diagnostic payload).
# Built only for ARM64 (arm64-v8a) with the Android NDK toolchain.
#
# Output layout (copied into the payload APK by scripts/build-payload.sh):
#   lib/arm64-v8a/microlab_payload.so   <- guest payload, exports AVmPayload_main
#
# libvm_payload.so is built as a LINK-ONLY stub. It is never copied into the
# APK: inside Microdroid the real libvm_payload.so from the VM system image
# provides the symbols (same model as AOSP "libvm_payload#current").

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

if(NOT ANDROID_ABI STREQUAL "arm64-v8a")
  message(FATAL_ERROR "Microdroid payload must be built for arm64-v8a (got '${ANDROID_ABI}')")
endif()

set(LAB_PAYLOAD_VERSION "0.2.0-stage2-probe" CACHE STRING "Payload version string")

# ---------------------------------------------------------------------------
# Link-only stub of the official AOSP VM Payload API (vm_payload.h / vm_main.h)
# ---------------------------------------------------------------------------
add_library(vm_payload_stub SHARED stub/vm_payload_stub.c)
set_target_properties(vm_payload_stub PROPERTIES
  OUTPUT_NAME "vm_payload"
  SO_NAME "libvm_payload.so"
  PREFIX "lib"
)
target_compile_options(vm_payload_stub PRIVATE -fvisibility=hidden -Wall -Wextra)
target_link_options(vm_payload_stub PRIVATE
  "-Wl,-soname,libvm_payload.so"
  "-Wl,-z,max-page-size=16384"
  "-Wl,--build-id=sha1"
)

# ---------------------------------------------------------------------------
# Guest payload
# ---------------------------------------------------------------------------
add_library(microlab_payload SHARED
  src/payload_main.cpp
  src/probe.cpp
  src/modules.cpp
  src/probe2.cpp
  src/vsock.cpp
  src/log.cpp
)
# The payload file is named exactly as required by assets/vm_config.json:
#   "task": { "type": "microdroid_launcher", "command": "microlab_payload.so" }
# microdroid_manager resolves it as <apk-contents>/lib/<abi>/<command>.
set_target_properties(microlab_payload PROPERTIES
  PREFIX ""
  OUTPUT_NAME "microlab_payload"
  SO_NAME "microlab_payload.so"
)

target_include_directories(microlab_payload PRIVATE include src)
target_compile_definitions(microlab_payload PRIVATE
  LAB_PAYLOAD_VERSION="${LAB_PAYLOAD_VERSION}"
)
target_compile_options(microlab_payload PRIVATE
  -Wall -Wextra -Werror=return-type
  -fvisibility=hidden
  -fstack-protector-strong
  -ffunction-sections -fdata-sections
  -O2
)
target_link_libraries(microlab_payload PRIVATE
  vm_payload_stub   # becomes DT_NEEDED libvm_payload.so (resolved by the VM)
  log               # liblog.so (allowed by microdroid_launcher)
)
target_link_options(microlab_payload PRIVATE
  "-Wl,-soname,microlab_payload.so"
  "-Wl,-z,max-page-size=16384"
  "-Wl,-z,relro,-z,now"
  "-Wl,--build-id=sha1"
  "-Wl,--gc-sections"
  "-Wl,--exclude-libs,ALL"
  "-Wl,--fatal-warnings"
)
# Static libc++ so the payload does not need libc++_shared.so in the APK.
target_link_libraries(microlab_payload PRIVATE c++_static)

# ---------------------------------------------------------------------------
# Stage-2 probe helper: tiny static ARM64 executable packaged as
# assets/lab-exec-probe inside the payload APK. The payload tries to execute
# it from the APK contents, encrypted storage, /tmp, /dev/shm and a memfd.
# ---------------------------------------------------------------------------
add_executable(lab_exec_probe src/exec_probe.c)
set_target_properties(lab_exec_probe PROPERTIES
  OUTPUT_NAME "lab-exec-probe"
  RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
)
target_compile_options(lab_exec_probe PRIVATE
  -Os -Wall -Wextra
  -fPIE -fstack-protector-strong
)
target_link_options(lab_exec_probe PRIVATE
  -static-pie
  "-Wl,-z,max-page-size=16384"
  "-Wl,--build-id=sha1"
  -s
)

install(TARGETS microlab_payload
  LIBRARY DESTINATION lib/arm64-v8a
)
