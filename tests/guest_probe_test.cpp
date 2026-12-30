// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Checks guest read probes and StageClientIndices against repeated SIGSEGV
// faults on PROT_NONE host pages: sigsetjmp(..., 1) must keep SIGSEGV unblocked
// across consecutive faults, and StageClientIndices must drop the draw while
// returning false and staging valid client indices into a safe host buffer.
#include <chrono>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <sys/mman.h>
#include <unistd.h>
#include <unordered_set>
#include <vector>

#include "tessella/crash_handler.h"
#include "tessella/guest_arena.h"
#include "tessella/guest_sysroot.h"
#include "tessella/hle.h"
#include "tessella/tessella_aot.h"
#include "tessella/tessella_tweaks.h"

namespace {

int failures = 0;

void Check(bool condition, const char* what) {
    printf("  %s %s\n", condition ? "ok  " : "FAIL", what);
    if (!condition) {
        ++failures;
    }
}

bool IsSigsegvBlocked() {
    sigset_t mask;
    sigemptyset(&mask);
    if (::sigprocmask(SIG_BLOCK, nullptr, &mask) != 0) {
        return true;
    }
    return sigismember(&mask, SIGSEGV) == 1;
}

}  // namespace

int main() {
    constexpr std::uint64_t kArenaBytes = 16u << 20;
    tessella::GuestArena arena(kArenaBytes);
    Check(arena.Ok(), "guest_arena reserved");
    if (!arena.Ok()) {
        return 1;
    }

    tessella::InstallCrashHandler();
    tessella::SetCrashArena(arena.Base(), static_cast<std::size_t>(arena.Size()));

    const long page_raw = ::sysconf(_SC_PAGESIZE);
    const std::size_t host_page = page_raw > 0 ? static_cast<std::size_t>(page_raw) : 4096;

    constexpr std::uint32_t kGoodAddr = 0x00100000;
    constexpr std::uint32_t kFaultAddr = 0x00200000;
    Check(arena.Map(kGoodAddr, host_page), "map readable guest page");
    Check(arena.Map(kFaultAddr, host_page), "map race-target guest page");

    const std::uint16_t kSampleIndices[] = {3, 1, 7, 2};
    std::memcpy(arena.Ptr(kGoodAddr), kSampleIndices, sizeof(kSampleIndices));

    // Simulate the guest race where the arena page table still reports mapped
    // while the host page has already been flipped to PROT_NONE.
    Check(::mprotect(arena.Ptr(kFaultAddr), host_page, PROT_NONE) == 0,
          "flip host page to PROT_NONE");

    std::uint8_t scratch[16] = {};
    for (int round = 0; round < 5; ++round) {
        const bool ok =
            tessella::CopyUnderGuestReadProbe(arena.Ptr(kFaultAddr), scratch, sizeof(scratch));
        Check(!ok, "CopyUnderGuestReadProbe catches fault and returns false");
        Check(!IsSigsegvBlocked(), "SIGSEGV remains unblocked after probe unwind");
    }

    std::vector<std::byte> staged;
    std::uint64_t max_index = 99;
    Check(!tessella::StageClientIndices(arena, kFaultAddr, 4, 0x1403 /* GL_UNSIGNED_SHORT */,
                                      &staged, &max_index),
          "StageClientIndices drops faulted draw by returning false");
    Check(staged.empty(), "StageClientIndices clears staging buffer on fault");
    Check(!IsSigsegvBlocked(), "SIGSEGV remains unblocked after StageClientIndices fault");

    Check(tessella::StageClientIndices(arena, kGoodAddr, 4, 0x1403 /* GL_UNSIGNED_SHORT */,
                                     &staged, &max_index),
          "StageClientIndices succeeds on valid indices after repeated faults");
    Check(max_index == 7 && staged.size() == sizeof(kSampleIndices) &&
              std::memcmp(staged.data(), kSampleIndices, sizeof(kSampleIndices)) == 0,
          "StageClientIndices copies exact bytes and computes max_index");

    std::uint16_t copied[4] = {};
    Check(tessella::CopyUnderGuestReadProbe(arena.Ptr(kGoodAddr), copied, sizeof(copied)) &&
              std::memcmp(copied, kSampleIndices, sizeof(kSampleIndices)) == 0,
          "CopyUnderGuestReadProbe reads valid memory after 6 faults");

    ::mprotect(arena.Ptr(kFaultAddr), host_page, PROT_READ | PROT_WRITE);
    tessella::SetCrashArena(nullptr, 0);

    // 16 KiB host-page isolation: unmapping or protecting one 4 KiB guest page
    // must never disturb an adjacent 4 KiB guest page sharing the same 16 KiB
    // host page, and WriteProtected must handle cross-page read-only writes.
    if (host_page <= 16384) {
        tessella::GuestArena arena16(1u << 20, 16384);
        Check(arena16.Ok() && arena16.HostPageBytes() == 16384 && arena16.PageBytes() == 4096,
              "arena16 initialized with 16 KiB host pages and 4 KiB guest pages");
        if (arena16.Ok()) {
            constexpr std::uint32_t kSubA = 0x00010000;
            constexpr std::uint32_t kSubB = 0x00011000;
            Check(arena16.Map(kSubA, 4096) && arena16.Map(kSubB, 4096),
                  "map two adjacent 4 KiB sub-pages in one 16 KiB host page");
            std::memset(arena16.Ptr(kSubA), 0xA5, 4096);
            std::memset(arena16.Ptr(kSubB), 0x5A, 4096);

            Check(arena16.Unmap(kSubB, 4096), "unmap sub-page B inside shared 16 KiB host page");
            Check(!arena16.IsMapped(kSubB, 4096) && arena16.IsMapped(kSubA, 4096),
                  "sub-page A remains mapped while sub-page B is unmapped");
            bool a_intact = true;
            const auto* a_bytes = reinterpret_cast<const std::uint8_t*>(arena16.Ptr(kSubA));
            for (int i = 0; i < 4096; ++i) {
                if (a_bytes[i] != 0xA5) {
                    a_intact = false;
                    break;
                }
            }
            Check(a_intact && arena16.IsWritable(kSubA, 4096),
                  "sub-page A contents and writability survive neighbor unmap");

            Check(arena16.Map(kSubB, 4096), "remap sub-page B");
            bool b_zeroed = true;
            const auto* b_bytes = reinterpret_cast<const std::uint8_t*>(arena16.Ptr(kSubB));
            for (int i = 0; i < 4096; ++i) {
                if (b_bytes[i] != 0) {
                    b_zeroed = false;
                    break;
                }
            }
            Check(b_zeroed, "remapped sub-page B reads as zero after sliver purge");

            Check(arena16.Protect(kSubB, 4096, PROT_READ), "protect sub-page B read-only");
            const std::uint32_t kCrossWord = 0x12345678u;
            Check(arena16.WriteProtected(kSubB - 2, &kCrossWord, sizeof(kCrossWord)),
                  "WriteProtected writes across 4 KiB boundary into read-only sub-page");
            std::uint32_t read_back = 0;
            std::memcpy(&read_back, arena16.Ptr(kSubB - 2), sizeof(read_back));
            Check(read_back == kCrossWord, "WriteProtected cross-boundary word matches");

            Check(arena16.Protect(kSubB, 4096, 0 /* PROT_NONE */),
                  "protect sub-page B as guard while A stays writable");
            Check(arena16.IsWritable(kSubA, 4096) && !arena16.IsMapped(kSubB, 4096) &&
                      arena16.IsCommitted(kSubB, 4096),
                  "sub-page A remains writable while sub-page B is committed guard");

            Check(arena16.Unmap(kSubA, 4096) && arena16.Unmap(kSubB, 4096),
                  "unmap both sub-pages cleanly");
        }
    }

    // FPS limiter & AOT sanitization contracts:
    // 1. PaceFrame(0) returns immediately and increments SwapCount.
    // 2. PaceFrame(30) paces 6 frames across >= 140 ms (~30 fps cadence).
    tessella::engine::ResetSwapCount();
    tessella::engine::SetTargetFps(0);
    const auto t0_zero = std::chrono::steady_clock::now();
    for (int i = 0; i < 6; ++i) {
        tessella::engine::PaceFrame();
    }
    const auto zero_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                             std::chrono::steady_clock::now() - t0_zero)
                             .count();
    Check(tessella::engine::SwapCount() == 6 && zero_ms < 50,
          "PaceFrame(0) increments SwapCount without stalling");

    tessella::engine::ResetSwapCount();
    tessella::engine::SetTargetFps(30);
    const auto t0_paced = std::chrono::steady_clock::now();
    for (int i = 0; i < 6; ++i) {
        tessella::engine::PaceFrame();
    }
    const auto paced_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                              std::chrono::steady_clock::now() - t0_paced)
                              .count();
    tessella::engine::SetTargetFps(0);
    Check(tessella::engine::SwapCount() == 6 && paced_ms >= 140,
          "PaceFrame(30) paces 6 frames in >= 140 ms");

    // Auxiliary/audio thread filtering & .hot non-poisoning:
    Check(tessella::engine::IsAuxiliaryThreadName("FMODAudioDevice") &&
              tessella::engine::IsAuxiliaryThreadName("AudioTrack") &&
              tessella::engine::IsAuxiliaryThreadName("SoundMixer-#") &&
              !tessella::engine::IsAuxiliaryThreadName("UnityMain") &&
              !tessella::engine::IsAuxiliaryThreadName("GLThread #"),
          "IsAuxiliaryThreadName skips audio/auxiliary threads and keeps render/main threads");

    const std::unordered_set<std::uint32_t> precompiled{0x00010000u, 0x00010021u};
    Check(!tessella::engine::ShouldRecordHotBlock(0x00010000u, precompiled) &&
              !tessella::engine::ShouldRecordHotBlock(0x00010021u, precompiled) &&
              tessella::engine::ShouldRecordHotBlock(0x00010040u, precompiled),
          "ShouldRecordHotBlock excludes precompiled blocks so .hot records only JIT-executed blocks");

    // Sysroot host-isolation contract (64-bit-only SoCs + Tango/HBT hosts):
    {
        const std::string sysroot_dir = "/data/local/tmp/tessella_sysroot_test";
        tessella::GuestSysroot sysroot(sysroot_dir);
        std::string sysroot_err;
        Check(sysroot.Materialize(&sysroot_err), "GuestSysroot::Materialize succeeds");
        const auto dir_path = sysroot.HostPath("/system/lib");
        const auto libc_path = sysroot.HostPath("/system/lib//libc.so");
        const auto leaked_sys = sysroot.HostPath("/system/lib/libsqlite.so");
        const auto leaked_vendor = sysroot.HostPath("/vendor/lib/libGLESv2_adreno.so");
        const auto leaked_apex_lib = sysroot.HostPath("/apex/com.android.runtime/lib/bionic/libc.so");
        const auto allowed_apex_tz = sysroot.HostPath("/apex/com.android.tzdata/etc/tz/tzdata");
        const auto allowed_font = sysroot.HostPath("/system/fonts/DroidSans.ttf");
        Check(dir_path.has_value() && *dir_path == sysroot_dir,
              "GuestSysroot maps /system/lib directory to materialized sysroot");
        Check(libc_path.has_value() && *libc_path == sysroot_dir + "/libc.so",
              "GuestSysroot normalizes slashes and resolves /system/lib//libc.so");
        Check(leaked_sys.has_value() && *leaked_sys == sysroot_dir + "/.missing",
              "GuestSysroot blocks unknown /system/lib/*.so fallback to host");
        Check(leaked_vendor.has_value() && *leaked_vendor == sysroot_dir + "/.missing",
              "GuestSysroot blocks /vendor/lib/*.so fallback to host");
        Check(leaked_apex_lib.has_value() && *leaked_apex_lib == sysroot_dir + "/.missing",
              "GuestSysroot blocks /apex/*/lib/*.so fallback to host");
        Check(!allowed_apex_tz.has_value() && !allowed_font.has_value(),
              "GuestSysroot preserves non-library /apex data and /system/fonts paths");
    }

    printf("\n%d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
