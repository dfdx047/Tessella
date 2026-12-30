// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — Last Run Report implementation (Clean-Room).
#include "tessella/last_run_report.h"

#include <atomic>
#include <chrono>
#include <csignal>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <fcntl.h>
#include <sstream>
#include <string>
#include <unistd.h>
#include <vector>

#include "tessella/a32_machine.h"
#include "tessella/guest_modules.h"
#include "tessella/guest_pthread.h"
#include "tessella/tessella_tweaks.h"

namespace tessella::engine::report {
namespace {

constexpr std::size_t kPathCap = 512;
constexpr std::size_t kPkgCap = 256;
constexpr std::size_t kModeCap = 64;

char g_report_path[kPathCap] = {};
char g_package_name[kPkgCap] = {};
char g_exec_mode[kModeCap] = "dynamic_jit";
std::atomic<bool> g_session_active{false};
std::atomic<std::int64_t> g_start_mono_ms{0};
std::atomic<std::uint64_t> g_gles_errors{0};
std::atomic<std::uint32_t> g_sw_decode_mask{0};
std::atomic<std::uint64_t> g_sw_decode_uploads{0};
std::atomic<bool> g_fatal_signal_written{false};

std::int64_t NowMonoMs() {
    timespec ts{};
    ::clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<std::int64_t>(ts.tv_sec) * 1000LL +
           static_cast<std::int64_t>(ts.tv_nsec) / 1000000LL;
}

std::int64_t NowWallMs() {
    timespec ts{};
    ::clock_gettime(CLOCK_REALTIME, &ts);
    return static_cast<std::int64_t>(ts.tv_sec) * 1000LL +
           static_cast<std::int64_t>(ts.tv_nsec) / 1000000LL;
}

void CopyFixed(char* dst, std::size_t cap, const std::string& src) {
    if (cap == 0) return;
    const std::size_t n = src.size() < cap - 1 ? src.size() : cap - 1;
    if (n > 0) {
        std::memcpy(dst, src.data(), n);
    }
    dst[n] = '\0';
}

// Minimal stack-only JSON builder safe to invoke inside a signal handler.
class SafeJsonWriter {
public:
    SafeJsonWriter(char* buf, std::size_t cap) : begin_(buf), out_(buf), end_(buf + cap) {
        if (cap > 0) *out_ = '\0';
    }

    void Raw(const char* text) {
        if (text == nullptr) return;
        while (*text != '\0' && out_ + 1 < end_) {
            *out_++ = *text++;
        }
        if (out_ < end_) *out_ = '\0';
    }

    void Char(char c) {
        if (out_ + 1 < end_) {
            *out_++ = c;
            *out_ = '\0';
        }
    }

    void Quoted(const char* text) {
        Char('"');
        if (text != nullptr) {
            for (const unsigned char* p = reinterpret_cast<const unsigned char*>(text); *p != 0; ++p) {
                const unsigned char ch = *p;
                if (ch == '"' || ch == '\\') {
                    Char('\\');
                    Char(static_cast<char>(ch));
                } else if (ch == '\n') {
                    Raw("\\n");
                } else if (ch == '\r') {
                    Raw("\\r");
                } else if (ch == '\t') {
                    Raw("\\t");
                } else if (ch < 0x20) {
                    Raw(" ");
                } else {
                    Char(static_cast<char>(ch));
                }
            }
        }
        Char('"');
    }

    void UInt(std::uint64_t value) {
        char digits[24];
        int count = 0;
        do {
            digits[count++] = static_cast<char>('0' + (value % 10));
            value /= 10;
        } while (value != 0);
        while (count > 0) {
            Char(digits[--count]);
        }
    }

    void Int(std::int64_t value) {
        if (value < 0) {
            Char('-');
            UInt(static_cast<std::uint64_t>(-(value + 1)) + 1u);
        } else {
            UInt(static_cast<std::uint64_t>(value));
        }
    }

    void HexQuoted(std::uint64_t value) {
        static constexpr char kHex[] = "0123456789abcdef";
        Char('"');
        Raw("0x");
        char digits[16];
        int count = 0;
        do {
            digits[count++] = kHex[value & 0xfu];
            value >>= 4;
        } while (value != 0);
        while (count > 0) {
            Char(digits[--count]);
        }
        Char('"');
    }

    void FpsTenth(std::uint64_t swaps, std::int64_t duration_ms) {
        if (swaps == 0 || duration_ms <= 0) {
            Raw("0.0");
            return;
        }
        const std::uint64_t tenths = (swaps * 10000ULL) / static_cast<std::uint64_t>(duration_ms);
        UInt(tenths / 10ULL);
        Char('.');
        UInt(tenths % 10ULL);
    }

    std::size_t Length() const { return static_cast<std::size_t>(out_ - begin_); }

private:
    char* begin_;
    char* out_;
    char* end_;
};

// Splits "libfoo.so+0x1234" into module="libfoo.so" and offset=0x1234 without allocating.
bool SplitModuleAndOffset(const char* described, char* module_out, std::size_t module_cap,
                          std::uint32_t* offset_out) {
    if (described == nullptr || described[0] == '\0') return false;
    const char* plus = std::strchr(described, '+');
    if (plus == nullptr) return false;
    const std::size_t len = static_cast<std::size_t>(plus - described);
    if (len == 0 || len >= module_cap) return false;
    std::memcpy(module_out, described, len);
    module_out[len] = '\0';
    const char* hex = plus + 1;
    if (hex[0] == '0' && (hex[1] == 'x' || hex[1] == 'X')) {
        hex += 2;
    }
    std::uint32_t offset = 0;
    bool any = false;
    while (*hex != '\0') {
        unsigned digit = 0;
        if (*hex >= '0' && *hex <= '9') {
            digit = static_cast<unsigned>(*hex - '0');
        } else if (*hex >= 'a' && *hex <= 'f') {
            digit = static_cast<unsigned>(*hex - 'a' + 10);
        } else if (*hex >= 'A' && *hex <= 'F') {
            digit = static_cast<unsigned>(*hex - 'A' + 10);
        } else {
            break;
        }
        offset = (offset << 4) | digit;
        any = true;
        ++hex;
    }
    if (!any) return false;
    *offset_out = offset;
    return true;
}

void AppendSwFormatsArray(SafeJsonWriter& w, std::uint32_t mask) {
    w.Char('[');
    bool first = true;
    auto add = [&](std::uint32_t bit, const char* name) {
        if ((mask & bit) != 0) {
            if (!first) w.Char(',');
            w.Quoted(name);
            first = false;
        }
    };
    add(static_cast<std::uint32_t>(SwDecodeFormat::kEtc1), "ETC1");
    add(static_cast<std::uint32_t>(SwDecodeFormat::kS3tc), "S3TC");
    add(static_cast<std::uint32_t>(SwDecodeFormat::kPvrtc1), "PVRTC1");
    w.Char(']');
}

std::string ReadThreadComm(std::int32_t tid) {
    char path[64];
    std::snprintf(path, sizeof(path), "/proc/self/task/%d/comm", tid);
    const int fd = ::open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return {};
    char buf[64] = {};
    const ssize_t n = ::read(fd, buf, sizeof(buf) - 1);
    ::close(fd);
    if (n <= 0) return {};
    std::string out(buf, static_cast<std::size_t>(n));
    while (!out.empty() && (out.back() == '\n' || out.back() == '\r' || out.back() == '\0')) {
        out.pop_back();
    }
    return out;
}

std::string EscapeJson(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (unsigned char ch : input) {
        switch (ch) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (ch < 0x20) {
                    out += ' ';
                } else {
                    out += static_cast<char>(ch);
                }
                break;
        }
    }
    return out;
}

}  // namespace

const char* SignalName(int signal_number) {
    switch (signal_number) {
        case SIGSEGV: return "SIGSEGV";
        case SIGABRT: return "SIGABRT";
        case SIGILL: return "SIGILL";
        case SIGBUS: return "SIGBUS";
        case SIGFPE: return "SIGFPE";
        default: return "SIGNAL";
    }
}

void BeginSession(const std::string& package_name, const std::string& execution_mode,
                  const std::string& cache_dir) {
    g_session_active.store(false, std::memory_order_release);
    CopyFixed(g_package_name, sizeof(g_package_name), package_name);
    CopyFixed(g_exec_mode, sizeof(g_exec_mode),
              execution_mode.empty() ? std::string("dynamic_jit") : execution_mode);
    if (!cache_dir.empty()) {
        std::string full = cache_dir;
        if (full.back() != '/') full.push_back('/');
        full += "last_run_report.json";
        CopyFixed(g_report_path, sizeof(g_report_path), full);
    } else {
        g_report_path[0] = '\0';
    }
    g_start_mono_ms.store(NowMonoMs(), std::memory_order_relaxed);
    g_gles_errors.store(0, std::memory_order_relaxed);
    g_sw_decode_mask.store(0, std::memory_order_relaxed);
    g_sw_decode_uploads.store(0, std::memory_order_relaxed);
    g_fatal_signal_written.store(false, std::memory_order_release);
    g_session_active.store(g_report_path[0] != '\0', std::memory_order_release);
}

void RecordGlesError() {
    g_gles_errors.fetch_add(1, std::memory_order_relaxed);
}

void RecordSwDecode(SwDecodeFormat format) {
    g_sw_decode_mask.fetch_or(static_cast<std::uint32_t>(format), std::memory_order_relaxed);
    g_sw_decode_uploads.fetch_add(1, std::memory_order_relaxed);
}

std::uint64_t GlesErrorCount() { return g_gles_errors.load(std::memory_order_relaxed); }
std::uint32_t SwDecodeMask() { return g_sw_decode_mask.load(std::memory_order_relaxed); }
std::uint64_t SwDecodeUploadCount() { return g_sw_decode_uploads.load(std::memory_order_relaxed); }

std::size_t FormatSignalReportJson(const SignalReportInput& input, char* out, std::size_t out_size) {
    SafeJsonWriter w(out, out_size);
    w.Raw("{\"schemaVersion\":1");
    w.Raw(",\"timestampMs\":");
    w.Int(input.timestamp_ms);
    w.Raw(",\"packageName\":");
    w.Quoted(input.package_name);
    w.Raw(",\"exitReason\":\"signal\"");
    w.Raw(",\"signalName\":");
    w.Quoted(SignalName(input.signal_number));
    w.Raw(",\"signalNumber\":");
    w.Int(input.signal_number);
    w.Raw(",\"signalCode\":");
    w.Int(input.signal_code);
    w.Raw(",\"faultAddress\":");
    w.HexQuoted(static_cast<std::uint64_t>(input.fault_address));
    w.Raw(",\"lastPc\":");
    w.HexQuoted(input.last_pc);
    w.Raw(",\"lastModule\":");
    w.Quoted(input.last_module);
    w.Raw(",\"lastModuleOffset\":");
    w.HexQuoted(input.last_module_offset);
    w.Raw(",\"executionMode\":");
    w.Quoted(input.execution_mode);
    w.Raw(",\"durationMs\":");
    w.Int(input.duration_ms < 0 ? 0 : input.duration_ms);
    w.Raw(",\"swapCount\":");
    w.UInt(input.swap_count);
    w.Raw(",\"avgFps\":");
    w.FpsTenth(input.swap_count, input.duration_ms);
    w.Raw(",\"glesErrors\":");
    w.UInt(input.gles_errors);
    w.Raw(",\"swDecodedFormats\":");
    AppendSwFormatsArray(w, input.sw_decode_mask);
    w.Raw(",\"swDecodedUploads\":");
    w.UInt(input.sw_decode_uploads);
    w.Raw(",\"threads\":[]}\n");
    return w.Length();
}

void WriteFromSignalHandler(int signal_number, int signal_code, std::uintptr_t fault_address,
                            A32Machine* machine) {
    if (!g_session_active.load(std::memory_order_acquire) || g_report_path[0] == '\0') {
        return;
    }
    // Only mark as definitive guest crash when a guest machine is active on this
    // thread or the signal is SIGABRT/SIGILL/SIGBUS/SIGFPE (ART uses SIGSEGV on
    // pure Java threads for recoverable implicit null checks).
    const bool is_guest_or_abort = (machine != nullptr) || (signal_number != SIGSEGV);

    SignalReportInput input{};
    input.package_name = g_package_name;
    input.execution_mode = g_exec_mode;
    input.signal_number = signal_number;
    input.signal_code = signal_code;
    input.fault_address = fault_address;
    input.timestamp_ms = NowWallMs();
    const std::int64_t start = g_start_mono_ms.load(std::memory_order_relaxed);
    const std::int64_t now = NowMonoMs();
    input.duration_ms = (start > 0 && now >= start) ? (now - start) : 0;
    input.swap_count = tessella::engine::SwapCount();
    input.gles_errors = g_gles_errors.load(std::memory_order_relaxed);
    input.sw_decode_mask = g_sw_decode_mask.load(std::memory_order_relaxed);
    input.sw_decode_uploads = g_sw_decode_uploads.load(std::memory_order_relaxed);

    char described[96] = {};
    char module_name[96] = {};
    std::uint32_t module_offset = 0;
    if (machine != nullptr) {
        input.last_pc = machine->Reg(15);
        if (DescribeGuestAddressInline(input.last_pc, described, sizeof(described)) &&
            SplitModuleAndOffset(described, module_name, sizeof(module_name), &module_offset)) {
            input.last_module = module_name;
            input.last_module_offset = module_offset;
        }
    }

    char buffer[2048];
    const std::size_t length = FormatSignalReportJson(input, buffer, sizeof(buffer));
    const int fd = ::open(g_report_path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd >= 0) {
        std::size_t written = 0;
        while (written < length) {
            const ssize_t n = ::write(fd, buffer + written, length - written);
            if (n <= 0) break;
            written += static_cast<std::size_t>(n);
        }
        ::close(fd);
        if (is_guest_or_abort) {
            g_fatal_signal_written.store(true, std::memory_order_release);
        }
    }
}

std::string WriteSessionReport(const std::string& exit_reason, const std::string& java_exception) {
    if (!g_session_active.load(std::memory_order_acquire) || g_report_path[0] == '\0') {
        return {};
    }
    if (exit_reason == "clean_exit" && g_fatal_signal_written.load(std::memory_order_acquire)) {
        return {};
    }

    const std::int64_t wall_ms = NowWallMs();
    const std::int64_t start = g_start_mono_ms.load(std::memory_order_relaxed);
    const std::int64_t now = NowMonoMs();
    const std::int64_t duration_ms = (start > 0 && now >= start) ? (now - start) : 0;
    const std::uint64_t swaps = tessella::engine::SwapCount();
    const double avg_fps =
        (swaps > 0 && duration_ms > 0) ? (static_cast<double>(swaps) * 1000.0 / duration_ms) : 0.0;
    const std::uint64_t gles_errors = g_gles_errors.load(std::memory_order_relaxed);
    const std::uint32_t sw_mask = g_sw_decode_mask.load(std::memory_order_relaxed);
    const std::uint64_t sw_uploads = g_sw_decode_uploads.load(std::memory_order_relaxed);

    const std::vector<GuestThreadState> live = LiveGuestThreads();
    std::uint32_t last_pc = 0;
    std::string last_module;
    std::uint32_t last_offset = 0;
    if (!live.empty()) {
        // Pick first busy thread if any, otherwise first live thread.
        const GuestThreadState* chosen = &live.front();
        for (const auto& t : live) {
            if (t.busy) {
                chosen = &t;
                break;
            }
        }
        last_pc = chosen->pc;
        char described[96] = {};
        char mod[96] = {};
        if (last_pc != 0 && DescribeGuestAddressInline(last_pc, described, sizeof(described)) &&
            SplitModuleAndOffset(described, mod, sizeof(mod), &last_offset)) {
            last_module = mod;
        }
    }

    std::ostringstream js;
    char hex_buf[32];
    char fps_buf[32];
    std::snprintf(fps_buf, sizeof(fps_buf), "%.1f", avg_fps);

    js << "{\"schemaVersion\":1"
       << ",\"timestampMs\":" << wall_ms
       << ",\"packageName\":\"" << EscapeJson(g_package_name) << "\""
       << ",\"exitReason\":\"" << EscapeJson(exit_reason) << "\""
       << ",\"signalName\":\"\""
       << ",\"signalNumber\":0"
       << ",\"signalCode\":0"
       << ",\"faultAddress\":\"0x0\"";
    if (!java_exception.empty()) {
        js << ",\"javaException\":\"" << EscapeJson(java_exception) << "\"";
    } else {
        js << ",\"javaException\":\"\"";
    }
    std::snprintf(hex_buf, sizeof(hex_buf), "0x%x", last_pc);
    js << ",\"lastPc\":\"" << hex_buf << "\""
       << ",\"lastModule\":\"" << EscapeJson(last_module) << "\"";
    std::snprintf(hex_buf, sizeof(hex_buf), "0x%x", last_offset);
    js << ",\"lastModuleOffset\":\"" << hex_buf << "\""
       << ",\"executionMode\":\"" << EscapeJson(g_exec_mode) << "\""
       << ",\"durationMs\":" << duration_ms
       << ",\"swapCount\":" << swaps
       << ",\"avgFps\":" << fps_buf
       << ",\"glesErrors\":" << gles_errors
       << ",\"swDecodedFormats\":[";
    bool first_fmt = true;
    auto emit_fmt = [&](SwDecodeFormat fmt, const char* name) {
        if ((sw_mask & static_cast<std::uint32_t>(fmt)) != 0) {
            if (!first_fmt) js << ",";
            js << "\"" << name << "\"";
            first_fmt = false;
        }
    };
    emit_fmt(SwDecodeFormat::kEtc1, "ETC1");
    emit_fmt(SwDecodeFormat::kS3tc, "S3TC");
    emit_fmt(SwDecodeFormat::kPvrtc1, "PVRTC1");
    js << "],\"swDecodedUploads\":" << sw_uploads
       << ",\"threads\":[";

    const std::size_t max_threads = live.size() > 24 ? 24 : live.size();
    for (std::size_t i = 0; i < max_threads; ++i) {
        const auto& t = live[i];
        if (i > 0) js << ",";
        const std::string comm = ReadThreadComm(t.tid);
        const std::string loc = t.pc != 0 ? DescribeGuestAddress(t.pc) : "0x0";
        std::snprintf(hex_buf, sizeof(hex_buf), "0x%x", t.pc);
        js << "{\"tid\":" << t.tid
           << ",\"name\":\"" << EscapeJson(comm) << "\""
           << ",\"pc\":\"" << hex_buf << "\""
           << ",\"location\":\"" << EscapeJson(loc) << "\""
           << ",\"hleCall\":\"" << EscapeJson(t.hle != nullptr ? t.hle : "") << "\""
           << ",\"hleMillis\":" << t.hle_millis
           << ",\"syscall\":" << t.syscall
           << ",\"blocked\":" << (t.blocked ? "true" : "false")
           << ",\"busy\":" << (t.busy ? "true" : "false") << "}";
    }
    js << "]}\n";

    const std::string payload = js.str();
    const std::string tmp_path = std::string(g_report_path) + ".tmp";
    const int fd = ::open(tmp_path.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd >= 0) {
        std::size_t written = 0;
        while (written < payload.size()) {
            const ssize_t n = ::write(fd, payload.data() + written, payload.size() - written);
            if (n <= 0) break;
            written += static_cast<std::size_t>(n);
        }
        ::close(fd);
        if (written == payload.size()) {
            ::rename(tmp_path.c_str(), g_report_path);
        } else {
            ::unlink(tmp_path.c_str());
        }
    }
    return payload;
}

}  // namespace tessella::engine::report
