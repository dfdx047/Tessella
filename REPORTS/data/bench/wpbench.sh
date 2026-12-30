#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Copyright (c) 2026 DFD (dfdx047)

# Mede os papéis de parede animados na biblioteca do Tessella (debug), 10 s cada.
A=${ADB_SERIAL:?defina ADB_SERIAL}; P=dev.dfd.tessella.debug
for W in TESSELLA_LATTICE HYPERBOLIC_GRID VORONOI_PRISM ORBITAL_MONOLITH SYNTH_HORIZON; do
  adb -s $A shell am start -n $P/dev.armbat.MainActivity --es wallpaper $W >/dev/null
  sleep 4
  adb -s $A shell dumpsys gfxinfo $P reset >/dev/null
  PID=$(adb -s $A shell pidof $P)
  T0=$(adb -s $A shell cat /proc/$PID/stat | awk '{print $14+$15}')
  sleep 10
  T1=$(adb -s $A shell cat /proc/$PID/stat | awk '{print $14+$15}')
  F=$(adb -s $A shell dumpsys gfxinfo $P | grep -E "Total frames" | awk '{print $4}')
  J=$(adb -s $A shell dumpsys gfxinfo $P | grep -E "^Janky frames:" | awk '{print $4}')
  P50=$(adb -s $A shell dumpsys gfxinfo $P | grep -E "^50th percentile" | awk '{print $3}')
  echo "$W quadros/10s=$F atrasados=$J p50=$P50 cpu=$(( (T1-T0) ))%"
done
