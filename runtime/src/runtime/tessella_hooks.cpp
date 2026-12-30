// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella: hooks de função por plugins nativos ARM64.
//
// Instalação: o início da função no guest vira
//   ARM:    SVC #(base+id) ; BX R12
//   Thumb:  BX PC ; NOP  (ou NOP ; BX PC ; NOP, conforme o alinhamento) -> ponte
//           para ARM no próximo endereço alinhado, onde ficam SVC ; BX R12.
// O SVC cai em HandleSvc, que roda o on_enter do plugin e escolhe o destino do
// BX R12 (R12 é registrador de rascunho na entrada de uma função, AAPCS):
//   - trampolim com as duas instruções originais + salto para função+8 (roda a
//     original); se houver on_leave, o LR vira um stub "SVC #(post+id) ; BX R12"
//     e o LR verdadeiro fica numa pilha por thread;
//   - o LR de quem chamou (skip, ou hook de substituição sem original).
// Nada roda em execução aninhada, então exceções do Mono (que restauram contexto
// a partir do tratador de SIGSEGV), longjmp e sinais atravessam o hook.

#include "tessella/tessella_hooks.h"

#include <dlfcn.h>

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <vector>

#include "tessella/a32_machine.h"
#include "tessella/guest_arena.h"
#include "tessella/log.h"
#include "tessella/tessella_plugin.h"

struct TessellaHookContext {
    tessella::A32Machine* machine;
    std::uint32_t hook_id;
    bool skip = false;
};

namespace tessella::engine::hooks {
namespace {

constexpr const char* kTag = "Tessella";

struct Hook {
    std::string plugin;
    std::string library;
    std::string symbol;       // vazio = por endereço
    std::uint32_t vaddr = 0;  // por endereço
    int thumb = -1;           // -1 = do símbolo
    TessellaHookFn on_enter = nullptr;
    TessellaHookFn on_leave = nullptr;
    void* user = nullptr;
    // Estado depois de instalado.
    bool installed = false;
    std::uint32_t guest_address = 0;
    std::uint32_t original = 0;  // trampolim ARM (0 = sem original)
    std::uint32_t leave_stub = 0;  // stub ARM do on_leave (0 = sem)
    std::string status = "pendente (biblioteca ainda não carregada)";
    std::atomic<std::uint64_t> calls{0};
};

struct Loaded {
    std::string path;
    std::uint32_t bias = 0;
};

struct State {
    std::mutex mutex;
    std::vector<std::unique_ptr<Hook>> hooks;
    std::vector<Loaded> libraries;
    std::vector<std::string> plugin_status;
    std::string package;
    std::string current_plugin;
    GuestArena* arena = nullptr;
};

State& Global() {
    static State state;
    return state;
}

std::string Basename(const std::string& path) {
    const auto slash = path.find_last_of('/');
    return slash == std::string::npos ? path : path.substr(slash + 1);
}

// ---- ELF32: tabela de símbolos ------------------------------------------------

template <typename T>
bool At(const std::vector<char>& data, std::size_t offset, T* out) {
    if (offset + sizeof(T) > data.size()) return false;
    std::memcpy(out, data.data() + offset, sizeof(T));
    return true;
}

bool ReadFile(const std::string& path, std::vector<char>* data) {
    std::ifstream in(path, std::ios::binary);
    if (!in) return false;
    in.seekg(0, std::ios::end);
    const auto size = static_cast<std::size_t>(in.tellg());
    in.seekg(0);
    data->resize(size);
    return static_cast<bool>(in.read(data->data(), static_cast<std::streamsize>(size)));
}

// ---- API para os plugins ------------------------------------------------------

void ApiLog(const char* message) {
    TESSELLA_LOG_INFO(kTag, "plugin: %s", message != nullptr ? message : "(null)");
}

int Register(const char* library, const char* symbol, std::uint32_t vaddr, int thumb,
             TessellaHookFn on_enter, TessellaHookFn on_leave, void* user) {
    if (library == nullptr || (on_enter == nullptr && on_leave == nullptr)) return -1;
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    if (state.hooks.size() >= kMaxHooks) return -2;
    auto hook = std::make_unique<Hook>();
    hook->plugin = state.current_plugin;
    hook->library = library;
    hook->symbol = symbol != nullptr ? symbol : "";
    hook->vaddr = vaddr;
    hook->thumb = thumb;
    hook->on_enter = on_enter;
    hook->on_leave = on_leave;
    hook->user = user;
    state.hooks.push_back(std::move(hook));
    return static_cast<int>(state.hooks.size() - 1);
}

int ApiHookSymbol(const char* library, const char* symbol, TessellaHookFn on_enter,
                  TessellaHookFn on_leave, void* user) {
    if (symbol == nullptr || *symbol == '\0') return -1;
    return Register(library, symbol, 0, -1, on_enter, on_leave, user);
}

int ApiHookAddress(const char* library, std::uint32_t vaddr, int thumb, TessellaHookFn on_enter,
                   TessellaHookFn on_leave, void* user) {
    return Register(library, nullptr, vaddr, thumb != 0 ? 1 : 0, on_enter, on_leave, user);
}

std::uint32_t ApiReg(TessellaHookContext* ctx, int index) {
    if (ctx == nullptr || index < 0 || index > 14) return 0;
    return ctx->machine->Reg(static_cast<std::size_t>(index));
}

void ApiSetReg(TessellaHookContext* ctx, int index, std::uint32_t value) {
    if (ctx == nullptr || index < 0 || index > 14) return;
    ctx->machine->SetReg(static_cast<std::size_t>(index), value);
}

int ApiRead(TessellaHookContext* ctx, std::uint32_t address, void* out, std::size_t length) {
    if (ctx == nullptr || out == nullptr) return 0;
    GuestArena* arena = Global().arena;
    if (arena == nullptr || !arena->IsMapped(address, length)) return 0;
    std::memcpy(out, arena->Ptr(address), length);
    return 1;
}

int ApiWrite(TessellaHookContext* ctx, std::uint32_t address, const void* data,
             std::size_t length) {
    if (ctx == nullptr || data == nullptr) return 0;
    GuestArena* arena = Global().arena;
    if (arena == nullptr || !arena->IsMapped(address, length)) return 0;
    std::memcpy(arena->Ptr(address), data, length);
    return 1;
}

Hook* HookOf(TessellaHookContext* ctx) {
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    return ctx != nullptr && ctx->hook_id < state.hooks.size() ? state.hooks[ctx->hook_id].get()
                                                                : nullptr;
}

int ApiHasOriginal(TessellaHookContext* ctx) {
    const Hook* hook = HookOf(ctx);
    return hook != nullptr && hook->original != 0 ? 1 : 0;
}

std::uint32_t CallGuest(TessellaHookContext* ctx, std::uint32_t address, const std::uint32_t* args,
                        int count) {
    if (ctx == nullptr || address == 0) return 0;
    std::vector<std::uint32_t> values;
    for (int i = 0; i < std::clamp(count, 0, 8); ++i) values.push_back(args != nullptr ? args[i] : 0);
    // Estamos dentro de um SVC: o Jit externo está suspenso e não pode ser
    // reentrado. CallNested roda o guest numa execução aninhada e devolve os
    // registradores de quem chamou o hook exatamente como estavam.
    return ctx->machine->CallNestedPreservingRegisters(address, values);
}

void ApiSkip(TessellaHookContext* ctx, std::uint32_t r0, std::uint32_t r1) {
    if (ctx == nullptr) return;
    ctx->skip = true;
    ctx->machine->SetReg(0, r0);
    ctx->machine->SetReg(1, r1);
}

std::uint32_t ApiResolve(const char* library, const char* symbol) {
    if (library == nullptr || symbol == nullptr) return 0;
    std::vector<Loaded> libraries;
    {
        State& state = Global();
        const std::lock_guard lock(state.mutex);
        libraries = state.libraries;
    }
    for (const Loaded& loaded : libraries) {
        if (Basename(loaded.path) != library) continue;
        std::uint32_t value = 0;
        if (FindSymbol(loaded.path, symbol, &value)) return value + loaded.bias;
    }
    return 0;
}

const TessellaPluginApi* Api() {
    static TessellaPluginApi api{};
    static std::once_flag once;
    std::call_once(once, [] {
        api.version = TESSELLA_PLUGIN_API_VERSION;
        api.package_name = Global().package.c_str();
        api.log = &ApiLog;
        api.hook_symbol = &ApiHookSymbol;
        api.hook_address = &ApiHookAddress;
        api.reg = &ApiReg;
        api.set_reg = &ApiSetReg;
        api.read = &ApiRead;
        api.write = &ApiWrite;
        api.has_original = &ApiHasOriginal;
        api.skip = &ApiSkip;
        api.call_guest = &CallGuest;
        api.resolve = &ApiResolve;
    });
    return &api;
}

// Uma instrução ARM pode ser copiada para outro endereço se não lê nem escreve o
// PC e não é desvio. Conservador: qualquer campo de registrador = 15 recusa.
bool Relocatable(std::uint32_t instruction) {
    const std::uint32_t cond = instruction >> 28;
    if (cond == 0xF) return false;                       // incondicionais (BLX imm etc.)
    if (((instruction >> 25) & 7u) == 5u) return false;  // B/BL
    if ((instruction & 0x0FFFFFF0u) == 0x012FFF10u) return false;  // BX
    if ((instruction & 0x0FFFFFF0u) == 0x012FFF30u) return false;  // BLX reg
    const std::uint32_t rn = (instruction >> 16) & 0xF;
    const std::uint32_t rd = (instruction >> 12) & 0xF;
    const std::uint32_t rm = instruction & 0xF;
    const bool block_transfer = ((instruction >> 25) & 7u) == 4u;  // LDM/STM
    if (block_transfer) {
        // PUSH/POP com PC na lista também é desvio.
        return rn != 15 && (instruction & (1u << 15)) == 0;
    }
    return rn != 15 && rd != 15 && rm != 15;
}

}  // namespace

bool FindSymbol(const std::string& path, const std::string& symbol, std::uint32_t* value) {
    std::vector<char> data;
    if (!ReadFile(path, &data) || data.size() < 52 || std::memcmp(data.data(), "\x7f" "ELF\x01", 5) != 0) {
        return false;
    }
    std::uint32_t shoff = 0;
    std::uint16_t shentsize = 0;
    std::uint16_t shnum = 0;
    if (!At(data, 32, &shoff) || !At(data, 46, &shentsize) || !At(data, 48, &shnum) || shentsize < 40) {
        return false;
    }
    for (std::uint16_t i = 0; i < shnum; ++i) {
        const std::size_t sh = shoff + static_cast<std::size_t>(i) * shentsize;
        std::uint32_t type = 0, offset = 0, size = 0, link = 0, entsize = 0;
        if (!At(data, sh + 4, &type) || (type != 2 && type != 11)) continue;  // SYMTAB/DYNSYM
        At(data, sh + 16, &offset);
        At(data, sh + 20, &size);
        At(data, sh + 24, &link);
        At(data, sh + 36, &entsize);
        if (entsize < 16 || link >= shnum) continue;
        const std::size_t strsh = shoff + static_cast<std::size_t>(link) * shentsize;
        std::uint32_t stroff = 0, strsize = 0;
        At(data, strsh + 16, &stroff);
        At(data, strsh + 20, &strsize);
        for (std::uint32_t at = 0; at + 16 <= size; at += entsize) {
            std::uint32_t name = 0, symbol_value = 0;
            std::uint8_t info = 0;
            std::uint16_t shndx = 0;
            if (!At(data, offset + at, &name) || !At(data, offset + at + 4, &symbol_value) ||
                !At(data, offset + at + 12, &info) || !At(data, offset + at + 14, &shndx)) {
                break;
            }
            if ((info & 0xF) != 2 || shndx == 0 || name >= strsize) continue;  // STT_FUNC definida
            const char* text = data.data() + stroff + name;
            const std::size_t limit = std::min<std::size_t>(strsize - name, data.size() - (stroff + name));
            if (strnlen(text, limit) == symbol.size() && symbol.compare(0, symbol.size(), text, symbol.size()) == 0) {
                *value = symbol_value;
                return true;
            }
        }
    }
    return false;
}

void LoadPlugins(const std::vector<std::string>& paths, const std::string& package_name) {
    State& state = Global();
    {
        const std::lock_guard lock(state.mutex);
        state.package = package_name;
    }
    for (const std::string& path : paths) {
        void* handle = ::dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
        std::string status;
        if (handle == nullptr) {
            const char* error = ::dlerror();
            status = std::string("dlopen falhou: ") + (error != nullptr ? error : "?");
        } else if (auto init = reinterpret_cast<TessellaPluginInitFn>(::dlsym(handle, TESSELLA_PLUGIN_INIT_SYMBOL))) {
            {
                const std::lock_guard lock(state.mutex);
                state.current_plugin = Basename(path);
            }
            const int result = init(Api());
            status = result == 0 ? "carregado" : "init devolveu " + std::to_string(result);
        } else {
            status = "sem tessella_plugin_init";
        }
        TESSELLA_LOG_INFO(kTag, "hooks: plugin %s: %s", Basename(path).c_str(), status.c_str());
        const std::lock_guard lock(state.mutex);
        state.plugin_status.push_back(Basename(path) + ": " + status);
    }
}

void SetArena(GuestArena* arena) { Global().arena = arena; }

namespace {
// Retornos pendentes de on_leave desta thread: (hook, LR verdadeiro, SP na entrada).
struct PendingReturn {
    std::uint32_t id;
    std::uint32_t lr;
    std::uint32_t sp;
};
thread_local std::vector<PendingReturn> t_pending;

Hook* HookById(std::uint32_t id) {
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    return id < state.hooks.size() ? state.hooks[id].get() : nullptr;
}
}  // namespace

bool HandleSvc(std::uint32_t svc, A32Machine& machine) {
    if (svc >= kHookSvcBase && svc < kHookSvcBase + kMaxHooks) {
        const std::uint32_t id = svc - kHookSvcBase;
        Hook* hook = HookById(id);
        const std::uint32_t lr = machine.Reg(14);
        machine.SetReg(12, lr);  // destino padrão: volta para quem chamou
        if (hook == nullptr) {
            TESSELLA_LOG_ERROR(kTag, "hooks: SVC de hook desconhecido #%u", id);
            return true;
        }
        hook->calls.fetch_add(1, std::memory_order_relaxed);
        TessellaHookContext ctx{&machine, id};
        if (hook->on_enter != nullptr) hook->on_enter(&ctx, hook->user);
        if (ctx.skip || hook->original == 0) {
            return true;  // substituição: BX R12 volta a quem chamou com r0/r1 do plugin
        }
        if (hook->on_leave != nullptr && hook->leave_stub != 0) {
            const std::uint32_t sp = machine.Reg(13);
            // Entradas com SP abaixo do atual são de quadros abandonados (longjmp,
            // exceção) e nunca vão retornar pelo stub.
            while (!t_pending.empty() && t_pending.back().sp < sp) t_pending.pop_back();
            t_pending.push_back({id, lr, sp});
            machine.SetReg(14, hook->leave_stub);
        }
        machine.SetReg(12, hook->original);
        return true;
    }
    if (svc >= kHookLeaveSvcBase && svc < kHookLeaveSvcBase + kMaxHooks) {
        const std::uint32_t id = svc - kHookLeaveSvcBase;
        const std::uint32_t sp = machine.Reg(13);
        std::uint32_t lr = 0;
        while (!t_pending.empty()) {
            const PendingReturn top = t_pending.back();
            t_pending.pop_back();
            if (top.id == id && top.sp == sp) {
                lr = top.lr;
                break;
            }
        }
        if (lr == 0) {
            TESSELLA_LOG_ERROR(kTag, "hooks: retorno do hook #%u sem LR guardado (sp=0x%08x)", id, sp);
            machine.Stop();
            return true;
        }
        machine.SetReg(12, lr);
        Hook* hook = HookById(id);
        if (hook != nullptr && hook->on_leave != nullptr) {
            TessellaHookContext ctx{&machine, id};
            hook->on_leave(&ctx, hook->user);
        }
        return true;
    }
    return false;
}

void InstallForLibrary(const std::string& host_path, const mods::GuestMemoryAccess& memory,
                       const std::function<std::uint32_t(std::uint32_t)>& allocate) {
    State& state = Global();
    const std::string file = Basename(host_path);
    std::vector<Hook*> mine;
    {
        const std::lock_guard lock(state.mutex);
        for (auto& hook : state.hooks) {
            if (!hook->installed && hook->library == file) mine.push_back(hook.get());
        }
    }
    std::vector<mods::Segment> segments;
    std::uint32_t bias = 0;
    const bool layout = mods::ReadSegments(host_path, &segments) && mods::LoadBias(host_path, segments, &bias);
    if (layout) {
        const std::lock_guard lock(state.mutex);
        state.libraries.push_back({host_path, bias});
    }
    if (mine.empty()) return;
    for (Hook* hook : mine) {
        if (!layout) {
            hook->status = "biblioteca sem layout/base conhecida";
            continue;
        }
        std::uint32_t value = hook->vaddr | (hook->thumb == 1 ? 1u : 0u);
        if (!hook->symbol.empty() && !FindSymbol(host_path, hook->symbol, &value)) {
            hook->status = "símbolo não encontrado em " + file;
            continue;
        }
        const bool thumb = hook->thumb == -1 ? (value & 1u) != 0 : hook->thumb == 1;
        const std::uint32_t address = bias + (value & ~1u);
        const std::uint32_t id = static_cast<std::uint32_t>(
            std::find_if(state.hooks.begin(), state.hooks.end(),
                         [hook](const auto& entry) { return entry.get() == hook; }) -
            state.hooks.begin());
        const std::uint32_t svc = 0xEF000000u | (kHookSvcBase + id);
        constexpr std::uint32_t kBxR12 = 0xE12FFF1Cu;
        std::vector<std::uint8_t> code;
        auto put32 = [&code](std::uint32_t word) {
            for (int i = 0; i < 4; ++i) code.push_back(static_cast<std::uint8_t>(word >> (8 * i)));
        };
        auto put16 = [&code](std::uint16_t half) {
            code.push_back(static_cast<std::uint8_t>(half));
            code.push_back(static_cast<std::uint8_t>(half >> 8));
        };
        if (!thumb) {
            if ((address & 3u) != 0) {
                hook->status = "endereço ARM desalinhado";
                continue;
            }
            std::uint32_t head[2] = {};
            if (memory.read(address, head, sizeof(head)) && Relocatable(head[0]) && Relocatable(head[1])) {
                const std::uint32_t trampoline = allocate(16);
                if (trampoline != 0 && (trampoline & 3u) == 0) {
                    const std::uint32_t words[4] = {head[0], head[1], 0xE51FF004u /* LDR PC,[PC,#-4] */,
                                                    address + 8};
                    if (memory.write(trampoline, words, sizeof(words))) {
                        memory.invalidate(trampoline, sizeof(words));
                        hook->original = trampoline;
                    }
                }
                if (hook->original != 0 && hook->on_leave != nullptr) {
                    const std::uint32_t stub = allocate(8);
                    const std::uint32_t words[2] = {0xEF000000u | (kHookLeaveSvcBase + id), kBxR12};
                    if (stub != 0 && (stub & 3u) == 0 && memory.write(stub, words, sizeof(words))) {
                        memory.invalidate(stub, sizeof(words));
                        hook->leave_stub = stub;
                    }
                }
            }
            put32(svc);
            put32(kBxR12);
        } else {
            // Ponte Thumb -> ARM: BX PC salta para (endereço da instrução + 4)
            // alinhado em 4, já em modo ARM.
            if ((address & 3u) == 0) {
                put16(0x4778);  // BX PC
                put16(0x46C0);  // NOP
            } else {
                put16(0x46C0);  // NOP (alinha o BX PC)
                put16(0x4778);  // BX PC
                put16(0x46C0);  // NOP
            }
            put32(svc);
            put32(kBxR12);
        }
        if (!memory.write(address, code.data(), code.size())) {
            hook->status = "escrita falhou";
            continue;
        }
        memory.invalidate(address, code.size());
        hook->installed = true;
        hook->guest_address = address;
        hook->status = hook->original != 0 ? "instalado (original preservado)" : "instalado (substituição)";
        TESSELLA_LOG_INFO(kTag, "hooks: %s %s em %s @0x%08x (%s, %zu bytes): %s", hook->plugin.c_str(),
                        hook->symbol.empty() ? "<endereço>" : hook->symbol.c_str(), file.c_str(), address,
                        thumb ? "Thumb" : "ARM", code.size(), hook->status.c_str());
    }
}

std::string ReportJson() {
    State& state = Global();
    const std::lock_guard lock(state.mutex);
    auto escape = [](const std::string& text) {
        std::string out;
        for (char c : text) {
            if (c == '"' || c == '\\') out += '\\';
            if (static_cast<unsigned char>(c) >= 0x20) out += c;
        }
        return out;
    };
    std::string out = "{\n  \"schema\": \"tessella-hooks/1\",\n  \"plugins\": [";
    for (std::size_t i = 0; i < state.plugin_status.size(); ++i) {
        out += std::string(i ? ", " : "") + "\"" + escape(state.plugin_status[i]) + "\"";
    }
    out += "],\n  \"hooks\": [";
    for (std::size_t i = 0; i < state.hooks.size(); ++i) {
        const Hook& hook = *state.hooks[i];
        char address[16];
        std::snprintf(address, sizeof(address), "0x%08x", hook.guest_address);
        out += std::string(i ? "," : "") + "\n    {\"plugin\": \"" + escape(hook.plugin) + "\", \"library\": \"" +
               escape(hook.library) + "\", \"symbol\": \"" + escape(hook.symbol) + "\", \"guestAddress\": \"" +
               address + "\", \"original\": " + (hook.original != 0 ? "true" : "false") + ", \"calls\": " +
               std::to_string(hook.calls.load()) + ", \"status\": \"" + escape(hook.status) + "\"}";
    }
    out += "\n  ]\n}\n";
    return out;
}

}  // namespace tessella::engine::hooks
