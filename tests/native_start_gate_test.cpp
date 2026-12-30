// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Contract tests for PatchNativeStartGateAt in dynamic_loader.cpp.
// Exercises synthetic ARM32 Gameloft nativeStart gates mapped in GuestArena
// and verifies opcode patching, LicenseCheck GOT seeding, and export filtering.

#include <cstdint>
#include <cstdio>
#include <cstring>

#include "tessella/dynamic_loader.h"
#include "tessella/guest_arena.h"

namespace {

int failures = 0;

void Check(bool condition, const char* what) {
    printf("  %s %s\n", condition ? "ok  " : "FAIL", what);
    if (!condition) {
        ++failures;
    }
}

void WriteWord(tessella::GuestArena& arena, std::uint32_t addr, std::uint32_t word) {
    std::memcpy(arena.Ptr(addr), &word, sizeof(word));
}

std::uint32_t ReadWord(const tessella::GuestArena& arena, std::uint32_t addr) {
    std::uint32_t word = 0;
    std::memcpy(&word, arena.Ptr(addr), sizeof(word));
    return word;
}

std::uint32_t EncodeBranch(std::uint32_t from, std::uint32_t to, bool link) {
    const std::int32_t imm24 =
        static_cast<std::int32_t>((static_cast<std::int64_t>(to) -
                                   static_cast<std::int64_t>(from) - 8) /
                                  4);
    return (link ? 0xeb000000u : 0xea000000u) | (static_cast<std::uint32_t>(imm24) & 0x00ffffffu);
}

void TestStandardGateWithLicenseCheckSeed(tessella::GuestArena& arena) {
    printf("Test 1: standard nativeStart gate seeds LicenseCheck and skips callback\n");
    constexpr std::uint32_t kGate = 0x00100000u;
    constexpr std::uint32_t kEntry = 0x00100100u;
    constexpr std::uint32_t kEpilogue = kGate + 0x98u;
    constexpr std::uint32_t kLitPoolSlot = kGate + 0xacu;  // 0x14 + 8 + 0x90

    for (std::uint32_t a = kGate; a < kGate + 0xc0u; a += 4) {
        WriteWord(arena, a, 0xe1a00000u);  // fill with nop
    }

    // Matches libPirates.so (BackStab HD) gate layout.
    WriteWord(arena, kGate + 0x04u, 0xe92d4010u);  // push {r4, lr}
    WriteWord(arena, kGate + 0x14u, 0xe59f3090u);  // ldr r3, [pc, #0x90] -> kLitPoolSlot
    WriteWord(arena, kGate + 0x18u, 0xe08f4004u);  // add r4, pc, r4
    WriteWord(arena, kGate + 0x1cu, 0xe7943003u);  // ldr r3, [r4, r3]
    WriteWord(arena, kGate + 0x20u, 0xe5930000u);  // ldr r0, [r3]
    WriteWord(arena, kGate + 0x24u, 0xe3500000u);  // cmp r0, #0
    WriteWord(arena, kGate + 0x28u, 0x0a00001cu);  // beq <exit>
    WriteWord(arena, kGate + 0x2cu, 0xe5900000u);  // ldr r0, [r0]
    WriteWord(arena, kGate + 0x30u, 0xe1a00100u);  // lsl r0, r0, #2
    WriteWord(arena, kGate + 0x34u, 0xebfffa00u);  // bl malloc
    WriteWord(arena, kGate + 0x38u, 0xe3a02001u);  // mov r2, #1
    WriteWord(arena, kGate + 0x3cu, 0xe5802000u);  // str r2, [r0]
    WriteWord(arena, kGate + 0x58u, 0xeb000029u);  // bl drmDebugLog
    WriteWord(arena, kEpilogue, 0xe8bd4010u);      // pop {r4, lr}
    WriteWord(arena, kLitPoolSlot, 0x000014b8u);

    // Wrapper exports `b nativeStart` at kEntry.
    WriteWord(arena, kEntry, EncodeBranch(kEntry, kGate, false));

    const bool non_matching = tessella::PatchNativeStartGateAt(
        kEntry, "Java_com_example_Other_nativeStart", "libtest.so", arena, nullptr);
    Check(!non_matching, "ignores exports not ending with _GameInstaller_nativeStart");

    const bool patched = tessella::PatchNativeStartGateAt(
        kEntry, "Java_com_gameloft_android_ANMP_GloftSDHM_installer_GameInstaller_nativeStart",
        "libPirates.so", arena, nullptr);
    Check(patched, "patches standard Gameloft GameInstaller_nativeStart gate");
    Check(ReadWord(arena, kGate + 0x28u) == 0xe1a00000u, "+0x28 patched to nop");
    Check(ReadWord(arena, kGate + 0x2cu) == 0xe3a00001u, "+0x2c patched to mov r0, #1");
    // +0x58 ldr r2, [pc, #0x4c] -> pc(0x60) + 0x4c = 0xac == kLitPoolSlot!
    Check(ReadWord(arena, kGate + 0x58u) == 0xe59f204cu,
          "+0x58 loads LicenseCheck GOT offset from identical literal pool slot");
    Check(ReadWord(arena, kGate + 0x5cu) == 0xe7942002u, "+0x5c resolves GOT slot [r4, r2]");
    Check(ReadWord(arena, kGate + 0x60u) == 0xe5823000u, "+0x60 stores allocated r3 into slot");
    Check(ReadWord(arena, kGate + 0x64u) == EncodeBranch(kGate + 0x64u, kEpilogue, false),
          "+0x64 branches cleanly to epilogue");
}

void TestMinimalGateWithoutGotPrologueFallsBack(tessella::GuestArena& arena) {
    printf("Test 2: standard gate without GOT slot at +0x14 uses single-word branch\n");
    constexpr std::uint32_t kGate = 0x00101000u;
    constexpr std::uint32_t kEntry = 0x00101100u;
    constexpr std::uint32_t kEpilogue = kGate + 0x98u;

    for (std::uint32_t a = kGate; a < kGate + 0xa0u; a += 4) {
        WriteWord(arena, a, 0xe1a00000u);
    }
    WriteWord(arena, kGate + 0x04u, 0xe92d4010u);
    WriteWord(arena, kGate + 0x24u, 0xe3500000u);
    WriteWord(arena, kGate + 0x28u, 0x0a00001cu);
    WriteWord(arena, kGate + 0x2cu, 0xe5900000u);
    WriteWord(arena, kGate + 0x38u, 0xe3a02001u);
    WriteWord(arena, kGate + 0x3cu, 0xe5802000u);
    WriteWord(arena, kGate + 0x58u, 0xeb000029u);
    WriteWord(arena, kEpilogue, 0xe8bd4010u);
    WriteWord(arena, kEntry, EncodeBranch(kEntry, kGate, false));

    const bool patched = tessella::PatchNativeStartGateAt(
        kEntry, "Java_com_gameloft_android_ANMP_GloftN3HM_installer_GameInstaller_nativeStart",
        "libnova3.so", arena, nullptr);
    Check(patched, "patches minimal gate without GOT slot at +0x14");
    Check(ReadWord(arena, kGate + 0x58u) == EncodeBranch(kGate + 0x58u, kEpilogue, false),
          "+0x58 uses single-word branch to epilogue");
}

void TestPreNoppedGateWithPushR4R5R6Lr(tessella::GuestArena& arena) {
    printf("Test 3: pre-NOP'd nativeStart gate (push {r4,r5,r6,lr}) restores str and seeds GOT\n");
    constexpr std::uint32_t kGate = 0x00102000u;
    constexpr std::uint32_t kEntry = 0x00102100u;
    constexpr std::uint32_t kEpilogue = kGate + 0x98u;
    constexpr std::uint32_t kLitPoolSlot = kGate + 0xbcu;  // 0x14 + 8 + 0xa0

    for (std::uint32_t a = kGate; a < kGate + 0xd0u; a += 4) {
        WriteWord(arena, a, 0xe1a00000u);
    }

    // Matches libCopStory.so (9mm HD) gate layout.
    WriteWord(arena, kGate + 0x04u, 0xe92d4070u);  // push {r4, r5, r6, lr}
    WriteWord(arena, kGate + 0x14u, 0xe59f30a0u);  // ldr r3, [pc, #0xa0] -> kLitPoolSlot
    WriteWord(arena, kGate + 0x18u, 0xe08f4004u);  // add r4, pc, r4
    WriteWord(arena, kGate + 0x1cu, 0xe7943003u);  // ldr r3, [r4, r3]
    WriteWord(arena, kGate + 0x20u, 0xe5935000u);  // ldr r5, [r3]
    WriteWord(arena, kGate + 0x24u, 0xe3550000u);  // cmp r5, #0
    WriteWord(arena, kGate + 0x28u, 0xe320f000u);  // pre-NOP
    WriteWord(arena, kGate + 0x2cu, 0xe320f000u);  // pre-NOP (skipped setting r0=1)
    WriteWord(arena, kGate + 0x30u, 0xe1a00100u);  // lsl r0, r0, #2
    WriteWord(arena, kGate + 0x34u, 0xebfffa00u);  // bl malloc
    WriteWord(arena, kGate + 0x38u, 0xe3a02001u);  // mov r2, #1
    WriteWord(arena, kGate + 0x3cu, 0xe320f000u);  // pre-NOP (skipped str r2, [r0])
    WriteWord(arena, kGate + 0x58u, 0xeb00001fu);  // bl drmDebugLog
    WriteWord(arena, kEpilogue, 0xe8bd4070u);      // pop {r4, r5, r6, lr}
    WriteWord(arena, kLitPoolSlot, 0x000024a0u);
    WriteWord(arena, kEntry, EncodeBranch(kEntry, kGate, false));

    const bool patched = tessella::PatchNativeStartGateAt(
        kEntry, "Java_com_gameloft_android_ANMP_Gloft9MHM_installer_GameInstaller_nativeStart",
        "libCopStory.so", arena, nullptr);
    Check(patched, "patches pre-NOP'd libCopStory.so gate");
    Check(ReadWord(arena, kGate + 0x28u) == 0xe1a00000u, "+0x28 set to nop");
    Check(ReadWord(arena, kGate + 0x2cu) == 0xe3a00001u, "+0x2c restored to mov r0, #1");
    Check(ReadWord(arena, kGate + 0x3cu) == 0xe5802000u, "+0x3c restored to str r2, [r0]");
    // +0x58 ldr r2, [pc, #0x5c] -> pc(0x60) + 0x5c = 0xbc == kLitPoolSlot.
    Check(ReadWord(arena, kGate + 0x58u) == 0xe59f205cu,
          "+0x58 loads LicenseCheck GOT offset from literal pool slot");
    Check(ReadWord(arena, kGate + 0x5cu) == 0xe7942002u, "+0x5c resolves GOT slot [r4, r2]");
    Check(ReadWord(arena, kGate + 0x60u) == 0xe5823000u, "+0x60 stores allocated r3 into slot");
    Check(ReadWord(arena, kGate + 0x64u) == EncodeBranch(kGate + 0x64u, kEpilogue, false),
          "+0x64 branches cleanly to pop {r4, r5, r6, lr} epilogue");
}

void TestCompactNativeStartGate(tessella::GuestArena& arena) {
    printf("Test 4: compact nativeStart gate patches null exit, count=1 and early pop\n");
    constexpr std::uint32_t kGate = 0x00103000u;
    constexpr std::uint32_t kEntry = 0x00103100u;

    for (std::uint32_t a = kGate; a < kGate + 0x80u; a += 4) {
        WriteWord(arena, a, 0xe1a00000u);
    }

    WriteWord(arena, kGate + 0x00u, 0xe92d4010u);  // push {r4, lr}
    WriteWord(arena, kGate + 0x18u, 0xe3500000u);  // cmp r0, #0
    WriteWord(arena, kGate + 0x1cu, 0x0a000016u);  // beq <exit>
    WriteWord(arena, kGate + 0x20u, 0xe5900000u);  // ldr r0, [r0]
    WriteWord(arena, kGate + 0x24u, 0xe1a00100u);  // lsl r0, r0, #2
    WriteWord(arena, kGate + 0x58u, 0xe3a04001u);  // mov r4, #1
    WriteWord(arena, kGate + 0x5cu, 0xe5814000u);  // str r4, [r1]
    WriteWord(arena, kGate + 0x60u, 0xe58e1000u);  // str r1, [lr]
    WriteWord(arena, kGate + 0x78u, 0xe8bd8010u);  // pop {r4, pc}
    WriteWord(arena, kEntry, EncodeBranch(kEntry, kGate, false));

    const bool patched = tessella::PatchNativeStartGateAt(
        kEntry, "Java_com_gameloft_android_ANMP_GloftG4HM_installer_GameInstaller_nativeStart",
        "release/libandroid.so", arena, nullptr);
    Check(patched, "patches compact Gameloft GameInstaller_nativeStart gate");
    Check(ReadWord(arena, kGate + 0x1cu) == 0xe1a00000u, "+0x1c patched to nop");
    Check(ReadWord(arena, kGate + 0x20u) == 0xe3a00001u, "+0x20 patched to mov r0, #1");
    Check(ReadWord(arena, kGate + 0x64u) == 0xe8bd8010u, "+0x64 patched to pop {r4, pc}");
}

}  // namespace

int main() {
    constexpr std::uint64_t kArenaBytes = 4u << 20;
    tessella::GuestArena arena(kArenaBytes);
    if (!arena.Ok() || !arena.Map(0x00100000u, 0x10000u)) {
        fprintf(stderr, "failed to map synthetic guest arena\n");
        return 1;
    }

    TestStandardGateWithLicenseCheckSeed(arena);
    TestMinimalGateWithoutGotPrologueFallsBack(arena);
    TestPreNoppedGateWithPushR4R5R6Lr(arena);
    TestCompactNativeStartGate(arena);

    printf("native_start_gate_test: %d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
