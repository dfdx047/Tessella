// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella: hooks de função por plugins nativos ARM64 (API pública em
// include/tessella/tessella_plugin.h).
#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

#include "tessella/tessella_mods.h"

namespace tessella {
class A32Machine;
class GuestArena;
}

namespace tessella::engine::hooks {

// Faixa de números de SVC reservada aos hooks (ARM SVC #imm24). Fora das faixas
// do HLE (1..N), JNI (0x8000..0x9fff), despacho por nome (0xfffe) e halt.
constexpr std::uint32_t kHookSvcBase = 0x00A00000u;
constexpr std::uint32_t kMaxHooks = 4096;
constexpr std::uint32_t kHookLeaveSvcBase = 0x00A10000u;

// Carrega plugins (caminhos privados já copiados pelo app) e chama o init de cada um.
void LoadPlugins(const std::vector<std::string>& paths, const std::string& package_name);

// Memória do guest usada pela API read/write dos plugins.
void SetArena(GuestArena* arena);

// Tratador de SVC instalado em toda máquina A32 (as threads copiam os tratadores
// da máquina principal, por isso ele entra antes de qualquer thread nascer).
bool HandleSvc(std::uint32_t svc, A32Machine& machine);

// Instala os hooks pendentes que apontam para a biblioteca recém-carregada.
// `allocate` devolve memória do guest para trampolins (0 em falha).
void InstallForLibrary(const std::string& host_path, const mods::GuestMemoryAccess& memory,
                       const std::function<std::uint32_t(std::uint32_t)>& allocate);

// Relatório (esquema tessella-hooks/1) para mods_report.
std::string ReportJson();

// Endereço de um símbolo ELF32 (.dynsym/.symtab) relativo ao arquivo, com o bit
// Thumb no bit 0; false se não achar. Exposto para testes.
bool FindSymbol(const std::string& path, const std::string& symbol, std::uint32_t* value);

}  // namespace tessella::engine::hooks
