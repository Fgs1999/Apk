/*
 * Microdroid Linux Lab - microlab-client.
 *
 * Small ARM64 Android tool that talks to the guest payload over AF_VSOCK.
 * It runs on the Android host as UID 2000 (aShell/Shizuku, adb shell -t or
 * Termux+ADB) and supports three modes:
 *
 *   1. -c '<command>'     non-interactive, one command (works without a TTY)
 *   2. stdin is not a TTY  forward stdin, then shutdown(SHUT_WR), print reply
 *   3. stdin is a TTY      raw interactive mode (Ctrl-D closes the write side)
 *
 * Examples:
 *   microlab-client 2049 5000 -c probe
 *   microlab-client 2049 5000 -c 'uname -a'
 *   echo probe | microlab-client 2049 5000
 *   adb shell -t /data/local/tmp/microlinux-lab/microlab-client 2049 5000
 */

#define _GNU_SOURCE
#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <linux/vm_sockets.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

static volatile sig_atomic_t g_stop = 0;

static void on_stop(int sig) {
    (void)sig;
    g_stop = 1;
}

static void usage(FILE* out) {
    fprintf(out,
            "Usage: microlab-client <CID> <PORT> [-c <command>] [--wait <seconds>]\n"
            "\n"
            "  <CID> <PORT>    guest CID and vsock port (stage-2 probe: 5000)\n"
            "  -c <command>    non-interactive: send one command, shutdown(SHUT_WR),\n"
            "                  print the reply and exit (no TTY needed)\n"
            "  --wait <sec>    retry the connection up to <sec> seconds (default 5)\n"
            "  -h, --help      show this help\n"
            "\n"
            "Modes:\n"
            "  -c is given          single command mode (aShell / Shizuku friendly)\n"
            "  stdin is not a TTY   forward stdin, then shutdown(SHUT_WR), print reply\n"
            "  stdin is a TTY       raw interactive mode (Ctrl-D closes the write side)\n"
            "\n"
            "Examples:\n"
            "  microlab-client 2049 5000 -c probe\n"
            "  microlab-client 2049 5000 -c 'uname -a'\n"
            "  echo probe | microlab-client 2049 5000\n"
            "  adb shell -t /data/local/tmp/microlinux-lab/microlab-client 2049 5000\n");
}

static bool write_all(int fd, const void* data, size_t len) {
    const char* p = (const char*)data;
    size_t off = 0;
    while (off < len) {
        ssize_t n = send(fd, p + off, len - off, MSG_NOSIGNAL);
        if (n < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (n == 0) return false;
        off += (size_t)n;
    }
    return true;
}

static void sleep_ms(int ms) {
    struct timespec ts;
    ts.tv_sec = ms / 1000;
    ts.tv_nsec = (long)(ms % 1000) * 1000000L;
    nanosleep(&ts, NULL);
}

static int connect_vsock(uint32_t cid, uint32_t port, int wait_seconds) {
    struct timespec start;
    clock_gettime(CLOCK_MONOTONIC, &start);
    int last_errno = 0;
    for (;;) {
        int fd = socket(AF_VSOCK, SOCK_STREAM | SOCK_CLOEXEC, 0);
        if (fd < 0) {
            last_errno = errno;
            /* Permanent local failures: no point retrying. */
            if (last_errno == EAFNOSUPPORT || last_errno == EPERM || last_errno == EACCES) {
                errno = last_errno;
                return -1;
            }
        } else {
            struct sockaddr_vm addr;
            memset(&addr, 0, sizeof(addr));
            addr.svm_family = AF_VSOCK;
            addr.svm_cid = cid;
            addr.svm_port = port;
            if (connect(fd, (struct sockaddr*)&addr, sizeof(addr)) == 0) {
                return fd;
            }
            last_errno = errno;
            close(fd);
            if (last_errno == EPERM || last_errno == EACCES || last_errno == EAFNOSUPPORT) {
                errno = last_errno;
                return -1;
            }
        }
        struct timespec now;
        clock_gettime(CLOCK_MONOTONIC, &now);
        long elapsed_ms = (now.tv_sec - start.tv_sec) * 1000L +
                          (now.tv_nsec - start.tv_nsec) / 1000000L;
        if (elapsed_ms >= (long)wait_seconds * 1000L) {
            errno = last_errno;
            return -1;
        }
        sleep_ms(200);
    }
}

/* Copies output from sock to STDOUT_FILENO until the peer closes. */
static int drain_socket(int sock) {
    char buf[4096];
    for (;;) {
        ssize_t n = recv(sock, buf, sizeof(buf), 0);
        if (n < 0) {
            if (errno == EINTR) continue;
            return 1;
        }
        if (n == 0) return 0;
        size_t off = 0;
        while (off < (size_t)n) {
            ssize_t w = write(STDOUT_FILENO, buf + off, (size_t)n - off);
            if (w < 0) {
                if (errno == EINTR) continue;
                return 1;
            }
            off += (size_t)w;
        }
    }
}

/* Single command mode: works without a TTY. */
static int run_command(int sock, const char* command) {
    fprintf(stderr, "microlab-client: sending command: %s\n", command);
    size_t len = strlen(command);
    if (!write_all(sock, command, len)) {
        fprintf(stderr, "microlab-client: send failed: %s\n", strerror(errno));
        return 1;
    }
    if (len == 0 || command[len - 1] != '\n') {
        if (!write_all(sock, "\n", 1)) {
            fprintf(stderr, "microlab-client: send failed: %s\n", strerror(errno));
            return 1;
        }
    }
    /* Tell the guest no more request bytes are coming. */
    fprintf(stderr, "microlab-client: shutting down write side, draining reply\n");
    shutdown(sock, SHUT_WR);
    int rc = drain_socket(sock);
    fprintf(stderr, "microlab-client: reply drained (rc=%d)\n", rc);
    return rc;
}

/* Stream mode: forwards stdin, half-closes with shutdown(SHUT_WR) at EOF. */
static int run_stream(int sock, bool raw_tty) {
    struct termios saved;
    if (raw_tty) {
        if (tcgetattr(STDIN_FILENO, &saved) == 0) {
            struct termios raw = saved;
            cfmakeraw(&raw);
            tcsetattr(STDIN_FILENO, TCSANOW, &raw);
        }
    }

    int rc = 0;
    bool stdin_open = true;
    while (!g_stop) {
        struct pollfd fds[2];
        memset(fds, 0, sizeof(fds));
        fds[0].fd = sock;
        fds[0].events = POLLIN;
        nfds_t nfds = 1;
        if (stdin_open) {
            fds[1].fd = STDIN_FILENO;
            fds[1].events = POLLIN;
            nfds = 2;
        }
        int pr = poll(fds, nfds, -1);
        if (pr < 0) {
            if (errno == EINTR) continue;
            rc = 1;
            break;
        }
        if (stdin_open && (fds[1].revents & (POLLIN | POLLHUP | POLLERR))) {
            char buf[4096];
            ssize_t n = read(STDIN_FILENO, buf, sizeof(buf));
            if (n > 0) {
                if (!write_all(sock, buf, (size_t)n)) {
                    fprintf(stderr, "microlab-client: send failed: %s\n", strerror(errno));
                    rc = 1;
                    break;
                }
            } else if (n == 0 || (n < 0 && errno != EINTR && errno != EAGAIN)) {
                /* EOF on stdin: close the write side, keep reading the reply. */
                shutdown(sock, SHUT_WR);
                stdin_open = false;
            }
        }
        if (fds[0].revents & (POLLIN | POLLHUP | POLLERR)) {
            char buf[4096];
            ssize_t n = recv(sock, buf, sizeof(buf), 0);
            if (n < 0) {
                if (errno == EINTR) continue;
                fprintf(stderr, "microlab-client: receive failed: %s\n", strerror(errno));
                rc = 1;
                break;
            }
            if (n == 0) break; /* guest closed the connection */
            size_t off = 0;
            while (off < (size_t)n) {
                ssize_t w = write(STDOUT_FILENO, buf + off, (size_t)n - off);
                if (w < 0) {
                    if (errno == EINTR) continue;
                    rc = 1;
                    break;
                }
                off += (size_t)w;
            }
            if (rc != 0) break;
        }
    }

    if (raw_tty) {
        tcsetattr(STDIN_FILENO, TCSANOW, &saved);
        fprintf(stderr, "\n");
    }
    return rc;
}

int main(int argc, char** argv) {
    fprintf(stderr, "microlab-client: starting (argc=%d)\n", argc);
    const char* command = NULL;
    int wait_seconds = 5;
    bool have_cid = false;
    bool have_port = false;
    uint32_t cid = 0;
    uint32_t port = 0;

    for (int i = 1; i < argc; i++) {
        const char* arg = argv[i];
        if (strcmp(arg, "-h") == 0 || strcmp(arg, "--help") == 0) {
            usage(stdout);
            return 0;
        }
        if (strcmp(arg, "-c") == 0) {
            if (i + 1 >= argc) {
                fprintf(stderr, "microlab-client: -c needs a command\n");
                usage(stderr);
                return 2;
            }
            command = argv[++i];
            continue;
        }
        if (strcmp(arg, "--wait") == 0) {
            if (i + 1 >= argc) {
                fprintf(stderr, "microlab-client: --wait needs a number of seconds\n");
                return 2;
            }
            wait_seconds = atoi(argv[++i]);
            if (wait_seconds < 0) wait_seconds = 0;
            continue;
        }
        if (arg[0] == '-') {
            fprintf(stderr, "microlab-client: unknown option '%s'\n", arg);
            usage(stderr);
            return 2;
        }
        if (!have_cid) {
            char* end = NULL;
            cid = (uint32_t)strtoul(arg, &end, 10);
            if (end == arg || *end != '\0') {
                fprintf(stderr, "microlab-client: invalid CID '%s'\n", arg);
                return 2;
            }
            have_cid = true;
        } else if (!have_port) {
            char* end = NULL;
            port = (uint32_t)strtoul(arg, &end, 10);
            if (end == arg || *end != '\0' || port == 0) {
                fprintf(stderr, "microlab-client: invalid PORT '%s'\n", arg);
                return 2;
            }
            have_port = true;
        } else {
            fprintf(stderr, "microlab-client: unexpected argument '%s'\n", arg);
            usage(stderr);
            return 2;
        }
    }

    if (!have_cid || !have_port) {
        fprintf(stderr, "microlab-client: missing required <CID> and/or <PORT>\n");
        usage(stderr);
        return 2;
    }

    fprintf(stderr, "microlab-client: args parsed cid=%u port=%u mode=%s wait=%d\n",
            cid, port, command != NULL ? "command" : "stream", wait_seconds);

    signal(SIGPIPE, SIG_IGN);
    struct sigaction sa;
    memset(&sa, 0, sizeof(sa));
    sa.sa_handler = on_stop;
    sigaction(SIGINT, &sa, NULL);
    sigaction(SIGTERM, &sa, NULL);

    fprintf(stderr, "microlab-client: connecting to vsock cid=%u port=%u (wait=%ds)\n",
            cid, port, wait_seconds);
    int sock = connect_vsock(cid, port, wait_seconds);
    if (sock < 0) {
        fprintf(stderr, "microlab-client: cannot connect to vsock cid=%u port=%u: %s\n",
                cid, port, strerror(errno));
        return 1;
    }
    fprintf(stderr, "microlab-client: connected (fd=%d)\n", sock);

    int rc;
    if (command != NULL) {
        rc = run_command(sock, command);
    } else {
        bool tty = isatty(STDIN_FILENO) == 1;
        rc = run_stream(sock, tty);
    }
    close(sock);
    return rc;
}
