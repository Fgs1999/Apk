// Microdroid Linux Lab - Microdroid guest payload (stage 1).
//
// Entry point: extern "C" int AVmPayload_main(void)
// Declared in the official AOSP header vm_main.h (Android 15, API 35).
//
// Lifecycle:
//   1. install signal handlers (SIGTERM/SIGINT/SIGHUP/SIGQUIT)
//   2. probe the guest environment and log a diagnostic report
//   3. probe + initialize payload modules (diagnostics, busybox probe)
//   4. AVmPayload_notifyPayloadReady() -> host sees "payload is ready"
//   5. stay idle (1 s ticks, one heartbeat every 30 s, no busy loop)
//   6. on termination signal: shut modules down and return 0 -> VM powers off
//
// The stage-1 payload has no shell, no custom kernel and no host channel.

#include <signal.h>
#include <time.h>
#include <unistd.h>

#include <cstddef>
#include <cstring>

#include <vm_main.h>
#include <vm_payload.h>

#include "log.h"
#include "modules.h"
#include "probe.h"

#ifndef LAB_PAYLOAD_VERSION
#define LAB_PAYLOAD_VERSION "0.2.0-stage2-probe"
#endif

namespace {

constexpr const char* kLabName = "Microdroid Linux Lab";
constexpr int kHeartbeatTicks = 30;  // seconds between heartbeat log lines

volatile sig_atomic_t g_stop_requested = 0;
volatile sig_atomic_t g_stop_signal = 0;

void handle_stop_signal(int sig) {
    g_stop_signal = sig;
    g_stop_requested = 1;
}

void install_signal_handlers(void) {
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = handle_stop_signal;
    sigemptyset(&sa.sa_mask);
    sa.sa_flags = 0;  // no SA_RESTART: nanosleep returns EINTR on a signal
    sigaction(SIGTERM, &sa, nullptr);
    sigaction(SIGINT, &sa, nullptr);
    sigaction(SIGHUP, &sa, nullptr);
    sigaction(SIGQUIT, &sa, nullptr);
    signal(SIGPIPE, SIG_IGN);
}

void sleep_one_second(void) {
    struct timespec ts;
    ts.tv_sec = 1;
    ts.tv_nsec = 0;
    // Interrupted by a signal: loop condition re-checks g_stop_requested.
    nanosleep(&ts, nullptr);
}

void log_banner(void) {
    LAB_LOGI("========================================");
    LAB_LOGI("%s - Microdroid payload %s", kLabName, LAB_PAYLOAD_VERSION);
    LAB_LOGI("build: " __DATE__ " " __TIME__);
#if defined(__aarch64__)
    LAB_LOGI("architecture: aarch64 (compiled as ARM64)");
#else
    LAB_LOGE("architecture: payload was NOT compiled for aarch64");
#endif
    LAB_LOGI("VM Payload API: vm_payload.h / vm_main.h (Android 15 / API 35)");
    LAB_LOGI("========================================");
}

bool run_module(PayloadModule const& module, PayloadContext& ctx, bool* initialized) {
    *initialized = false;
    bool available = module.probe != nullptr && module.probe(ctx);
    const char* status = module.status != nullptr ? module.status(ctx) : "sin estado";
    LAB_LOGI("[module %s] version=%s status=%s", module.name, module.version, status);
    if (!available) {
        return false;
    }
    if (module.init != nullptr) {
        *initialized = module.init(ctx);
    } else {
        *initialized = true;
    }
    return *initialized;
}

}  // namespace

extern "C" __attribute__((visibility("default"))) int AVmPayload_main(void) {
    lab_log_open();
    install_signal_handlers();
    log_banner();

    PayloadContext ctx;
    memset(&ctx, 0, sizeof(ctx));
    lab_probe_environment(&ctx);

    size_t module_count = 0;
    const PayloadModule* modules = lab_modules(&module_count);
    bool initialized[16];
    if (module_count > sizeof(initialized) / sizeof(initialized[0])) {
        module_count = sizeof(initialized) / sizeof(initialized[0]);
    }
    for (size_t i = 0; i < module_count; i++) {
        run_module(modules[i], ctx, &initialized[i]);
    }

    LAB_LOGI("payload initialization complete");
    AVmPayload_notifyPayloadReady();
    LAB_LOGI("payload is ready (AVmPayload_notifyPayloadReady called); "
             "waiting for SIGTERM/SIGINT");

    int ticks = 0;
    unsigned long uptime_seconds = 0;
    while (!g_stop_requested) {
        sleep_one_second();
        if (g_stop_requested) {
            break;
        }
        ticks++;
        uptime_seconds++;
        if (ticks >= kHeartbeatTicks) {
            ticks = 0;
            LAB_LOGI("heartbeat: payload alive, uptime=%lu s, stop with SIGTERM "
                     "(or stop the vm run-app process on the host)",
                     uptime_seconds);
        }
    }

    LAB_LOGI("termination requested (signal %d); shutting down", static_cast<int>(g_stop_signal));
    for (size_t i = module_count; i > 0; i--) {
        const PayloadModule& module = modules[i - 1];
        if (initialized[i - 1] && module.shutdown != nullptr) {
            module.shutdown(ctx);
        }
    }
    LAB_LOGI("%s payload stopped cleanly (exit code 0)", kLabName);
    return 0;
}
