<p align="center">
  <img src="docs/assets/tessella-banner.png" alt="Tessella — Container e Recompilador de Jogos Android ARMv7 para ARM64" width="100%" />
</p>

<div align="center">

[![Baixar APK](https://img.shields.io/badge/Baixar_APK-GitHub_Releases-00B4D8?style=for-the-badge&logo=android&logoColor=white)](https://github.com/dfdx047/Tessella/releases)
[![Versão](https://img.shields.io/github/v/release/dfdx047/Tessella?include_prereleases&style=for-the-badge&label=Vers%C3%A3o&color=0096C7)](https://github.com/dfdx047/Tessella/releases)
[![Downloads](https://img.shields.io/github/downloads/dfdx047/Tessella/total?style=for-the-badge&label=Downloads&color=0077B6)](https://github.com/dfdx047/Tessella/releases)
[![Android](https://img.shields.io/badge/Android-10--17%20(API%2029--37)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requisitos)
[![Arquitetura](https://img.shields.io/badge/Arch-ARM64%20Host%20%7C%20ARMv7%20Guest-1B263B?style=for-the-badge)](#arquitetura-e-recursos-tecnicos)
[![Licença](https://img.shields.io/badge/Licen%C3%A7a-Apache%202.0-2B5B84?style=for-the-badge)](LICENSE)

[![YouTube](https://img.shields.io/badge/YouTube-@DFDX47-FF0000?style=for-the-badge&logo=youtube&logoColor=white)](https://www.youtube.com/@DFDX47)
[![Discord](https://img.shields.io/badge/Discord-Comunidade-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/nXSANX9V6k)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Apoiar_Projeto-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/dfdx047)
[![GitHub](https://img.shields.io/badge/GitHub-dfdx047-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/dfdx047)

[English](README.md) | **Português (Brasil)** | [Español](README.es.md)

</div>

---

## Visão Geral

O **Tessella** é um container open-source e recompilador binário de jogos Android **ARMv7 (32-bit)** projetado para dispositivos **ARM64** modernos (Android 10 ao Android 17, API 29–37).

Processadores modernos exclusivamente 64-bit (como Snapdragon 8 Gen 3, Snapdragon 8 Elite, Dimensity 9300/9400 e Tensor G3/G4/G5) e as políticas do Android 14–17 removeram a execução nativa de aplicativos 32-bit e bloqueiam a instalação de APKs clássicos. O Tessella preserva jogos `armeabi-v7a` e `armeabi` sem modificação e sem root, combinando:

- Tradução binária **A32/Thumb para ARM64** dinâmica e antecipada baseada em um núcleo **Dynarmic** estendido.
- Userland **bionic real do Android 7.0 (API 24)** embutido (`linker`, `libc`, `libm`, `libdl`, `libstdc++`, `libc++`, `libz`).
- Camada **HLE (High-Level Emulation) em C++20** para JNI, EGL, OpenGL ES 1.1/2.0/3.x, OpenSL ES, AAssetManager, AInputQueue e sensores.
- Host isolado em **Kotlin + Jetpack Compose** com reescrita dinâmica de DEX, instalador universal de pacotes, mapeamento de controles e toque, sistema de mods não destrutivo, cheats de memória em tempo real e alinhamento ELF de 16 KB.

---

## Capturas de Tela

| Biblioteca (Liquid Glass) | Página do Jogo (JIT / Híbrido / AOT Estático) |
| :---: | :---: |
| ![Biblioteca do Tessella](docs/screenshots/library.jpg) | ![Página do Jogo do Tessella](docs/screenshots/game-page.jpg) |

| Configurações e Comunidade | Editor de Controles em Jogo (TouchComposer) |
| :---: | :---: |
| ![Sobre no Tessella](docs/screenshots/settings-about.jpg) | ![Editor de Controles do Tessella](docs/screenshots/controls-editor.jpg) |

---

## Arquitetura e Recursos Técnicos

Documentação técnica aprofundada disponível em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) e [docs/MODDING_GUIDE.md](docs/MODDING_GUIDE.md).

### 1. Motor Triplo de Tradução (JIT / Híbrido Automático / AOT Estático)

Configurável globalmente ou por jogo através de `ExecutionMode`:

| Modo | Comportamento |
| :--- | :--- |
| **JIT Dinâmico** (`DYNAMIC_JIT`) | Traduz blocos ARMv7/Thumb na primeira execução dentro de uma `GuestArena` linear de 4 GiB. Máxima compatibilidade imediata. |
| **Híbrido Automático** (`HYBRID_AUTO`) | Registra perfis de blocos quentes por papel de thread (formato `TSHP` v2 em `/sdcard/Tessella/cache/<pacote>/aot/`) e pré-traduz caminhos quentes nas sessões seguintes. |
| **Recompilação Estática** (`STATIC_RECOMP_FULL`) | Utiliza o **Game Inspector** integrado (`tessella_map.json` + `static_index.bin`) para indexar `.dynsym`/`.symtab`, `.ARM.exidx`, alvos de desvio e init arrays, pré-traduzindo o código antes do jogo via `third_party/patches/dynarmic-tessella-aot.patch` com fallback automático para o JIT. |

### 2. HLE Nativo em C++20 e Melhorias Gráficas

- **Shims de Plataforma**: Embute trampolins ARMv7 (`libEGL`, `libGLESv1_CM`, `libGLESv2`, `libGLESv3`, `libandroid`, `libjnigraphics`, `liblog`, `libOpenSLES`, `libmediandk`, `libcamera2ndk`, `libvulkan`, `libart`, `libdvm`, `libtsec_wrapper`) redirecionados para manipuladores HLE em C++20 no host.
- **Pós-Processamento e Aprimoramentos Gráficos**: Multiplicador de resolução por jogo, filtragem anisotrópica (AF), anti-aliasing SMAA, nitidez FidelityFX CAS, controle de filtragem de texturas, MSAA, limite de FPS e desbloqueio de taxa de quadros (Unlock FPS).
- **Compatibilidade Moderna (Android 10–17 / API 29–37)**:
  - Todas as bibliotecas nativas `.so` compiladas e linkadas com `-Wl,-z,max-page-size=16384` para conformidade total com páginas de 16 KB no Android 15–17.
  - Chamada direta de syscall `SYS_memfd_create` para compatibilidade com cabeçalhos Bionic da API 29.
  - Caminhos protegidos contra restrições de Hidden APIs do Android 10 ao Android 17.
  - Binário auxiliar dedicado `libtessella_exec.so` para execução de subprocessos ELF32.

### 3. Isolamento de Container, Reescritor DEX Dinâmico e Compatibilidade Offline

- **Isolamento por Processo**: Cada jogo executa em um processo `:guest` dedicado com `ClassLoader`, `Resources`, `AssetManager` e pastas isoladas mapeadas em `/sdcard/Tessella/android/data/<pacote>/` e `/sdcard/Tessella/android/obb/<pacote>/`.
- **Reescritor DEX Dinâmico**: Usa `smali/dexlib2` para reescrever referências a APIs legadas do framework Android, Apache HTTP, chamadas antigas de `PackageManager` / `Settings` e construtores restritos, preservando intactos os recursos (`resources.arsc`) de split APKs.
- **Camada de Compatibilidade Offline**: Intercepta e trata verificações antigas de licença, serviços legados do Google Play / faturamento e APIs descontinuadas para manter títulos single-player clássicos funcionais offline.

### 4. Instalador Universal de Pacotes

Importe jogos diretamente pela Biblioteca sem root e sem extração manual:

- Suporte nativo a **`.apk`**, **`.xapk`**, **`.apks`**, **`.apkm`** e **`.zip`**.
- Identifica split APKs, resolve bibliotecas `armeabi-v7a` / `armeabi`, extrai automaticamente arquivos de expansão OBB e pacotes de dados e mantém os arquivos originais intocados.

### 5. Controles, TouchComposer, Menu Rápido e Cheats ao Vivo

- **Motor de Gamepad Físico**: Remapeamento de botões por jogo, zona morta, curva de resposta e inversão de eixos.
- **TouchComposer (Gamepad para Toque e Overlay)**: Converte entradas de controle físico em gestos multitoque sintéticos (toque, segurar, deslizar, analógico virtual, arrastar câmera) em coordenadas do guest, convivendo com toques reais na tela. Inclui editor visual de arrastar e soltar sobre o jogo em execução.
- **Menu Rápido em Jogo** (`SELECT + L1`): Acesso instantâneo a limite de FPS, Unlock FPS, monitor de hardware (HUD horizontal/vertical), Editor de Controles e **Memória / Cheats**.
- **Scanner e Congelamento de Memória**: Busca, refinamento, edição e congelamento de endereços em tempo real com suporte a `INT8`, `INT16`, `INT32`, `INT64` e `FLOAT`.

### 6. Mods Não Destrutivos, Plugins e Atualizador Integrado

- **Carregador de Mods** (`/sdcard/Tessella/mods/<pacote>/<mod>/mod.json`):
  - Patches binários em memória (`fileOffset` ou `vaddr` ELF com verificação opcional de bytes originais) e patches **IPS** clássicos aplicados após a relocação ELF e antes de `JNI_OnLoad`, com invalidação automática do cache JIT.
  - Overlays de assets e arquivos (`assets/`, `files/obb/`, `files/data/`) com controle de ordem de carga e relatório de sessão (`mods_report.json`).
  - **Hooks por Plugins Nativos ARM64** (`tessella_plugin.h`): Interceptação de funções ARMv7 do guest via trampolins `SVC` sem execução aninhada.
- **Atualizador Automático Integrado**: Consulta releases do GitHub (incluindo pré-releases), exibe o changelog no idioma ativo (EN / PT-BR / ES), baixa com barra de progresso, valida o hash SHA-256 e aciona o instalador do sistema.

### 7. Interface Moderna

- Desenvolvida em **Kotlin**, **Jetpack Compose** e **Material 3**.
- Três estilos visuais configuráveis (**Liquid Glass**, **Frosted Glass** e **Synthwave**) com desfoque real por GPU, 10 papéis de parede geométricos (5 animados e 5 estáticos), layouts retrato e paisagem, navegação completa por D-pad / gamepad, assistente de primeira execução e tradução integral para **Português (Brasil)**, **English** e **Español**.

---

## Requisitos

- **Sistema**: Android 10 (API 29) ao Android 17 (API 37).
- **CPU**: `arm64-v8a` (dispositivo ARM 64-bit).
- **GPU**: EGL + OpenGL ES 2.0+ (GLES 3.x recomendado para pós-processamento).
- **Armazenamento**: Acesso a todos os arquivos (`MANAGE_EXTERNAL_STORAGE` no Android 11+) ou permissão de armazenamento externo (Android 10) para `/sdcard/Tessella/`.
- **Root**: Não necessário.

---

## Estrutura de Pastas

```text
/sdcard/Tessella/
├── <pacote>-<versao>.apk         Pacotes de jogos importados
├── android/data/<pacote>/        /sdcard/Android/data isolado de cada jogo
├── android/obb/<pacote>/         Arquivos de expansão (.obb)
├── mods/<pacote>/<mod>/          Mods (mod.json, assets/, files/, patches/, plugins/)
├── controls/<pacote>.json        Perfis de controle físico e TouchComposer por jogo
├── cache/<pacote>/               tessella_map.json, perfis AOT (.hot) e relatórios
└── logs/                         Logs do container e runtime
```

---

## Compilar a partir do Código-Fonte

### Pré-requisitos

- **JDK 17+**
- **Android SDK** (compileSdk 37, build-tools 36.0.0+)
- **Android NDK `29.0.14206865`**
- **CMake `3.30.3`** e **Python 3.8+**
- Submódulos Git inicializados (`third_party/dynarmic`, `third_party/boost`, `third_party/tracy`)

### Passos de Compilação

```bash
# 1. Clonar o repositório com submódulos
git clone --recursive https://github.com/dfdx047/Tessella.git
cd Tessella

# 2. Baixar o sysroot bionic oficial do Android 7.0 (API 24) armeabi-v7a (uma única vez)
bash runtime/sysroot/tools/fetch-sysroot.sh

# 3. Executar testes unitários e Android Lint
./gradlew :app:testDebugUnitTest :app:lintDebug

# 4. Compilar APK Debug (dev.dfd.tessella.debug)
./gradlew :app:assembleDebug

# 5. Compilar APK Release (R8 ativado; requer configuração de assinatura)
./gradlew :app:assembleRelease -PtessellaWerror=true
```

> **Nota:** O patch de pré-tradução AOT (`third_party/patches/dynarmic-tessella-aot.patch`) é aplicado de forma idempotente pelo CMake durante a configuração nativa.

### Configuração de Assinatura Release

Nunca versione arquivos `.jks`, `.keystore` ou credenciais no Git. O arquivo `app/build.gradle.kts` busca a assinatura na seguinte ordem:

1. Variáveis de ambiente (CI): `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
2. Arquivo local fora do repositório: `~/.android/tessella-keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

---

## Comunidade e Apoio

Criado e mantido por **DFD (`dfdx047`)**.

- **YouTube**: [youtube.com/@DFDX47](https://www.youtube.com/@DFDX47) — Demonstrações, testes de desempenho e novidades do desenvolvimento
- **Discord**: [discord.gg/nXSANX9V6k](https://discord.gg/nXSANX9V6k) — Comunidade, relatórios de compatibilidade e suporte
- **Ko-fi**: [ko-fi.com/dfdx047](https://ko-fi.com/dfdx047) — Apoie a continuidade do desenvolvimento open-source
- **GitHub**: [github.com/dfdx047](https://github.com/dfdx047) — Código-fonte, rastreador de issues e releases oficiais

---

## Como dar crédito

Se você fizer fork, redistribuir ou reutilizar código do Tessella, mantenha os arquivos [LICENSE](LICENSE) e [NOTICE](NOTICE) intactos e dê crédito a:

- **DFD (dfdx047)** — [https://github.com/dfdx047/Tessella](https://github.com/dfdx047/Tessella)

Preserve também os avisos originais de copyright e atribuição do **Armbat** (dima-xd), **Dynarmic** (merryhime) e de todos os componentes de terceiros listados em [NOTICE](NOTICE).

---

## Licença e Créditos

O Tessella é distribuído sob a **Licença Apache, Versão 2.0**. Consulte [LICENSE](LICENSE) e [NOTICE](NOTICE) para termos legais completos e atribuições de terceiros.

- **Dynarmic** (0BSD) — Recompilador dinâmico ARM32/ARM64 por merryhime, estendido com o patch de pré-tradução AOT do Tessella.
- **Armbat** (Apache-2.0) — Base conceitual upstream creditada integralmente em [NOTICE](NOTICE).
- **Android Open Source Project (AOSP)** (Apache-2.0) — Binários do sysroot bionic ARMv7 do Android 7.0 (API 24).
- **smali / dexlib2** (BSD-3-Clause) — Análise e reescrita de bytecode DEX em tempo de execução.
- **Jetpack Compose, AndroidX, Guava, {fmt}, mcl, oaknut, robin-map, Boost** — Bibliotecas centrais do host e do runtime nativo.
