// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

/*
 * Tessella — API de plugins nativos (hooks de função).
 *
 * Um plugin é uma biblioteca compartilhada ARM64 (arm64-v8a) colocada em
 * /sdcard/Tessella/mods/<pacote>/<mod>/plugins/<nome>.so. O Tessella copia o
 * arquivo para a área privada do app, faz dlopen no processo do jogo e chama
 * tessella_plugin_init() antes de o jogo carregar as próprias bibliotecas.
 *
 * Um hook intercepta uma função do código ARM 32-bit do jogo. Na entrada, o
 * callback on_enter roda no host (ARM64) com os registradores do guest (r0-r3 =
 * primeiros argumentos) e pode:
 *   - alterar argumentos (set_reg) e deixar a função original rodar; ou
 *   - chamar skip() para não rodar a original e devolver um valor.
 * Se registrado, on_leave roda quando a original retorna, com o retorno em r0/r1
 * (que pode ser trocado com set_reg).
 *
 * A original só pode rodar quando as duas primeiras instruções dela (modo ARM)
 * não dependem do PC; caso contrário (e sempre em Thumb) o hook é de
 * substituição: has_original() devolve 0 e a função retorna o r0 deixado pelo
 * callback. Nenhuma execução aninhada é usada para isso, então exceções do Mono,
 * longjmp e sinais atravessam o hook normalmente.
 *
 * Licença: Apache-2.0 (como o resto do Tessella).
 */
#ifndef TESSELLA_PLUGIN_H
#define TESSELLA_PLUGIN_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define TESSELLA_PLUGIN_API_VERSION 1u

typedef struct TessellaHookContext TessellaHookContext;

/* Chamados na thread do guest que chamou a função. */
typedef void (*TessellaHookFn)(TessellaHookContext* ctx, void* user);

typedef struct TessellaPluginApi {
    uint32_t version;          /* TESSELLA_PLUGIN_API_VERSION */
    const char* package_name;  /* pacote do jogo em execução */

    /* Escreve no logcat (tag "Tessella") com o prefixo do plugin. */
    void (*log)(const char* message);

    /* Registra um hook por símbolo (.dynsym ou .symtab) de uma biblioteca do jogo,
     * identificada pelo nome do arquivo (ex.: "libmono.so"). O hook é instalado
     * quando a biblioteca for carregada. on_leave pode ser NULL. Retorna um
     * id >= 0, ou < 0 em erro. */
    int (*hook_symbol)(const char* library, const char* symbol, TessellaHookFn on_enter,
                       TessellaHookFn on_leave, void* user);

    /* Igual, por endereço virtual ELF (base 0). thumb: 1 = Thumb, 0 = ARM. */
    int (*hook_address)(const char* library, uint32_t vaddr, int thumb, TessellaHookFn on_enter,
                        TessellaHookFn on_leave, void* user);

    /* Registradores do guest: 0..12, 13 = SP, 14 = LR. */
    uint32_t (*reg)(TessellaHookContext* ctx, int index);
    void (*set_reg)(TessellaHookContext* ctx, int index, uint32_t value);

    /* Memória do guest (endereços de 32 bits). Retornam 1 em sucesso, 0 se a faixa
     * não está mapeada. */
    int (*read)(TessellaHookContext* ctx, uint32_t address, void* out, size_t length);
    int (*write)(TessellaHookContext* ctx, uint32_t address, const void* data, size_t length);

    /* 1 se a função original roda depois do on_enter (preservada na instalação). */
    int (*has_original)(TessellaHookContext* ctx);

    /* Em on_enter: não roda a original; a função devolve r0 (e r1). */
    void (*skip)(TessellaHookContext* ctx, uint32_t r0, uint32_t r1);

    /* Chama outra função do guest (bit 0 do endereço = Thumb) numa execução
     * aninhada; devolve r0. Evite chamar código que lança exceções do Mono ou
     * faz longjmp para fora da chamada. */
    uint32_t (*call_guest)(TessellaHookContext* ctx, uint32_t address, const uint32_t* args,
                           int count);

    /* Endereço no guest (bit 0 = Thumb) de um símbolo de uma biblioteca já
     * carregada, ou 0. */
    uint32_t (*resolve)(const char* library, const char* symbol);
} TessellaPluginApi;

/* Exportada pelo plugin. Retorna 0 em sucesso. */
typedef int (*TessellaPluginInitFn)(const TessellaPluginApi* api);
#define TESSELLA_PLUGIN_INIT_SYMBOL "tessella_plugin_init"

#ifdef __cplusplus
}
#endif

#endif /* TESSELLA_PLUGIN_H */
