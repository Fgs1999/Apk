// Microdroid Linux Lab - AF_VSOCK helpers for the guest payload.
#pragma once

#include <cstdint>

// Creates a listening AF_VSOCK socket on `port` bound to VMADDR_CID_ANY.
// Returns the file descriptor or -1 (errno is preserved).
int lab_vsock_listen(uint32_t port, int backlog);

// Accepts one connection. Waits up to `timeout_ms` (-1 = forever).
// Returns the client fd, or -1 on timeout or error.
int lab_vsock_accept(int listen_fd, int timeout_ms);

// Connects to CID:port. Returns the fd or -1 (errno is preserved).
int lab_vsock_connect(uint32_t cid, uint32_t port);
