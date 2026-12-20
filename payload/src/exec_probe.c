// Microdroid Linux Lab - tiny static ARM64 helper used by the stage-2 probe.
//
// The payload tries to execute this binary from several locations inside the
// guest (APK contents, encrypted storage, /tmp, /dev/shm and a memfd) to learn
// which of them are executable under UID 6000 and Microdroid SELinux. When it
// runs, it prints its identity and exits with code 0.

#include <stdio.h>
#include <unistd.h>

int main(int argc, char** argv) {
    printf("EXEC_PROBE_OK pid=%d uid=%d gid=%d argc=%d", (int)getpid(), (int)getuid(),
           (int)getgid(), argc);
    for (int i = 1; i < argc; i++) {
        printf(" arg%d=%s", i, argv[i]);
    }
    printf("\n");
    fflush(stdout);
    return 0;
}
