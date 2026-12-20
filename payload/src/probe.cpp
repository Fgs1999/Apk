// Microdroid Linux Lab - guest environment probe.
#include "probe.h"

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/sysinfo.h>
#include <sys/utsname.h>
#include <unistd.h>

#include <cstdio>
#include <cstdlib>
#include <cstring>

#include <vm_payload.h>

#include "log.h"

bool lab_read_small_file(const char* path, char* out, size_t size) {
    if (path == nullptr || out == nullptr || size == 0) {
        return false;
    }
    out[0] = '\0';
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        return false;
    }
    ssize_t n = read(fd, out, size - 1);
    close(fd);
    if (n < 0) {
        out[0] = '\0';
        return false;
    }
    out[n] = '\0';
    return true;
}

void lab_list_dir(const char* path, int max_entries) {
    DIR* dir = opendir(path);
    if (dir == nullptr) {
        LAB_LOGW("cannot list %s: %s", path, strerror(errno));
        return;
    }
    int shown = 0;
    int total = 0;
    struct dirent* entry = nullptr;
    while ((entry = readdir(dir)) != nullptr) {
        if (strcmp(entry->d_name, ".") == 0 || strcmp(entry->d_name, "..") == 0) {
            continue;
        }
        total++;
        if (shown < max_entries) {
            LAB_LOGI("  entry: %s%s", entry->d_name,
                     entry->d_type == DT_DIR ? "/" : "");
            shown++;
        }
    }
    closedir(dir);
    if (total > shown) {
        LAB_LOGI("  ... %d more entries", total - shown);
    }
}

namespace {

struct GuestMemory {
    unsigned long long total_kib = 0;
    unsigned long long free_kib = 0;
    unsigned long long available_kib = 0;
    bool has_available = false;
};

bool read_guest_memory(GuestMemory* mem) {
    FILE* f = fopen("/proc/meminfo", "re");
    if (f == nullptr) {
        return false;
    }
    char line[256];
    bool any = false;
    while (fgets(line, sizeof(line), f) != nullptr) {
        unsigned long long value = 0;
        if (sscanf(line, "MemTotal: %llu kB", &value) == 1) {
            mem->total_kib = value;
            any = true;
        } else if (sscanf(line, "MemFree: %llu kB", &value) == 1) {
            mem->free_kib = value;
        } else if (sscanf(line, "MemAvailable: %llu kB", &value) == 1) {
            mem->available_kib = value;
            mem->has_available = true;
        }
    }
    fclose(f);
    return any;
}

void log_memory(void) {
    GuestMemory mem;
    if (read_guest_memory(&mem)) {
        if (mem.has_available) {
            LAB_LOGI("guest memory: total=%llu KiB available=%llu KiB free=%llu KiB",
                     mem.total_kib, mem.available_kib, mem.free_kib);
        } else {
            LAB_LOGI("guest memory: total=%llu KiB free=%llu KiB", mem.total_kib,
                     mem.free_kib);
        }
    } else {
        LAB_LOGW("guest memory: /proc/meminfo not readable");
    }

    struct sysinfo si;
    memset(&si, 0, sizeof(si));
    if (sysinfo(&si) == 0) {
        unsigned long long unit = static_cast<unsigned long long>(si.mem_unit);
        LAB_LOGI("sysinfo: totalram=%llu KiB freeram=%llu KiB procs=%u",
                 (static_cast<unsigned long long>(si.totalram) * unit) / 1024ULL,
                 (static_cast<unsigned long long>(si.freeram) * unit) / 1024ULL,
                 static_cast<unsigned>(si.procs));
    } else {
        LAB_LOGW("sysinfo failed: %s", strerror(errno));
    }
}

void log_identity_and_kernel(void) {
    struct utsname u;
    memset(&u, 0, sizeof(u));
    if (uname(&u) == 0) {
        LAB_LOGI("guest kernel: %s %s %s", u.sysname, u.release, u.machine);
        LAB_LOGI("guest hostname: %s", u.nodename);
    } else {
        LAB_LOGW("uname failed: %s", strerror(errno));
    }

    LAB_LOGI("payload pid=%d uid=%d gid=%d", getpid(), getuid(), getgid());

    char buf[512];
    if (lab_read_small_file("/proc/self/cmdline", buf, sizeof(buf))) {
        LAB_LOGI("payload cmdline: %s", buf);
    }
    if (lab_read_small_file("/proc/version", buf, sizeof(buf))) {
        // Strip trailing newline for cleaner log lines.
        size_t len = strlen(buf);
        while (len > 0 && (buf[len - 1] == '\n' || buf[len - 1] == '\r')) {
            buf[--len] = '\0';
        }
        LAB_LOGI("/proc/version: %s", buf);
    }
}

}  // namespace

void lab_probe_environment(PayloadContext* ctx) {
    log_identity_and_kernel();
    log_memory();

    // APK contents: unzipped payload APK, read-only, mounted by Microdroid.
    const char* apk_contents = AVmPayload_getApkContentsPath();
    if (apk_contents != nullptr && apk_contents[0] != '\0') {
        ctx->has_apk_contents = true;
        snprintf(ctx->apk_contents, sizeof(ctx->apk_contents), "%s", apk_contents);
        LAB_LOGI("apk contents path: %s", apk_contents);
        lab_list_dir(apk_contents, 8);
        char candidate[768];
        snprintf(candidate, sizeof(candidate), "%s/lib", apk_contents);
        lab_list_dir(candidate, 4);
    } else {
        ctx->has_apk_contents = false;
        LAB_LOGE("AVmPayload_getApkContentsPath returned NULL");
    }

    // Encrypted storage: only present when the VM was started with --storage.
    const char* storage = AVmPayload_getEncryptedStoragePath();
    if (storage != nullptr && storage[0] != '\0') {
        ctx->has_encrypted_storage = true;
        snprintf(ctx->encrypted_storage, sizeof(ctx->encrypted_storage), "%s", storage);
        LAB_LOGI("encrypted storage path: %s", storage);
    } else {
        ctx->has_encrypted_storage = false;
        LAB_LOGI("encrypted storage: not configured (start vm run-app with --storage "
                 "to enable it)");
    }
}
