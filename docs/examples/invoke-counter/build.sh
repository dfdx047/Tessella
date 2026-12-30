#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Copyright (c) 2026 DFD (dfdx047)

# Compila o plugin de exemplo para arm64-v8a com o NDK.
# Uso: ANDROID_NDK=<ndk> ./build.sh [saida.so]
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
ndk="${ANDROID_NDK:-$HOME/Android/Sdk/ndk/29.0.14206865}"
clang="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android31-clang"
out="${1:-$here/plugins/libinvoke_counter.so}"
mkdir -p "$(dirname "$out")"
"$clang" -shared -fPIC -O2 -Wall -Wextra -fvisibility=hidden \
    -I"$root/runtime/include" "$here/invoke_counter.c" -o "$out"
echo "$out"
