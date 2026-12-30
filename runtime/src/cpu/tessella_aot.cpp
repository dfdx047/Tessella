// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — tradução antecipada (AOT) sobre o Dynarmic. Ver tessella_aot.h.

#include "tessella/tessella_aot.h"

#include <dynarmic/interface/A32/a32.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cctype>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <map>
#include <memory>
#include <mutex>
#include <unordered_set>

#include "tessella/guest_modules.h"
#include "tessella/log.h"

namespace tessella::engine {
namespace {

constexpr const char* kTag = "Tessella";

// Espaço de cache que a tradução antecipada deixa livre para o JIT sob demanda.
// Sem essa reserva, um plano maior que o cache faria o Dynarmic esvaziar tudo
// (ele limpa o cache inteiro quando sobra menos de 1 MiB) e retraduzir em loop.
constexpr std::size_t kReserveFull = 40u * 1024 * 1024;
constexpr std::size_t kReserveHybrid = 24u * 1024 * 1024;
// De quanto em quanto tempo uma thread contribui seus blocos ao perfil quente.
constexpr std::int64_t kProfileIntervalNs = 15'000'000'000LL;
// Teto de entradas de perfil por biblioteca (u32 cada no disco).
constexpr std::size_t kHotLimit = 1'500'000;
// Orçamento por passe de pré-compilação para não travar threads longamente.
constexpr std::int64_t kMaxPrecompileTimeNs = 1'500'000'000LL;
constexpr std::uint64_t kMaxPrecompileBlocks = 25'000;

std::int64_t NowNs() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
               std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

// Perfil quente de um papel de thread ("UnityMain", "GLThread #", "guest-#"...).
struct Group {
    std::unordered_set<std::uint32_t> hot;  // relativo ao vaddr, bit0 = Thumb
    std::uint32_t instances = 0;  // threads distintas que contribuíram (máximo visto)
    std::uint32_t session_instances = 0;
};

struct Library {
    std::size_t index = 0;
    std::string file_name;
    std::string key;
    std::vector<std::uint32_t> entries;  // estáticas, relativas ao vaddr, bit0 = Thumb
    std::map<std::string, Group> groups;
    std::size_t hot_loaded = 0;
    bool loaded = false;
    std::uint32_t bias = 0;
    std::uint32_t lo = 0;  // faixa executável (vaddr)
    std::uint32_t hi = 0;
};

struct Range {
    std::uint32_t begin;
    std::uint32_t end;
    Library* library;
};

struct State {
    std::mutex mutex;
    std::atomic<int> mode{static_cast<int>(ExecutionMode::DynamicJit)};
    std::string cache_dir;
    std::map<std::string, std::unique_ptr<Library>> libraries;  // por nome de arquivo
    // Entradas estáticas vindas do Game Inspector: nome -> (tamanho -> entradas).
    std::map<std::string, std::map<std::uint64_t, std::vector<std::uint32_t>>> candidates;
    std::vector<Library*> ordered;  // ordem de registro (índice estável)
    std::vector<Range> ranges;
    std::atomic<std::uint64_t> version{0};  // muda quando uma biblioteca é carregada

    std::atomic<std::uint64_t> precompiled{0};
    std::atomic<std::uint64_t> lazy_blocks{0};
    std::atomic<std::uint64_t> precompile_ns{0};
    std::atomic<std::uint64_t> skipped_unmapped{0};
    std::atomic<std::uint64_t> rejected_unsafe{0};
    std::atomic<std::uint64_t> budget_stops{0};
    std::atomic<std::uint64_t> ui_thread_skips{0};
    std::atomic<std::uint64_t> machines{0};
    std::atomic<std::uint64_t> warm_machines{0};
    std::atomic<std::uint64_t> static_machines{0};
    std::atomic<std::uint64_t> profile_scans{0};
    std::atomic<bool> static_claimed{false};
};

State& Global() {
    static State* state = new State();  // nunca destruído: threads guest vivem até o fim
    return *state;
}

// Uma thread que já traduziu isto sob demanda roda muito código: vale traduzir
// o resto do que ela vai precisar antes que precise.
constexpr std::uint64_t kHeavyThreshold = 1500;
// Papel de thread com perfil grande e poucas instâncias: aquecido logo no início.
constexpr std::size_t kWarmMinimum = 2000;
constexpr std::uint32_t kWarmMaxInstances = 2;

void MakeDirs(const std::string& path) {
    std::string partial;
    for (std::size_t i = 0; i < path.size(); ++i) {
        partial.push_back(path[i]);
        if (path[i] == '/' && partial.size() > 1) {
            ::mkdir(partial.c_str(), 0775);
        }
    }
    ::mkdir(path.c_str(), 0775);
}

std::string HotPath(const State& state, const Library& library) {
    return state.cache_dir + "/aot/" + library.key + ".hot";
}

// Nome da thread com dígitos trocados por '#': "GLThread 232" e "GLThread 87"
// são o mesmo papel em sessões diferentes.
std::string Normalize(const char* name) {
    std::string out;
    bool digits = false;
    for (const char* c = name; *c != '\0'; ++c) {
        if (*c >= '0' && *c <= '9') {
            if (!digits) {
                out.push_back('#');
            }
            digits = true;
        } else {
            out.push_back(*c);
            digits = false;
        }
    }
    return out.empty() ? std::string("?") : out;
}

thread_local char t_original_name[32] = {};

bool IsGeneric(const std::string& group) {
    return group.rfind("guest-", 0) == 0 || group.rfind("Thread-", 0) == 0 || group == "?";
}

// .hot v2: "TSHP" u32 versão=2, u32 grupos; por grupo: u16 tamanho do nome, nome,
// u32 instâncias, u32 quantidade, u32 entradas (LE).
void LoadHot(const State& state, Library& library) {
    std::ifstream in(HotPath(state, library), std::ios::binary);
    if (!in) {
        return;
    }
    char magic[4] = {};
    std::uint32_t version = 0;
    std::uint32_t groups = 0;
    in.read(magic, 4);
    in.read(reinterpret_cast<char*>(&version), 4);
    in.read(reinterpret_cast<char*>(&groups), 4);
    if (!in || std::memcmp(magic, "TSHP", 4) != 0 || version != 2 || groups > 4096) {
        TESSELLA_LOG_WARN(kTag, "aot: perfil de %s em formato antigo/inválido, ignorado",
                        library.file_name.c_str());
        return;
    }
    std::size_t total = 0;
    for (std::uint32_t g = 0; g < groups; ++g) {
        std::uint16_t length = 0;
        in.read(reinterpret_cast<char*>(&length), 2);
        std::string name(length, '\0');
        in.read(name.data(), length);
        std::uint32_t instances = 0;
        std::uint32_t count = 0;
        in.read(reinterpret_cast<char*>(&instances), 4);
        in.read(reinterpret_cast<char*>(&count), 4);
        if (!in || count > kHotLimit) {
            return;
        }
        std::vector<std::uint32_t> values(count);
        in.read(reinterpret_cast<char*>(values.data()), static_cast<std::streamsize>(count) * 4);
        if (!in) {
            return;
        }
        Group& group = library.groups[name];
        group.hot.insert(values.begin(), values.end());
        group.instances = std::max(group.instances, instances);
        total += count;
    }
    library.hot_loaded = total;
}

void SaveHot(const State& state, const Library& library) {
    if (library.groups.empty() || state.cache_dir.empty()) {
        return;
    }
    const std::string path = HotPath(state, library);
    const std::string temp = path + ".tmp";
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) {
        return;
    }
    const std::uint32_t version = 2;
    const std::uint32_t groups = static_cast<std::uint32_t>(library.groups.size());
    out.write("TSHP", 4);
    out.write(reinterpret_cast<const char*>(&version), 4);
    out.write(reinterpret_cast<const char*>(&groups), 4);
    for (const auto& [name, group] : library.groups) {
        std::vector<std::uint32_t> values(group.hot.begin(), group.hot.end());
        std::sort(values.begin(), values.end());
        if (values.size() > kHotLimit) {
            values.resize(kHotLimit);
        }
        const std::uint16_t length = static_cast<std::uint16_t>(std::min<std::size_t>(name.size(), 512));
        const std::uint32_t instances = std::max(group.instances, group.session_instances);
        const std::uint32_t count = static_cast<std::uint32_t>(values.size());
        out.write(reinterpret_cast<const char*>(&length), 2);
        out.write(name.data(), length);
        out.write(reinterpret_cast<const char*>(&instances), 4);
        out.write(reinterpret_cast<const char*>(&count), 4);
        out.write(reinterpret_cast<const char*>(values.data()),
                  static_cast<std::streamsize>(values.size()) * 4);
    }
    out.close();
    if (out) {
        std::rename(temp.c_str(), path.c_str());
    }
}

// Lê os PT_LOAD do arquivo para achar o vaddr mínimo (base de carga) e a faixa
// executável. O arquivo no host é o mesmo que o linker guest mapeou.
bool ReadLoadLayout(const std::string& path, std::uint32_t* min_vaddr, std::uint32_t* exec_lo,
                    std::uint32_t* exec_hi) {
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
    std::uint32_t lowest = UINT32_MAX;
    std::uint32_t lo = UINT32_MAX;
    std::uint32_t hi = 0;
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
        const std::uint32_t vaddr = u32(ph + 8);
        const std::uint32_t memsz = u32(ph + 20);
        const std::uint32_t flags = u32(ph + 24);
        lowest = std::min(lowest, vaddr);
        if ((flags & 1u) != 0 /*PF_X*/) {
            lo = std::min(lo, vaddr);
            hi = std::max(hi, vaddr + memsz);
        }
    }
    if (lowest == UINT32_MAX || lo == UINT32_MAX) {
        return false;
    }
    *min_vaddr = lowest;
    *exec_lo = lo;
    *exec_hi = hi;
    return true;
}

std::string Basename(const std::string& path) {
    const std::size_t slash = path.find_last_of('/');
    return slash == std::string::npos ? path : path.substr(slash + 1);
}

// Anexa a `out` as entradas absolutas válidas de `relative` para a biblioteca.
void AppendAbsolute(const Library& library, const std::unordered_set<std::uint32_t>& relative,
                    std::vector<std::uint32_t>& out) {
    for (std::uint32_t entry : relative) {
        const std::uint32_t address = entry & ~1u;
        if (address >= library.lo && address < library.hi) {
            out.push_back(library.bias + entry);
        }
    }
}

void AppendAbsolute(const Library& library, const std::vector<std::uint32_t>& relative,
                    std::vector<std::uint32_t>& out) {
    for (std::uint32_t entry : relative) {
        const std::uint32_t address = entry & ~1u;
        if (address >= library.lo && address < library.hi) {
            out.push_back(library.bias + entry);
        }
    }
}

}  // namespace

void NoteOriginalThreadName() {
    ::prctl(PR_GET_NAME, t_original_name, 0, 0, 0);
}

const char* ExecutionModeName(ExecutionMode mode) {
    switch (mode) {
    case ExecutionMode::DynamicJit:
        return "DYNAMIC_JIT";
    case ExecutionMode::StaticFull:
        return "STATIC_RECOMP_FULL";
    case ExecutionMode::HybridAuto:
        return "HYBRID_AUTO";
    }
    return "?";
}

void Configure(ExecutionMode mode, const std::string& cache_dir) {
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    state.mode.store(static_cast<int>(mode));
    state.cache_dir = cache_dir;
    state.static_claimed.store(false);
    if (!cache_dir.empty()) {
        MakeDirs(cache_dir + "/aot");
    }
    TESSELLA_LOG_INFO(kTag, "aot: modo de execução %s, cache %s", ExecutionModeName(mode),
                    cache_dir.c_str());
}

std::string NormalizeThreadRole(const char* name) {
    return Normalize(name != nullptr ? name : "");
}

bool IsAuxiliaryThreadName(const std::string& normalized_name) {
    std::string lower;
    lower.reserve(normalized_name.size());
    for (unsigned char ch : normalized_name) {
        lower.push_back(static_cast<char>(std::tolower(ch)));
    }
    static constexpr const char* kAuxTokens[] = {
        "fmod",      "audio",     "sound",    "binder",   "media",     "gc",
        "finalizer", "async",     "preload",  "worker",   "watchdog",  "mixer",
        "openal",    "opensl",    "aaudio",   "sl_",      "alsa",
    };
    for (const char* token : kAuxTokens) {
        if (lower.find(token) != std::string::npos) {
            return true;
        }
    }
    return false;
}

bool ShouldRecordHotBlock(std::uint32_t encoded_block,
                          const std::unordered_set<std::uint32_t>& precompiled) {
    return precompiled.find(encoded_block) == precompiled.end();
}

std::size_t RecordThreadHotBlocks(ThreadHotProfile& profile, const std::string& raw_thread_name,
                                  const std::vector<std::uint32_t>& blocks,
                                  const std::unordered_set<std::uint32_t>& precompiled) {
    const std::string role = NormalizeThreadRole(raw_thread_name.c_str());
    if (IsAuxiliaryThreadName(role)) {
        return 0;
    }
    auto& bucket = profile.groups[role];
    std::size_t added = 0;
    for (std::uint32_t block : blocks) {
        if (!ShouldRecordHotBlock(block, precompiled)) {
            continue;
        }
        if (bucket.size() >= kHotLimit) {
            break;
        }
        if (bucket.insert(block).second) {
            ++added;
        }
    }
    return added;
}

std::vector<std::uint32_t> SelectHotBlocksForThread(const ThreadHotProfile& profile,
                                                    const std::string& raw_thread_name) {
    const std::string role = NormalizeThreadRole(raw_thread_name.c_str());
    if (IsAuxiliaryThreadName(role)) {
        return {};
    }
    const auto it = profile.groups.find(role);
    if (it == profile.groups.end()) {
        return {};
    }
    std::vector<std::uint32_t> out(it->second.begin(), it->second.end());
    std::sort(out.begin(), out.end());
    return out;
}

bool SaveThreadHotProfileFile(const std::string& path, const ThreadHotProfile& profile) {
    if (path.empty()) return false;
    const std::string temp = path + ".tmp";
    std::ofstream out(temp, std::ios::binary | std::ios::trunc);
    if (!out) return false;
    const std::uint32_t version = 2;
    const std::uint32_t groups = static_cast<std::uint32_t>(profile.groups.size());
    out.write("TSHP", 4);
    out.write(reinterpret_cast<const char*>(&version), 4);
    out.write(reinterpret_cast<const char*>(&groups), 4);
    for (const auto& [name, hot] : profile.groups) {
        std::vector<std::uint32_t> values(hot.begin(), hot.end());
        std::sort(values.begin(), values.end());
        if (values.size() > kHotLimit) {
            values.resize(kHotLimit);
        }
        const std::uint16_t length =
            static_cast<std::uint16_t>(std::min<std::size_t>(name.size(), 512));
        const std::uint32_t instances = 1;
        const std::uint32_t count = static_cast<std::uint32_t>(values.size());
        out.write(reinterpret_cast<const char*>(&length), 2);
        out.write(name.data(), length);
        out.write(reinterpret_cast<const char*>(&instances), 4);
        out.write(reinterpret_cast<const char*>(&count), 4);
        if (!values.empty()) {
            out.write(reinterpret_cast<const char*>(values.data()),
                      static_cast<std::streamsize>(values.size()) * 4);
        }
    }
    out.close();
    if (!out) {
        std::remove(temp.c_str());
        return false;
    }
    return std::rename(temp.c_str(), path.c_str()) == 0;
}

bool LoadThreadHotProfileFile(const std::string& path, ThreadHotProfile* profile) {
    if (profile == nullptr || path.empty()) return false;
    std::ifstream in(path, std::ios::binary);
    if (!in) return false;
    char magic[4] = {};
    std::uint32_t version = 0;
    std::uint32_t groups = 0;
    in.read(magic, 4);
    in.read(reinterpret_cast<char*>(&version), 4);
    in.read(reinterpret_cast<char*>(&groups), 4);
    if (!in || std::memcmp(magic, "TSHP", 4) != 0 || version != 2 || groups > 4096) {
        return false;
    }
    profile->groups.clear();
    for (std::uint32_t g = 0; g < groups; ++g) {
        std::uint16_t length = 0;
        in.read(reinterpret_cast<char*>(&length), 2);
        std::string name(length, '\0');
        in.read(name.data(), length);
        std::uint32_t instances = 0;
        std::uint32_t count = 0;
        in.read(reinterpret_cast<char*>(&instances), 4);
        in.read(reinterpret_cast<char*>(&count), 4);
        if (!in || count > kHotLimit) {
            return false;
        }
        std::vector<std::uint32_t> values(count);
        if (count > 0) {
            in.read(reinterpret_cast<char*>(values.data()),
                    static_cast<std::streamsize>(count) * 4);
        }
        if (!in) return false;
        auto& bucket = profile->groups[name];
        bucket.insert(values.begin(), values.end());
    }
    return true;
}

ExecutionMode Mode() {
    return static_cast<ExecutionMode>(Global().mode.load());
}

void SetStaticEntries(const std::string& file_name, std::uint64_t file_size,
                      std::vector<std::uint32_t> entries) {
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    TESSELLA_LOG_INFO(kTag, "aot: entradas estáticas de %s (%llu bytes): %zu", file_name.c_str(),
                    static_cast<unsigned long long>(file_size), entries.size());
    state.candidates[file_name][file_size] = std::move(entries);
}

namespace {
// Identidade do arquivo carregado: FNV-1a 64 do conteúdo (chave do cache).
bool HashFile(const std::string& path, std::uint64_t* size, std::uint64_t* hash) {
    std::FILE* file = std::fopen(path.c_str(), "rb");
    if (file == nullptr) {
        return false;
    }
    std::uint64_t value = 1469598103934665603ull;
    std::uint64_t total = 0;
    std::vector<unsigned char> buffer(1 << 16);
    for (;;) {
        const std::size_t read = std::fread(buffer.data(), 1, buffer.size(), file);
        if (read == 0) {
            break;
        }
        for (std::size_t i = 0; i < read; ++i) {
            value ^= buffer[i];
            value *= 1099511628211ull;
        }
        total += read;
    }
    std::fclose(file);
    *size = total;
    *hash = value;
    return true;
}
}  // namespace

void OnLibraryLoaded(const std::string& host_path) {
    State& state = Global();
    if (static_cast<ExecutionMode>(state.mode.load()) == ExecutionMode::DynamicJit) {
        return;
    }
    const std::string file = Basename(host_path);
    std::uint32_t base = 0;
    for (const GuestModule& module : GuestModules()) {
        if (module.path == host_path || Basename(module.path) == file) {
            if (base == 0 || module.base < base) {
                base = module.base;
            }
        }
    }
    std::uint32_t min_vaddr = 0;
    std::uint32_t lo = 0;
    std::uint32_t hi = 0;
    const bool layout = ReadLoadLayout(host_path, &min_vaddr, &lo, &hi);
    std::uint64_t size = 0;
    std::uint64_t hash = 0;
    if (base == 0 || !layout || !HashFile(host_path, &size, &hash)) {
        TESSELLA_LOG_WARN(kTag, "aot: %s carregada sem base/layout conhecido (base=0x%08x)",
                        file.c_str(), base);
        return;
    }
    char key[96];
    std::snprintf(key, sizeof(key), "%s-%016llx", file.c_str(), static_cast<unsigned long long>(hash));
    const std::lock_guard lock(state.mutex);
    auto& slot = state.libraries[key];
    if (slot) {
        return;  // mesma biblioteca carregada duas vezes
    }
    slot = std::make_unique<Library>();
    Library& library = *slot;
    library.index = state.ordered.size();
    state.ordered.push_back(&library);
    library.file_name = file;
    library.key = key;
    const auto named = state.candidates.find(file);
    if (named != state.candidates.end()) {
        const auto sized = named->second.find(size);
        if (sized != named->second.end()) {
            library.entries = sized->second;
        }
    }
    LoadHot(state, library);
    library.loaded = true;
    library.bias = base - (min_vaddr & ~0xfffu);
    library.lo = lo;
    library.hi = hi;
    state.ranges.push_back(Range{library.bias + lo, library.bias + hi, &library});
    state.version.fetch_add(1);
    TESSELLA_LOG_INFO(kTag,
                    "aot: %s em 0x%08x (bias 0x%08x, texto 0x%x-0x%x, %llu bytes) estáticas=%zu "
                    "quentes=%zu (%zu papéis)",
                    key, base, library.bias, lo, hi, static_cast<unsigned long long>(size),
                    library.entries.size(), library.hot_loaded, library.groups.size());
}

void OnSlice(Dynarmic::A32::Jit& jit, MachineState& machine, const SliceHooks& hooks) {
    State& state = Global();
    const auto mode = static_cast<ExecutionMode>(state.mode.load(std::memory_order_relaxed));
    if (mode == ExecutionMode::DynamicJit) {
        return;  // paridade total com o tessella: nada roda neste modo
    }
    ++machine.slices;
    if (!machine.counted) {
        machine.counted = true;
        state.machines.fetch_add(1);
    }
    const bool ui_thread = ::gettid() == ::getpid();

    // Blocos traduzidos sob demanda = fallback para o JIT dinâmico.
    const std::uint64_t emitted = jit.EmittedBlockCount();
    const std::uint64_t lazy_now = emitted > machine.precompiled ? emitted - machine.precompiled : 0;
    if (lazy_now > machine.lazy_seen) {
        state.lazy_blocks.fetch_add(lazy_now - machine.lazy_seen);
        machine.lazy_seen = lazy_now;
    }

    // O nome que a thread dá a si mesma chega depois do primeiro trecho de código
    // dela; o papel é lido a partir da segunda fatia e re-verificado até a 64ª
    // fatia enquanto ainda for genérico (evita misturar UnityMain/__MONO__ em guest-#).
    if ((!machine.group_resolved && machine.slices >= 2) ||
        (machine.group_resolved && IsGeneric(machine.group) && machine.slices <= 64 &&
         (machine.slices & 7u) == 0)) {
        char name[32] = {};
        ::prctl(PR_GET_NAME, name, 0, 0, 0);
        std::string resolved = Normalize(name);
        if (IsGeneric(resolved) && t_original_name[0] != '\0') {
            const std::string original = Normalize(t_original_name);
            if (!IsGeneric(original)) {
                resolved = original;
            }
        }
        if (!machine.group_resolved || (!IsGeneric(resolved) && resolved != machine.group)) {
            machine.group = std::move(resolved);
            machine.group_resolved = true;
            machine.seen_version = ~0ull;
            std::fill(machine.applied_hot.begin(), machine.applied_hot.end(), false);
        }
    }

    const bool heavy = lazy_now >= kHeavyThreshold;
    const bool aux_thread = machine.group_resolved && IsAuxiliaryThreadName(machine.group);
    if (aux_thread && !machine.aux_logged) {
        machine.aux_logged = true;
        TESSELLA_LOG_INFO(kTag, "aot: thread auxiliar '%s' dispensada de pré-compilação",
                        machine.group.c_str());
    }
    const std::uint64_t version = state.version.load(std::memory_order_acquire);
    // Reavaliar quando uma biblioteca nova carrega, quando o papel é conhecido ou
    // quando a thread passa a ser "pesada" (exceto UI e threads auxiliares/áudio).
    const bool reevaluate = machine.group_resolved && !ui_thread && !aux_thread &&
                            (version != machine.seen_version || (heavy && machine.slices % 8 == 0) ||
                             machine.slices == 2);
    if (ui_thread && machine.slices == 1) {
        state.ui_thread_skips.fetch_add(1);
    }
    if (reevaluate) {
        machine.seen_version = version;
        std::vector<std::uint32_t> pending;
        bool warm = false;
        bool full = false;
        {
            const std::lock_guard lock(state.mutex);
            machine.applied_hot.resize(state.ordered.size(), false);
            machine.applied_static.resize(state.ordered.size(), false);
            for (Library* library : state.ordered) {
                if (!library->loaded) {
                    continue;
                }
                const std::size_t i = library->index;
                const auto group = library->groups.find(machine.group);
                const bool has_group = group != library->groups.end();
                const bool dedicated = has_group && !IsGeneric(machine.group) &&
                                       group->second.instances <= kWarmMaxInstances &&
                                       group->second.hot.size() >= kWarmMinimum;
                if (!machine.applied_hot[i] && has_group && (heavy || dedicated)) {
                    AppendAbsolute(*library, group->second.hot, pending);
                    machine.applied_hot[i] = true;
                    warm = true;
                }
                if (mode == ExecutionMode::StaticFull && !machine.applied_static[i] &&
                    (heavy || dedicated)) {
                    if (!machine.owns_static && !state.static_claimed.exchange(true)) {
                        machine.owns_static = true;
                    }
                    if (machine.owns_static) {
                        AppendAbsolute(*library, library->entries, pending);
                        full = true;
                    }
                    machine.applied_static[i] = true;
                }
            }
        }
        if (warm) {
            state.warm_machines.fetch_add(1);
        }
        if (full) {
            state.static_machines.fetch_add(1);
        }
        if (!pending.empty()) {
            const std::size_t reserve =
                mode == ExecutionMode::StaticFull ? kReserveFull : kReserveHybrid;
            const std::int64_t started = NowNs();
            std::uint64_t done = 0;
            std::uint64_t unmapped = 0;
            std::uint64_t rejected = 0;
            bool stopped = false;
            if (hooks.set_precompiling != nullptr) {
                hooks.set_precompiling(hooks.callbacks, true);
            }
            for (std::uint32_t entry : pending) {
                if (done >= kMaxPrecompileBlocks ||
                    (done > 0 && (done & 63u) == 0 && (NowNs() - started) >= kMaxPrecompileTimeNs)) {
                    stopped = true;
                    break;
                }
                const std::uint32_t address = entry & ~1u;
                if (hooks.is_mapped != nullptr && !hooks.is_mapped(hooks.arena, address)) {
                    ++unmapped;
                    continue;
                }
                const int result = jit.Precompile(address, (entry & 1u) != 0, reserve);
                if (result > 0) {
                    ++done;
                    machine.precompiled_addrs.insert(entry);
                } else if (result == -2) {
                    ++rejected;  // op que o backend só emite abortando: fica para o JIT
                } else if (result < 0) {
                    stopped = true;  // orçamento de cache: o resto fica sob demanda
                    break;
                }
            }
            if (hooks.set_precompiling != nullptr) {
                hooks.set_precompiling(hooks.callbacks, false);
            }
            const std::int64_t elapsed = NowNs() - started;
            machine.precompiled += done;
            state.precompiled.fetch_add(done);
            state.precompile_ns.fetch_add(static_cast<std::uint64_t>(elapsed));
            state.skipped_unmapped.fetch_add(unmapped);
            state.rejected_unsafe.fetch_add(rejected);
            if (stopped) {
                state.budget_stops.fetch_add(1);
            }
            TESSELLA_LOG_INFO(kTag,
                            "aot: thread '%s' (%s) traduziu %llu blocos antecipadamente em %.1f ms "
                            "(pedidos %zu, fora do mapa %llu, já sob demanda %llu)",
                            machine.group.c_str(), heavy ? "pesada" : "dedicada",
                            static_cast<unsigned long long>(done),
                            static_cast<double>(elapsed) / 1e6, pending.size(),
                            static_cast<unsigned long long>(unmapped),
                            static_cast<unsigned long long>(lazy_now));
        }
    }

    // Perfil quente: somente blocos traduzidos sob demanda pelo JIT (exclui pré-compilados).
    const std::int64_t now = NowNs();
    if (!machine.group_resolved || ui_thread || aux_thread ||
        now - machine.last_profile_ns < kProfileIntervalNs || lazy_now < 64) {
        return;
    }
    machine.last_profile_ns = now;
    std::vector<std::uint32_t> blocks;
    blocks.reserve(jit.CachedBlockCount());
    jit.ForEachCachedBlock([&](std::uint32_t pc, bool thumb) {
        const std::uint32_t encoded = pc | (thumb ? 1u : 0u);
        if (ShouldRecordHotBlock(encoded, machine.precompiled_addrs)) {
            blocks.push_back(encoded);
        }
    });
    if (blocks.empty()) {
        return;
    }
    bool dirty = false;
    {
        const std::lock_guard lock(state.mutex);
        if (state.ranges.empty()) {
            return;
        }
        for (std::uint32_t block : blocks) {
            const std::uint32_t address = block & ~1u;
            for (const Range& range : state.ranges) {
                if (address >= range.begin && address < range.end) {
                    Group& group = range.library->groups[machine.group];
                    if (group.hot.size() < kHotLimit) {
                        if (group.hot.insert(block - range.library->bias).second) {
                            dirty = true;
                        }
                    }
                    break;
                }
            }
        }
        if (!machine.contributed) {
            machine.contributed = true;
            for (Library* library : state.ordered) {
                auto group = library->groups.find(machine.group);
                if (group != library->groups.end()) {
                    ++group->second.session_instances;
                    dirty = true;
                }
            }
        }
    }
    state.profile_scans.fetch_add(1);
    // Persiste incrementalmente (no máximo a cada kProfileIntervalNs = 15s)
    // para que o perfil quente sobreviva a fechamento pelo Recents / LMK.
    if (dirty) {
        Flush();
    }
}

std::string StatsJson() {
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    std::string out = "{\n";
    char line[768];
    std::snprintf(line, sizeof(line),
                  "  \"schema\": \"tessella-aot-stats/2\",\n  \"mode\": \"%s\",\n"
                  "  \"precompiledBlocks\": %llu,\n  \"precompileMs\": %.1f,\n"
                  "  \"fallbackJitBlocks\": %llu,\n  \"skippedUnmapped\": %llu,\n  \"rejectedUnsafe\": %llu,\n"
                  "  \"budgetStops\": %llu,\n  \"uiThreadSkips\": %llu,\n  \"machines\": %llu,\n"
                  "  \"warmedMachines\": %llu,\n  \"staticMachines\": %llu,\n"
                  "  \"profileScans\": %llu,\n  \"libraries\": [",
                  ExecutionModeName(static_cast<ExecutionMode>(state.mode.load())),
                  static_cast<unsigned long long>(state.precompiled.load()),
                  static_cast<double>(state.precompile_ns.load()) / 1e6,
                  static_cast<unsigned long long>(state.lazy_blocks.load()),
                  static_cast<unsigned long long>(state.skipped_unmapped.load()),
                  static_cast<unsigned long long>(state.rejected_unsafe.load()),
                  static_cast<unsigned long long>(state.budget_stops.load()),
                  static_cast<unsigned long long>(state.ui_thread_skips.load()),
                  static_cast<unsigned long long>(state.machines.load()),
                  static_cast<unsigned long long>(state.warm_machines.load()),
                  static_cast<unsigned long long>(state.static_machines.load()),
                  static_cast<unsigned long long>(state.profile_scans.load()));
    out += line;
    bool first = true;
    for (const Library* library : state.ordered) {
        std::size_t hot = 0;
        std::string groups;
        for (const auto& [name, group] : library->groups) {
            hot += group.hot.size();
            if (!groups.empty()) {
                groups += ", ";
            }
            std::string safe;
            for (char c : name) {
                safe += (c == '"' || c == '\\' || static_cast<unsigned char>(c) < 0x20) ? '_' : c;
            }
            groups += "\"" + safe + "\": " + std::to_string(group.hot.size());
        }
        std::snprintf(line, sizeof(line),
                      "%s\n    {\"file\": \"%s\", \"key\": \"%s\", \"loaded\": %s, "
                      "\"bias\": \"0x%08x\", \"staticEntries\": %zu, \"hotEntries\": %zu, "
                      "\"hotFromDisk\": %zu, \"threadRoles\": {",
                      first ? "" : ",", library->file_name.c_str(), library->key.c_str(),
                      library->loaded ? "true" : "false", library->bias, library->entries.size(),
                      hot, library->hot_loaded);
        out += line;
        out += groups + "}}";
        first = false;
    }
    out += "\n  ]\n}\n";
    return out;
}

void Flush() {
    State& state = Global();
    if (static_cast<ExecutionMode>(state.mode.load()) == ExecutionMode::DynamicJit) {
        return;
    }
    const std::string stats = StatsJson();
    const std::lock_guard lock(state.mutex);
    if (state.cache_dir.empty()) {
        return;
    }
    for (const Library* library : state.ordered) {
        SaveHot(state, *library);
    }
    const std::string path = state.cache_dir + "/recomp_stats.json";
    std::FILE* file = std::fopen((path + ".tmp").c_str(), "w");
    if (file != nullptr) {
        std::fwrite(stats.data(), 1, stats.size(), file);
        std::fclose(file);
        std::rename((path + ".tmp").c_str(), path.c_str());
    }
}

}  // namespace tessella::engine
