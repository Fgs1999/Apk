// Microdroid Linux Lab - stage-2 probe module.
//
// This module answers the questions that block the BusyBox shell in Microdroid:
//   1. Can the guest execute a binary stored in the read-only APK contents?
//   2. Which directories are writable/executable? Does memfd_create+execveat work?
//   3. Does an AF_VSOCK listener on port 5000 work and is it reachable from the
//      host shell (UID 2000) with the microlab-client tool?
//   4. Are /dev/ttyS0, /dev/hvc0 or a PTY usable for an interactive shell?
//   5. Does the encrypted storage (--storage) persist files across VM runs?
//
// Lines starting with "[PROBE2]" are written to logcat (tag MICROLAB), kept in
// memory and served over vsock port 5000.

#include "probe2.h"

#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/sysmacros.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#include "log.h"
#include "probe.h"
#include "vsock.h"

#ifndef LAB_PAYLOAD_VERSION
#define LAB_PAYLOAD_VERSION "0.2.0-stage2-probe"
#endif

#ifndef AT_EMPTY_PATH
#define AT_EMPTY_PATH 0x1000
#endif

extern char** environ;

namespace {

constexpr uint32_t kProbeVsockPort = 5000;
constexpr const char* kExecProbeAsset = "lab-exec-probe";

struct Probe2State {
    int listen_fd = -1;
    int listen_errno = 0;
    pthread_t thread;
    bool thread_started = false;
    std::atomic<bool> stop{false};
    std::mutex mu;
    std::string report;
    std::string last_request;
};

Probe2State g_state;

// --- report buffer ---------------------------------------------------------

struct Report {
    std::string text;

    void add(const char* fmt, ...) __attribute__((format(printf, 2, 3))) {
        char line[1024];
        va_list ap;
        va_start(ap, fmt);
        vsnprintf(line, sizeof(line), fmt, ap);
        va_end(ap);
        text += line;
        text += '\n';
        LAB_LOGI("[PROBE2] %s", line);
    }
};

std::string one_line(const char* in) {
    std::string out;
    for (const char* p = in; *p != '\0'; p++) {
        if (*p == '\n' || *p == '\r') {
            out += " | ";
        } else {
            out += *p;
        }
    }
    return out;
}

// --- file helpers ----------------------------------------------------------

bool read_file_all(const char* path, std::vector<unsigned char>* out) {
    out->clear();
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        return false;
    }
    unsigned char buf[4096];
    for (;;) {
        ssize_t n = read(fd, buf, sizeof(buf));
        if (n < 0) {
            if (errno == EINTR) continue;
            close(fd);
            return false;
        }
        if (n == 0) break;
        out->insert(out->end(), buf, buf + n);
    }
    close(fd);
    return true;
}

bool write_file_all(const char* path, const void* data, size_t len) {
    int fd = open(path, O_CREAT | O_WRONLY | O_TRUNC | O_CLOEXEC, 0700);
    if (fd < 0) {
        return false;
    }
    const unsigned char* p = static_cast<const unsigned char*>(data);
    size_t off = 0;
    while (off < len) {
        ssize_t n = write(fd, p + off, len - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            close(fd);
            return false;
        }
        off += static_cast<size_t>(n);
    }
    fsync(fd);
    close(fd);
    return true;
}

// --- mount table -----------------------------------------------------------

struct MountInfo {
    bool found = false;
    std::string dev;
    std::string mnt;
    std::string fstype;
    std::string opts;
};

bool mount_has_opt(const std::string& opts, const char* opt) {
    size_t start = 0;
    while (start <= opts.size()) {
        size_t end = opts.find(',', start);
        if (end == std::string::npos) end = opts.size();
        if (opts.compare(start, end - start, opt) == 0) {
            return true;
        }
        start = end + 1;
    }
    return false;
}

MountInfo find_mount_for(const char* path) {
    MountInfo best;
    FILE* f = fopen("/proc/mounts", "re");
    if (f == nullptr) {
        return best;
    }
    char dev[256], mnt[300], fstype[64], opts[512];
    while (fscanf(f, "%255s %299s %63s %511s %*s %*s", dev, mnt, fstype, opts) == 4) {
        size_t mlen = strlen(mnt);
        if (mlen == 0) continue;
        bool prefix = strncmp(path, mnt, mlen) == 0 &&
                      (mlen == 1 || path[mlen] == '\0' || path[mlen] == '/');
        if (!prefix) continue;
        if (!best.found || mlen > best.mnt.size()) {
            best.found = true;
            best.dev = dev;
            best.mnt = mnt;
            best.fstype = fstype;
            best.opts = opts;
        }
    }
    fclose(f);
    return best;
}

void add_mount(Report& r, const char* label, const char* path) {
    if (path == nullptr || path[0] == '\0') {
        return;
    }
    MountInfo mi = find_mount_for(path);
    if (!mi.found) {
        r.add("MOUNT %-12s path=%s -> not listed in /proc/mounts", label, path);
        return;
    }
    r.add("MOUNT %-12s path=%s -> dev=%s mnt=%s type=%s ro=%s noexec=%s opts=%s", label,
          path, mi.dev.c_str(), mi.mnt.c_str(), mi.fstype.c_str(),
          mount_has_opt(mi.opts, "ro") ? "yes" : "no",
          mount_has_opt(mi.opts, "noexec") ? "yes" : "no", mi.opts.c_str());
}

// --- writable directories --------------------------------------------------

void test_write_dir(Report& r, const char* label, const char* dir) {
    if (dir == nullptr || dir[0] == '\0') {
        r.add("WRITE %-12s dir=(none)", label);
        return;
    }
    struct stat st;
    if (stat(dir, &st) != 0) {
        r.add("WRITE %-12s dir=%s -> stat FAILED errno=%d (%s)", label, dir, errno,
              strerror(errno));
        return;
    }
    if (!S_ISDIR(st.st_mode)) {
        r.add("WRITE %-12s dir=%s -> not a directory", label, dir);
        return;
    }
    char path[768];
    snprintf(path, sizeof(path), "%s/.lab-write-test", dir);
    int fd = open(path, O_CREAT | O_WRONLY | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) {
        r.add("WRITE %-12s dir=%s -> FAILED open errno=%d (%s) mode=%04o uid=%u", label, dir,
              errno, strerror(errno), st.st_mode & 07777, (unsigned)st.st_uid);
        return;
    }
    ssize_t ignored = write(fd, "ok", 2);
    (void)ignored;
    close(fd);
    unlink(path);
    r.add("WRITE %-12s dir=%s -> OK (file created and removed)", label, dir);
}

// --- execution tests -------------------------------------------------------

void finish_exec(Report& r, const char* label, const char* target, pid_t pid, int out_fd,
                 int err_fd) {
    int child_errno = 0;
    ssize_t en = read(err_fd, &child_errno, sizeof(child_errno));
    close(err_fd);

    char out[512];
    size_t out_len = 0;
    for (;;) {
        if (out_len + 1 >= sizeof(out)) break;
        ssize_t n = read(out_fd, out + out_len, sizeof(out) - 1 - out_len);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        out_len += static_cast<size_t>(n);
    }
    out[out_len] = '\0';
    close(out_fd);

    int status = 0;
    while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {
    }

    if (en == static_cast<ssize_t>(sizeof(child_errno))) {
        r.add("EXEC %-12s target=%s -> FAILED errno=%d (%s)", label, target, child_errno,
              strerror(child_errno));
        return;
    }
    if (WIFEXITED(status)) {
        r.add("EXEC %-12s target=%s -> OK exit=%d output=\"%s\"", label, target,
              WEXITSTATUS(status), one_line(out).c_str());
    } else if (WIFSIGNALED(status)) {
        r.add("EXEC %-12s target=%s -> CRASH signal=%d output=\"%s\"", label, target,
              WTERMSIG(status), one_line(out).c_str());
    } else {
        r.add("EXEC %-12s target=%s -> ENDED status=%d output=\"%s\"", label, target, status,
              one_line(out).c_str());
    }
}

// Runs execv(path) in a child and records errno/output.
void test_exec_path(Report& r, const char* label, const char* path) {
    int out_pipe[2];
    int err_pipe[2];
    if (pipe(out_pipe) != 0) {
        r.add("EXEC %-12s -> pipe FAILED errno=%d", label, errno);
        return;
    }
    if (pipe(err_pipe) != 0) {
        r.add("EXEC %-12s -> pipe FAILED errno=%d", label, errno);
        close(out_pipe[0]);
        close(out_pipe[1]);
        return;
    }
    pid_t pid = fork();
    if (pid < 0) {
        r.add("EXEC %-12s -> fork FAILED errno=%d (%s)", label, errno, strerror(errno));
        close(out_pipe[0]);
        close(out_pipe[1]);
        close(err_pipe[0]);
        close(err_pipe[1]);
        return;
    }
    if (pid == 0) {
        close(out_pipe[0]);
        close(err_pipe[0]);
        dup2(out_pipe[1], STDOUT_FILENO);
        dup2(out_pipe[1], STDERR_FILENO);
        close(out_pipe[1]);
        char* const argv[] = {const_cast<char*>(path), const_cast<char*>("arg-from-probe"),
                              nullptr};
        execv(path, argv);
        int e = errno;
        ssize_t ignored = write(err_pipe[1], &e, sizeof(e));
        (void)ignored;
        close(err_pipe[1]);
        _exit(127);
    }
    close(out_pipe[1]);
    close(err_pipe[1]);
    finish_exec(r, label, path, pid, out_pipe[0], err_pipe[0]);
}

// Runs execveat(memfd, "", ..., AT_EMPTY_PATH) in a child.
void test_exec_memfd(Report& r, const char* label, const std::vector<unsigned char>& data) {
    if (data.empty()) {
        r.add("EXEC %-12s -> no binary data available", label);
        return;
    }
    int memfd = memfd_create("lab-exec-probe", 0);
    if (memfd < 0) {
        r.add("EXEC %-12s -> memfd_create FAILED errno=%d (%s)", label, errno, strerror(errno));
        return;
    }
    size_t off = 0;
    while (off < data.size()) {
        ssize_t n = write(memfd, data.data() + off, data.size() - off);
        if (n < 0) {
            if (errno == EINTR) continue;
            break;
        }
        off += static_cast<size_t>(n);
    }
    if (off != data.size()) {
        r.add("EXEC %-12s -> write to memfd FAILED errno=%d (%s)", label, errno,
              strerror(errno));
        close(memfd);
        return;
    }
    lseek(memfd, 0, SEEK_SET);

    int out_pipe[2];
    int err_pipe[2];
    if (pipe(out_pipe) != 0 || pipe(err_pipe) != 0) {
        r.add("EXEC %-12s -> pipe FAILED errno=%d", label, errno);
        close(memfd);
        return;
    }
    pid_t pid = fork();
    if (pid < 0) {
        r.add("EXEC %-12s -> fork FAILED errno=%d (%s)", label, errno, strerror(errno));
        close(memfd);
        close(out_pipe[0]);
        close(out_pipe[1]);
        close(err_pipe[0]);
        close(err_pipe[1]);
        return;
    }
    if (pid == 0) {
        close(out_pipe[0]);
        close(err_pipe[0]);
        dup2(out_pipe[1], STDOUT_FILENO);
        dup2(out_pipe[1], STDERR_FILENO);
        close(out_pipe[1]);
        char* const argv[] = {const_cast<char*>("lab-exec-probe"),
                              const_cast<char*>("arg-from-memfd"), nullptr};
        syscall(__NR_execveat, memfd, "", argv, environ, AT_EMPTY_PATH);
        int e = errno;
        ssize_t ignored = write(err_pipe[1], &e, sizeof(e));
        (void)ignored;
        close(err_pipe[1]);
        _exit(127);
    }
    close(out_pipe[1]);
    close(err_pipe[1]);
    finish_exec(r, label, "memfd:/lab-exec-probe", pid, out_pipe[0], err_pipe[0]);
    close(memfd);
}

void copy_and_exec(Report& r, const char* label, const char* dst_path,
                   const std::vector<unsigned char>& data) {
    if (data.empty()) {
        r.add("EXEC %-12s -> no binary data available", label);
        return;
    }
    if (!write_file_all(dst_path, data.data(), data.size())) {
        r.add("EXEC %-12s target=%s -> copy FAILED errno=%d (%s)", label, dst_path, errno,
              strerror(errno));
        return;
    }
    chmod(dst_path, 0755);
    test_exec_path(r, label, dst_path);
    unlink(dst_path);
}

// --- tty / PTY tests -------------------------------------------------------

void test_tty_node(Report& r, const char* path) {
    struct stat st;
    if (stat(path, &st) != 0) {
        r.add("TTY %-12s -> stat FAILED errno=%d (%s)", path, errno, strerror(errno));
        return;
    }
    int fd = open(path, O_RDWR | O_NOCTTY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) {
        r.add("TTY %-12s -> open RW FAILED errno=%d (%s) mode=%04o rdev=%u:%u uid=%u gid=%u",
              path, errno, strerror(errno), st.st_mode & 07777, major(st.st_rdev),
              minor(st.st_rdev), (unsigned)st.st_uid, (unsigned)st.st_gid);
        return;
    }
    struct termios tio;
    bool is_tty = tcgetattr(fd, &tio) == 0;
    r.add("TTY %-12s -> open RW OK mode=%04o rdev=%u:%u uid=%u gid=%u tcgetattr=%s", path,
          st.st_mode & 07777, major(st.st_rdev), minor(st.st_rdev), (unsigned)st.st_uid,
          (unsigned)st.st_gid, is_tty ? "yes" : "no");
    close(fd);
}

void test_pty(Report& r) {
    int master = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (master < 0) {
        r.add("PTY -> posix_openpt FAILED errno=%d (%s)", errno, strerror(errno));
        return;
    }
    if (grantpt(master) != 0 || unlockpt(master) != 0) {
        r.add("PTY -> grantpt/unlockpt FAILED errno=%d (%s)", errno, strerror(errno));
        close(master);
        return;
    }
    char* name = ptsname(master);
    if (name == nullptr) {
        r.add("PTY -> ptsname FAILED errno=%d (%s)", errno, strerror(errno));
        close(master);
        return;
    }
    std::string slave_name = name;
    int slave = open(slave_name.c_str(), O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (slave < 0) {
        r.add("PTY -> posix_openpt OK slave=%s but open FAILED errno=%d (%s)",
              slave_name.c_str(), errno, strerror(errno));
        close(master);
        return;
    }
    r.add("PTY -> OK master=%d slave=%s (interactive shell channel is possible)", master,
          slave_name.c_str());
    close(slave);
    close(master);
}

// --- storage persistence ---------------------------------------------------

void test_storage(Report& r, const PayloadContext& ctx) {
    if (!ctx.has_encrypted_storage) {
        r.add("STORAGE: not configured (start vm run-app with --storage FILE --storage-size N)");
        return;
    }
    const char* dir = ctx.encrypted_storage;
    add_mount(r, "storage", dir);
    test_write_dir(r, "storage", dir);

    char state_path[768];
    snprintf(state_path, sizeof(state_path), "%s/probe-state.txt", dir);
    char prev[1024];
    prev[0] = '\0';
    bool had_prev = lab_read_small_file(state_path, prev, sizeof(prev));

    int boot_seq = 1;
    if (had_prev) {
        int parsed = 0;
        if (sscanf(prev, "boot_seq=%d", &parsed) == 1 && parsed > 0) {
            boot_seq = parsed + 1;
        }
    }

    time_t now = time(nullptr);
    struct tm utc;
    gmtime_r(&now, &utc);
    char stamp[64];
    strftime(stamp, sizeof(stamp), "%Y-%m-%dT%H:%M:%SZ", &utc);

    char content[256];
    int n = snprintf(content, sizeof(content), "boot_seq=%d\nlast_boot_utc=%s\npid=%d\n",
                     boot_seq, stamp, (int)getpid());
    bool wrote_state =
            n > 0 && write_file_all(state_path, content, static_cast<size_t>(n));
    char verify[256];
    verify[0] = '\0';
    bool read_back = lab_read_small_file(state_path, verify, sizeof(verify)) &&
                     strcmp(verify, content) == 0;

    char history_path[768];
    snprintf(history_path, sizeof(history_path), "%s/probe-history.log", dir);
    int history_lines = 0;
    std::vector<unsigned char> hist;
    if (read_file_all(history_path, &hist)) {
        for (unsigned char c : hist) {
            if (c == '\n') history_lines++;
        }
    }

    char hist_line[256];
    int hn = snprintf(hist_line, sizeof(hist_line), "%s boot_seq=%d uid=%d\n", stamp, boot_seq,
                      (int)getuid());
    int hfd = open(history_path, O_CREAT | O_WRONLY | O_APPEND | O_CLOEXEC, 0600);
    bool appended = false;
    if (hfd >= 0) {
        if (hn > 0) {
            ssize_t w = write(hfd, hist_line, static_cast<size_t>(hn));
            appended = (w == hn);
        }
        fsync(hfd);
        close(hfd);
        if (appended) history_lines++;
    }

    r.add("STORAGE persistence: state=%s previous=%s boot_seq=%d write=%s read_back=%s "
          "history=%s lines=%d",
          state_path, had_prev ? "yes" : "no", boot_seq, wrote_state ? "OK" : "FAILED",
          read_back ? "OK" : "FAILED", appended ? "OK" : "FAILED", history_lines);
    if (had_prev) {
        r.add("STORAGE previous_state: \"%s\"", one_line(prev).c_str());
    }
    r.add("STORAGE proof: run the VM again with the same --storage; previous=yes and a higher "
          "boot_seq mean the encrypted storage persists.");
}

// --- vsock server ----------------------------------------------------------

void send_all(int fd, const char* data, size_t len) {
    size_t off = 0;
    while (off < len) {
        ssize_t n = send(fd, data + off, len - off, MSG_NOSIGNAL);
        if (n < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (n == 0) break;
        off += static_cast<size_t>(n);
    }
}

std::string handle_request(const std::string& req) {
    if (req.empty() || req == "probe" || req == "report") {
        std::lock_guard<std::mutex> lock(g_state.mu);
        return g_state.report;
    }
    if (req == "ping") {
        return "pong\n";
    }
    if (req == "version") {
        return std::string("microlab-payload ") + LAB_PAYLOAD_VERSION + "\n";
    }
    if (req == "help") {
        return "commands: probe | ping | version | help\n";
    }
    return "unknown command: " + req + "\ncommands: probe | ping | version | help\n";
}

void serve_client(int fd) {
    char buf[256];
    size_t len = 0;
    for (;;) {
        if (len + 1 >= sizeof(buf)) break;
        struct pollfd pfd;
        memset(&pfd, 0, sizeof(pfd));
        pfd.fd = fd;
        pfd.events = POLLIN;
        int rc = poll(&pfd, 1, 2000);
        if (rc < 0 && errno == EINTR) continue;
        if (rc <= 0) break;
        ssize_t n = recv(fd, buf + len, sizeof(buf) - 1 - len, 0);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        len += static_cast<size_t>(n);
        buf[len] = '\0';
        if (memchr(buf, '\n', len) != nullptr) break;
    }
    buf[len] = '\0';

    std::string req;
    size_t start = 0;
    while (start < len && (buf[start] == ' ' || buf[start] == '\t')) start++;
    for (size_t i = start; i < len; i++) {
        if (buf[i] == '\n' || buf[i] == '\r') break;
        req += buf[i];
    }
    while (!req.empty() && (req.back() == ' ' || req.back() == '\t')) req.pop_back();

    {
        std::lock_guard<std::mutex> lock(g_state.mu);
        g_state.last_request = req;
    }
    LAB_LOGI("[PROBE2] vsock client connected; request=\"%s\"", req.c_str());

    std::string resp = handle_request(req);
    send_all(fd, resp.data(), resp.size());
    shutdown(fd, SHUT_WR);

    // Drain any remaining request bytes so the peer sees a clean close.
    char drain[64];
    for (int i = 0; i < 10; i++) {
        struct pollfd pfd;
        memset(&pfd, 0, sizeof(pfd));
        pfd.fd = fd;
        pfd.events = POLLIN;
        if (poll(&pfd, 1, 100) <= 0) break;
        if (recv(fd, drain, sizeof(drain), 0) <= 0) break;
    }
}

void* server_thread(void*) {
    LAB_LOGI("[PROBE2] vsock server thread started (port %u)", kProbeVsockPort);
    while (!g_state.stop.load()) {
        int cfd = lab_vsock_accept(g_state.listen_fd, 300);
        if (cfd < 0) continue;
        serve_client(cfd);
        close(cfd);
    }
    return nullptr;
}

// --- full report -----------------------------------------------------------

std::string build_report(PayloadContext& ctx) {
    Report r;
    r.add("PROBE2 version=%s uid=%d gid=%d pid=%d", LAB_PAYLOAD_VERSION, (int)getuid(),
          (int)getgid(), (int)getpid());

    char selinux[256];
    if (lab_read_small_file("/proc/self/attr/current", selinux, sizeof(selinux))) {
        r.add("SELINUX payload context: %s", one_line(selinux).c_str());
    } else {
        r.add("SELINUX payload context: unreadable (errno=%d %s)", errno, strerror(errno));
    }
    if (lab_read_small_file("/proc/1/attr/current", selinux, sizeof(selinux))) {
        r.add("SELINUX init context: %s", one_line(selinux).c_str());
    }
    if (lab_read_small_file("/sys/fs/selinux/enforce", selinux, sizeof(selinux))) {
        r.add("SELINUX enforce: %s", one_line(selinux).c_str());
    }

    r.add("PATHS apk_contents=%s encrypted_storage=%s",
          ctx.has_apk_contents ? ctx.apk_contents : "(none)",
          ctx.has_encrypted_storage ? ctx.encrypted_storage : "(none)");

    // 1. mounts for the locations that matter.
    add_mount(r, "apk", ctx.has_apk_contents ? ctx.apk_contents : nullptr);
    add_mount(r, "storage", ctx.has_encrypted_storage ? ctx.encrypted_storage : nullptr);
    add_mount(r, "root", "/");
    add_mount(r, "tmp", "/tmp");
    add_mount(r, "devshm", "/dev/shm");

    // 2. writable directories.
    test_write_dir(r, "apk", ctx.apk_contents);
    char apk_assets[768] = "";
    if (ctx.has_apk_contents) {
        snprintf(apk_assets, sizeof(apk_assets), "%s/assets", ctx.apk_contents);
        test_write_dir(r, "apk_assets", apk_assets);
    }
    if (ctx.has_encrypted_storage) {
        test_write_dir(r, "storage", ctx.encrypted_storage);
    }
    test_write_dir(r, "tmp", "/tmp");
    test_write_dir(r, "devshm", "/dev/shm");
    test_write_dir(r, "data_local", "/data/local/tmp");

    // 3. execution tests.
    std::vector<unsigned char> probe_bin;
    char probe_asset_path[768] = "";
    bool have_asset = false;
    if (ctx.has_apk_contents) {
        char apk_root[512];
        snprintf(apk_root, sizeof(apk_root), "%s", ctx.apk_contents);
        // APK contents layout from Microdroid: root contains assets/ and lib/.
        snprintf(probe_asset_path, sizeof(probe_asset_path), "%s/assets/%s", apk_root,
                 kExecProbeAsset);
        have_asset = read_file_all(probe_asset_path, &probe_bin);
        if (have_asset) {
            r.add("EXEC probe binary: %s (%zu bytes)", probe_asset_path, probe_bin.size());
            test_exec_path(r, "apk-assets", probe_asset_path);
        } else {
            char alt[768];
            snprintf(alt, sizeof(alt), "%s/%s", apk_root, kExecProbeAsset);
            have_asset = read_file_all(alt, &probe_bin);
            r.add("EXEC probe binary: NOT FOUND at %s (errno=%d %s)", probe_asset_path, errno,
                  strerror(errno));
            if (have_asset) {
                snprintf(probe_asset_path, sizeof(probe_asset_path), "%s", alt);
                test_exec_path(r, "apk-root", probe_asset_path);
            }
        }
    } else {
        r.add("EXEC probe binary: apk contents path unavailable");
    }

    if (have_asset) {
        char dst[768];
        if (ctx.has_encrypted_storage) {
            char bin_dir[768];
            snprintf(bin_dir, sizeof(bin_dir), "%s/bin", ctx.encrypted_storage);
            if (mkdir(bin_dir, 0700) != 0 && errno != EEXIST) {
                r.add("EXEC storage-bin target=%s -> mkdir FAILED errno=%d (%s)", bin_dir,
                      errno, strerror(errno));
            } else {
                snprintf(dst, sizeof(dst), "%s/lab-exec-probe", bin_dir);
                copy_and_exec(r, "storage-bin", dst, probe_bin);
            }
        } else {
            r.add("EXEC storage-bin -> skipped (no encrypted storage)");
        }
        copy_and_exec(r, "tmp", "/tmp/lab-exec-probe", probe_bin);
        copy_and_exec(r, "devshm", "/dev/shm/lab-exec-probe", probe_bin);
        struct stat st;
        if (stat("/data/local/tmp", &st) == 0) {
            copy_and_exec(r, "data_local", "/data/local/tmp/lab-exec-probe", probe_bin);
        } else {
            r.add("EXEC data_local -> skipped (/data/local/tmp missing)");
        }
        test_exec_memfd(r, "memfd", probe_bin);
    } else if (ctx.has_apk_contents) {
        r.add("EXEC memfd -> skipped (probe binary not readable)");
    }

    // 4. tty / PTY.
    for (const char* node : {"/dev/ttyS0", "/dev/hvc0", "/dev/tty", "/dev/console",
                             "/dev/ptmx", "/dev/pts"}) {
        test_tty_node(r, node);
    }
    test_pty(r);

    // 5. encrypted storage persistence.
    test_storage(r, ctx);

    // 6. vsock listener status (opened in probe2_init before notifyPayloadReady).
    if (g_state.listen_fd >= 0) {
        r.add("VSOCK guest listener: OK AF_VSOCK port=%u (bound before notifyPayloadReady)",
              kProbeVsockPort);
    } else {
        r.add("VSOCK guest listener: FAILED port=%u errno=%d (%s)", kProbeVsockPort,
              g_state.listen_errno, strerror(g_state.listen_errno));
    }
    r.add("VSOCK host test: run microlab-client <CID> 5000 -c probe from UID 2000 shell");
    return r.text;
}

}  // namespace

bool probe2_probe(PayloadContext&) { return true; }

bool probe2_init(PayloadContext& ctx) {
    g_state.stop.store(false);
    g_state.listen_fd = lab_vsock_listen(kProbeVsockPort, 4);
    g_state.listen_errno = (g_state.listen_fd >= 0) ? 0 : errno;
    if (g_state.listen_fd < 0) {
        LAB_LOGW("[PROBE2] AF_VSOCK listen on port %u failed: errno=%d (%s)", kProbeVsockPort,
                 g_state.listen_errno, strerror(g_state.listen_errno));
    }

    std::string report = build_report(ctx);
    {
        std::lock_guard<std::mutex> lock(g_state.mu);
        g_state.report = report;
    }

    if (g_state.listen_fd >= 0) {
        if (pthread_create(&g_state.thread, nullptr, server_thread, nullptr) == 0) {
            g_state.thread_started = true;
        } else {
            LAB_LOGE("[PROBE2] could not start vsock server thread");
        }
    }
    LAB_LOGI("[PROBE2] probe finished (report %zu bytes, vsock=%s)",
             report.size(), g_state.listen_fd >= 0 ? "listening" : "unavailable");
    return true;
}

void probe2_shutdown(PayloadContext&) {
    g_state.stop.store(true);
    if (g_state.thread_started) {
        pthread_join(g_state.thread, nullptr);
        g_state.thread_started = false;
    }
    if (g_state.listen_fd >= 0) {
        close(g_state.listen_fd);
        g_state.listen_fd = -1;
    }
    LAB_LOGI("[PROBE2] vsock probe server stopped");
}

const char* probe2_status(const PayloadContext&) {
    return g_state.listen_fd >= 0 ? "sonda activa (vsock 5000)" : "sonda sin vsock";
}
