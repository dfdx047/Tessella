// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

#pragma once

#include <string>

namespace tessella {

// Host GPU capability and quirk profile detected dynamically from the active
// host GLES driver (`GL_VENDOR`, `GL_RENDERER`, `GL_EXTENSIONS`).
//
// Design rule:
// - Arm Mali driver workarounds MUST be gated by `mali_quirks` (or strictly by
//   retry-on-compile/link failure) so Adreno, PowerVR, Xclipse and other GPUs
//   remain 100% untouched.
// - Compressed-texture emulation (such as ATC software decoding and extension
//   advertisement) MUST be gated strictly by `!native_atc` (the real absence
//   of `GL_AMD_compressed_ATC_texture` in the host driver), preserving hardware
//   ATC on Adreno with zero overhead.
struct HostGpuQuirks {
    std::string vendor;
    std::string renderer;
    bool is_arm_mali = false;
    bool is_adreno = false;
    bool native_atc = false;
    bool emulate_atc = false;   // true iff !native_atc
    bool mali_quirks = false;   // true iff is_arm_mali
};

// Pure capability classifier (unit-tested for Mali ON and non-Mali OFF paths).
HostGpuQuirks DetectHostGpuQuirks(const char* vendor, const char* renderer,
                                  const char* raw_extensions);

// Queries the active host GLES driver once (first valid context) and returns
// the cached profile. Safe to call before a context exists (returns defaults
// without caching until valid driver strings are observed).
const HostGpuQuirks& CurrentHostGpuQuirks();

}  // namespace tessella
