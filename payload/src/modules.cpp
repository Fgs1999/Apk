// Microdroid Linux Lab - payload modules (stage 1 + stage 2 probe).
#include "modules.h"

#include <unistd.h>

#include <cstdio>
#include <cstring>

#include "log.h"
#include "probe.h"
#include "probe2.h"

namespace {

// --- diagnostics ----------------------------------------------------------

bool diagnostics_probe(PayloadContext&) { return true; }

bool diagnostics_init(PayloadContext& ctx) {
    LAB_LOGI("[module diagnostics] guest diagnostic module ready "
             "(apk contents: %s, encrypted storage: %s)",
             ctx.has_apk_contents ? "available" : "missing",
             ctx.has_encrypted_storage ? "available" : "not configured");
    return true;
}

void diagnostics_shutdown(PayloadContext&) {
    LAB_LOGI("[module diagnostics] stopped");
}

const char* diagnostics_status(const PayloadContext&) {
    return "activo";
}

// --- busybox --------------------------------------------------------------
//
// Stage 1 only detects BusyBox. Stage 2 (BusyBox ARM64 + musl userland) will
// add an applet runner and a shell session to this module.

const char* const kBusyboxSystemPaths[] = {
        "/system/bin/busybox",
        "/system/xbin/busybox",
        "/vendor/bin/busybox",
        "/bin/busybox",
};

bool file_usable(const char* path) {
    return path != nullptr && path[0] != '\0' && access(path, R_OK | X_OK) == 0;
}

bool busybox_probe(PayloadContext& ctx) {
    ctx.busybox_path[0] = '\0';
    ctx.has_busybox = false;

    // 1. BusyBox delivered inside the payload APK contents (planned stage 2).
    if (ctx.has_apk_contents) {
        char candidate[768];
        snprintf(candidate, sizeof(candidate), "%s/bin/busybox", ctx.apk_contents);
        if (file_usable(candidate)) {
            snprintf(ctx.busybox_path, sizeof(ctx.busybox_path), "%s", candidate);
            ctx.has_busybox = true;
            return true;
        }
    }

    // 2. BusyBox already present in the Microdroid system image.
    for (const char* path : kBusyboxSystemPaths) {
        if (file_usable(path)) {
            snprintf(ctx.busybox_path, sizeof(ctx.busybox_path), "%s", path);
            ctx.has_busybox = true;
            return true;
        }
    }
    return false;
}

bool busybox_init(PayloadContext&) { return true; }

void busybox_shutdown(PayloadContext&) {}

const char* busybox_status(const PayloadContext& ctx) {
    return ctx.has_busybox
                   ? "BusyBox detectado; consola interactiva se añade tras la sonda de fase 2"
                   : "No disponible: BusyBox ARM64 + musl se integra tras la sonda de fase 2";
}

const PayloadModule kModules[] = {
        {"diagnostics", "1.0.0", diagnostics_probe, diagnostics_init, diagnostics_shutdown,
         diagnostics_status},
        {"busybox", "stage1-probe", busybox_probe, busybox_init, busybox_shutdown,
         busybox_status},
        {"probe2", "stage2-probe", probe2_probe, probe2_init, probe2_shutdown,
         probe2_status},
};

}  // namespace

const PayloadModule* lab_modules(size_t* count) {
    if (count != nullptr) {
        *count = sizeof(kModules) / sizeof(kModules[0]);
    }
    return kModules;
}
