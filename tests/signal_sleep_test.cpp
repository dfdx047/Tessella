// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Contract test for Block 1:
// 1. Asynchronous guest signal delivery to a sleeping/blocked guest thread
//    (Boehm GC / libmono stop-the-world pattern over long nanosleep).
// 2. Guest chdir / getcwd and /proc/self/maps syscalls via GuestKernel.
// 3. GLES 3.0 uniform block reflection + transform feedback HLE registration.
#include <atomic>
#include <chrono>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <sys/syscall.h>
#include <thread>
#include <unistd.h>

#include "tessella/a32_machine.h"
#include "tessella/guest_arena.h"
#include "tessella/guest_kernel.h"
#include "tessella/guest_pthread.h"
#include "tessella/guest_signal.h"
#include "tessella/hle.h"

namespace {

int failures = 0;

void Check(bool condition, const char* what) {
    printf("  %s %s\n", condition ? "ok  " : "FAIL", what);
    if (!condition) {
        ++failures;
    }
}

void WriteWord(tessella::GuestArena& arena, std::uint32_t addr, std::uint32_t value) {
    std::memcpy(arena.Ptr(addr), &value, sizeof(value));
}

std::uint32_t ReadWord(tessella::GuestArena& arena, std::uint32_t addr) {
    std::uint32_t value = 0;
    std::memcpy(&value, arena.Ptr(addr), sizeof(value));
    return value;
}

}  // namespace

int main() {
    printf("signal_sleep_test\n");

    constexpr std::uint64_t kArenaBytes = 32u << 20;
    tessella::GuestArena arena(kArenaBytes);
    Check(arena.Ok(), "guest arena reserved");
    if (!arena.Ok()) {
        return 1;
    }

    constexpr std::uint32_t kCodeBase = 0x00100000;
    constexpr std::uint32_t kDataBase = 0x00200000;
    constexpr std::uint32_t kStackBase = 0x00300000;
    constexpr std::uint32_t kStackSize = 0x00020000;
    constexpr std::uint32_t kTrapAddr = 0x00400000;

    Check(arena.Map(kCodeBase, 0x10000), "map code page");
    Check(arena.Map(kDataBase, 0x10000), "map data page");
    Check(arena.Map(kStackBase, kStackSize), "map stack pages");
    Check(arena.Map(kTrapAddr, 0x1000), "map return trap page");

    // Return trap: SVC #0xFFFFFF (halts the JIT without colliding with Linux SVC #0).
    WriteWord(arena, kTrapAddr, 0xefffffffu);

    tessella::A32Machine::Config cfg;
    cfg.fastmem = false;
    tessella::A32Machine machine(arena, cfg);
    machine.SetReturnTrap(kTrapAddr);
    machine.SetSp(kStackBase + kStackSize - 0x100);

    tessella::KernelConfig kcfg;
    kcfg.mmap_start = 0x01000000;
    kcfg.mmap_limit = 0x01800000;
    kcfg.brk_base = 0x01800000;
    kcfg.brk_limit = 0x01c00000;
    tessella::GuestKernel kernel(machine, arena, kcfg);
    std::string error;
    Check(kernel.Prepare(&error), "GuestKernel::Prepare succeeds");

    tessella::InitGuestSignals(arena);
    machine.SetSafePointHandler(&tessella::DeliverGuestSignals);

    // ---------------------------------------------------------------------
    // Test 1: Signal wakes a guest thread sleeping in a 5-second nanosleep
    // ---------------------------------------------------------------------
    constexpr std::uint32_t kHandlerAddr = kCodeBase + 0x0000;
    constexpr std::uint32_t kSleepFnAddr = kCodeBase + 0x0100;
    constexpr std::uint32_t kFlagAddr = kDataBase + 0x0000;
    constexpr std::uint32_t kTimespecAddr = kDataBase + 0x0010;
    constexpr std::uint32_t kSentinel = 0xCAFEBABEu;
    constexpr int kTestSig = 10;  // SIGUSR1 on ARM Linux

    // ARM32 signal handler: writes kSentinel to *kFlagAddr and returns (BX LR)
    //   ldr r1, [pc, #8]   ; kFlagAddr
    //   ldr r2, [pc, #8]   ; kSentinel
    //   str r2, [r1]
    //   bx  lr
    //   .word kFlagAddr
    //   .word kSentinel
    const std::uint32_t handler_code[] = {
        0xe59f1008u,
        0xe59f2008u,
        0xe5812000u,
        0xe12fff1eu,
        kFlagAddr,
        kSentinel,
    };
    std::memcpy(arena.Ptr(kHandlerAddr), handler_code, sizeof(handler_code));

    // ARM32 sleeper: calls nanosleep(r0=kTimespecAddr, r1=0), returns r0
    //   mov r7, #162       ; __NR_nanosleep
    //   mov r1, #0
    //   svc #0
    //   bx  lr
    const std::uint32_t sleep_code[] = {
        0xe3a070a2u,
        0xe3a01000u,
        0xef000000u,
        0xe12fff1eu,
    };
    std::memcpy(arena.Ptr(kSleepFnAddr), sleep_code, sizeof(sleep_code));

    // 5 seconds sleep (so waiting without wakeup would take 5000 ms).
    WriteWord(arena, kFlagAddr, 0);
    WriteWord(arena, kTimespecAddr + 0, 5);  // tv_sec = 5
    WriteWord(arena, kTimespecAddr + 4, 0);  // tv_nsec = 0

    tessella::SetGuestSignalAction(kTestSig, kHandlerAddr, 0, 0, 0);
    Check(tessella::HasGuestSignalHandler(kTestSig), "SIGUSR1 guest handler installed");

    std::atomic<std::uint32_t> worker_tid{0};
    std::atomic<std::int32_t> sleep_ret{0};
    std::atomic<long long> elapsed_ms{0};

    std::thread sleeper([&]() {
        tessella::UnblockGuestSignalWakeup();
        tessella::RegisterLiveGuestThread(machine);
        const std::uint32_t tid = static_cast<std::uint32_t>(::gettid());
        worker_tid.store(tid, std::memory_order_release);

        const auto t0 = std::chrono::steady_clock::now();
        const std::uint32_t ret = machine.CallFunction(kSleepFnAddr, {kTimespecAddr});
        const auto t1 = std::chrono::steady_clock::now();

        sleep_ret.store(static_cast<std::int32_t>(ret), std::memory_order_release);
        elapsed_ms.store(
            std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count(),
            std::memory_order_release);
        tessella::UnregisterLiveGuestThread(machine);
    });

    while (worker_tid.load(std::memory_order_acquire) == 0) {
        std::this_thread::sleep_for(std::chrono::milliseconds(5));
    }
    // Wait deterministically until the worker has actually entered __NR_nanosleep (162)
    // so the signal arrives while the thread is asleep in the kernel, not before JIT entry.
    bool saw_worker = false;
    for (int i = 0; i < 400; ++i) {
        const auto live_before = tessella::LiveGuestThreads();
        for (const auto& st : live_before) {
            if (static_cast<std::uint32_t>(st.tid) == worker_tid.load() && st.syscall == 162) {
                saw_worker = true;
                break;
            }
        }
        if (saw_worker) {
            break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(5));
    }
    Check(saw_worker, "LiveGuestThreads reports sleeping guest worker in nanosleep");

    const bool sent = tessella::SendGuestSignal(worker_tid.load(), kTestSig);
    Check(sent, "SendGuestSignal queues signal on sleeping worker");
    sleeper.join();

    const long long slept = elapsed_ms.load();
    const std::uint32_t flag_after = ReadWord(arena, kFlagAddr);
    Check(slept < 1500, "sleeping guest thread woke well before 5s timeout");
    Check(flag_after == kSentinel, "guest ARM32 signal handler executed on waking thread");
    Check(sleep_ret.load() == -EINTR, "interrupted nanosleep returned -EINTR");

    // ---------------------------------------------------------------------
    // Test 2: chdir / getcwd and /proc/self/maps via GuestKernel syscalls
    // ---------------------------------------------------------------------
    constexpr std::uint32_t kSyscallFnAddr = kCodeBase + 0x0200;
    // Generic 4-arg ARM syscall trampoline: r0=r0, r1=r1, r2=r2, r7=r3 -> svc #0; bx lr
    const std::uint32_t syscall_code[] = {
        0xe1a07003u,  // mov r7, r3
        0xef000000u,  // svc #0
        0xe12fff1eu,  // bx lr
    };
    std::memcpy(arena.Ptr(kSyscallFnAddr), syscall_code, sizeof(syscall_code));

    constexpr std::uint32_t kPathBuf = kDataBase + 0x1000;
    constexpr std::uint32_t kOutBuf = kDataBase + 0x1200;
    const char* target_dir = "/data/local/tmp/";
    std::memcpy(arena.Ptr(kPathBuf), target_dir, std::strlen(target_dir) + 1);

    // __NR_chdir = 12
    const std::int32_t chdir_ret = static_cast<std::int32_t>(
        machine.CallFunction(kSyscallFnAddr, {kPathBuf, 0, 0, 12}));
    Check(chdir_ret == 0, "guest chdir(\"/data/local/tmp/\") succeeds");

    // __NR_getcwd = 183: undersized buffer must return -ERANGE
    const std::int32_t small_ret = static_cast<std::int32_t>(
        machine.CallFunction(kSyscallFnAddr, {kOutBuf, 4, 0, 183}));
    Check(small_ret == -ERANGE, "guest getcwd rejects undersized buffer with -ERANGE");

    std::memset(arena.Ptr(kOutBuf), 0, 128);
    const std::int32_t cwd_ret = static_cast<std::int32_t>(
        machine.CallFunction(kSyscallFnAddr, {kOutBuf, 128, 0, 183}));
    const std::string cwd_str(reinterpret_cast<const char*>(arena.Ptr(kOutBuf)));
    Check(cwd_ret == static_cast<std::int32_t>(cwd_str.size()) && cwd_str == "/data/local/tmp",
          "guest getcwd returns canonical path without trailing slash");

    // Allocate a guest anonymous mapping via GuestMemory so /proc/self/maps lists it.
    const std::uint32_t mapped_guest = kernel.Memory().Anonymous(0x4000);
    Check(mapped_guest != 0, "GuestMemory::Anonymous maps a 32-bit guest region");
    char expected_prefix[32];
    std::snprintf(expected_prefix, sizeof(expected_prefix), "%08x-", mapped_guest);

    // /proc/self/maps via __NR_openat (322), __NR_read (3), __NR_close (6)
    const char* maps_path = "/proc/self/maps";
    std::memcpy(arena.Ptr(kPathBuf), maps_path, std::strlen(maps_path) + 1);
    const std::int32_t maps_fd = static_cast<std::int32_t>(
        machine.CallFunction(kSyscallFnAddr, {static_cast<std::uint32_t>(-100), kPathBuf, 0, 322}));
    Check(maps_fd >= 0, "guest openat(\"/proc/self/maps\") succeeds");
    if (maps_fd >= 0) {
        std::memset(arena.Ptr(kOutBuf), 0, 2048);
        const std::int32_t nread = static_cast<std::int32_t>(machine.CallFunction(
            kSyscallFnAddr, {static_cast<std::uint32_t>(maps_fd), kOutBuf, 2047, 3}));
        const std::string maps_text(reinterpret_cast<const char*>(arena.Ptr(kOutBuf)),
                                    nread > 0 ? static_cast<std::size_t>(nread) : 0u);
        Check(nread > 0 && maps_text.find(expected_prefix) != std::string::npos,
              "/proc/self/maps exposes 32-bit guest arena ranges");
        machine.CallFunction(kSyscallFnAddr, {static_cast<std::uint32_t>(maps_fd), 0, 0, 6});
    }

    // ---------------------------------------------------------------------
    // Test 3: GLES 3.0 uniform block & transform feedback HLE registration
    // ---------------------------------------------------------------------
    tessella::HleRegistry hle(machine, arena, 0x00500000);
    tessella::RegisterGlesFunctions(hle);
    Check(hle.Prepare(&error), "HleRegistry::Prepare succeeds");
    Check(hle.Resolve("glGetUniformBlockIndex") != 0, "glGetUniformBlockIndex registered");
    Check(hle.Resolve("glGetActiveUniformBlockiv") != 0, "glGetActiveUniformBlockiv registered");
    Check(hle.Resolve("glGetActiveUniformBlockName") != 0, "glGetActiveUniformBlockName registered");
    Check(hle.Resolve("glGetActiveUniformsiv") != 0, "glGetActiveUniformsiv registered");
    Check(hle.Resolve("glTransformFeedbackVaryings") != 0, "glTransformFeedbackVaryings registered");

    printf("signal_sleep_test: %d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
