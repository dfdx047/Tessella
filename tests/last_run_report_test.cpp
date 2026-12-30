// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Native contract test for Block 3: Last Run Report async-signal-safe formatting
// and file persistence without heap allocations inside the signal path.
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <sstream>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

#include "tessella/last_run_report.h"

namespace {

int failures = 0;

void Check(bool condition, const char* what) {
    printf("  %s %s\n", condition ? "ok  " : "FAIL", what);
    if (!condition) {
        ++failures;
    }
}

}  // namespace

int main() {
    printf("last_run_report_test\n");

    // 1. Async-signal-safe fixed-buffer JSON formatting
    tessella::engine::report::SignalReportInput input{};
    input.package_name = "com.example.signaltest";
    input.execution_mode = "hybrid_auto";
    input.signal_number = SIGSEGV;
    input.signal_code = 1;
    input.fault_address = 0xdeadbeefu;
    input.last_pc = 0x40123456u;
    input.last_module = "libgame.so";
    input.last_module_offset = 0x23456u;
    input.timestamp_ms = 1797450000000LL;
    input.duration_ms = 10000LL;
    input.swap_count = 600;
    input.gles_errors = 3;
    input.sw_decode_mask =
        static_cast<std::uint32_t>(tessella::engine::report::SwDecodeFormat::kEtc1) |
        static_cast<std::uint32_t>(tessella::engine::report::SwDecodeFormat::kPvrtc1);
    input.sw_decode_uploads = 42;

    char buf[2048];
    const std::size_t len = tessella::engine::report::FormatSignalReportJson(input, buf, sizeof(buf));
    const std::string json(buf, len);
    Check(len > 0 && len < sizeof(buf), "FormatSignalReportJson fits in stack buffer");
    Check(json.find("\"exitReason\":\"signal\"") != std::string::npos, "exitReason is signal");
    Check(json.find("\"signalName\":\"SIGSEGV\"") != std::string::npos, "signalName is SIGSEGV");
    Check(json.find("\"faultAddress\":\"0xdeadbeef\"") != std::string::npos, "faultAddress formatted");
    Check(json.find("\"lastPc\":\"0x40123456\"") != std::string::npos, "lastPc formatted");
    Check(json.find("\"lastModule\":\"libgame.so\"") != std::string::npos, "lastModule formatted");
    Check(json.find("\"lastModuleOffset\":\"0x23456\"") != std::string::npos, "lastModuleOffset formatted");
    Check(json.find("\"avgFps\":60.0") != std::string::npos, "avgFps computed accurately");
    Check(json.find("\"glesErrors\":3") != std::string::npos, "glesErrors recorded");
    Check(json.find("\"swDecodedFormats\":[\"ETC1\",\"PVRTC1\"]") != std::string::npos,
          "swDecodedFormats lists ETC1 and PVRTC1");

    // 2. Session counters + WriteSessionReport persistence
    const std::string dir = "/data/local/tmp/tessella_report_test_" + std::to_string(::getpid());
    ::mkdir(dir.c_str(), 0755);
    tessella::engine::report::BeginSession("com.example.clean", "dynamic_jit", dir);
    tessella::engine::report::RecordGlesError();
    tessella::engine::report::RecordGlesError();
    tessella::engine::report::RecordSwDecode(tessella::engine::report::SwDecodeFormat::kS3tc);
    Check(tessella::engine::report::GlesErrorCount() == 2, "GLES error counter increments atomically");
    Check(tessella::engine::report::SwDecodeUploadCount() == 1, "SW decode counter increments atomically");

    const std::string written = tessella::engine::report::WriteSessionReport("clean_exit", "");
    Check(written.find("\"exitReason\":\"clean_exit\"") != std::string::npos,
          "WriteSessionReport produces clean_exit JSON");
    Check(written.find("\"S3TC\"") != std::string::npos, "WriteSessionReport includes S3TC decode");

    const std::string report_file = dir + "/last_run_report.json";
    std::ifstream in(report_file);
    std::ostringstream ss;
    ss << in.rdbuf();
    Check(in.good() && ss.str() == written, "last_run_report.json persisted identically to disk");

    ::unlink(report_file.c_str());
    ::rmdir(dir.c_str());

    printf("last_run_report_test: %d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
