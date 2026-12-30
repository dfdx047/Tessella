// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

#pragma once

// Tessella — motor híbrido de execução.
//
// O tessella original traduz o código A32/Thumb sob demanda (Dynarmic JIT): cada
// bloco é traduzido para ARM64 na primeira vez que a CPU guest chega nele. O
// Tessella acrescenta dois modos que traduzem *antes* da execução:
//
//   DYNAMIC_JIT         comportamento original, sem nenhuma tradução antecipada.
//   STATIC_RECOMP_FULL  toda entrada de código descoberta estaticamente nas
//                       bibliotecas do jogo (símbolos, .ARM.exidx e alvos de
//                       desvios diretos, vindos do Game Inspector) mais o perfil
//                       quente das sessões anteriores é traduzida para ARM64 antes
//                       de a thread executar código guest.
//   HYBRID_AUTO         só o perfil quente (blocos que de fato rodaram em sessões
//                       anteriores) é traduzido antes; o resto fica sob demanda.
//
// Em todos os modos, o que a análise estática não alcança — saltos indiretos não
// resolvidos, código gerado em tempo de execução, código auto-modificável, outro
// estado de FPSCR — cai no Dynarmic sob demanda (fallback), sem erro. Código
// reescrito pelo guest é invalidado pelo mecanismo do tessella como antes.
//
// Limite honesto: o código ARM64 gerado não é gravado em disco. O Dynarmic embute
// ponteiros de host (callbacks, estado do Jit, base do fastmem) no código emitido,
// então o cache persistente por jogo/hash guarda a *análise* (entradas estáticas e
// perfil quente, por SHA-256 da biblioteca) e a tradução é refeita a cada sessão,
// antes da execução.

#include <cstddef>
#include <cstdint>
#include <map>
#include <string>
#include <unordered_set>
#include <vector>

namespace Dynarmic::A32 {
class Jit;
}

namespace tessella::engine {

enum class ExecutionMode : int {
    DynamicJit = 0,
    StaticFull = 1,
    HybridAuto = 2,
};

const char* ExecutionModeName(ExecutionMode mode);

// Configuração de uma sessão; chamado pela camada Java antes de o guest rodar.
// `cache_dir` é /sdcard/Tessella/cache/<pacote>; criado se faltar.
void Configure(ExecutionMode mode, const std::string& cache_dir);
ExecutionMode Mode();

// Entradas estáticas de uma biblioteca do jogo, relativas ao espaço de vaddr do
// ELF, com bit 0 = Thumb. Um jogo pode ter duas bibliotecas com o mesmo nome (o
// Unity antigo guarda a real em assets/libs e um stub em lib/), então o tamanho
// do arquivo escolhe qual conjunto vale para a biblioteca que de fato carregou.
void SetStaticEntries(const std::string& file_name, std::uint64_t file_size,
                      std::vector<std::uint32_t> entries);

// O container mapeou e relocou uma biblioteca do jogo. `host_path` é o caminho
// do arquivo no host; a base vem do registro de módulos. Monta o plano absoluto.
void OnLibraryLoaded(const std::string& host_path);

// Chamado pela própria thread dona do Jit base, fora de Run(), a cada fatia de
// execução. Aplica as entradas novas do plano (tradução antecipada) e, de tempos
// em tempos, contribui os blocos desta thread para o perfil quente.
// Guarda (thread_local) o nome atual da thread antes de o container renomeá-la.
void NoteOriginalThreadName();

struct MachineState {
    std::uint64_t slices = 0;
    std::uint64_t precompiled = 0;
    std::uint64_t lazy_seen = 0;
    std::int64_t last_profile_ns = 0;
    std::uint64_t seen_version = ~0ull;
    bool counted = false;
    bool group_resolved = false;
    bool contributed = false;
    bool aux_logged = false;
    bool owns_static = false;
    std::string group;               // papel da thread (nome normalizado)
    std::vector<bool> applied_hot;   // por biblioteca
    std::vector<bool> applied_static;
    std::unordered_set<std::uint32_t> precompiled_addrs;  // blocos pré-compilados (nunca entram no .hot)
};
struct SliceHooks {
    void* callbacks = nullptr;
    // Liga/desliga o modo "tradução antecipada" nos callbacks do Jit: uma leitura
    // de código fora do mapa não é falha do guest enquanto ele está ligado.
    void (*set_precompiling)(void* callbacks, bool on) = nullptr;
    void* arena = nullptr;
    bool (*is_mapped)(void* arena, std::uint32_t address) = nullptr;
};
void OnSlice(Dynarmic::A32::Jit& jit, MachineState& state, const SliceHooks& hooks);

/** Normaliza um nome de thread trocando dígitos consecutivos por '#'. */
std::string NormalizeThreadRole(const char* name);

/** True se o papel da thread é auxiliar/áudio e não deve sofrer stall de pré-compilação. */
bool IsAuxiliaryThreadName(const std::string& normalized_name);

/** True somente para blocos traduzidos sob demanda pelo JIT (fora de `precompiled`). */
bool ShouldRecordHotBlock(std::uint32_t encoded_block,
                          const std::unordered_set<std::uint32_t>& precompiled);

/** Perfil quente segregado por papel/nome de thread (mesmo formato `.hot` v2 em disco). */
struct ThreadHotProfile {
    std::map<std::string, std::unordered_set<std::uint32_t>> groups;
};

/** Registra blocos quentes apenas no papel da thread (0 blocos para threads de áudio/auxiliares). */
std::size_t RecordThreadHotBlocks(ThreadHotProfile& profile, const std::string& raw_thread_name,
                                  const std::vector<std::uint32_t>& blocks,
                                  const std::unordered_set<std::uint32_t>& precompiled);

/** Seleciona apenas os blocos quentes pertencentes ao papel da thread (0 para áudio/auxiliares). */
std::vector<std::uint32_t> SelectHotBlocksForThread(const ThreadHotProfile& profile,
                                                    const std::string& raw_thread_name);

/** Serializa/lê um perfil `.hot` v2 segregado por papel de thread. */
bool SaveThreadHotProfileFile(const std::string& path, const ThreadHotProfile& profile);
bool LoadThreadHotProfileFile(const std::string& path, ThreadHotProfile* profile);

// Grava perfil quente e estatísticas (recomp_stats.json) no cache do jogo.
void Flush();

// Estatísticas atuais em JSON (para o app exibir).
std::string StatsJson();

}  // namespace tessella::engine
