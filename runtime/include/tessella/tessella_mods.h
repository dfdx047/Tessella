// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

#pragma once

// Tessella — camada de modding do lado nativo.
//
// * Overlay de arquivos (VFS): caminhos de host que o guest abre (OBB, dados em
//   /sdcard/Tessella/android/...) podem ser trocados por um arquivo de mod. A
//   tabela é montada pelo app (ordem de carga já resolvida) e consultada em
//   GuestKernel::MapPath, então open/stat/opendir enxergam o mesmo arquivo.
//   Assets do APK são sobrepostos do lado Java (AssetManager), não aqui.
// * Patches binários: bytes trocados numa biblioteca do jogo logo depois de o
//   linker guest mapeá-la e relocá-la, antes do JNI_OnLoad. O endereço pode ser
//   um vaddr do ELF ou um offset de arquivo (IPS); `find`, se presente, é
//   conferido antes da escrita e o patch é recusado se não bater.

#include <cstdint>
#include <functional>
#include <string>
#include <utility>
#include <vector>

namespace tessella::engine::mods {

void SetFileOverlay(std::vector<std::pair<std::string, std::string>> mapping);

// Caminho de host efetivo: o do mod, se houver sobreposição; senão o próprio.
std::string Redirect(const std::string& host_path);

struct Patch {
    std::string mod;
    std::string library;  // nome do arquivo .so
    bool file_offset = false;
    std::uint32_t address = 0;
    std::vector<std::uint8_t> find;
    std::vector<std::uint8_t> replace;
};

void SetPatches(std::vector<Patch> patches);

struct GuestMemoryAccess {
    std::function<bool(std::uint32_t address, void* out, std::size_t length)> read;
    std::function<bool(std::uint32_t address, const void* data, std::size_t length)> write;
    std::function<void(std::uint32_t address, std::size_t length)> invalidate;
};

// Aplica os patches da biblioteca recém-carregada (`host_path`).
void ApplyPatches(const std::string& host_path, const GuestMemoryAccess& memory);

// Relatório (JSON) do que foi aplicado/recusado nesta sessão.
std::string ReportJson();

// Utilitário compartilhado: segmentos PT_LOAD de um ELF32 no host.
struct Segment {
    std::uint32_t offset;
    std::uint32_t filesz;
    std::uint32_t vaddr;
    std::uint32_t memsz;
    std::uint32_t flags;
};
bool ReadSegments(const std::string& path, std::vector<Segment>* segments);

// Base de carga (load bias) de uma biblioteca já mapeada pelo linker guest.
bool LoadBias(const std::string& host_path, const std::vector<Segment>& segments,
              std::uint32_t* bias);

}  // namespace tessella::engine::mods
