// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — cheats: busca, edição e congelamento de valores na memória do
// jogo (arena do guest de 32 bits). Só para jogos offline de um jogador: a
// memória é a do processo local, nada sai do aparelho.
//
// Fluxo de busca clássico: Nova busca (valor exato ou "desconhecido") e depois
// refinamentos (igual a, mudou, não mudou, aumentou, diminuiu) até sobrarem
// poucos endereços. Um endereço dentro de uma biblioteca do jogo (dados
// estáticos) é descrito como "lib.so+offset" e vale de uma abertura para a
// outra; um do heap só vale nesta sessão.
#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace tessella {
class GuestArena;
}

namespace tessella::engine::cheats {

enum class Compare : int {
    kEqual = 0,      // igual ao valor dado
    kChanged = 1,    // diferente do valor lido na última passada
    kUnchanged = 2,  // igual ao da última passada
    kIncreased = 3,
    kDecreased = 4,
    kUnknown = 5,    // só na nova busca: guarda todos os endereços
};

void SetArena(GuestArena* arena);

// Nova busca. `width` em bytes (1, 2 ou 4; 8 = float de 4 bytes). Devolve o
// número de candidatos (-1 sem arena). Acima de kMaxCandidates a busca
// guarda uma cópia da memória gravável e só lista endereços depois de refinos.
long long Search(int width, Compare compare, long long value);

// Refina os candidatos atuais. Devolve quantos sobraram.
long long Refine(Compare compare, long long value);

void Reset();

long long Count();

struct Candidate {
    std::uint32_t address;
    long long value;
};
// Os primeiros `max` candidatos com o valor atual.
std::vector<Candidate> Candidates(int max);

// Escreve um valor. false se o endereço não estiver mapeado com escrita.
bool Write(std::uint32_t address, int width, long long value);
bool Read(std::uint32_t address, int width, long long* value);
// Lê uma lista de endereços específicos sob guarda de falta de página.
std::vector<Candidate> ReadAddresses(const std::vector<std::uint32_t>& addresses, int width);

// Congela (reescreve em intervalo leve de 120 ms) ou solta um endereço.
void Freeze(std::uint32_t address, int width, long long value);
void Unfreeze(std::uint32_t address);
void UnfreezeAll();

// "libfoo.so+0x1a2b" para um endereço dentro de uma biblioteca carregada;
// "0x0badf00d" fora delas.
std::string Describe(std::uint32_t address);
// O inverso de Describe; false se a biblioteca não estiver carregada.
bool Resolve(const std::string& text, std::uint32_t* address);

constexpr std::size_t kMaxCandidates = 8u << 20;

}  // namespace tessella::engine::cheats
