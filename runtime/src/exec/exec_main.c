// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// The helper an archive's ProcessBuilder runs instead of an ARMv7 program the
// phone cannot exec (no AArch32): a Go or chess engine, a puzzle generator.
// It is packaged as lib/arm64-v8a/libtessella_exec.so because the installer
// only extracts files named like libraries, and only the extracted native
// library directory may hold files an application executes.
//
// The emulator lives in libtessella_jni.so next to it; this file only finds that
// library and hands over argc/argv (see tessella_exec_main).
#include <dlfcn.h>
#include <limits.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

int main(int argc, char** argv) {
    static const char kLibrary[] = "libtessella_jni.so";
    char path[PATH_MAX];
    const ssize_t length = readlink("/proc/self/exe", path, sizeof(path) - 1);
    if (length <= 0) {
        fprintf(stderr, "tessella-exec: cannot find its own directory\n");
        return 127;
    }
    path[length] = '\0';
    char* slash = strrchr(path, '/');
    if (slash == NULL || (size_t)(slash + 1 - path) + sizeof(kLibrary) > sizeof(path)) {
        fprintf(stderr, "tessella-exec: unexpected path %s\n", path);
        return 127;
    }
    memcpy(slash + 1, kLibrary, sizeof(kLibrary));
    void* library = dlopen(path, RTLD_NOW);
    if (library == NULL) {
        fprintf(stderr, "tessella-exec: %s\n", dlerror());
        return 127;
    }
    int (*run)(int, char**) = (int (*)(int, char**))dlsym(library, "tessella_exec_main");
    if (run == NULL) {
        fprintf(stderr, "tessella-exec: %s\n", dlerror());
        return 127;
    }
    return run(argc, argv);
}
