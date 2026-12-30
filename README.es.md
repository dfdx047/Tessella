<p align="center">
  <img src="docs/assets/tessella-banner.png" alt="Tessella — Contenedor y Recompilador de Juegos Android ARMv7 a ARM64" width="100%" />
</p>

<div align="center">

[![Descargar APK](https://img.shields.io/badge/Descargar_APK-GitHub_Releases-00B4D8?style=for-the-badge&logo=android&logoColor=white)](https://github.com/dfdx047/Tessella/releases)
[![Versión](https://img.shields.io/github/v/release/dfdx047/Tessella?include_prereleases&style=for-the-badge&label=Versi%C3%B3n&color=0096C7)](https://github.com/dfdx047/Tessella/releases)
[![Descargas](https://img.shields.io/github/downloads/dfdx047/Tessella/total?style=for-the-badge&label=Descargas&color=0077B6)](https://github.com/dfdx047/Tessella/releases)
[![Android](https://img.shields.io/badge/Android-10--17%20(API%2029--37)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](#requisitos)
[![Arquitectura](https://img.shields.io/badge/Arch-ARM64%20Host%20%7C%20ARMv7%20Guest-1B263B?style=for-the-badge)](#arquitectura-y-caracteristicas-tecnicas)
[![Licencia](https://img.shields.io/badge/Licencia-Apache%202.0-2B5B84?style=for-the-badge)](LICENSE)

[![YouTube](https://img.shields.io/badge/YouTube-@DFDX47-FF0000?style=for-the-badge&logo=youtube&logoColor=white)](https://www.youtube.com/@DFDX47)
[![Discord](https://img.shields.io/badge/Discord-Comunidad-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/nXSANX9V6k)
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Apoyar_Proyecto-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/dfdx047)
[![GitHub](https://img.shields.io/badge/GitHub-dfdx047-181717?style=for-the-badge&logo=github&logoColor=white)](https://github.com/dfdx047)

[English](README.md) | [Português (Brasil)](README.pt-BR.md) | **Español**

</div>

---

## Descripción General

**Tessella** es un contenedor de código abierto y recompilador binario de juegos Android **ARMv7 (32-bit)** diseñado para dispositivos **ARM64** modernos (Android 10 hasta Android 17, API 29–37).

Los SoCs modernos exclusivos de 64 bits (como Snapdragon 8 Gen 3, Snapdragon 8 Elite, Dimensity 9300/9400 y Tensor G3/G4/G5) junto con las políticas de Android 14–17 eliminan la ejecución nativa de 32 bits y bloquean APKs clásicos. Tessella preserva juegos `armeabi-v7a` y `armeabi` sin modificar y sin necesidad de root mediante:

- Traducción binaria **A32/Thumb a ARM64** dinámica y anticipada impulsada por un núcleo **Dynarmic** extendido.
- Espacio de usuario **bionic real de Android 7.0 (API 24)** integrado (`linker`, `libc`, `libm`, `libdl`, `libstdc++`, `libc++`, `libz`).
- Capa **HLE (High-Level Emulation) en C++20** para JNI, EGL, OpenGL ES 1.1/2.0/3.x, OpenSL ES, AAssetManager, AInputQueue y sensores.
- Host aislado en **Kotlin + Jetpack Compose** con reescritura dinámica de DEX, instalador universal de paquetes, mapeo de controles y pantalla táctil, sistema de mods no destructivo, trucos de memoria en vivo y alineación ELF de 16 KB.

---

## Capturas de Pantalla

| Biblioteca (Liquid Glass) | Página del Juego (JIT / Híbrido / AOT Estático) |
| :---: | :---: |
| ![Biblioteca de Tessella](docs/screenshots/library.jpg) | ![Página del Juego en Tessella](docs/screenshots/game-page.jpg) |

| Ajustes y Enlaces Oficiales | Editor de Controles en Juego (TouchComposer) |
| :---: | :---: |
| ![Acerca de en Tessella](docs/screenshots/settings-about.jpg) | ![Editor de Controles en Tessella](docs/screenshots/controls-editor.jpg) |

---

## Arquitectura y Características Técnicas

La documentación técnica detallada se encuentra en [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) y [docs/MODDING_GUIDE.md](docs/MODDING_GUIDE.md).

### 1. Triple Motor de Traducción (JIT / Híbrido Automático / AOT Estático)

Configurable globalmente o por juego mediante `ExecutionMode`:

| Modo | Comportamiento |
| :--- | :--- |
| **JIT Dinámico** (`DYNAMIC_JIT`) | Traduce bloques ARMv7/Thumb en la primera ejecución dentro de una `GuestArena` lineal de 4 GiB. Máxima compatibilidad inmediata. |
| **Híbrido Automático** (`HYBRID_AUTO`) | Registra perfiles de bloques calientes por rol de hilo (formato `TSHP` v2 en `/sdcard/Tessella/cache/<paquete>/aot/`) y pretraduce rutas críticas en sesiones posteriores. |
| **Recompilación Estática** (`STATIC_RECOMP_FULL`) | Utiliza el **Game Inspector** integrado (`tessella_map.json` + `static_index.bin`) para indexar `.dynsym`/`.symtab`, `.ARM.exidx`, destinos de salto e init arrays, pretraduciendo código antes de iniciar el juego mediante `third_party/patches/dynarmic-tessella-aot.patch` con respaldo automático en JIT. |

### 2. HLE Nativo en C++20 y Mejoras Gráficas

- **Shims de Plataforma**: Incorpora trampolines ARMv7 (`libEGL`, `libGLESv1_CM`, `libGLESv2`, `libGLESv3`, `libandroid`, `libjnigraphics`, `liblog`, `libOpenSLES`, `libmediandk`, `libcamera2ndk`, `libvulkan`, `libart`, `libdvm`, `libtsec_wrapper`) conectados a controladores HLE en C++20 en el host.
- **Mejoras Gráficas y Posprocesado**: Multiplicador de resolución por juego, filtrado anisotrópico (AF), anti-aliasing SMAA, nitidez FidelityFX CAS, control de filtrado de texturas, MSAA, límite de FPS y desbloqueo de FPS (Unlock FPS).
- **Compatibilidad Moderna (Android 10–17 / API 29–37)**:
  - Todas las bibliotecas nativas `.so` enlazadas con `-Wl,-z,max-page-size=16384` para cumplimiento estricto de páginas de 16 KB en Android 15–17.
  - Invocación directa de syscall `SYS_memfd_create` para compatibilidad con cabeceras Bionic de API 29.
  - Rutas protegidas frente a restricciones de Hidden APIs desde Android 10 hasta Android 17.
  - Binario auxiliar `libtessella_exec.so` para subprocesos invitados ELF32.

### 3. Aislamiento de Contenedor, Reescritor DEX Dinámico y Compatibilidad Offline

- **Aislamiento por Proceso**: Cada juego se ejecuta en un proceso `:guest` independiente con su propio `ClassLoader`, `Resources`, `AssetManager` y rutas aisladas en `/sdcard/Tessella/android/data/<paquete>/` y `/sdcard/Tessella/android/obb/<paquete>/`.
- **Reescritor DEX Dinámico**: Usa `smali/dexlib2` para reescribir referencias a APIs obsoletas del framework de Android, Apache HTTP, consultas antiguas de `PackageManager` / `Settings` y constructores restringidos, preservando íntegros los recursos (`resources.arsc`) de split APKs.
- **Capa de Compatibilidad Offline**: Intercepta verificaciones heredadas de licencia, servicios antiguos de Play Services / facturación y APIs retiradas para que los títulos clásicos para un jugador funcionen sin conexión.

### 4. Instalador Universal de Paquetes

Importa juegos directamente desde la Biblioteca sin root ni extracción manual:

- Compatible con **`.apk`**, **`.xapk`**, **`.apks`**, **`.apkm`** y **`.zip`**.
- Detecta split APKs automáticamente, resuelve bibliotecas `armeabi-v7a` / `armeabi`, extrae archivos de expansión OBB y datos embebidos y conserva los paquetes originales sin alterar.

### 5. Controles, TouchComposer, Menú Rápido y Trucos en Vivo

- **Motor de Gamepad Físico**: Remapeo de botones por juego, zona muerta, curva de respuesta e inversión de ejes.
- **TouchComposer (Gamepad a Táctil y Overlay)**: Traduce entradas de mando físico en gestos multitáctiles sintéticos (toque, mantener, deslizar, joystick virtual, arrastre de cámara) en coordenadas del invitado, conviviendo con toques reales. Incluye editor visual de arrastrar y soltar sobre el juego activo.
- **Menú Rápido en Juego** (`SELECT + L1`): Acceso inmediato a límite de FPS, Unlock FPS, monitor de hardware (HUD horizontal/vertical), Editor de Controles y **Memoria / Trucos**.
- **Escáner y Congelador de Memoria**: Búsqueda, filtrado, edición y congelación en tiempo real compatible con `INT8`, `INT16`, `INT32`, `INT64` y `FLOAT`.

### 6. Mods No Destructivos, Plugins y Actualizador Integrado

- **Cargador de Mods** (`/sdcard/Tessella/mods/<paquete>/<mod>/mod.json`):
  - Parches binarios en memoria (`fileOffset` o `vaddr` ELF con verificación opcional de bytes) y parches **IPS** clásicos aplicados tras la reubicación ELF y antes de `JNI_OnLoad`, invalidando automáticamente la caché del JIT.
  - Overlays de assets y archivos (`assets/`, `files/obb/`, `files/data/`) con orden de carga configurable e informe por sesión (`mods_report.json`).
  - **Hooks mediante Plugins Nativos ARM64** (`tessella_plugin.h`): Intercepta funciones ARMv7 mediante trampolines `SVC` sin sobrecarga de ejecución anidada.
- **Actualizador Automático Integrado**: Comprueba lanzamientos de GitHub (incluyendo pre-releases), muestra el registro de cambios en el idioma activo (EN / PT-BR / ES), descarga con progreso, verifica SHA-256 y entrega el paquete al instalador del sistema.

### 7. Interfaz Moderna

- Construida con **Kotlin**, **Jetpack Compose** y **Material 3**.
- Tres estilos visuales configurables (**Liquid Glass**, **Frosted Glass** y **Synthwave**) con desenfoque real por GPU, 10 fondos geométricos (5 animados y 5 estáticos), soporte vertical y horizontal, navegación completa por cruceta/gamepad, asistente de configuración inicial y localización completa en **Español**, **English** y **Português (Brasil)**.

---

## Requisitos

- **Sistema**: Android 10 (API 29) hasta Android 17 (API 37).
- **CPU**: `arm64-v8a` (dispositivo ARM de 64 bits).
- **GPU**: EGL + OpenGL ES 2.0+ (se recomienda GLES 3.x para mejoras de posprocesado).
- **Almacenamiento**: Acceso a todos los archivos (`MANAGE_EXTERNAL_STORAGE` en Android 11+) o permiso de almacenamiento externo (Android 10) para `/sdcard/Tessella/`.
- **Root**: No requerido.

---

## Estructura de Carpetas

```text
/sdcard/Tessella/
├── <paquete>-<version>.apk       Paquetes de juegos importados
├── android/data/<paquete>/       /sdcard/Android/data aislado de cada juego
├── android/obb/<paquete>/        Archivos de expansión (.obb)
├── mods/<paquete>/<mod>/         Mods (mod.json, assets/, files/, patches/, plugins/)
├── controls/<paquete>.json       Perfiles de mando y TouchComposer por juego
├── cache/<paquete>/              tessella_map.json, perfiles AOT (.hot) e informes
└── logs/                         Registros del contenedor y del runtime
```

---

## Compilar desde el Código Fuente

### Requisitos Previos

- **JDK 17+**
- **Android SDK** (compileSdk 37, build-tools 36.0.0+)
- **Android NDK `29.0.14206865`**
- **CMake `3.30.3`** y **Python 3.8+**
- Submódulos Git inicializados (`third_party/dynarmic`, `third_party/boost`, `third_party/tracy`)

### Pasos de Compilación

```bash
# 1. Clonar el repositorio con submódulos
git clone --recursive https://github.com/dfdx047/Tessella.git
cd Tessella

# 2. Descargar el sysroot bionic oficial de Android 7.0 (API 24) armeabi-v7a (una sola vez)
bash runtime/sysroot/tools/fetch-sysroot.sh

# 3. Ejecutar pruebas unitarias y Android Lint
./gradlew :app:testDebugUnitTest :app:lintDebug

# 4. Compilar APK Debug (dev.dfd.tessella.debug)
./gradlew :app:assembleDebug

# 5. Compilar APK Release (R8 habilitado; requiere configuración de firma)
./gradlew :app:assembleRelease -PtessellaWerror=true
```

> **Nota:** El parche de pretraducción AOT (`third_party/patches/dynarmic-tessella-aot.patch`) es aplicado de forma idempotente por CMake durante la configuración nativa.

### Configuración de Firma Release

Nunca guardes archivos `.jks`, `.keystore` ni credenciales en Git. `app/build.gradle.kts` resuelve la firma en este orden:

1. Variables de entorno (CI): `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
2. Archivo local fuera del repositorio: `~/.android/tessella-keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`).

---

## Comunidad y Soporte

Creado y mantenido por **DFD (`dfdx047`)**.

- **YouTube**: [youtube.com/@DFDX47](https://www.youtube.com/@DFDX47) — Demostraciones, pruebas de rendimiento y avances del desarrollo
- **Discord**: [discord.gg/nXSANX9V6k](https://discord.gg/nXSANX9V6k) — Comunidad, informes de compatibilidad y soporte
- **Ko-fi**: [ko-fi.com/dfdx047](https://ko-fi.com/dfdx047) — Apoya el desarrollo continuo de código abierto
- **GitHub**: [github.com/dfdx047](https://github.com/dfdx047) — Código fuente, seguimiento de incidencias y lanzamientos oficiales

---

## Cómo dar crédito

Si haces fork, redistribuyes o reutilizas código de Tessella, conserva los archivos [LICENSE](LICENSE) y [NOTICE](NOTICE) intactos y acredita a:

- **DFD (dfdx047)** — [https://github.com/dfdx047/Tessella](https://github.com/dfdx047/Tessella)

Conserva también los avisos originales de copyright y atribución de **Armbat** (dima-xd), **Dynarmic** (merryhime) y todos los componentes de terceros listados en [NOTICE](NOTICE).

---

## Licencia y Créditos

Tessella se distribuye bajo la **Licencia Apache, Versión 2.0**. Consulta [LICENSE](LICENSE) y [NOTICE](NOTICE) para ver los términos completos y atribuciones de terceros.

- **Dynarmic** (0BSD) — Recompilador dinámico ARM32/ARM64 de merryhime, ampliado con el parche de pretraducción AOT de Tessella.
- **Armbat** (Apache-2.0) — Base conceptual upstream reconocida en [NOTICE](NOTICE).
- **Android Open Source Project (AOSP)** (Apache-2.0) — Binarios del sysroot bionic ARMv7 de Android 7.0 (API 24).
- **smali / dexlib2** (BSD-3-Clause) — Análisis y reescritura de bytecode DEX en tiempo de ejecución.
- **Jetpack Compose, AndroidX, Guava, {fmt}, mcl, oaknut, robin-map, Boost** — Bibliotecas esenciales del host y del runtime nativo.
