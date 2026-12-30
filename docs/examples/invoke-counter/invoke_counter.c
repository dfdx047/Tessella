// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

/*
 * Plugin de exemplo do Tessella: intercepta mono_runtime_invoke (libmono.so de
 * jogos Unity antigos) sem mudar o comportamento. Conta entradas (on_enter) e
 * retornos (on_leave); a função original roda normalmente entre os dois.
 * É a chamada que o Unity usa para rodar os métodos dos scripts C#, então o
 * contador mostra o hook ativo no caminho quente do jogo.
 */
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>

#include "tessella/tessella_plugin.h"

static const TessellaPluginApi* g_api;
static atomic_ullong g_enters;
static atomic_ullong g_leaves;

static void on_enter(TessellaHookContext* ctx, void* user) {
    (void)ctx;
    (void)user;
    /* mono_runtime_invoke(method, obj, params, exc): argumentos em r0-r3, se
     * quiser inspecionar: g_api->reg(ctx, 0) ... */
    const unsigned long long calls = atomic_fetch_add(&g_enters, 1) + 1;
    if (calls == 1 || calls % 2000 == 0) {
        char line[160];
        snprintf(line, sizeof line,
                 "invoke-counter: mono_runtime_invoke %llu entradas / %llu retornos (original=%d)",
                 calls, (unsigned long long)atomic_load(&g_leaves), g_api->has_original(ctx));
        g_api->log(line);
    }
}

static void on_leave(TessellaHookContext* ctx, void* user) {
    (void)ctx;
    (void)user;
    atomic_fetch_add(&g_leaves, 1);
}

__attribute__((visibility("default"))) int tessella_plugin_init(const TessellaPluginApi* api) {
    if (api == NULL || api->version < 1) return -1;
    g_api = api;
    char line[160];
    snprintf(line, sizeof line, "invoke-counter: iniciado para %s", api->package_name);
    api->log(line);
    return api->hook_symbol("libmono.so", "mono_runtime_invoke", on_enter, on_leave, NULL) >= 0 ? 0 : -2;
}
