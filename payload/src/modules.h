// Microdroid Linux Lab - modular payload interface.
//
// Stage 1 ships two modules: "diagnostics" (built in) and "busybox"
// (availability probe only). Later stages plug BusyBox/musl userlands and the
// host<->VM channel in through this same interface without touching the
// lifecycle code in payload_main.cpp.
#pragma once

#include <cstddef>

struct PayloadContext {
    char apk_contents[512];
    bool has_apk_contents;
    char encrypted_storage[512];
    bool has_encrypted_storage;
    char busybox_path[512];
    bool has_busybox;
};

struct PayloadModule {
    const char* name;    // stable identifier, for example "busybox"
    const char* version; // module version or "n/a"
    // Returns true when the module can be used in this VM.
    bool (*probe)(PayloadContext& ctx);
    // Returns true on success. Called only when probe() returned true.
    bool (*init)(PayloadContext& ctx);
    // Releases module resources. Called only when init() returned true.
    void (*shutdown)(PayloadContext& ctx);
    // Human readable status reported in the boot log.
    const char* (*status)(const PayloadContext& ctx);
};

// Returns the static module table in initialization order.
const PayloadModule* lab_modules(size_t* count);
