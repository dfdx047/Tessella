<p align="center">
  <img src="docs/assets/tessella-banner.png" alt="Tessella — ARMv7 to ARM64 Android Game Container & Recompiler" width="100%" />
</p>

<div align="center">

[![Download APK](https://img.shields.io/badge/Download_APK-GitHub_Releases-00B4D8?style=for-the-badge&logo=android&logoColor=white)](https://github.com/dfdx047/Tessella/releases)
[![Version](https://img.shields.io/github/v/release/dfdx047/Tessella?include_prereleases&style=for-the-badge&label=Version&color=0096C7)](https://github.com/dfdx047/Tessella/releases)
[![Total Downloads](https://img.shields.io/github/downloads/dfdx047/Tessella/total?style=for-the-badge&label=Downloads&color=0077B6)](https://github.com/dfdx047/Tessella/releases)
[![Android](https://img.shields.io/badge/Android-10--17%20(API%2029--37)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requirements)
[![Architecture](https://img.shields.io/badge/Arch-ARM64%20Host%20%7C%20ARMv7%20Guest-1B263B?style=for-the-badge)](#architecture-and-core-features)
[![License](https://img.shields.io/badge/License-Apache%202.0-2B5B84?style=for-the-badge)](LICENSE)

[![YouTube](https://img.shields.io/badge/YouTube-@DFDX47-FF0000?style=for-the-badge&logo=youtube&logoColor=white)](https://www.youtube.com/@DFDX47)
[![Discord](https://img.shields.io/badge/Discord-Community-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/nXSANX9V6k)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Support_Project-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/dfdx047)
[![GitHub](https://img.shields.io/badge/GitHub-dfdx047-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/dfdx047)

**English** | [Português (Brasil)](README.pt-BR.md) | [Español](README.es.md)

</div>

---

## Overview

**Tessella** is an open-source ARMv7 (32-bit) Android game container and binary recompiler built for modern ARM64 Android devices (Android 10 through Android 17, API 29–37).

Modern 64-bit-only SoCs (such as Snapdragon 8 Gen 3, Snapdragon 8 Elite, Dimensity 9300/9400, and Tensor G3/G4/G5) and Android 14–17 runtime policies drop native 32-bit execution and reject legacy APKs. Tessella preserves unmodified `armeabi-v7a` and `armeabi` Android games without root by combining:

- Dynamic and ahead-of-time **A32/Thumb to ARM64** binary translation powered by a patched **Dynarmic** core.
- A real embedded **Android 7.0 (API 24) bionic userland** (`linker`, `libc`, `libm`, `libdl`, `libstdc++`, `libc++`, `libz`).
- A **C++20 High-Level Emulation (HLE)** layer for JNI, EGL, OpenGL ES 1.1/2.0/3.x, OpenSL ES, AAssetManager, AInputQueue, and sensors.
- An isolated **Kotlin + Jetpack Compose** runtime host with dynamic DEX rewriting, universal package import, controller/touch mapping, non-destructive modding, live memory cheats, and 16 KB ELF page alignment.

---

## Screenshots

| Library (Liquid Glass) | Game Page (JIT / Hybrid / Static AOT) |
| :---: | :---: |
| ![Tessella Library](docs/screenshots/library.jpg) | ![Tessella Game Page](docs/screenshots/game-page.jpg) |

| Settings & Community Links | In-Game Controls Editor (TouchComposer) |
| :---: | :---: |
| ![Tessella Settings About](docs/screenshots/settings-about.jpg) | ![Tessella Controls Editor](docs/screenshots/controls-editor.jpg) |

---

## Architecture and Core Features

Detailed technical documentation is available in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/MODDING_GUIDE.md](docs/MODDING_GUIDE.md).

### 1. Triple Translation Engine (JIT / Hybrid Auto / Static AOT)

Configurable globally or per game via `ExecutionMode`:

| Mode | Behavior |
| :--- | :--- |
| **Dynamic JIT** (`DYNAMIC_JIT`) | Translates ARMv7/Thumb basic blocks on first execution inside a 4 GiB flat `GuestArena`. Maximum out-of-the-box compatibility. |
| **Hybrid Auto** (`HYBRID_AUTO`) | Records per-thread-role hot block profiles (`TSHP` v2 format under `/sdcard/Tessella/cache/<pkg>/aot/`) and pre-translates hot paths ahead of time in subsequent sessions. |
| **Static Recompilation** (`STATIC_RECOMP_FULL`) | Uses the built-in **Game Inspector** (`tessella_map.json` + `static_index.bin`) to index `.dynsym`/`.symtab`, `.ARM.exidx`, branch targets, and init arrays, pre-translating code before gameplay via `third_party/patches/dynarmic-tessella-aot.patch` with automatic JIT fallback for dynamic code. |

### 2. Native C++20 HLE and Graphics Enhancements

- **Platform Shims**: Embeds ARMv7 stub trampolines (`libEGL`, `libGLESv1_CM`, `libGLESv2`, `libGLESv3`, `libandroid`, `libjnigraphics`, `liblog`, `libOpenSLES`, `libmediandk`, `libcamera2ndk`, `libvulkan`, `libart`, `libdvm`, `libtsec_wrapper`) that trap cleanly into host C++20 HLE handlers.
- **Graphics Post-Processing and Overrides**: Per-game resolution scaling, anisotropic filtering (AF), SMAA anti-aliasing, FidelityFX CAS sharpening, texture filtering overrides, MSAA, FPS cap, and Unlock FPS toggle.
- **Modern Android Hardening (API 29–37)**:
  - All native `.so` binaries linked with `-Wl,-z,max-page-size=16384` for strict 16 KB kernel page compliance on Android 15–17.
  - Direct `SYS_memfd_create` syscall handling for Android 10 (API 29) Bionic headers.
  - Guarded hidden-API and platform reflection paths across Android 10 through Android 17.
  - Dedicated `libtessella_exec.so` helper for guest ELF32 subprocess execution.

### 3. Container Isolation, Dynamic DEX Rewriter, and Offline Compatibility

- **Process Isolation**: Each game runs inside a dedicated `:guest` process with its own `ClassLoader`, `Resources`, `AssetManager`, and sandboxed storage paths mapped under `/sdcard/Tessella/android/data/<pkg>/` and `/sdcard/Tessella/android/obb/<pkg>/`.
- **Dynamic DEX Rewriter**: Uses `smali/dexlib2` on import/prepare to rewrite deprecated Android framework references, legacy Apache HTTP calls, `PackageManager` / `Settings` queries, and restricted constructors while preserving split APK resources (`resources.arsc`) intact.
- **Offline Compatibility Layer**: Shims legacy license checks, Play Services / Google Play Games / billing hooks, and deprecated platform APIs so classic single-player titles remain playable offline.

### 4. Universal Package Installer

Import games directly from the Library without root or manual extraction:

- Supports standard **`.apk`** as well as bundled formats: **`.xapk`**, **`.apks`**, **`.apkm`**, and **`.zip`**.
- Automatically detects split APKs, resolves `armeabi-v7a` / `armeabi` libraries, extracts embedded OBB expansion files and data packs, and preserves original game packages untouched.

### 5. Controls, TouchComposer, Quick Menu, and Live Cheats

- **Physical Gamepad Engine**: Per-game button remapping, analog deadzone, response curve, and axis inversion.
- **TouchComposer (Gamepad-to-Touch & On-Screen Overlay)**: Maps controller inputs to synthetic multitouch gestures (tap, hold, swipe, virtual stick, camera drag) in guest coordinates, coexisting seamlessly with real fingers. Includes a live drag-and-drop overlay editor over the running game.
- **In-Game Quick Menu** (`SELECT + L1`): Instant access to FPS cap, Unlock FPS, hardware performance monitor (horizontal/vertical HUD), Controls Editor, and **Memory / Cheats**.
- **Live Memory Scanner & Freezer**: Real-time guest memory search, refinement, edit, and value freeze supporting `INT8`, `INT16`, `INT32`, `INT64`, and `FLOAT`.

### 6. Non-Destructive Modding, Plugins, and Auto-Updater

- **Mod Loader** (`/sdcard/Tessella/mods/<pkg>/<mod>/mod.json`):
  - In-memory binary patches (`fileOffset` or ELF `vaddr` with optional byte-match verification) and classic **IPS** patches applied after ELF relocation and before `JNI_OnLoad`, with automatic JIT cache invalidation.
  - Asset and file overlays (`assets/`, `files/obb/`, `files/data/`) with load-order control and per-session validation reports (`mods_report.json`).
  - **ARM64 Native Plugin Hooks** (`tessella_plugin.h`): Intercepts guest ARMv7 functions via `SVC` trampolines without nested execution overhead.
- **Integrated Auto-Updater**: Checks GitHub Releases (including pre-releases), displays localized changelogs (EN / PT-BR / ES), downloads with progress tracking, verifies SHA-256 integrity, and hands off to the system installer.

### 7. Modern Interface

- Built with **Kotlin**, **Jetpack Compose**, and **Material 3**.
- Three customizable visual styles (**Liquid Glass**, **Frosted Glass**, and **Synthwave**) with real GPU backdrop blur, 10 geometric wallpapers (5 animated, 5 static), portrait and landscape layouts, full D-pad / gamepad navigation, first-run onboarding wizard, and complete localization in **English**, **Português (Brasil)**, and **Español**.

---

## Requirements

- **OS**: Android 10 (API 29) through Android 17 (API 37).
- **CPU**: `arm64-v8a` (64-bit ARM host).
- **GPU**: EGL + OpenGL ES 2.0+ (GLES 3.x recommended for post-processing enhancements).
- **Storage**: All-Files Access (`MANAGE_EXTERNAL_STORAGE` on Android 11+) or external storage permission (Android 10) for `/sdcard/Tessella/`.
- **Root**: Not required.

---

## Directory Structure

```text
/sdcard/Tessella/
├── <package>-<version>.apk       Imported game packages
├── android/data/<package>/       Sandboxed /sdcard/Android/data for each guest
├── android/obb/<package>/        Expansion files (.obb)
├── mods/<package>/<mod>/         Mods (mod.json, assets/, files/, patches/, plugins/)
├── controls/<package>.json       Per-game gamepad and TouchComposer profiles
├── cache/<package>/              tessella_map.json, AOT profiles (.hot), reports
└── logs/                         Container and runtime logs
```

---

## Build from Source

### Prerequisites

- **JDK 17+**
- **Android SDK** (compileSdk 37, build-tools 36.0.0+)
- **Android NDK `29.0.14206865`**
- **CMake `3.30.3`** and **Python 3.8+**
- Git submodules initialized (`third_party/dynarmic`, `third_party/boost`, `third_party/tracy`)

### Build Steps

```bash
# 1. Clone the repository with submodules
git clone --recursive https://github.com/dfdx047/Tessella.git
cd Tessella

# 2. Fetch the official Android 7.0 (API 24) armeabi-v7a bionic sysroot (one-time)
bash runtime/sysroot/tools/fetch-sysroot.sh

# 3. Run unit tests and Android Lint
./gradlew :app:testDebugUnitTest :app:lintDebug

# 4. Build Debug APK (dev.dfd.tessella.debug)
./gradlew :app:assembleDebug

# 5. Build Release APK (R8 enabled; requires signing config)
./gradlew :app:assembleRelease -PtessellaWerror=true
```

> **Note:** The AOT precompilation patch (`third_party/patches/dynarmic-tessella-aot.patch`) is applied idempotently by CMake during native configuration.

### Release Signing Configuration

Never commit keystores or signing credentials to Git. `app/build.gradle.kts` resolves release signing credentials in the following order:

1. Environment variables (CI): `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
2. Local properties file outside the repository: `~/.android/tessella-keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

---

## Community and Support

Created and maintained by **DFD (`dfdx047`)**.

- **YouTube**: [youtube.com/@DFDX47](https://www.youtube.com/@DFDX47) — Demonstrations, benchmarks, and development updates
- **Discord**: [discord.gg/nXSANX9V6k](https://discord.gg/nXSANX9V6k) — Community discussions, game compatibility reports, and support
- **Ko-fi**: [ko-fi.com/dfdx047](https://ko-fi.com/dfdx047) — Support continued open-source development
- **GitHub**: [github.com/dfdx047](https://github.com/dfdx047) — Source code, issue tracker, and official releases

---

## How to Credit

If you fork, redistribute, or reuse code from Tessella, please keep the [LICENSE](LICENSE) and [NOTICE](NOTICE) files intact and credit:

- **DFD (dfdx047)** — [https://github.com/dfdx047/Tessella](https://github.com/dfdx047/Tessella)

Please also preserve the original copyright and attribution notices for **Armbat** (dima-xd), **Dynarmic** (merryhime), and all third-party components listed in [NOTICE](NOTICE).

---

## License and Credits

Tessella is licensed under the **Apache License, Version 2.0**. See [LICENSE](LICENSE) and [NOTICE](NOTICE) for full legal details and third-party attributions.

- **Dynarmic** (0BSD) — ARM32/ARM64 dynamic recompiler by merryhime, extended with Tessella's AOT precompilation patch.
- **Armbat** (Apache-2.0) — Foundational upstream container concepts acknowledged in [NOTICE](NOTICE).
- **Android Open Source Project (AOSP)** (Apache-2.0) — Android 7.0 (API 24) ARMv7 bionic sysroot binaries.
- **smali / dexlib2** (BSD-3-Clause) — Runtime DEX analysis and rewriting.
- **Jetpack Compose, AndroidX, Guava, {fmt}, mcl, oaknut, robin-map, Boost** — Core host and native libraries.
