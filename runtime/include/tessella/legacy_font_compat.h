// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace tessella::font_compat {

// Summary of an SFNT font container header relevant to legacy FreeType (2.3/2.4).
// Legacy FreeType fails or returns broken face metrics on OpenType variable fonts
// (`fvar`/`gvar`/`avar`), CFF OpenType (`OTTO`) collections, or missing font files.
struct SfntInspectResult {
    bool valid = false;
    bool is_truetype = false;
    bool is_variable = false;
    bool is_cff_or_ttc = false;
    std::uint16_t units_per_em = 0;
};

// Inspects the SFNT header and table directory of `host_path`.
SfntInspectResult InspectSfntFile(const std::string& host_path);

// Returns true iff `host_path` is a readable, non-variable, single-face TrueType
// font (`0x00010000` or `'true'`, no `fvar`/`gvar`/`avar`, `unitsPerEm > 0`).
bool IsStaticTrueTypeFont(const std::string& host_path);

// Returns true when `path` ends with `.ttf`, `.otf`, or `.ttc` (case-insensitive).
bool IsLegacyFontPath(const std::string& path);

// Returns true when `path` is a legacy font path under a standard system font
// directory (`/system/fonts/`, `/product/fonts/`, `/vendor/fonts/`, `/usr/share/fonts/`).
bool IsSystemFontPath(const std::string& path);

// Finds the first static TrueType fallback font compatible with legacy FreeType.
// If `custom_candidates` is non-empty, probes only those paths (without caching).
std::string ResolveStaticFallbackFont(const std::string& requested_path,
                                      const std::vector<std::string>& custom_candidates = {});

// If `host_path` is a system font path that is missing or incompatible with legacy
// FreeType (variable font / CFF / TTC / corrupt metrics), returns a compatible static
// TrueType font path; otherwise returns `host_path` unchanged.
std::string MaybeRedirectSystemFontPath(const std::string& host_path,
                                        const std::vector<std::string>& custom_candidates = {});

// When a read-only open of a legacy font path fails with ENOENT, returns a static
// fallback font path so callers that do not check `FT_New_Face` return codes do
// not dereference a null `FT_Face`. Returns empty string for non-font paths or
// writable/create opens.
std::string ResolveMissingReadOnlyFontFallback(
    const std::string& path, int flags,
    const std::vector<std::string>& custom_candidates = {});

}  // namespace tessella::font_compat
