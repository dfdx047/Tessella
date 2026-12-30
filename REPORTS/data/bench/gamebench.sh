#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Copyright (c) 2026 DFD (dfdx047)

# Abre cada jogo no Tessella (debug) por $2 s no modo $1 e registra tela + crash.
A=${ADB_SERIAL:?defina ADB_SERIAL}; P=dev.dfd.tessella.debug; MODE=${1:-dynamic_jit}; WAIT=${2:-60}; OUT=$(dirname "$0")/games; mkdir -p "$OUT"
shift 2
for G in "$@"; do
  adb -s $A shell am force-stop $P; adb -s $A logcat -c
  adb -s $A shell am start -n $P/dev.armbat.MainActivity --es launch $G --es mode $MODE >/dev/null
  sleep $WAIT
  adb -s $A exec-out screencap -p > "$OUT/$G.png"
  CR=$(adb -s $A logcat -d -b crash | grep -E "Abort message|Fatal signal|FATAL EXCEPTION" | head -1 | cut -c32-180)
  ERR=$(adb -s $A logcat -d | grep -E " (Armbat|Tessella|AndroidRuntime)" | grep -iE "launch failed|guest activity failed|Exception:|UnsatisfiedLink|Guest memory" | head -2 | cut -c32-200)
  [ -n "$KEEPLOG" ] && adb -s $A logcat -d > "$OUT/$G.log"
  ALIVE=$(adb -s $A shell pidof $P:guest $G)
  echo "== $G guest=${ALIVE:-morto}"; [ -n "$CR" ] && echo "   crash: $CR"; [ -n "$ERR" ] && echo "   $ERR"
done
adb -s $A shell am force-stop $P
