// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Tessella — ajustes por jogo lidos pelo HLE (destravar FPS, e próximos).
// Valores do processo inteiro: um processo hospeda um jogo por vez, e cada
// um é gravado pelo lado Java antes de o jogo começar.
#pragma once

#include <atomic>
#include <chrono>
#include <cstdint>
#include <mutex>
#include <thread>

namespace tessella::engine {

inline std::atomic<bool>& FpsUnlockFlag() {
    static std::atomic<bool> flag{false};
    return flag;
}

/** Se o limite de quadros do próprio jogo via eglSwapInterval é ignorado. */
inline bool FpsUnlocked() { return FpsUnlockFlag().load(std::memory_order_relaxed); }

inline void SetFpsUnlocked(bool on) { FpsUnlockFlag().store(on, std::memory_order_relaxed); }

inline std::atomic<int>& TargetFpsFlag() {
    static std::atomic<int> value{0};
    return value;
}

/** Trava real de FPS em eglSwapBuffers (0 = sem limite do container). */
inline int TargetFps() { return TargetFpsFlag().load(std::memory_order_relaxed); }

inline void SetTargetFps(int fps) {
    TargetFpsFlag().store(fps > 0 ? fps : 0, std::memory_order_relaxed);
}

inline std::atomic<std::uint64_t>& SwapCountFlag() {
    static std::atomic<std::uint64_t> count{0};
    return count;
}

inline std::uint64_t SwapCount() { return SwapCountFlag().load(std::memory_order_relaxed); }

inline void ResetSwapCount() { SwapCountFlag().store(0, std::memory_order_relaxed); }

inline std::uint64_t RecordSwap() {
    return SwapCountFlag().fetch_add(1, std::memory_order_relaxed) + 1;
}

inline std::atomic<int>& MeasuredFpsX10Flag() {
    static std::atomic<int> value{0};
    return value;
}

inline int MeasuredFpsX10() { return MeasuredFpsX10Flag().load(std::memory_order_relaxed); }

inline std::atomic<int>& SwapIntervalRequestedFlag() {
    static std::atomic<int> value{1};
    return value;
}

inline std::atomic<int>& SwapIntervalAppliedFlag() {
    static std::atomic<int> value{-1};
    return value;
}

inline std::atomic<bool>& SwapIntervalZeroRejectedFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline void RecordSwapInterval(int requested, int applied, bool zero_rejected) {
    SwapIntervalRequestedFlag().store(requested, std::memory_order_relaxed);
    SwapIntervalAppliedFlag().store(applied, std::memory_order_relaxed);
    if (zero_rejected) {
        SwapIntervalZeroRejectedFlag().store(true, std::memory_order_relaxed);
    }
}

inline std::atomic<bool>& MsaaAppliedFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline std::atomic<bool>& MsaaFallbackFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline void RecordMsaaResult(bool applied, bool fallback) {
    if (applied) {
        MsaaAppliedFlag().store(true, std::memory_order_relaxed);
    }
    if (fallback) {
        MsaaFallbackFlag().store(true, std::memory_order_relaxed);
    }
}

inline std::atomic<std::uint64_t>& AnisotropyAppliedCountFlag() {
    static std::atomic<std::uint64_t> value{0};
    return value;
}

inline std::atomic<bool>& AnisotropyRejectedFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline void RecordAnisotropyApplied() {
    AnisotropyAppliedCountFlag().fetch_add(1, std::memory_order_relaxed);
}

inline void RecordAnisotropyRejected() {
    AnisotropyRejectedFlag().store(true, std::memory_order_relaxed);
}

inline std::atomic<bool>& ImageEffectAppliedFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline std::atomic<bool>& ImageEffectEs1BlockedFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline std::atomic<bool>& ImageEffectFailedFlag() {
    static std::atomic<bool> value{false};
    return value;
}

inline void RecordImageEffectApplied() {
    ImageEffectAppliedFlag().store(true, std::memory_order_relaxed);
}

inline void RecordImageEffectEs1Blocked() {
    ImageEffectEs1BlockedFlag().store(true, std::memory_order_relaxed);
}

inline void RecordImageEffectFailed() {
    ImageEffectFailedFlag().store(true, std::memory_order_relaxed);
}

inline void ResetRuntimeDiagnostics() {
    MeasuredFpsX10Flag().store(0, std::memory_order_relaxed);
    SwapIntervalRequestedFlag().store(1, std::memory_order_relaxed);
    SwapIntervalAppliedFlag().store(-1, std::memory_order_relaxed);
    SwapIntervalZeroRejectedFlag().store(false, std::memory_order_relaxed);
    MsaaAppliedFlag().store(false, std::memory_order_relaxed);
    MsaaFallbackFlag().store(false, std::memory_order_relaxed);
    AnisotropyAppliedCountFlag().store(0, std::memory_order_relaxed);
    AnisotropyRejectedFlag().store(false, std::memory_order_relaxed);
    ImageEffectAppliedFlag().store(false, std::memory_order_relaxed);
    ImageEffectEs1BlockedFlag().store(false, std::memory_order_relaxed);
    ImageEffectFailedFlag().store(false, std::memory_order_relaxed);
}

/**
 * Conta o quadro apresentado, atualiza o FPS medido contínuo (~1.5s) e, se
 * [TargetFps] > 0, aplica espera precisa no steady_clock até o próximo instante.
 */
inline std::uint64_t PaceFrame() {
    const std::uint64_t swaps = RecordSwap();
    using Clock = std::chrono::steady_clock;
    const auto now_tp = Clock::now();
    const std::int64_t now_ns =
        std::chrono::duration_cast<std::chrono::nanoseconds>(now_tp.time_since_epoch()).count();
    {
        static std::atomic<std::int64_t> last_sample_ns{0};
        static std::atomic<std::uint64_t> last_sample_swaps{0};
        std::int64_t prev_ns = last_sample_ns.load(std::memory_order_relaxed);
        if (prev_ns == 0) {
            if (last_sample_ns.compare_exchange_strong(prev_ns, now_ns, std::memory_order_relaxed)) {
                last_sample_swaps.store(swaps, std::memory_order_relaxed);
            }
        } else if (now_ns - prev_ns >= 1'500'000'000LL) {
            if (last_sample_ns.compare_exchange_strong(prev_ns, now_ns, std::memory_order_relaxed)) {
                const std::uint64_t prev_swaps =
                    last_sample_swaps.exchange(swaps, std::memory_order_relaxed);
                const std::uint64_t delta = swaps >= prev_swaps ? (swaps - prev_swaps) : swaps;
                const double elapsed_s = static_cast<double>(now_ns - prev_ns) / 1'000'000'000.0;
                if (elapsed_s > 0.1) {
                    const int fps_x10 = static_cast<int>((static_cast<double>(delta) / elapsed_s) * 10.0 + 0.5);
                    // Ignore pause/background intervals (< 10 FPS) once active gameplay FPS
                    // was recorded so hitting Home or opening the drawer does not erase it.
                    const int current = MeasuredFpsX10Flag().load(std::memory_order_relaxed);
                    if (fps_x10 >= 100 || current == 0) {
                        MeasuredFpsX10Flag().store(fps_x10, std::memory_order_relaxed);
                    }
                }
            }
        }
    }
    const int target = TargetFps();
    thread_local std::int64_t t_next_frame_ns = 0;
    if (target <= 0) {
        t_next_frame_ns = 0;
        return swaps;
    }
    const std::int64_t period_ns = 1'000'000'000LL / target;
    if (t_next_frame_ns == 0 || now_ns - t_next_frame_ns > period_ns * 4) {
        t_next_frame_ns = now_ns + period_ns;
        return swaps;
    }
    if (now_ns < t_next_frame_ns) {
        std::this_thread::sleep_until(Clock::time_point(std::chrono::nanoseconds(t_next_frame_ns)));
    }
    t_next_frame_ns += period_ns;
    return swaps;
}

inline void ReadRuntimeDiagnostics(int out[12]) {
    const std::uint64_t swaps = SwapCount();
    const std::uint64_t aniso_cnt = AnisotropyAppliedCountFlag().load(std::memory_order_relaxed);
    out[0] = swaps > 2147483647ULL ? 2147483647 : static_cast<int>(swaps);
    out[1] = MeasuredFpsX10();
    out[2] = SwapIntervalRequestedFlag().load(std::memory_order_relaxed);
    out[3] = SwapIntervalAppliedFlag().load(std::memory_order_relaxed);
    out[4] = SwapIntervalZeroRejectedFlag().load(std::memory_order_relaxed) ? 1 : 0;
    out[5] = MsaaAppliedFlag().load(std::memory_order_relaxed) ? 1 : 0;
    out[6] = MsaaFallbackFlag().load(std::memory_order_relaxed) ? 1 : 0;
    out[7] = aniso_cnt > 2147483647ULL ? 2147483647 : static_cast<int>(aniso_cnt);
    out[8] = AnisotropyRejectedFlag().load(std::memory_order_relaxed) ? 1 : 0;
    out[9] = ImageEffectAppliedFlag().load(std::memory_order_relaxed) ? 1 : 0;
    out[10] = ImageEffectEs1BlockedFlag().load(std::memory_order_relaxed) ? 1 : 0;
    out[11] = ImageEffectFailedFlag().load(std::memory_order_relaxed) ? 1 : 0;
}

/** Amostra a cadência real de apresentação a cada 5 segundos quando há tweak ativo. */
inline bool SampleSwapCadence(std::uint64_t total_swaps, double* out_fps, int* out_target,
                              bool* out_unlock) {
    const int target = TargetFps();
    const bool unlocked = FpsUnlocked();
    if (target <= 0 && !unlocked) {
        return false;
    }
    using Clock = std::chrono::steady_clock;
    static std::mutex mutex;
    static Clock::time_point last_time = Clock::now();
    static std::uint64_t last_swaps = 0;
    const auto now = Clock::now();
    const std::lock_guard lock(mutex);
    const auto elapsed_ms =
        std::chrono::duration_cast<std::chrono::milliseconds>(now - last_time).count();
    if (elapsed_ms < 5000) {
        return false;
    }
    const std::uint64_t delta = total_swaps >= last_swaps ? total_swaps - last_swaps : total_swaps;
    *out_fps = static_cast<double>(delta) * 1000.0 / static_cast<double>(elapsed_ms);
    *out_target = target;
    *out_unlock = unlocked;
    last_time = now;
    last_swaps = total_swaps;
    return true;
}

inline std::atomic<int>& MsaaFlag() {
    static std::atomic<int> value{0};
    return value;
}

inline std::atomic<int>& AnisotropyFlag() {
    static std::atomic<int> value{0};
    return value;
}

inline std::atomic<int>& DisplayRefreshRateX10Flag() {
    static std::atomic<int> value{600};
    return value;
}

/** Refresh rate reported to guest Display.getRefreshRate() (Hz). */
inline float DisplayRefreshRate() {
    return static_cast<float>(DisplayRefreshRateX10Flag().load(std::memory_order_relaxed)) / 10.0f;
}

inline void SetDisplayRefreshRate(float hz) {
    const int x10 = hz > 1.0f ? static_cast<int>(hz * 10.0f + 0.5f) : 600;
    DisplayRefreshRateX10Flag().store(x10, std::memory_order_relaxed);
}

/** Amostras de MSAA forçadas na configuração EGL do jogo (0 = a do jogo). */
inline int Msaa() { return MsaaFlag().load(std::memory_order_relaxed); }
inline void SetMsaa(int samples) { MsaaFlag().store(samples, std::memory_order_relaxed); }

/** Filtro anisotrópico forçado nas texturas com mipmap (0 = o do jogo). */
inline int Anisotropy() { return AnisotropyFlag().load(std::memory_order_relaxed); }
inline void SetAnisotropy(int level) { AnisotropyFlag().store(level, std::memory_order_relaxed); }

}  // namespace tessella::engine
