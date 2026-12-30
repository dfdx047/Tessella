// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// The emulator side of libtessella_exec.so (src/exec/exec_main.c): runs one
// ARMv7 program in a container of its own and exits with its status.
//
//   libtessella_exec.so <program> [arguments...]
//
// The archive's launch tells it where things are through the environment
// (GuestExec on the Java side sets these):
//   TESSELLA_CACHE       the code cache the launch used (sysroot, app-libs)
//   TESSELLA_DATA_ROOT   /data/data/<package> on the host
//   TESSELLA_OBB_ROOT    /sdcard/Android/obb/<package> on the host
//   TESSELLA_PACKAGE     the archive's package name
//   TESSELLA_SHARED_ROOT what /sdcard names for the guest
// The program's linker keeps its own default API level: a device does not
// hand an executed program the application's targetSdkVersion, and some
// programs stop working under a modern one (the puzzle generator's lookup).
#include <unistd.h>

#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>

#include "tessella/guest_container.h"

extern char** environ;

namespace {
std::string Env(const char* name) {
    const char* value = std::getenv(name);
    return value != nullptr ? value : "";
}
}  // namespace

extern "C" __attribute__((visibility("default"))) int tessella_exec_main(int argc, char** argv) {
    if (argc < 2) {
        std::fprintf(stderr, "usage: libtessella_exec.so <program> [arguments...]\n");
        return 2;
    }
    const std::string cache = Env("TESSELLA_CACHE");
    if (cache.empty()) {
        std::fprintf(stderr, "tessella-exec: TESSELLA_CACHE is not set\n");
        return 127;
    }
    std::vector<std::string> arguments(argv + 1, argv + argc);
    std::vector<std::string> environment;
    for (char** item = environ; item != nullptr && *item != nullptr; ++item) {
        environment.emplace_back(*item);
    }
    // Owned for the life of the process: guest threads may still run when the
    // program exits, and the arena must outlive them, so it is never destroyed.
    auto* container = new tessella::GuestContainer();
    container->SetGuestStorage(Env("TESSELLA_DATA_ROOT"), Env("TESSELLA_OBB_ROOT"),
                               Env("TESSELLA_PACKAGE"), Env("TESSELLA_SHARED_ROOT"));
    std::string error;
    if (!container->Start(&error)) {
        std::fprintf(stderr, "tessella-exec: %s\n", error.c_str());
        return 127;
    }
    const int status =
        container->RunProgram(arguments[0], arguments, environment, cache, 0, &error);
    std::fflush(stdout);
    std::fflush(stderr);
    if (status < 0) {
        std::fprintf(stderr, "tessella-exec: %s\n", error.c_str());
        _exit(127);
    }
    _exit(status & 0xff);
}
