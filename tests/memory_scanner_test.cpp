// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Native contract test for Block 4: In-Game Memory Scanner & Editor over GuestArena.
// Validates exact search (Int32, Int16, Float), refinement (Increased/Changed/Unchanged/Decreased),
// ReadAddresses, Write, Freeze/UnfreezeAll, and SIGSEGV safety against PROT_NONE / unmapped pages.
#include <chrono>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <sys/mman.h>
#include <thread>
#include <unistd.h>
#include <vector>

#include "tessella/crash_handler.h"
#include "tessella/guest_arena.h"
#include "tessella/tessella_cheats.h"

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
    if (::sigprocmask(SIG_BLOCK, nullptr, &mask) != 0) return true;
    return sigismember(&mask, SIGSEGV) == 1;
}

}  // namespace

int main() {
    printf("memory_scanner_test\n");

    constexpr std::uint64_t kArenaBytes = 16u << 20;
    tessella::GuestArena arena(kArenaBytes);
    Check(arena.Ok(), "guest arena reserved");
    if (!arena.Ok()) return 1;

    tessella::InstallCrashHandler();
    tessella::SetCrashArena(arena.Base(), static_cast<std::size_t>(arena.Size()));

    const long page_raw = ::sysconf(_SC_PAGESIZE);
    const std::size_t page_size = page_raw > 0 ? static_cast<std::size_t>(page_raw) : 4096;

    constexpr std::uint32_t kDataPage = 0x00100000;
    constexpr std::uint32_t kProtectedPage = 0x00200000;
    constexpr std::uint32_t kReadOnlyPage = 0x00300000;
    constexpr std::uint32_t kUnmappedAddr = 0x00900000;

    Check(arena.Map(kDataPage, page_size), "map writable data page");
    Check(arena.Map(kProtectedPage, page_size), "map race-target page");
    Check(arena.Map(kReadOnlyPage, page_size), "map read-only page");
    Check(arena.Protect(kReadOnlyPage, page_size, false), "mark read-only page non-writable");

    // Seed Int32 values: two 100s (one will increase to 150, one stays 100), plus a Float and Int16.
    constexpr std::uint32_t kHpAddr = kDataPage + 0x0040;
    constexpr std::uint32_t kDecoyAddr = kDataPage + 0x0080;
    constexpr std::uint32_t kAmmoAddr = kDataPage + 0x00c0;
    constexpr std::uint32_t kStaminaAddr = kDataPage + 0x0100;

    const std::int32_t initial_hp = 100;
    std::memcpy(arena.Ptr(kHpAddr), &initial_hp, sizeof(initial_hp));
    std::memcpy(arena.Ptr(kDecoyAddr), &initial_hp, sizeof(initial_hp));
    const std::int16_t initial_ammo = 30;
    std::memcpy(arena.Ptr(kAmmoAddr), &initial_ammo, sizeof(initial_ammo));
    const float initial_stamina = 75.0f;
    std::memcpy(arena.Ptr(kStaminaAddr), &initial_stamina, sizeof(initial_stamina));

    // Flip kProtectedPage to PROT_NONE on the host while arena still considers it writable!
    Check(::mprotect(arena.Ptr(kProtectedPage), page_size, PROT_NONE) == 0,
          "flip race-target page to PROT_NONE");

    tessella::engine::cheats::SetArena(&arena);

    // 1. Exact Int32 search survives PROT_NONE page and skips read-only page.
    const long long n1 = tessella::engine::cheats::Search(
        4, tessella::engine::cheats::Compare::kEqual, 100);
    Check(n1 == 2, "Int32 exact search finds exactly 2 matches and survives PROT_NONE");
    Check(!IsSigsegvBlocked(), "SIGSEGV remains unblocked after search across PROT_NONE");

    // Mutate HP from 100 -> 150, keep decoy at 100.
    const std::int32_t bumped_hp = 150;
    std::memcpy(arena.Ptr(kHpAddr), &bumped_hp, sizeof(bumped_hp));

    // 2. Refine Increased -> narrows strictly to kHpAddr.
    const long long n2 = tessella::engine::cheats::Refine(
        tessella::engine::cheats::Compare::kIncreased, 0);
    Check(n2 == 1, "Refine(Increased) narrows candidates to 1");
    const auto hits = tessella::engine::cheats::Candidates(16);
    Check(hits.size() == 1 && hits[0].address == kHpAddr && hits[0].value == 150,
          "Candidates returns exact HP address and updated value");

    // 3. Write & ReadAddresses
    Check(tessella::engine::cheats::Write(kHpAddr, 4, 999), "Write updates HP to 999");
    long long read_back = 0;
    Check(tessella::engine::cheats::Read(kHpAddr, 4, &read_back) && read_back == 999,
          "Read confirms written value 999");

    const auto batch = tessella::engine::cheats::ReadAddresses(
        {kHpAddr, kProtectedPage + 4, kUnmappedAddr, kReadOnlyPage + 4}, 4);
    Check(batch.size() == 1 && batch[0].address == kHpAddr && batch[0].value == 999,
          "ReadAddresses safely filters out PROT_NONE, unmapped, and read-only addresses");

    // 4. Protection against invalid / PROT_NONE writes
    Check(!tessella::engine::cheats::Write(kProtectedPage + 4, 4, 42),
          "Write returns false safely on PROT_NONE page");
    Check(!tessella::engine::cheats::Write(kUnmappedAddr, 4, 42),
          "Write returns false safely on unmapped address");
    Check(!tessella::engine::cheats::Write(kReadOnlyPage + 4, 4, 42),
          "Write returns false safely on read-only page");
    Check(!IsSigsegvBlocked(), "SIGSEGV remains unblocked after guarded writes");

    // 5. Int16 and Float exact search + Changed refinement
    Check(tessella::engine::cheats::Search(2, tessella::engine::cheats::Compare::kEqual, 30) >= 1,
          "Int16 exact search locates ammo");
    const std::int16_t spent_ammo = 29;
    std::memcpy(arena.Ptr(kAmmoAddr), &spent_ammo, sizeof(spent_ammo));
    Check(tessella::engine::cheats::Refine(tessella::engine::cheats::Compare::kChanged, 0) == 1,
          "Int16 Refine(Changed) isolates ammo");

    Check(tessella::engine::cheats::Search(8, tessella::engine::cheats::Compare::kEqual, 75) == 1,
          "Float exact search locates stamina");

    // 6. Freeze & UnfreezeAll
    tessella::engine::cheats::Freeze(kHpAddr, 4, 777);
    const std::int32_t damage = 10;
    std::memcpy(arena.Ptr(kHpAddr), &damage, sizeof(damage));
    std::this_thread::sleep_for(std::chrono::milliseconds(260));
    Check(tessella::engine::cheats::Read(kHpAddr, 4, &read_back) && read_back == 777,
          "Freeze reapplies frozen value (777) after mutation");

    tessella::engine::cheats::UnfreezeAll();
    std::this_thread::sleep_for(std::chrono::milliseconds(160));
    std::memcpy(arena.Ptr(kHpAddr), &damage, sizeof(damage));
    std::this_thread::sleep_for(std::chrono::milliseconds(200));
    Check(tessella::engine::cheats::Read(kHpAddr, 4, &read_back) && read_back == 10,
          "UnfreezeAll stops rewriting value");

    tessella::engine::cheats::Reset();
    tessella::engine::cheats::SetArena(nullptr);

    printf("memory_scanner_test: %d failure(s)\n", failures);
    return failures == 0 ? 0 : 1;
}
