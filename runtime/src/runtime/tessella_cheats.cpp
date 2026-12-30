// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — cheats. Ver tessella_cheats.h.
#include "tessella/tessella_cheats.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <csetjmp>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <mutex>
#include <thread>

#include "tessella/crash_handler.h"
#include "tessella/guest_arena.h"
#include "tessella/guest_modules.h"
#include "tessella/log.h"

namespace tessella::engine::cheats {
namespace {

struct Frozen {
    int width;
    long long value;
};

struct State {
    std::mutex mutex;
    GuestArena* arena = nullptr;
    int width = 4;
    std::vector<std::uint32_t> addresses;
    std::vector<long long> values;
    std::map<std::uint32_t, Frozen> frozen;
    std::atomic<bool> freezer_running{false};
};

State& Global() {
    static State* state = new State();
    return *state;
}

int Bytes(int width) { return width == 8 ? 4 : width; }

// Lê sem checar mapeamento: quem chama já conferiu a página.
long long Load(const std::byte* p, int width) {
    switch (width) {
        case 1: return static_cast<long long>(*reinterpret_cast<const std::uint8_t*>(p));
        case 2: {
            std::int16_t v;
            std::memcpy(&v, p, 2);
            return v;
        }
        case 8: {
            std::uint32_t bits = 0;
            std::memcpy(&bits, p, 4);
            return static_cast<long long>(bits);
        }
        default: {
            std::int32_t v;
            std::memcpy(&v, p, 4);
            return v;
        }
    }
}

void Store(std::byte* p, int width, long long value) {
    switch (width) {
        case 1: {
            const auto v = static_cast<std::uint8_t>(value);
            std::memcpy(p, &v, 1);
            break;
        }
        case 2: {
            const auto v = static_cast<std::int16_t>(value);
            std::memcpy(p, &v, 2);
            break;
        }
        case 8: {
            const auto bits = static_cast<std::uint32_t>(value);
            std::memcpy(p, &bits, 4);
            break;
        }
        default: {
            const auto v = static_cast<std::int32_t>(value);
            std::memcpy(p, &v, 4);
            break;
        }
    }
}

float UnpackFloat(long long raw) {
    const auto bits = static_cast<std::uint32_t>(raw);
    float f = 0.0f;
    std::memcpy(&f, &bits, sizeof(f));
    return f;
}

bool Matches(int width, Compare compare, long long now, long long before, long long value) {
    if (width == 8) {
        if (compare == Compare::kUnknown) return true;
        const float now_f = UnpackFloat(now);
        const float before_f = UnpackFloat(before);
        const float val_f = UnpackFloat(value);
        if (std::isnan(now_f)) return false;
        switch (compare) {
            case Compare::kEqual: {
                if (std::isnan(val_f)) return false;
                const float tol = std::max(1e-4f, std::fabs(val_f) * 1e-4f);
                return std::fabs(now_f - val_f) <= tol;
            }
            case Compare::kChanged:
                return std::isnan(before_f) || std::fabs(now_f - before_f) > 1e-6f;
            case Compare::kUnchanged:
                return !std::isnan(before_f) && std::fabs(now_f - before_f) <= 1e-6f;
            case Compare::kIncreased:
                return !std::isnan(before_f) && now_f > before_f;
            case Compare::kDecreased:
                return !std::isnan(before_f) && now_f < before_f;
            case Compare::kUnknown:
                return true;
        }
        return false;
    }
    switch (compare) {
        case Compare::kEqual: return now == value;
        case Compare::kChanged: return now != before;
        case Compare::kUnchanged: return now == before;
        case Compare::kIncreased: return now > before;
        case Compare::kDecreased: return now < before;
        case Compare::kUnknown: return true;
    }
    return false;
}

constexpr int kFreezeIntervalMs = 120;
constexpr int kMaxUiCandidates = 256;

bool SafeWriteBytes(const void* src, void* dst, std::size_t length) {
    if (length == 0) return true;
    if (src == nullptr || dst == nullptr) return false;
    ::sigjmp_buf jump;
    if (::sigsetjmp(jump, 1) != 0) {
        EndGuestReadProbe();
        return false;
    }
    BeginGuestReadProbe(&jump);
    std::memcpy(dst, src, length);
    EndGuestReadProbe();
    return true;
}

bool SafeLoadFromArena(GuestArena& arena, std::uint32_t address, int width, long long* out) {
    const int bytes = Bytes(width);
    if (!arena.IsWritable(address, static_cast<std::size_t>(bytes))) {
        return false;
    }
    std::byte buf[8] = {};
    if (!CopyUnderGuestReadProbe(arena.Ptr(address), buf, static_cast<std::size_t>(bytes))) {
        return false;
    }
    *out = Load(buf, width);
    return true;
}

bool SafeStoreToArena(GuestArena& arena, std::uint32_t address, int width, long long value) {
    const int bytes = Bytes(width);
    if (!arena.IsWritable(address, static_cast<std::size_t>(bytes))) {
        return false;
    }
    std::byte buf[8] = {};
    Store(buf, width, value);
    return SafeWriteBytes(buf, arena.Ptr(address), static_cast<std::size_t>(bytes));
}

void FreezerLoop() {
    State& s = Global();
    for (;;) {
        {
            std::lock_guard lock(s.mutex);
            if (s.frozen.empty() || s.arena == nullptr) {
                s.freezer_running.store(false);
                return;
            }
            for (const auto& [address, entry] : s.frozen) {
                SafeStoreToArena(*s.arena, address, entry.width, entry.value);
            }
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(kFreezeIntervalMs));
    }
}

}  // namespace

void SetArena(GuestArena* arena) {
    std::lock_guard lock(Global().mutex);
    Global().arena = arena;
}

// Uma busca larga (valor desconhecido, ou 0/1, que aparecem aos milhões) não
// cabe numa lista de endereços: ela guarda uma cópia das páginas graváveis e
// um bit por posição ainda candidata. Os refinos comparam com a cópia e
// apagam bits; quando sobram até kMaxCandidates, vira a lista de endereços.
// Antes havia só a lista, e a busca parava nos primeiros 8M endereços (32 MB
// em 4 bytes) -- o valor de um jogo grande costumava estar além.
namespace {

constexpr std::size_t kMaxSnapshotBytes = std::size_t{1} << 30;

struct Snapshot {
    std::vector<std::uint32_t> pages;   // endereço de cada página copiada
    std::vector<std::byte> bytes;       // conteúdo, página após página
    std::vector<std::uint64_t> alive;   // um bit por posição candidata
    std::size_t alive_count = 0;
    std::uint64_t page = 0;
    bool active = false;
};

Snapshot& Snap() {
    static Snapshot* snap = new Snapshot();
    return *snap;
}

void DropSnapshot() {
    Snapshot& n = Snap();
    std::vector<std::uint32_t>().swap(n.pages);
    std::vector<std::byte>().swap(n.bytes);
    std::vector<std::uint64_t>().swap(n.alive);
    n.alive_count = 0;
    n.active = false;
}

// Com poucas posições vivas, passa para a lista (que mostra valores e
// endereços) e libera a cópia.
void SettleSnapshot(State& s) {
    Snapshot& n = Snap();
    if (!n.active || n.alive_count > kMaxCandidates) return;
    const int bytes = Bytes(s.width);
    const std::size_t per_page = n.page / static_cast<std::uint64_t>(bytes);
    s.addresses.clear();
    s.values.clear();
    s.addresses.reserve(n.alive_count);
    s.values.reserve(n.alive_count);
    for (std::size_t word = 0; word < n.alive.size(); ++word) {
        std::uint64_t bits = n.alive[word];
        while (bits != 0) {
            const int bit = __builtin_ctzll(bits);
            bits &= bits - 1;
            const std::size_t index = word * 64 + static_cast<std::size_t>(bit);
            const std::size_t page_index = index / per_page;
            const std::size_t slot = index % per_page;
            const std::size_t at = page_index * n.page + slot * static_cast<std::size_t>(bytes);
            s.addresses.push_back(n.pages[page_index] + static_cast<std::uint32_t>(slot * bytes));
            s.values.push_back(Load(n.bytes.data() + at, s.width));
        }
    }
    DropSnapshot();
}

// Compara cada posição viva com a cópia (ou com `value`), apaga as que não
// batem e atualiza a cópia com o valor atual.
std::size_t ScanSnapshot(State& s, Compare compare, long long value) {
    Snapshot& n = Snap();
    const int bytes = Bytes(s.width);
    const std::size_t per_page = n.page / static_cast<std::uint64_t>(bytes);
    std::size_t kept = 0;
    std::vector<std::byte> page_buf(n.page);
    for (std::size_t page_index = 0; page_index < n.pages.size(); ++page_index) {
        const std::uint32_t address = n.pages[page_index];
        std::byte* copy = n.bytes.data() + page_index * n.page;
        const bool live = s.arena->IsWritable(address, n.page) &&
                          CopyUnderGuestReadProbe(s.arena->Ptr(address), page_buf.data(), n.page);
        const std::byte* now_page = live ? page_buf.data() : nullptr;
        for (std::size_t slot = 0; slot < per_page; ++slot) {
            const std::size_t index = page_index * per_page + slot;
            std::uint64_t& word = n.alive[index / 64];
            const std::uint64_t mask = std::uint64_t{1} << (index % 64);
            if ((word & mask) == 0) continue;
            const std::size_t off = slot * static_cast<std::size_t>(bytes);
            if (now_page == nullptr) {
                word &= ~mask;
                continue;
            }
            const long long before = Load(copy + off, s.width);
            const long long now = Load(now_page + off, s.width);
            if (!Matches(s.width, compare, now, before, value)) {
                word &= ~mask;
                continue;
            }
            ++kept;
        }
        if (now_page != nullptr) std::memcpy(copy, now_page, n.page);
    }
    n.alive_count = kept;
    return kept;
}

}  // namespace

long long Search(int width, Compare compare, long long value) {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    if (s.arena == nullptr) return -1;
    s.width = (width == 1 || width == 2 || width == 8) ? width : 4;
    s.addresses.clear();
    s.values.clear();
    s.addresses.shrink_to_fit();
    s.values.shrink_to_fit();
    DropSnapshot();
    Snapshot& n = Snap();
    n.page = s.arena->PageBytes();
    // Só páginas de dados: código e somente-leitura não guardam estado.
    for (const auto& [start, length] : s.arena->MappedRanges()) {
        const std::uint64_t end = start + length;
        for (std::uint64_t p = start; p < end; p += n.page) {
            const auto page_addr = static_cast<std::uint32_t>(p);
            if (s.arena->IsWritable(page_addr, n.page)) n.pages.push_back(page_addr);
        }
    }
    std::size_t total = n.pages.size() * n.page;
    if (total > kMaxSnapshotBytes) {
        TESSELLA_LOG_INFO("Tessella", "cheats: %zu MB graváveis; buscando nos primeiros %zu MB",
                        total >> 20, kMaxSnapshotBytes >> 20);
        n.pages.resize(kMaxSnapshotBytes / n.page);
        total = n.pages.size() * n.page;
    }
    const int bytes = Bytes(s.width);
    const std::size_t slots = total / static_cast<std::size_t>(bytes);
    n.bytes.resize(total);
    n.alive.assign((slots + 63) / 64, ~std::uint64_t{0});
    if (slots % 64 != 0) n.alive.back() = (std::uint64_t{1} << (slots % 64)) - 1;
    const std::size_t per_page = n.page / static_cast<std::uint64_t>(bytes);
    std::size_t alive_slots = slots;
    for (std::size_t i = 0; i < n.pages.size(); ++i) {
        std::byte* dst = n.bytes.data() + i * n.page;
        if (!CopyUnderGuestReadProbe(s.arena->Ptr(n.pages[i]), dst, n.page)) {
            std::memset(dst, 0, n.page);
            for (std::size_t slot = 0; slot < per_page; ++slot) {
                const std::size_t index = i * per_page + slot;
                n.alive[index / 64] &= ~(std::uint64_t{1} << (index % 64));
                if (alive_slots > 0) --alive_slots;
            }
        }
    }
    n.alive_count = alive_slots;
    n.active = true;
    // A cópia acabou de ser tirada: "igual a" filtra por valor; desconhecido
    // mantém tudo.
    if (compare != Compare::kUnknown) ScanSnapshot(s, compare, value);
    SettleSnapshot(s);
    const std::size_t count = n.active ? n.alive_count : s.addresses.size();
    TESSELLA_LOG_INFO("Tessella", "cheats: busca w=%d modo=%d valor=%lld -> %zu (%zu MB)", s.width,
                    static_cast<int>(compare), value, count, total >> 20);
    return static_cast<long long>(count);
}

long long Refine(Compare compare, long long value) {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    if (s.arena == nullptr) return -1;
    if (Snap().active) {
        const std::size_t kept = ScanSnapshot(s, compare, value);
        SettleSnapshot(s);
        TESSELLA_LOG_INFO("Tessella", "cheats: refino modo=%d valor=%lld -> %zu", static_cast<int>(compare),
                        value, kept);
        return static_cast<long long>(kept);
    }
    std::size_t kept = 0;
    for (std::size_t i = 0; i < s.addresses.size(); ++i) {
        const std::uint32_t address = s.addresses[i];
        long long now = 0;
        if (!SafeLoadFromArena(*s.arena, address, s.width, &now)) continue;
        if (!Matches(s.width, compare, now, s.values[i], value)) continue;
        s.addresses[kept] = address;
        s.values[kept] = now;
        ++kept;
    }
    s.addresses.resize(kept);
    s.values.resize(kept);
    s.addresses.shrink_to_fit();
    s.values.shrink_to_fit();
    TESSELLA_LOG_INFO("Tessella", "cheats: refino modo=%d valor=%lld -> %zu", static_cast<int>(compare),
                    value, kept);
    return static_cast<long long>(kept);
}

void Reset() {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    std::vector<std::uint32_t>().swap(s.addresses);
    std::vector<long long>().swap(s.values);
    DropSnapshot();
}

long long Count() {
    std::lock_guard lock(Global().mutex);
    if (Snap().active) return static_cast<long long>(Snap().alive_count);
    return static_cast<long long>(Global().addresses.size());
}

std::vector<Candidate> Candidates(int max) {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    std::vector<Candidate> out;
    if (s.arena == nullptr || max <= 0) return out;
    const std::size_t limit = static_cast<std::size_t>(std::min(max, kMaxUiCandidates));
    for (std::size_t i = 0; i < s.addresses.size() && out.size() < limit; ++i) {
        const std::uint32_t address = s.addresses[i];
        long long now = 0;
        if (!SafeLoadFromArena(*s.arena, address, s.width, &now)) continue;
        out.push_back({address, now});
    }
    return out;
}

bool Read(std::uint32_t address, int width, long long* value) {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    if (s.arena == nullptr || value == nullptr) return false;
    return SafeLoadFromArena(*s.arena, address, width, value);
}

std::vector<Candidate> ReadAddresses(const std::vector<std::uint32_t>& addresses, int width) {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    std::vector<Candidate> out;
    if (s.arena == nullptr) return out;
    const std::size_t limit = std::min<std::size_t>(addresses.size(), kMaxUiCandidates);
    out.reserve(limit);
    for (std::size_t i = 0; i < limit; ++i) {
        long long now = 0;
        if (SafeLoadFromArena(*s.arena, addresses[i], width, &now)) {
            out.push_back({addresses[i], now});
        }
    }
    return out;
}

bool Write(std::uint32_t address, int width, long long value) {
    State& s = Global();
    std::lock_guard lock(s.mutex);
    if (s.arena == nullptr) return false;
    if (!SafeStoreToArena(*s.arena, address, width, value)) return false;
    auto frozen = s.frozen.find(address);
    if (frozen != s.frozen.end()) frozen->second.value = value;
    return true;
}

void Freeze(std::uint32_t address, int width, long long value) {
    State& s = Global();
    {
        std::lock_guard lock(s.mutex);
        s.frozen[address] = {width, value};
    }
    if (!s.freezer_running.exchange(true)) {
        std::thread(FreezerLoop).detach();
    }
}

void Unfreeze(std::uint32_t address) {
    std::lock_guard lock(Global().mutex);
    Global().frozen.erase(address);
}

void UnfreezeAll() {
    std::lock_guard lock(Global().mutex);
    Global().frozen.clear();
}

std::string Describe(std::uint32_t address) {
    char text[160];
    for (const GuestModule& module : GuestModules()) {
        if (address >= module.base && address < module.end) {
            const auto slash = module.path.find_last_of('/');
            const std::string name = slash == std::string::npos ? module.path : module.path.substr(slash + 1);
            // Base mais baixa da biblioteca: um .so tem várias entradas (uma por
            // segmento) e o offset é contado da primeira.
            std::uint32_t lowest = module.base;
            for (const GuestModule& other : GuestModules()) {
                if (other.path == module.path) lowest = std::min(lowest, other.base);
            }
            std::snprintf(text, sizeof(text), "%s+0x%x", name.c_str(), address - lowest);
            return text;
        }
    }
    std::snprintf(text, sizeof(text), "0x%08x", address);
    return text;
}

bool Resolve(const std::string& text, std::uint32_t* address) {
    const auto plus = text.find('+');
    if (plus == std::string::npos) {
        char* end = nullptr;
        const unsigned long value = std::strtoul(text.c_str(), &end, 16);
        if (end == text.c_str()) return false;
        *address = static_cast<std::uint32_t>(value);
        return true;
    }
    const std::string name = text.substr(0, plus);
    const auto offset = static_cast<std::uint32_t>(std::strtoul(text.c_str() + plus + 1, nullptr, 16));
    std::uint32_t lowest = 0;
    for (const GuestModule& module : GuestModules()) {
        const auto slash = module.path.find_last_of('/');
        const std::string file = slash == std::string::npos ? module.path : module.path.substr(slash + 1);
        if (file == name && (lowest == 0 || module.base < lowest)) lowest = module.base;
    }
    if (lowest == 0) return false;
    *address = lowest + offset;
    return true;
}

}  // namespace tessella::engine::cheats
