// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — Last Run Report (Clean-Room).
// Lightweight per-session recorder for the `:guest` process that persists
// `last_run_report.json` both on normal/Java-exception exit and directly from
// the fatal signal handler without any async-signal-unsafe heap allocation.
#pragma once

#include <cstddef>
#include <cstdint>
#include <string>

namespace tessella {
class A32Machine;
}

namespace tessella::engine::report {

enum class SwDecodeFormat : std::uint32_t {
    kEtc1 = 1u << 0,
    kS3tc = 1u << 1,
    kPvrtc1 = 1u << 2,
};

struct SignalReportInput {
    const char* package_name = "";
    const char* execution_mode = "dynamic_jit";
    int signal_number = 0;
    int signal_code = 0;
    std::uintptr_t fault_address = 0;
    std::uint32_t last_pc = 0;
    const char* last_module = "";
    std::uint32_t last_module_offset = 0;
    std::int64_t timestamp_ms = 0;
    std::int64_t duration_ms = 0;
    std::uint64_t swap_count = 0;
    std::uint64_t gles_errors = 0;
    std::uint32_t sw_decode_mask = 0;
    std::uint64_t sw_decode_uploads = 0;
};

// Initializes per-session fixed buffers and resets session counters.
void BeginSession(const std::string& package_name, const std::string& execution_mode,
                  const std::string& cache_dir);

// Lock-free atomic counter increments from GLES HLE.
void RecordGlesError();
void RecordSwDecode(SwDecodeFormat format);

// Pure async-signal-safe JSON formatter writing into a caller-provided fixed buffer.
// Returns the number of bytes written (excluding the NUL terminator).
std::size_t FormatSignalReportJson(const SignalReportInput& input, char* out, std::size_t out_size);

// Async-signal-safe signal-handler writer: formats into a stack buffer and writes
// `last_run_report.json` via raw open/write/close with zero heap allocations.
void WriteFromSignalHandler(int signal_number, int signal_code, std::uintptr_t fault_address,
                            A32Machine* machine);

// Full normal/Java-exception exit report writer (includes active guest threads,
// module+offset resolution, and counters). Returns the generated JSON string.
std::string WriteSessionReport(const std::string& exit_reason, const std::string& java_exception);

// Test/diagnostic helpers.
const char* SignalName(int signal_number);
std::uint64_t GlesErrorCount();
std::uint32_t SwDecodeMask();
std::uint64_t SwDecodeUploadCount();

}  // namespace tessella::engine::report
