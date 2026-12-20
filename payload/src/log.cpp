// Microdroid Linux Lab - guest logging helpers.
#include "log.h"

#include <fcntl.h>
#include <unistd.h>

#include <cstdarg>
#include <cstdio>
#include <cstring>

namespace {
constexpr char kTag[] = "MICROLAB";
int g_kmsg_fd = -1;
}  // namespace

void lab_log_open(void) {
    // /dev/kmsg is optional. Production VMs may deny access; ignore failures.
    if (g_kmsg_fd < 0) {
        int fd = open("/dev/kmsg", O_WRONLY | O_CLOEXEC);
        g_kmsg_fd = (fd >= 0) ? fd : -1;
    }
}

void lab_log(int prio, const char* fmt, ...) {
    char msg[768];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(msg, sizeof(msg), fmt, ap);
    va_end(ap);

    __android_log_print(prio, kTag, "%s", msg);

    if (g_kmsg_fd >= 0) {
        char line[1024];
        int n = snprintf(line, sizeof(line), "microlab: %s\n", msg);
        if (n > 0) {
            ssize_t ignored = write(g_kmsg_fd, line, static_cast<size_t>(n));
            (void)ignored;
        }
    }

    // stdout/stderr are /dev/null when launched by microdroid_manager, but
    // keep them usable for manual or local test runs.
    FILE* out = (prio >= ANDROID_LOG_ERROR) ? stderr : stdout;
    fprintf(out, "[microlab] %s\n", msg);
    fflush(out);
}
