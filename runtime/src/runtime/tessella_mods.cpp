// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — overlay de arquivos e patches binários. Ver tessella_mods.h.

#include "tessella/tessella_mods.h"

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <shared_mutex>
#include <unordered_map>

#include "tessella/guest_modules.h"
#include "tessella/log.h"

namespace tessella::engine::mods {
namespace {

constexpr const char* kTag = "Tessella";

struct Applied {
    std::string mod;
    std::string library;
    std::uint32_t guest_address;
    std::size_t length;
    std::string status;
};

struct State {
    std::shared_mutex overlay_mutex;
    std::unordered_map<std::string, std::string> overlay;
    std::mutex patch_mutex;
    std::vector<Patch> patches;
    std::vector<Applied> results;
    std::atomic<std::size_t> redirects{0};  // incrementado sob lock compartilhado
};

State& Global() {
    static State* state = new State();
    return *state;
}

std::string Basename(const std::string& path) {
    const std::size_t slash = path.find_last_of('/');
    return slash == std::string::npos ? path : path.substr(slash + 1);
}

std::string Escape(const std::string& text) {
    std::string out;
    out.reserve(text.size() + 8);
    for (const char c : text) {
        switch (c) {
        case '"':
            out += "\\\"";
            break;
        case '\\':
            out += "\\\\";
            break;
        case '\n':
            out += "\\n";
            break;
        default:
            if (static_cast<unsigned char>(c) < 0x20) {
                char code[8];
                std::snprintf(code, sizeof(code), "\\u%04x", c);
                out += code;
            } else {
                out += c;
            }
        }
    }
    return out;
}

}  // namespace

void SetFileOverlay(std::vector<std::pair<std::string, std::string>> mapping) {
    State& state = Global();
    const std::unique_lock lock(state.overlay_mutex);
    state.overlay.clear();
    for (auto& [original, replacement] : mapping) {
        state.overlay[std::move(original)] = std::move(replacement);
    }
    TESSELLA_LOG_INFO(kTag, "mods: overlay de arquivos com %zu entradas", state.overlay.size());
}

std::string Redirect(const std::string& host_path) {
    State& state = Global();
    const std::shared_lock lock(state.overlay_mutex);
    if (state.overlay.empty()) {
        return host_path;
    }
    const auto found = state.overlay.find(host_path);
    if (found == state.overlay.end()) {
        return host_path;
    }
    // Contador só informativo; o primeiro desvio de cada sessão vai para o log,
    // para dar para conferir a camada sem inundar o logcat.
    if (state.redirects++ == 0) {
        TESSELLA_LOG_INFO(kTag, "mods: arquivo sobreposto %s -> %s", host_path.c_str(),
                        found->second.c_str());
    }
    return found->second;
}

void SetPatches(std::vector<Patch> patches) {
    State& state = Global();
    const std::lock_guard lock(state.patch_mutex);
    state.patches = std::move(patches);
    state.results.clear();
    TESSELLA_LOG_INFO(kTag, "mods: %zu patches binários configurados", state.patches.size());
}

bool ReadSegments(const std::string& path, std::vector<Segment>* segments) {
    std::ifstream in(path, std::ios::binary);
    if (!in) {
        return false;
    }
    unsigned char header[52];
    in.read(reinterpret_cast<char*>(header), sizeof(header));
    if (!in || std::memcmp(header, "\x7f" "ELF", 4) != 0 || header[4] != 1) {
        return false;
    }
    auto u16 = [](const unsigned char* p) { return static_cast<std::uint32_t>(p[0] | (p[1] << 8)); };
    auto u32 = [](const unsigned char* p) {
        return static_cast<std::uint32_t>(p[0] | (p[1] << 8) | (p[2] << 16) |
                                          (static_cast<std::uint32_t>(p[3]) << 24));
    };
    const std::uint32_t phoff = u32(header + 28);
    const std::uint32_t phentsize = u16(header + 42);
    const std::uint32_t phnum = u16(header + 44);
    if (phentsize < 32 || phnum == 0 || phnum > 64) {
        return false;
    }
    segments->clear();
    for (std::uint32_t i = 0; i < phnum; ++i) {
        unsigned char ph[32];
        in.seekg(static_cast<std::streamoff>(phoff) + static_cast<std::streamoff>(i) * phentsize);
        in.read(reinterpret_cast<char*>(ph), sizeof(ph));
        if (!in) {
            return false;
        }
        if (u32(ph) != 1 /*PT_LOAD*/) {
            continue;
        }
        segments->push_back(Segment{u32(ph + 4), u32(ph + 16), u32(ph + 8), u32(ph + 20), u32(ph + 24)});
    }
    return !segments->empty();
}

bool LoadBias(const std::string& host_path, const std::vector<Segment>& segments,
              std::uint32_t* bias) {
    if (segments.empty()) {
        return false;
    }
    std::uint32_t lowest = UINT32_MAX;
    for (const Segment& segment : segments) {
        lowest = std::min(lowest, segment.vaddr);
    }
    const std::string file = Basename(host_path);
    std::uint32_t base = 0;
    // Caminho exato primeiro: um jogo pode carregar duas bibliotecas com o mesmo
    // nome (o stub de lib/ e a real de assets/libs/, caso do Unity antigo).
    for (const GuestModule& module : GuestModules()) {
        if (module.path == host_path && (base == 0 || module.base < base)) {
            base = module.base;
        }
    }
    if (base == 0) {
        for (const GuestModule& module : GuestModules()) {
            if (Basename(module.path) == file && (base == 0 || module.base < base)) {
                base = module.base;
            }
        }
    }
    if (base == 0) {
        return false;
    }
    *bias = base - (lowest & ~0xfffu);
    return true;
}

void ApplyPatches(const std::string& host_path, const GuestMemoryAccess& memory) {
    State& state = Global();
    const std::string file = Basename(host_path);
    std::vector<Patch> mine;
    {
        const std::lock_guard lock(state.patch_mutex);
        for (const Patch& patch : state.patches) {
            if (patch.library == file) {
                mine.push_back(patch);
            }
        }
    }
    if (mine.empty()) {
        return;
    }
    std::vector<Segment> segments;
    std::uint32_t bias = 0;
    const bool layout = ReadSegments(host_path, &segments) && LoadBias(host_path, segments, &bias);
    std::vector<Applied> results;
    for (const Patch& patch : mine) {
        Applied result{patch.mod, patch.library, 0, patch.replace.size(), ""};
        if (!layout) {
            result.status = "biblioteca sem layout/base conhecida";
            results.push_back(result);
            continue;
        }
        std::uint32_t vaddr = patch.address;
        if (patch.file_offset) {
            bool mapped = false;
            for (const Segment& segment : segments) {
                if (patch.address >= segment.offset &&
                    patch.address + patch.replace.size() <= segment.offset + segment.filesz) {
                    vaddr = segment.vaddr + (patch.address - segment.offset);
                    mapped = true;
                    break;
                }
            }
            if (!mapped) {
                result.status = "offset de arquivo fora dos segmentos carregados";
                results.push_back(result);
                continue;
            }
        } else {
            bool inside = false;
            for (const Segment& segment : segments) {
                if (vaddr >= segment.vaddr &&
                    vaddr + patch.replace.size() <= segment.vaddr + segment.memsz) {
                    inside = true;
                    break;
                }
            }
            if (!inside) {
                result.status = "vaddr fora dos segmentos carregados";
                results.push_back(result);
                continue;
            }
        }
        const std::uint32_t guest = bias + vaddr;
        result.guest_address = guest;
        if (!patch.find.empty()) {
            std::vector<std::uint8_t> current(patch.find.size());
            if (!memory.read(guest, current.data(), current.size())) {
                result.status = "leitura falhou";
                results.push_back(result);
                continue;
            }
            if (current != patch.find) {
                result.status = "bytes originais não conferem (versão diferente do jogo?)";
                results.push_back(result);
                continue;
            }
        }
        if (patch.replace.empty() || !memory.write(guest, patch.replace.data(), patch.replace.size())) {
            result.status = "escrita falhou";
            results.push_back(result);
            continue;
        }
        memory.invalidate(guest & ~3u, patch.replace.size() + 8);
        result.status = "aplicado";
        results.push_back(result);
    }
    std::size_t applied = 0;
    for (const Applied& result : results) {
        if (result.status == "aplicado") {
            ++applied;
        }
        TESSELLA_LOG_INFO(kTag, "mods: patch %s em %s @0x%08x (%zu bytes): %s", result.mod.c_str(),
                        result.library.c_str(), result.guest_address, result.length,
                        result.status.c_str());
    }
    TESSELLA_LOG_INFO(kTag, "mods: %s — %zu de %zu patches aplicados", file.c_str(), applied,
                    results.size());
    const std::lock_guard lock(state.patch_mutex);
    state.results.insert(state.results.end(), results.begin(), results.end());
}

std::string ReportJson() {
    State& state = Global();
    std::string out = "{\n  \"schema\": \"tessella-mods-report/1\",\n";
    {
        const std::shared_lock lock(state.overlay_mutex);
        out += "  \"overlayFiles\": " + std::to_string(state.overlay.size()) + ",\n";
        out += "  \"overlayRedirects\": " + std::to_string(state.redirects.load()) + ",\n";
    }
    out += "  \"patches\": [";
    const std::lock_guard lock(state.patch_mutex);
    bool first = true;
    for (const Applied& result : state.results) {
        char address[16];
        std::snprintf(address, sizeof(address), "0x%08x", result.guest_address);
        out += std::string(first ? "" : ",") + "\n    {\"mod\": \"" + Escape(result.mod) +
               "\", \"library\": \"" + Escape(result.library) + "\", \"guestAddress\": \"" +
               address + "\", \"bytes\": " + std::to_string(result.length) + ", \"status\": \"" +
               Escape(result.status) + "\"}";
        first = false;
    }
    out += "\n  ]\n}\n";
    return out;
}

}  // namespace tessella::engine::mods
