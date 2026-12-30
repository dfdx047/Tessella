// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

#include "tessella/legacy_font_compat.h"

#include <algorithm>
#include <array>
#include <cctype>
#include <cstring>
#include <fcntl.h>
#include <mutex>
#include <string_view>
#include <unistd.h>
#include <unordered_map>

#include "tessella/log.h"

namespace tessella::font_compat {
namespace {

constexpr std::uint32_t MakeTag(char a, char b, char c, char d) {
    return (static_cast<std::uint32_t>(static_cast<std::uint8_t>(a)) << 24) |
           (static_cast<std::uint32_t>(static_cast<std::uint8_t>(b)) << 16) |
           (static_cast<std::uint32_t>(static_cast<std::uint8_t>(c)) << 8) |
           static_cast<std::uint32_t>(static_cast<std::uint8_t>(d));
}

constexpr std::uint32_t kSfntVersionTrueType = 0x00010000U;
constexpr std::uint32_t kTagTrue = MakeTag('t', 'r', 'u', 'e');
constexpr std::uint32_t kTagOtto = MakeTag('O', 'T', 'T', 'O');
constexpr std::uint32_t kTagTtcf = MakeTag('t', 't', 'c', 'f');
constexpr std::uint32_t kTagFvar = MakeTag('f', 'v', 'a', 'r');
constexpr std::uint32_t kTagGvar = MakeTag('g', 'v', 'a', 'r');
constexpr std::uint32_t kTagAvar = MakeTag('a', 'v', 'a', 'r');
constexpr std::uint32_t kTagHead = MakeTag('h', 'e', 'a', 'd');

constexpr std::uint16_t kMaxSfntTables = 256;

struct ScopedFd {
    explicit ScopedFd(int descriptor) : fd(descriptor) {}
    ~ScopedFd() {
        if (fd >= 0) {
            ::close(fd);
        }
    }
    ScopedFd(const ScopedFd&) = delete;
    ScopedFd& operator=(const ScopedFd&) = delete;
    int fd = -1;
};

bool PreadExact(int fd, void* dst, std::size_t size, off_t offset) {
    auto* out = static_cast<std::uint8_t*>(dst);
    std::size_t done = 0;
    while (done < size) {
        const ssize_t got = ::pread(fd, out + done, size - done, offset + static_cast<off_t>(done));
        if (got <= 0) {
            return false;
        }
        done += static_cast<std::size_t>(got);
    }
    return true;
}

std::uint16_t ReadBe16(const std::uint8_t* p) {
    return static_cast<std::uint16_t>((static_cast<std::uint16_t>(p[0]) << 8) |
                                      static_cast<std::uint16_t>(p[1]));
}

std::uint32_t ReadBe32(const std::uint8_t* p) {
    return (static_cast<std::uint32_t>(p[0]) << 24) |
           (static_cast<std::uint32_t>(p[1]) << 16) |
           (static_cast<std::uint32_t>(p[2]) << 8) |
           static_cast<std::uint32_t>(p[3]);
}

std::string ToLowerAscii(std::string_view input) {
    std::string out;
    out.reserve(input.size());
    for (unsigned char ch : input) {
        out.push_back(static_cast<char>(std::tolower(ch)));
    }
    return out;
}

std::string CollapseSlashes(std::string_view path) {
    std::string out;
    out.reserve(path.size());
    bool prev_slash = false;
    for (char ch : path) {
        if (ch == '/') {
            if (!prev_slash) {
                out.push_back(ch);
            }
            prev_slash = true;
        } else {
            out.push_back(ch);
            prev_slash = false;
        }
    }
    return out;
}

bool ContainsBoldHint(std::string_view path) {
    const std::string lower = ToLowerAscii(path);
    return lower.find("bold") != std::string::npos;
}

const std::array<const char*, 6>& RegularCandidates() {
    static const std::array<const char*, 6> kRegular = {
        "/system/fonts/RobotoStatic-Regular.ttf",
        "/system/fonts/NotoSans-Regular.ttf",
        "/system/fonts/DroidSans.ttf",
        "/system/fonts/Roboto-Regular.ttf",
        "/system/fonts/DroidSansMono.ttf",
        "/system/fonts/CutiveMono.ttf",
    };
    return kRegular;
}

const std::array<const char*, 4>& BoldCandidates() {
    static const std::array<const char*, 4> kBold = {
        "/system/fonts/RobotoStatic-Bold.ttf",
        "/system/fonts/NotoSans-Bold.ttf",
        "/system/fonts/DroidSans-Bold.ttf",
        "/system/fonts/Roboto-Bold.ttf",
    };
    return kBold;
}

std::mutex g_cache_mutex;
bool g_regular_cached = false;
std::string g_regular_fallback;
bool g_bold_cached = false;
std::string g_bold_fallback;
std::unordered_map<std::string, std::string> g_redirect_cache;

std::string ProbeDefaultFallback(bool bold) {
    if (bold) {
        for (const char* candidate : BoldCandidates()) {
            if (IsStaticTrueTypeFont(candidate)) {
                return candidate;
            }
        }
    }
    for (const char* candidate : RegularCandidates()) {
        if (IsStaticTrueTypeFont(candidate)) {
            return candidate;
        }
    }
    return {};
}

}  // namespace

SfntInspectResult InspectSfntFile(const std::string& host_path) {
    SfntInspectResult result;
    if (host_path.empty()) {
        return result;
    }

    const ScopedFd file(::open(host_path.c_str(), O_RDONLY | O_CLOEXEC));
    if (file.fd < 0) {
        return result;
    }

    std::array<std::uint8_t, 12> header{};
    if (!PreadExact(file.fd, header.data(), header.size(), 0)) {
        return result;
    }

    const std::uint32_t sfnt_version = ReadBe32(header.data());
    if (sfnt_version == kTagTtcf || sfnt_version == kTagOtto) {
        result.valid = true;
        result.is_cff_or_ttc = true;
        return result;
    }
    if (sfnt_version != kSfntVersionTrueType && sfnt_version != kTagTrue) {
        return result;
    }

    const std::uint16_t num_tables = ReadBe16(header.data() + 4);
    if (num_tables == 0 || num_tables > kMaxSfntTables) {
        return result;
    }

    result.valid = true;
    result.is_truetype = true;

    std::vector<std::uint8_t> records(static_cast<std::size_t>(num_tables) * 16U);
    if (!PreadExact(file.fd, records.data(), records.size(), 12)) {
        result.valid = false;
        result.is_truetype = false;
        return result;
    }

    for (std::uint16_t i = 0; i < num_tables; ++i) {
        const std::uint8_t* rec = records.data() + static_cast<std::size_t>(i) * 16U;
        const std::uint32_t tag = ReadBe32(rec);
        const std::uint32_t offset = ReadBe32(rec + 8);
        const std::uint32_t length = ReadBe32(rec + 12);

        if (tag == kTagFvar || tag == kTagGvar || tag == kTagAvar) {
            result.is_variable = true;
        } else if (tag == kTagHead && length >= 20) {
            std::array<std::uint8_t, 2> units_bytes{};
            if (PreadExact(file.fd, units_bytes.data(), units_bytes.size(),
                           static_cast<off_t>(offset) + 18)) {
                result.units_per_em = ReadBe16(units_bytes.data());
            }
        }
    }

    return result;
}

bool IsStaticTrueTypeFont(const std::string& host_path) {
    const SfntInspectResult info = InspectSfntFile(host_path);
    return info.valid && info.is_truetype && !info.is_variable && !info.is_cff_or_ttc &&
           info.units_per_em > 0;
}

bool IsLegacyFontPath(const std::string& path) {
    const std::string lower = ToLowerAscii(path);
    return lower.ends_with(".ttf") || lower.ends_with(".otf") || lower.ends_with(".ttc");
}

bool IsSystemFontPath(const std::string& path) {
    if (!IsLegacyFontPath(path)) {
        return false;
    }
    const std::string normalized = CollapseSlashes(path);
    return normalized.starts_with("/system/fonts/") ||
           normalized.starts_with("/product/fonts/") ||
           normalized.starts_with("/vendor/fonts/") ||
           normalized.starts_with("/usr/share/fonts/");
}

std::string ResolveStaticFallbackFont(const std::string& requested_path,
                                      const std::vector<std::string>& custom_candidates) {
    if (!custom_candidates.empty()) {
        for (const std::string& candidate : custom_candidates) {
            if (IsStaticTrueTypeFont(candidate)) {
                return candidate;
            }
        }
        return {};
    }

    const bool want_bold = ContainsBoldHint(requested_path);
    std::lock_guard<std::mutex> lock(g_cache_mutex);
    if (want_bold) {
        if (!g_bold_cached) {
            g_bold_fallback = ProbeDefaultFallback(true);
            g_bold_cached = true;
        }
        return g_bold_fallback;
    }
    if (!g_regular_cached) {
        g_regular_fallback = ProbeDefaultFallback(false);
        g_regular_cached = true;
    }
    return g_regular_fallback;
}

std::string MaybeRedirectSystemFontPath(const std::string& host_path,
                                        const std::vector<std::string>& custom_candidates) {
    if (!IsSystemFontPath(host_path)) {
        return host_path;
    }

    const bool use_cache = custom_candidates.empty();
    if (use_cache) {
        std::lock_guard<std::mutex> lock(g_cache_mutex);
        const auto it = g_redirect_cache.find(host_path);
        if (it != g_redirect_cache.end()) {
            return it->second;
        }
    }

    std::string resolved = host_path;
    if (!IsStaticTrueTypeFont(host_path)) {
        const std::string fallback = ResolveStaticFallbackFont(host_path, custom_candidates);
        if (!fallback.empty() && fallback != host_path) {
            resolved = fallback;
            TESSELLA_LOG_INFO("Tessella", "vfs: legacy font redirect '%s' -> '%s'", host_path.c_str(),
                            resolved.c_str());
        }
    }

    if (use_cache) {
        std::lock_guard<std::mutex> lock(g_cache_mutex);
        g_redirect_cache.emplace(host_path, resolved);
    }
    return resolved;
}

std::string ResolveMissingReadOnlyFontFallback(
    const std::string& path, int flags, const std::vector<std::string>& custom_candidates) {
    if ((flags & O_ACCMODE) != O_RDONLY || (flags & O_CREAT) != 0) {
        return {};
    }
    if (!IsLegacyFontPath(path)) {
        return {};
    }
    return ResolveStaticFallbackFont(path, custom_candidates);
}

}  // namespace tessella::font_compat
