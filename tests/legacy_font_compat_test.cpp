// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Contract tests for legacy FreeType font compatibility in tessella::font_compat.
// Exercises real SFNT binary header/table parsing on synthetic font fixtures and
// on-device /system/fonts/, verifying VF detection, static TTF fallback
// selection, and read-only ENOENT font fallback rules.

#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

#include "tessella/legacy_font_compat.h"

namespace {

int g_failures = 0;

void Check(bool condition, const char* what) {
    std::printf("  %s %s\n", condition ? "ok  " : "FAIL", what);
    if (!condition) {
        ++g_failures;
    }
}

void PushBe16(std::vector<std::uint8_t>& out, std::uint16_t v) {
    out.push_back(static_cast<std::uint8_t>((v >> 8) & 0xffU));
    out.push_back(static_cast<std::uint8_t>(v & 0xffU));
}

void PushBe32(std::vector<std::uint8_t>& out, std::uint32_t v) {
    out.push_back(static_cast<std::uint8_t>((v >> 24) & 0xffU));
    out.push_back(static_cast<std::uint8_t>((v >> 16) & 0xffU));
    out.push_back(static_cast<std::uint8_t>((v >> 8) & 0xffU));
    out.push_back(static_cast<std::uint8_t>(v & 0xffU));
}

constexpr std::uint32_t Tag(char a, char b, char c, char d) {
    return (static_cast<std::uint32_t>(static_cast<std::uint8_t>(a)) << 24) |
           (static_cast<std::uint32_t>(static_cast<std::uint8_t>(b)) << 16) |
           (static_cast<std::uint32_t>(static_cast<std::uint8_t>(c)) << 8) |
           static_cast<std::uint32_t>(static_cast<std::uint8_t>(d));
}

struct TableSpec {
    std::uint32_t tag;
    std::vector<std::uint8_t> data;
};

std::vector<std::uint8_t> BuildSfnt(std::uint32_t sfnt_version,
                                    const std::vector<TableSpec>& tables) {
    std::vector<std::uint8_t> blob;
    PushBe32(blob, sfnt_version);
    PushBe16(blob, static_cast<std::uint16_t>(tables.size()));
    PushBe16(blob, 0);
    PushBe16(blob, 0);
    PushBe16(blob, 0);

    std::uint32_t next_offset = static_cast<std::uint32_t>(12 + tables.size() * 16);
    for (const TableSpec& t : tables) {
        PushBe32(blob, t.tag);
        PushBe32(blob, 0);
        PushBe32(blob, next_offset);
        PushBe32(blob, static_cast<std::uint32_t>(t.data.size()));
        next_offset += static_cast<std::uint32_t>(t.data.size());
    }
    for (const TableSpec& t : tables) {
        blob.insert(blob.end(), t.data.begin(), t.data.end());
    }
    return blob;
}

std::vector<std::uint8_t> MakeHeadTable(std::uint16_t units_per_em) {
    std::vector<std::uint8_t> head(54, 0);
    head[18] = static_cast<std::uint8_t>((units_per_em >> 8) & 0xffU);
    head[19] = static_cast<std::uint8_t>(units_per_em & 0xffU);
    return head;
}

bool WriteFileBytes(const std::string& path, const std::vector<std::uint8_t>& data) {
    const int fd = ::open(path.c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0644);
    if (fd < 0) {
        return false;
    }
    std::size_t written = 0;
    while (written < data.size()) {
        const ssize_t n = ::write(fd, data.data() + written, data.size() - written);
        if (n <= 0) {
            ::close(fd);
            return false;
        }
        written += static_cast<std::size_t>(n);
    }
    ::close(fd);
    return true;
}

std::string MakeWorkDir(const char* argv0) {
    std::string base = "/data/local/tmp";
    if (argv0 != nullptr) {
        std::string p(argv0);
        const std::size_t slash = p.rfind('/');
        if (slash != std::string::npos && slash > 0) {
            base = p.substr(0, slash);
        }
    }
    std::string dir = base + "/legacy_font_test_" + std::to_string(::getpid());
    ::mkdir(dir.c_str(), 0755);
    return dir;
}

void TestSyntheticSfntClassification(const std::string& dir) {
    std::printf("Test 1: SFNT header/table parsing distinguishes static TTF, VF, CFF, TTC, corrupt\n");

    const std::string static_ttf = dir + "/static.ttf";
    const std::string vf_ttf = dir + "/variable.ttf";
    const std::string gvar_ttf = dir + "/gvar_only.ttf";
    const std::string otf_cff = dir + "/cff.otf";
    const std::string ttc_file = dir + "/collection.ttc";
    const std::string zero_upem = dir + "/zero_upem.ttf";

    Check(WriteFileBytes(
              static_ttf,
              BuildSfnt(0x00010000U, {{Tag('S', 'T', 'A', 'T'), {0, 1, 0, 0}},
                                      {Tag('c', 'm', 'a', 'p'), {0, 0}},
                                      {Tag('g', 'l', 'y', 'f'), {0, 0}},
                                      {Tag('h', 'e', 'a', 'd'), MakeHeadTable(2048)},
                                      {Tag('l', 'o', 'c', 'a'), {0, 0}}})),
          "writes synthetic static TTF");
    const auto static_info = tessella::font_compat::InspectSfntFile(static_ttf);
    Check(static_info.valid && static_info.is_truetype && !static_info.is_variable &&
              !static_info.is_cff_or_ttc && static_info.units_per_em == 2048,
          "static TTF reports valid TrueType with unitsPerEm=2048 (STAT alone not VF)");
    Check(tessella::font_compat::IsStaticTrueTypeFont(static_ttf), "IsStaticTrueTypeFont accepts static TTF");

    Check(WriteFileBytes(
              vf_ttf,
              BuildSfnt(0x00010000U, {{Tag('f', 'v', 'a', 'r'), {0, 1, 0, 0}},
                                      {Tag('h', 'e', 'a', 'd'), MakeHeadTable(2048)}})),
          "writes synthetic Variable Font TTF (fvar)");
    const auto vf_info = tessella::font_compat::InspectSfntFile(vf_ttf);
    Check(vf_info.valid && vf_info.is_variable, "InspectSfntFile flags fvar as variable");
    Check(!tessella::font_compat::IsStaticTrueTypeFont(vf_ttf), "IsStaticTrueTypeFont rejects fvar VF");

    Check(WriteFileBytes(
              gvar_ttf,
              BuildSfnt(0x00010000U, {{Tag('g', 'v', 'a', 'r'), {0, 1, 0, 0}},
                                      {Tag('h', 'e', 'a', 'd'), MakeHeadTable(1000)}})),
          "writes synthetic Variable Font TTF (gvar)");
    Check(!tessella::font_compat::IsStaticTrueTypeFont(gvar_ttf), "IsStaticTrueTypeFont rejects gvar VF");

    Check(WriteFileBytes(otf_cff, BuildSfnt(Tag('O', 'T', 'T', 'O'), {{Tag('C', 'F', 'F', ' '), {0}}})),
          "writes synthetic CFF OTF");
    Check(!tessella::font_compat::IsStaticTrueTypeFont(otf_cff), "IsStaticTrueTypeFont rejects OTTO CFF");

    Check(WriteFileBytes(ttc_file, {0x74, 0x74, 0x63, 0x66, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x02}),
          "writes synthetic TTC collection");
    Check(!tessella::font_compat::IsStaticTrueTypeFont(ttc_file), "IsStaticTrueTypeFont rejects ttcf");

    Check(WriteFileBytes(
              zero_upem,
              BuildSfnt(0x00010000U, {{Tag('h', 'e', 'a', 'd'), MakeHeadTable(0)}})),
          "writes corrupt TTF with unitsPerEm=0");
    Check(!tessella::font_compat::IsStaticTrueTypeFont(zero_upem), "IsStaticTrueTypeFont rejects unitsPerEm=0");

    Check(!tessella::font_compat::IsStaticTrueTypeFont(dir + "/missing.ttf"),
          "IsStaticTrueTypeFont rejects missing path");
}

void TestSystemRedirectionAndBoundary(const std::string& dir) {
    std::printf("Test 2: /system/fonts redirection preserves non-system paths and delivers valid TTF\n");

    const std::string custom_vf = dir + "/custom_vf.ttf";
    const std::string custom_static = dir + "/custom_static.ttf";
    const std::vector<std::string> custom_candidates = {custom_vf, custom_static};

    // Custom candidates pick static over VF.
    WriteFileBytes(custom_vf,
                   BuildSfnt(0x00010000U, {{Tag('f', 'v', 'a', 'r'), {0}},
                                           {Tag('h', 'e', 'a', 'd'), MakeHeadTable(2048)}}));
    WriteFileBytes(custom_static,
                   BuildSfnt(0x00010000U, {{Tag('h', 'e', 'a', 'd'), MakeHeadTable(1024)}}));

    const std::string custom_redirect = tessella::font_compat::MaybeRedirectSystemFontPath(
        "/system/fonts/NonExistent-Var.ttf", custom_candidates);
    Check(custom_redirect == custom_static,
          "MaybeRedirectSystemFontPath skips custom VF candidate and returns static TTF");

    // Non-system paths must NEVER be touched by MaybeRedirectSystemFontPath.
    const std::string game_ttf = "/sdcard/gameloft/games/GloftBPHP/data/2d/fonts/ATROX.ttf";
    const std::string bin_path = "/sdcard/gameloft/games/GloftBPHP/data/config.bin";
    Check(tessella::font_compat::MaybeRedirectSystemFontPath(game_ttf, custom_candidates) == game_ttf,
          "MaybeRedirectSystemFontPath leaves non-system .ttf untouched");
    Check(tessella::font_compat::MaybeRedirectSystemFontPath(bin_path, custom_candidates) == bin_path,
          "MaybeRedirectSystemFontPath leaves non-font path untouched");

    // Device /system/fonts/ check on real Android hardware.
    const std::string times_redirect =
        tessella::font_compat::MaybeRedirectSystemFontPath("/usr/share/fonts/truetype/times.ttf");
    Check(times_redirect != "/usr/share/fonts/truetype/times.ttf" &&
              tessella::font_compat::IsStaticTrueTypeFont(times_redirect),
          "missing /usr/share/fonts/... redirects to real static TTF with unitsPerEm > 0");

    if (::access("/system/fonts/Roboto-Regular.ttf", R_OK) == 0) {
        const auto roboto_info =
            tessella::font_compat::InspectSfntFile("/system/fonts/Roboto-Regular.ttf");
        const std::string roboto_redirect =
            tessella::font_compat::MaybeRedirectSystemFontPath("/system/fonts/Roboto-Regular.ttf");
        if (roboto_info.is_variable) {
            Check(roboto_redirect != "/system/fonts/Roboto-Regular.ttf" &&
                      tessella::font_compat::IsStaticTrueTypeFont(roboto_redirect),
                  "device variable /system/fonts/Roboto-Regular.ttf redirects to real static TTF");
        } else {
            Check(tessella::font_compat::IsStaticTrueTypeFont(roboto_redirect),
                  "device static /system/fonts/Roboto-Regular.ttf remains valid static TTF");
        }
    }

    if (::access("/system/fonts/DroidSans.ttf", R_OK) == 0) {
        const std::string droid_redirect =
            tessella::font_compat::MaybeRedirectSystemFontPath("/system/fonts/DroidSans.ttf");
        const auto redirected_info = tessella::font_compat::InspectSfntFile(droid_redirect);
        Check(redirected_info.valid && redirected_info.is_truetype &&
                  !redirected_info.is_variable && redirected_info.units_per_em > 0,
              "device /system/fonts/DroidSans.ttf resolves to static TTF with unitsPerEm > 0");
    }
}

void TestMissingReadOnlyFallback() {
    std::printf("Test 3: ENOENT read-only fallback handles missing legacy fonts safely\n");

    const std::string missing_game_font =
        "/sdcard/gameloft/games/GloftBPHP//data/2d/fonts/CODE2000.ttf";
    const std::string ro_fallback =
        tessella::font_compat::ResolveMissingReadOnlyFontFallback(missing_game_font, O_RDONLY);
    Check(!ro_fallback.empty() && tessella::font_compat::IsStaticTrueTypeFont(ro_fallback),
          "O_RDONLY missing font path falls back to real static TTF (unitsPerEm > 0)");

    Check(tessella::font_compat::ResolveMissingReadOnlyFontFallback(missing_game_font, O_WRONLY)
              .empty(),
          "O_WRONLY does not trigger font fallback");
    Check(tessella::font_compat::ResolveMissingReadOnlyFontFallback(missing_game_font, O_RDWR).empty(),
          "O_RDWR does not trigger font fallback");
    Check(tessella::font_compat::ResolveMissingReadOnlyFontFallback(missing_game_font,
                                                                  O_RDONLY | O_CREAT)
              .empty(),
          "O_RDONLY | O_CREAT does not trigger font fallback");
    Check(tessella::font_compat::ResolveMissingReadOnlyFontFallback("/sdcard/game/save.dat", O_RDONLY)
              .empty(),
          "non-font extension does not trigger font fallback");
}

void CleanupDir(const std::string& dir) {
    const std::array<const char*, 8> files = {
        "static.ttf", "variable.ttf", "gvar_only.ttf", "cff.otf",
        "collection.ttc", "zero_upem.ttf", "custom_vf.ttf", "custom_static.ttf",
    };
    for (const char* f : files) {
        ::unlink((dir + "/" + f).c_str());
    }
    ::rmdir(dir.c_str());
}

}  // namespace

int main(int argc, char** argv) {
    const std::string dir = MakeWorkDir(argc > 0 ? argv[0] : nullptr);
    TestSyntheticSfntClassification(dir);
    TestSystemRedirectionAndBoundary(dir);
    TestMissingReadOnlyFallback();
    CleanupDir(dir);
    std::printf("\nResult: %s (%d failures)\n", g_failures == 0 ? "PASS" : "FAIL", g_failures);
    return g_failures == 0 ? 0 : 1;
}
