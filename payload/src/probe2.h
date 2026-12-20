// Microdroid Linux Lab - stage-2 probe module.
//
// Runs the pre-implementation checks for the BusyBox shell inside Microdroid:
//   1. execution from the APK contents (uid 6000, mount, SELinux)
//   2. writable / executable directories and memfd_create + execveat
//   3. AF_VSOCK listener on port 5000 (tested from the host with microlab-client)
//   4. /dev/tty* and PTY availability
//   5. encrypted storage persistence (--storage)
//
// The module serves a small text protocol on vsock port 5000 ("probe", "ping",
// "version", "help") so the host can test the guest channel without a PTY.
#pragma once

#include "modules.h"

bool probe2_probe(PayloadContext& ctx);
bool probe2_init(PayloadContext& ctx);
void probe2_shutdown(PayloadContext& ctx);
const char* probe2_status(const PayloadContext& ctx);
