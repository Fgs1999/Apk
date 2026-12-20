// Microdroid Linux Lab - guest environment probe.
#pragma once

#include <cstddef>

#include "modules.h"

// Fills ctx with information from the guest environment and logs a report.
void lab_probe_environment(PayloadContext* ctx);

// Returns true if a file exists and can be read. Copies at most size-1 bytes
// into out and NUL-terminates it. Returns false on any error.
bool lab_read_small_file(const char* path, char* out, size_t size);

// Logs up to max_entries names of a directory (non-recursive).
void lab_list_dir(const char* path, int max_entries);
