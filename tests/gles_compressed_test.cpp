// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

// Verifies software S3TC (DXT1/DXT3/DXT5) and ETC1 texture decoding alongside
// live GLES 1.1 HLE dispatch (glCompressedTexImage2D -> libGLESv1_CM glTexImage2D
// + glGetError) against the device EGL/GLES1 driver in a pbuffer context.
#include <EGL/egl.h>
#include <GLES/gl.h>
#include <array>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "tessella/a32_machine.h"
#include "tessella/guest_arena.h"
#include "tessella/hle.h"
#include "tessella/host_gpu_quirks.h"
#include "tessella/tessella_tweaks.h"

namespace {

constexpr unsigned int kEtc1Rgb8Oes = 0x8d64;
constexpr unsigned int kPvrtcRgb4Bpp = 0x8c00;
constexpr unsigned int kPvrtcRgb2Bpp = 0x8c01;
constexpr unsigned int kPvrtcRgba4Bpp = 0x8c02;
constexpr unsigned int kPvrtcRgba2Bpp = 0x8c03;
constexpr unsigned int kDxt1Rgb = 0x83f0;
constexpr unsigned int kDxt1Rgba = 0x83f1;
constexpr unsigned int kDxt3Rgba = 0x83f2;
constexpr unsigned int kDxt5Rgba = 0x83f3;

int failures = 0;

void Check(bool condition, const char* what) {
    printf("  %s %s\n", condition ? "ok  " : "FAIL", what);
    if (!condition) {
        ++failures;
    }
}

bool PixelEquals(const unsigned char* p, unsigned char r, unsigned char g, unsigned char b,
                 unsigned char a) {
    return p[0] == r && p[1] == g && p[2] == b && p[3] == a;
}

void WriteLe16(unsigned char* dst, std::uint16_t v) {
    dst[0] = static_cast<unsigned char>(v & 0xffu);
    dst[1] = static_cast<unsigned char>((v >> 8) & 0xffu);
}

void WriteLe32(unsigned char* dst, std::uint32_t v) {
    dst[0] = static_cast<unsigned char>(v & 0xffu);
    dst[1] = static_cast<unsigned char>((v >> 8) & 0xffu);
    dst[2] = static_cast<unsigned char>((v >> 16) & 0xffu);
    dst[3] = static_cast<unsigned char>((v >> 24) & 0xffu);
}

std::uint32_t PackPvrtcOpaqueA(unsigned r5, unsigned g5, unsigned b4) {
    return 0x4000u | ((r5 & 0x1fu) << 9) | ((g5 & 0x1fu) << 4) | (b4 & 0x0fu);
}

std::uint32_t PackPvrtcTranslucentA(unsigned a3, unsigned r4, unsigned g4, unsigned b3) {
    return ((a3 & 0x7u) << 11) | ((r4 & 0xfu) << 7) | ((g4 & 0xfu) << 3) | (b3 & 0x7u);
}

std::uint32_t PackPvrtcOpaqueB(unsigned r5, unsigned g5, unsigned b5) {
    return 0x8000u | ((r5 & 0x1fu) << 10) | ((g5 & 0x1fu) << 5) | (b5 & 0x1fu);
}

std::uint32_t PackPvrtcColWord(unsigned mode, std::uint32_t colorA15, std::uint32_t colorB16) {
    return (mode & 1u) | ((colorA15 & 0x7fffu) << 1) | ((colorB16 & 0xffffu) << 16);
}

std::size_t PvrtcMortonIndex(int x, int y, int wx, int wy) {
    const unsigned min_dim = static_cast<unsigned>(std::min(wx, wy));
    unsigned ux = static_cast<unsigned>(x);
    unsigned uy = static_cast<unsigned>(y);
    std::size_t out = 0;
    unsigned src = 1;
    unsigned shift = 0;
    while (src < min_dim) {
        if ((uy & src) != 0) out |= std::size_t{1} << shift;
        ++shift;
        if ((ux & src) != 0) out |= std::size_t{1} << shift;
        ++shift;
        src <<= 1;
    }
    const unsigned extra = (wx < wy) ? uy : ux;
    return out | (static_cast<std::size_t>(extra & ~(min_dim - 1u)) << (shift / 2));
}

void TestS3tcAndEtc1Decoders() {
    printf("unit: DecodeCompressedTexture\n");

    // 1. DXT1 RGB (0x83f0), 4-color mode (c0=0xF800 red > c1=0x07E0 green).
    // Pixel 0..3 indices: 0, 1, 2, 3 -> lowest byte 0b11_10_01_00 = 0xE4.
    std::array<unsigned char, 8> dxt1_4color{};
    WriteLe16(dxt1_4color.data(), 0xF800);
    WriteLe16(dxt1_4color.data() + 2, 0x07E0);
    WriteLe32(dxt1_4color.data() + 4, 0x000000E4u);
    auto rgba = tessella::DecodeCompressedTexture(kDxt1Rgb, dxt1_4color.data(), dxt1_4color.size(), 4, 4);
    Check(rgba.size() == 64 &&
              PixelEquals(&rgba[0], 255, 0, 0, 255) &&
              PixelEquals(&rgba[4], 0, 255, 0, 255) &&
              PixelEquals(&rgba[8], 170, 85, 0, 255) &&
              PixelEquals(&rgba[12], 85, 170, 0, 255),
          "DXT1 4-color interpolation (c0 > c1)");

    // 2. DXT1 3-color mode (c0=0x001F blue <= c1=0xFFFF white):
    // 0x83f0 keeps A=255 for index 3; 0x83f1 yields punchthrough A=0 for index 3.
    std::array<unsigned char, 8> dxt1_3color{};
    WriteLe16(dxt1_3color.data(), 0x001F);
    WriteLe16(dxt1_3color.data() + 2, 0xFFFF);
    WriteLe32(dxt1_3color.data() + 4, 0x000000E4u);
    auto dxt1_rgb = tessella::DecodeCompressedTexture(kDxt1Rgb, dxt1_3color.data(), dxt1_3color.size(), 4, 4);
    auto dxt1_rgba = tessella::DecodeCompressedTexture(kDxt1Rgba, dxt1_3color.data(), dxt1_3color.size(), 4, 4);
    Check(dxt1_rgb.size() == 64 &&
              PixelEquals(&dxt1_rgb[8], 127, 127, 255, 255) &&
              PixelEquals(&dxt1_rgb[12], 0, 0, 0, 255),
          "DXT1_RGB (0x83f0) 3-color midpoint and opaque black index 3");
    Check(dxt1_rgba.size() == 64 &&
              PixelEquals(&dxt1_rgba[8], 127, 127, 255, 255) &&
              PixelEquals(&dxt1_rgba[12], 0, 0, 0, 0),
          "DXT1_RGBA (0x83f1) 3-color punchthrough alpha index 3");

    // 3. DXT3 (0x83f2): explicit 4-bit alpha nibbles + ALWAYS 4-color color interpolation
    // even when c0 <= c1 (c0=0x001F blue <= c1=0xF800 red).
    std::array<unsigned char, 16> dxt3{};
    dxt3[0] = 0x50;  // pixel 0 alpha=0x0 (0), pixel 1 alpha=0x5 (85)
    dxt3[1] = 0xFA;  // pixel 2 alpha=0xA (170), pixel 3 alpha=0xF (255)
    WriteLe16(dxt3.data() + 8, 0x001F);
    WriteLe16(dxt3.data() + 10, 0xF800);
    WriteLe32(dxt3.data() + 12, 0x000000E4u);
    auto dxt3_rgba = tessella::DecodeCompressedTexture(kDxt3Rgba, dxt3.data(), dxt3.size(), 4, 4);
    Check(dxt3_rgba.size() == 64 &&
              PixelEquals(&dxt3_rgba[0], 0, 0, 255, 0) &&
              PixelEquals(&dxt3_rgba[4], 255, 0, 0, 85) &&
              PixelEquals(&dxt3_rgba[8], 85, 0, 170, 170) &&
              PixelEquals(&dxt3_rgba[12], 170, 0, 85, 255),
          "DXT3 explicit 4-bit alpha and forced 4-color interpolation when c0 <= c1");

    // 4a. DXT5 (0x83f3): 8-alpha interpolation branch (a0=210 > a1=0) across 48-bit index packing.
    std::array<unsigned char, 16> dxt5_a{};
    dxt5_a[0] = 210;
    dxt5_a[1] = 0;
    // Pixels 0..7 = alpha indices 0..7: 0 + (1<<3) + (2<<6) + (3<<9) + (4<<12) + (5<<15) + (6<<18) + (7<<21)
    const std::uint64_t a_indices =
        0ull | (1ull << 3) | (2ull << 6) | (3ull << 9) |
        (4ull << 12) | (5ull << 15) | (6ull << 18) | (7ull << 21);
    for (int i = 0; i < 6; ++i) {
        dxt5_a[2 + i] = static_cast<unsigned char>((a_indices >> (8 * i)) & 0xffu);
    }
    WriteLe16(dxt5_a.data() + 8, 0x0000);
    WriteLe16(dxt5_a.data() + 10, 0xFFFF);
    WriteLe32(dxt5_a.data() + 12, 0u);  // all color index 0 (black)
    auto dxt5_rgba_a = tessella::DecodeCompressedTexture(kDxt5Rgba, dxt5_a.data(), dxt5_a.size(), 4, 4);
    Check(dxt5_rgba_a.size() == 64 &&
              dxt5_rgba_a[0 * 4 + 3] == 210 &&
              dxt5_rgba_a[1 * 4 + 3] == 0 &&
              dxt5_rgba_a[2 * 4 + 3] == 180 &&
              dxt5_rgba_a[3 * 4 + 3] == 150 &&
              dxt5_rgba_a[4 * 4 + 3] == 120 &&
              dxt5_rgba_a[5 * 4 + 3] == 90 &&
              dxt5_rgba_a[6 * 4 + 3] == 60 &&
              dxt5_rgba_a[7 * 4 + 3] == 30,
          "DXT5 8-alpha interpolation branch (a0 > a1)");

    // 4b. DXT5 (0x83f3): 6-alpha + 0/255 branch (a0=0 <= a1=100) and c0 <= c1 4-color RGB.
    std::array<unsigned char, 16> dxt5_b{};
    dxt5_b[0] = 0;
    dxt5_b[1] = 100;
    // Pixels 0..7 = alpha indices 0, 1, 2, 3, 4, 5, 6, 7.
    for (int i = 0; i < 6; ++i) {
        dxt5_b[2 + i] = static_cast<unsigned char>((a_indices >> (8 * i)) & 0xffu);
    }
    WriteLe16(dxt5_b.data() + 8, 0x001F);
    WriteLe16(dxt5_b.data() + 10, 0xF800);
    WriteLe32(dxt5_b.data() + 12, 0x000000E4u);
    auto dxt5_rgba_b = tessella::DecodeCompressedTexture(kDxt5Rgba, dxt5_b.data(), dxt5_b.size(), 4, 4);
    Check(dxt5_rgba_b.size() == 64 &&
              dxt5_rgba_b[2 * 4 + 3] == 20 &&
              dxt5_rgba_b[5 * 4 + 3] == 80 &&
              dxt5_rgba_b[6 * 4 + 3] == 0 &&
              dxt5_rgba_b[7 * 4 + 3] == 255 &&
              dxt5_rgba_b[3 * 4 + 0] == 170 &&
              dxt5_rgba_b[3 * 4 + 2] == 85,
          "DXT5 6-alpha + 0/255 branch (a0 <= a1) and forced 4-color RGB");

    // 5. Small/NPOT mip dimensions (1x1, 2x2, 5x3) and boundary checks.
    auto mip1x1 = tessella::DecodeCompressedTexture(kDxt1Rgb, dxt1_4color.data(), dxt1_4color.size(), 1, 1);
    auto mip2x2 = tessella::DecodeCompressedTexture(kDxt1Rgb, dxt1_4color.data(), dxt1_4color.size(), 2, 2);
    std::vector<unsigned char> blocks4(4 * 8, 0);
    std::memcpy(blocks4.data() + 3 * 8, dxt1_4color.data(), 8);  // block (1,1) has red/green/etc
    auto npot = tessella::DecodeCompressedTexture(kDxt1Rgb, blocks4.data(), blocks4.size(), 5, 5);
    Check(mip1x1.size() == 4 && PixelEquals(&mip1x1[0], 255, 0, 0, 255) &&
              mip2x2.size() == 16 && PixelEquals(&mip2x2[4], 0, 255, 0, 255) &&
              npot.size() == 100 && PixelEquals(&npot[(4 * 5 + 4) * 4], 255, 0, 0, 255),
          "S3TC sub-block/NPOT dimensions (1x1, 2x2, 5x5)");

    Check(tessella::DecodeCompressedTexture(kDxt1Rgb, dxt1_4color.data(), 7, 4, 4).empty() &&
              tessella::DecodeCompressedTexture(kDxt5Rgba, dxt5_a.data(), 15, 4, 4).empty() &&
              tessella::DecodeCompressedTexture(kDxt1Rgb, dxt1_4color.data(), 8, 0, 4).empty() &&
              tessella::DecodeCompressedTexture(0xDEADu, dxt1_4color.data(), 8, 4, 4).empty(),
          "Decoder rejects truncated input, invalid dimensions, and unknown formats");

    // 6. ETC1 basic sanity: all-zero 64-bit block decodes to 4x4 opaque pixels.
    std::array<unsigned char, 8> etc1_zero{};
    auto etc1_rgba = tessella::DecodeCompressedTexture(kEtc1Rgb8Oes, etc1_zero.data(), etc1_zero.size(), 4, 4);
    Check(etc1_rgba.size() == 64 && etc1_rgba[3] == 255 && etc1_rgba[63] == 255,
          "ETC1 basic decode sanity");
}

void TestPvrtcDecoders() {
    printf("unit: DecodeCompressedTexture (PVRTC1)\n");

    // 1. 4bpp RGB (0x8c00), 8x8 (2x2 blocks = 32 bytes), mode=0:
    // uniform red ColorA=(31,0,0), green ColorB=(0,31,0), mod row 0 pixels 0..3 -> 0,1,2,3 (0xE4).
    std::array<unsigned char, 32> pvrtc4_rgb{};
    const std::uint32_t col_rg_mode0 =
        PackPvrtcColWord(0, PackPvrtcOpaqueA(31, 0, 0), PackPvrtcOpaqueB(0, 31, 0));
    for (int i = 0; i < 4; ++i) {
        WriteLe32(pvrtc4_rgb.data() + i * 8, i == 0 ? 0x000000E4u : 0u);
        WriteLe32(pvrtc4_rgb.data() + i * 8 + 4, col_rg_mode0);
    }
    auto p4_rgb =
        tessella::DecodeCompressedTexture(kPvrtcRgb4Bpp, pvrtc4_rgb.data(), pvrtc4_rgb.size(), 8, 8);
    Check(p4_rgb.size() == 8 * 8 * 4 &&
              PixelEquals(&p4_rgb[0], 255, 0, 0, 255) &&
              PixelEquals(&p4_rgb[4], 159, 95, 0, 255) &&
              PixelEquals(&p4_rgb[8], 95, 159, 0, 255) &&
              PixelEquals(&p4_rgb[12], 0, 255, 0, 255),
          "PVRTC1 4bpp RGB (0x8c00) 4-step modulation weights {0,3,5,8}");

    // 2. 4bpp RGBA (0x8c02), 8x8, translucent ColorA (a3=3 -> 109, r4=15 -> 255, g4=0, b3=0)
    // and opaque cyan ColorB (0, 31, 31), mode=1 punchthrough at pixel (2, 0) (idx=2).
    std::array<unsigned char, 32> pvrtc4_rgba{};
    const std::uint32_t col_rgba_mode1 =
        PackPvrtcColWord(1, PackPvrtcTranslucentA(3, 15, 0, 0), PackPvrtcOpaqueB(0, 31, 31));
    for (int i = 0; i < 4; ++i) {
        WriteLe32(pvrtc4_rgba.data() + i * 8, i == 0 ? 0x000000E4u : 0u);
        WriteLe32(pvrtc4_rgba.data() + i * 8 + 4, col_rgba_mode1);
    }
    auto p4_rgba = tessella::DecodeCompressedTexture(kPvrtcRgba4Bpp, pvrtc4_rgba.data(),
                                                   pvrtc4_rgba.size(), 8, 8);
    Check(p4_rgba.size() == 8 * 8 * 4 &&
              PixelEquals(&p4_rgba[0], 255, 0, 0, 109) &&
              PixelEquals(&p4_rgba[4], 127, 127, 127, 182) &&
              PixelEquals(&p4_rgba[8], 127, 127, 127, 0) &&
              PixelEquals(&p4_rgba[12], 0, 255, 255, 255),
          "PVRTC1 4bpp RGBA (0x8c02) translucent blend and mode=1 punchthrough alpha");

    // 3. 2bpp RGB (0x8c01), 16x8 (2x2 blocks = 32 bytes), mode=0 (1bpp).
    std::array<unsigned char, 32> pvrtc2_mode0{};
    const std::uint32_t col_bw_mode0 =
        PackPvrtcColWord(0, PackPvrtcOpaqueA(0, 0, 0), PackPvrtcOpaqueB(31, 31, 31));
    for (int i = 0; i < 4; ++i) {
        WriteLe32(pvrtc2_mode0.data() + i * 8, i == 0 ? 0x00000002u : 0u);
        WriteLe32(pvrtc2_mode0.data() + i * 8 + 4, col_bw_mode0);
    }
    auto p2_m0 = tessella::DecodeCompressedTexture(kPvrtcRgb2Bpp, pvrtc2_mode0.data(),
                                                 pvrtc2_mode0.size(), 16, 8);
    Check(p2_m0.size() == 16 * 8 * 4 &&
              PixelEquals(&p2_m0[0], 0, 0, 0, 255) &&
              PixelEquals(&p2_m0[4], 255, 255, 255, 255),
          "PVRTC1 2bpp RGB (0x8c01) mode=0 1bpp selection");

    // 4. 2bpp RGBA (0x8c03), 16x8, mode=1 checkerboard: even pixel (0,0)=idx 3 (weight 8 -> white),
    // neighbors=idx 0 (weight 0 -> transparent black) -> odd pixel (1,0) averages (8+0+0+0+2)/4=2.
    std::array<unsigned char, 32> pvrtc2_m1{};
    const std::uint32_t col_tc_mode1 =
        PackPvrtcColWord(1, PackPvrtcTranslucentA(0, 0, 0, 0), PackPvrtcOpaqueB(31, 31, 31));
    for (int i = 0; i < 4; ++i) {
        WriteLe32(pvrtc2_m1.data() + i * 8, i == 0 ? 0x00000003u : 0u);
        WriteLe32(pvrtc2_m1.data() + i * 8 + 4, col_tc_mode1);
    }
    auto p2_m1 =
        tessella::DecodeCompressedTexture(kPvrtcRgba2Bpp, pvrtc2_m1.data(), pvrtc2_m1.size(), 16, 8);
    Check(p2_m1.size() == 16 * 8 * 4 &&
              PixelEquals(&p2_m1[0], 255, 255, 255, 255) &&
              PixelEquals(&p2_m1[4], 63, 63, 63, 63),
          "PVRTC1 2bpp RGBA (0x8c03) mode=1 checkerboard neighbor interpolation");

    // 5. Non-square 32x8 2bpp (4x2 blocks = 64 bytes) exercises excess X Morton bits:
    // give block (2,0) pure green and block (3,0) pure blue; sample centers x=20 and x=28.
    std::array<unsigned char, 64> nonsquare{};
    const std::uint32_t col_green =
        PackPvrtcColWord(0, PackPvrtcOpaqueA(0, 31, 0), PackPvrtcOpaqueB(0, 31, 0));
    const std::uint32_t col_blue =
        PackPvrtcColWord(0, PackPvrtcOpaqueA(0, 0, 15), PackPvrtcOpaqueB(0, 0, 31));
    const std::uint32_t col_red =
        PackPvrtcColWord(0, PackPvrtcOpaqueA(31, 0, 0), PackPvrtcOpaqueB(31, 0, 0));
    for (int by = 0; by < 2; ++by) {
        for (int bx = 0; bx < 4; ++bx) {
            const std::size_t idx = PvrtcMortonIndex(bx, by, 4, 2);
            const std::uint32_t c = (bx == 2) ? col_green : (bx == 3 ? col_blue : col_red);
            WriteLe32(nonsquare.data() + idx * 8, 0u);
            WriteLe32(nonsquare.data() + idx * 8 + 4, c);
        }
    }
    auto p_ns =
        tessella::DecodeCompressedTexture(kPvrtcRgb2Bpp, nonsquare.data(), nonsquare.size(), 32, 8);
    const std::size_t row2 = 2u * 32u * 4u;
    Check(p_ns.size() == 32 * 8 * 4 &&
              PixelEquals(&p_ns[row2 + 20u * 4u], 0, 255, 0, 255) &&
              PixelEquals(&p_ns[row2 + 28u * 4u], 0, 0, 255, 255),
          "PVRTC1 non-square 32x8 (4x2 blocks) Morton twiddling places blocks accurately");

    // 6. Small mipmaps (1x1, 2x2, 4x4 with 32-byte floor) and truncated rejection.
    auto mip1 =
        tessella::DecodeCompressedTexture(kPvrtcRgb4Bpp, pvrtc4_rgb.data(), pvrtc4_rgb.size(), 1, 1);
    auto mip2 =
        tessella::DecodeCompressedTexture(kPvrtcRgb4Bpp, pvrtc4_rgb.data(), pvrtc4_rgb.size(), 2, 2);
    auto mip4 =
        tessella::DecodeCompressedTexture(kPvrtcRgb4Bpp, pvrtc4_rgb.data(), pvrtc4_rgb.size(), 4, 4);
    auto bad_sz =
        tessella::DecodeCompressedTexture(kPvrtcRgb4Bpp, pvrtc4_rgb.data(), 31, 4, 4);
    Check(mip1.size() == 4 && mip2.size() == 16 && mip4.size() == 64 && bad_sz.empty(),
          "PVRTC1 small mipmaps (1x1/2x2/4x4, 32-byte floor) succeed and truncated fails cleanly");
}

void TestGles1HleUploadAndRender() {
    printf("device: GLES 1.1 HLE glCompressedTexImage2D + render\n");

    const EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    const EGLint config_attrs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_NONE,
    };
    const EGLint surface_attrs[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    const EGLint context_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, 1, EGL_NONE};
    EGLConfig config = nullptr;
    EGLint num_configs = 0;
    if (!eglInitialize(display, nullptr, nullptr) ||
        !eglChooseConfig(display, config_attrs, &config, 1, &num_configs) || num_configs == 0) {
        Check(false, "EGL ES1 pbuffer config available");
        return;
    }
    const EGLSurface surface = eglCreatePbufferSurface(display, config, surface_attrs);
    const EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, context_attrs);
    if (surface == EGL_NO_SURFACE || context == EGL_NO_CONTEXT ||
        !eglMakeCurrent(display, surface, surface, context)) {
        Check(false, "EGL ES1 pbuffer context made current");
        return;
    }
    printf("  driver: %s, %s\n", glGetString(GL_RENDERER), glGetString(GL_VERSION));

    tessella::GuestArena arena(64u << 20);
    Check(arena.Ok(), "guest arena created for HLE test");
    if (!arena.Ok()) {
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroyContext(display, context);
        eglDestroySurface(display, surface);
        eglTerminate(display);
        return;
    }

    constexpr std::uint32_t kTrapAddr = 0x00100000;
    constexpr std::uint32_t kDataAddr = 0x00200000;
    constexpr std::uint32_t kStackBase = 0x00300000;
    constexpr std::uint32_t kStackTop = 0x00310000;
    constexpr std::uint32_t kStubBase = 0x00800000;
    Check(arena.Map(kTrapAddr, 4096) && arena.Map(kDataAddr, 4096) &&
              arena.Map(kStackBase, kStackTop - kStackBase),
          "mapped guest trap, data, and stack pages");
    const std::uint32_t svc0 = 0xEF000000u;
    std::memcpy(arena.Ptr(kTrapAddr), &svc0, sizeof(svc0));

    tessella::A32Machine machine(arena);
    machine.SetReturnTrap(kTrapAddr);
    machine.SetSp(kStackTop);

    tessella::HleRegistry registry(machine, arena, kStubBase);
    tessella::RegisterGlesFunctions(registry);
    std::string prepare_error;
    const bool prepared = registry.Prepare(&prepare_error);
    if (!prepared) {
        printf("    prepare error: %s\n", prepare_error.c_str());
    }
    Check(prepared, "HLE registry prepared");

    const std::uint32_t fn_compressed = registry.Resolve("glCompressedTexImage2D");
    const std::uint32_t fn_get_error = registry.Resolve("glGetError");
    const std::uint32_t fn_pixel_store = registry.Resolve("glPixelStorei");
    const std::uint32_t fn_tex_image = registry.Resolve("glTexImage2D");
    const std::uint32_t fn_tex_param_i = registry.Resolve("glTexParameteri");
    const std::uint32_t fn_enable = registry.Resolve("glEnable");
    const std::uint32_t fn_disable = registry.Resolve("glDisable");
    const std::uint32_t fn_is_enabled = registry.Resolve("glIsEnabled");
    const std::uint32_t fn_get_string = registry.Resolve("glGetString");
    const std::uint32_t fn_get_integerv = registry.Resolve("glGetIntegerv");
    Check(fn_compressed != 0 && fn_get_error != 0 && fn_pixel_store != 0 &&
              fn_tex_image != 0 && fn_tex_param_i != 0 && fn_enable != 0 &&
              fn_disable != 0 && fn_is_enabled != 0 && fn_get_string != 0 &&
              fn_get_integerv != 0,
          "resolved GLES1 HLE stubs (compressed, pixelStore, texImage, texParam, enable, queries)");

    // Verify HLE advertises GL_IMG_texture_compression_pvrtc & S3TC alongside formats 0x8c00..0x8c03.
    const std::uint32_t ext_guest_addr = machine.CallFunction(fn_get_string, {GL_EXTENSIONS});
    const char* ext_str = ext_guest_addr != 0
                              ? reinterpret_cast<const char*>(arena.Ptr(ext_guest_addr))
                              : "";
    int fmt_count = 0;
    machine.CallFunction(fn_get_integerv, {0x86a2u /* GL_NUM_COMPRESSED_TEXTURE_FORMATS */, kDataAddr + 512});
    std::memcpy(&fmt_count, arena.Ptr(kDataAddr + 512), sizeof(int));
    std::vector<int> fmt_list(fmt_count > 0 && fmt_count <= 96 ? fmt_count : 0, 0);
    bool has_all_pvrtc_fmts = !fmt_list.empty();
    if (!fmt_list.empty()) {
        machine.CallFunction(fn_get_integerv, {0x86a3u /* GL_COMPRESSED_TEXTURE_FORMATS */, kDataAddr + 576});
        std::memcpy(fmt_list.data(), arena.Ptr(kDataAddr + 576), fmt_list.size() * sizeof(int));
        for (unsigned target_fmt : {kPvrtcRgb4Bpp, kPvrtcRgb2Bpp, kPvrtcRgba4Bpp, kPvrtcRgba2Bpp}) {
            bool found = false;
            for (int f : fmt_list) {
                if (static_cast<unsigned>(f) == target_fmt) {
                    found = true;
                    break;
                }
            }
            if (!found) has_all_pvrtc_fmts = false;
        }
    }
    const std::size_t ext_len = std::strlen(ext_str);
    Check(std::strstr(ext_str, "GL_IMG_texture_compression_pvrtc") != nullptr &&
              std::strstr(ext_str, "GL_EXT_texture_compression_s3tc") != nullptr &&
              std::strstr(ext_str, "GL_AMD_compressed_ATC_texture ") != nullptr &&
              ext_len > 0 && ext_str[ext_len - 1] == ' ' &&
              has_all_pvrtc_fmts,
          "GLES1 HLE advertises PVRTC, S3TC, ATC with trailing space delimiter, and 0x8c00..0x8c03");

    // Solid green 4x4 DXT1 RGB block (c0 = 0x07E0, c1 = 0x0000, all index 0).
    std::array<unsigned char, 8> solid_green_dxt1{};
    WriteLe16(solid_green_dxt1.data(), 0x07E0);
    WriteLe16(solid_green_dxt1.data() + 2, 0x0000);
    std::memcpy(arena.Ptr(kDataAddr), solid_green_dxt1.data(), solid_green_dxt1.size());

    // Solid blue 4x4 DXT3 block (alpha=0xff, color c0=0x001F, all index 0).
    std::array<unsigned char, 16> solid_blue_dxt3{};
    std::memset(solid_blue_dxt3.data(), 0xFF, 8);
    WriteLe16(solid_blue_dxt3.data() + 8, 0x001F);
    WriteLe16(solid_blue_dxt3.data() + 10, 0x0000);
    std::memcpy(arena.Ptr(kDataAddr + 64), solid_blue_dxt3.data(), solid_blue_dxt3.size());

    // Solid magenta 4x4 DXT5 block (alpha=0xff, color c0=0xF81F, all index 0).
    std::array<unsigned char, 16> solid_magenta_dxt5{};
    solid_magenta_dxt5[0] = 255;
    solid_magenta_dxt5[1] = 255;
    WriteLe16(solid_magenta_dxt5.data() + 8, 0xF81F);
    WriteLe16(solid_magenta_dxt5.data() + 10, 0x0000);
    std::memcpy(arena.Ptr(kDataAddr + 128), solid_magenta_dxt5.data(), solid_magenta_dxt5.size());

    GLuint textures[3] = {};
    glGenTextures(3, textures);
    Check(textures[0] != 0 && glGetError() == GL_NO_ERROR, "generated ES1 textures cleanly");

    const auto draw_and_sample = [](GLuint tex, unsigned char* out_rgba) {
        glBindTexture(GL_TEXTURE_2D, tex);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glEnable(GL_TEXTURE_2D);
        glMatrixMode(GL_PROJECTION);
        glLoadIdentity();
        glOrthof(-1.f, 1.f, -1.f, 1.f, -1.f, 1.f);
        glMatrixMode(GL_MODELVIEW);
        glLoadIdentity();
        glClearColor(0.f, 0.f, 0.f, 1.f);
        glClear(GL_COLOR_BUFFER_BIT);
        static const GLfloat verts[] = {-1.f, -1.f, 1.f, -1.f, -1.f, 1.f, 1.f, 1.f};
        static const GLfloat uvs[] = {0.f, 0.f, 1.f, 0.f, 0.f, 1.f, 1.f, 1.f};
        glEnableClientState(GL_VERTEX_ARRAY);
        glEnableClientState(GL_TEXTURE_COORD_ARRAY);
        glVertexPointer(2, GL_FLOAT, 0, verts);
        glTexCoordPointer(2, GL_FLOAT, 0, uvs);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        glReadPixels(8, 8, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, out_rgba);
        glDisableClientState(GL_TEXTURE_COORD_ARRAY);
        glDisableClientState(GL_VERTEX_ARRAY);
    };

    // Upload & draw DXT1 green via HLE stub.
    glBindTexture(GL_TEXTURE_2D, textures[0]);
    machine.CallFunction(fn_compressed,
                         {GL_TEXTURE_2D, 0, kDxt1Rgb, 4, 4, 0, 8, kDataAddr});
    const std::uint32_t err1 = machine.CallFunction(fn_get_error, {});
    unsigned char px1[4] = {};
    draw_and_sample(textures[0], px1);
    Check(err1 == GL_NO_ERROR && glGetError() == GL_NO_ERROR &&
              px1[0] <= 4 && px1[1] >= 250 && px1[2] <= 4,
          "GLES1 HLE DXT1 upload succeeds (glGetError==0) and samples green instead of white");

    // Upload & draw DXT3 blue via HLE stub.
    glBindTexture(GL_TEXTURE_2D, textures[1]);
    machine.CallFunction(fn_compressed,
                         {GL_TEXTURE_2D, 0, kDxt3Rgba, 4, 4, 0, 16, kDataAddr + 64});
    const std::uint32_t err2 = machine.CallFunction(fn_get_error, {});
    unsigned char px2[4] = {};
    draw_and_sample(textures[1], px2);
    Check(err2 == GL_NO_ERROR && glGetError() == GL_NO_ERROR &&
              px2[0] <= 4 && px2[1] <= 4 && px2[2] >= 250,
          "GLES1 HLE DXT3 upload succeeds (glGetError==0) and samples blue instead of white");

    // Upload & draw DXT5 magenta via HLE stub.
    glBindTexture(GL_TEXTURE_2D, textures[2]);
    machine.CallFunction(fn_compressed,
                         {GL_TEXTURE_2D, 0, kDxt5Rgba, 4, 4, 0, 16, kDataAddr + 128});
    const std::uint32_t err3 = machine.CallFunction(fn_get_error, {});
    unsigned char px3[4] = {};
    draw_and_sample(textures[2], px3);
    Check(err3 == GL_NO_ERROR && glGetError() == GL_NO_ERROR &&
              px3[0] >= 250 && px3[1] <= 4 && px3[2] >= 250,
          "GLES1 HLE DXT5 upload succeeds (glGetError==0) and samples magenta instead of white");

    // Verify GLES 1.1 HLE routes glPixelStorei to libGLESv1_CM (odd-width RGB texture upload)
    // and ForceAnisotropy triggers zero GL errors on ES1 contexts.
    GLuint extra_tex = 0;
    glGenTextures(1, &extra_tex);
    glBindTexture(GL_TEXTURE_2D, extra_tex);
    machine.CallFunction(fn_pixel_store, {GL_UNPACK_ALIGNMENT, 1u});
    const GLenum err_ps = glGetError();
    GLint unpack_align = 0;
    glGetIntegerv(GL_UNPACK_ALIGNMENT, &unpack_align);
    // Odd width 3x2 GL_RGB (9 bytes per row * 2 rows = 18 bytes) requires alignment=1;
    // alignment=4 expects 12*2=24 bytes and either reads past buffer or stripes rows.
    std::array<unsigned char, 18> cyan_rgb{};
    for (std::size_t i = 0; i < cyan_rgb.size(); i += 3) {
        cyan_rgb[i + 0] = 0;
        cyan_rgb[i + 1] = 255;
        cyan_rgb[i + 2] = 255;
    }
    std::memcpy(arena.Ptr(kDataAddr + 256), cyan_rgb.data(), cyan_rgb.size());
    tessella::engine::SetAnisotropy(8);
    machine.CallFunction(fn_tex_param_i,
                         {GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR});
    machine.CallFunction(fn_tex_param_i,
                         {GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST});
    machine.CallFunction(fn_tex_image,
                         {GL_TEXTURE_2D, 0, GL_RGB, 3, 2, 0, GL_RGB, GL_UNSIGNED_BYTE,
                          kDataAddr + 256});
    unsigned char px4[4] = {};
    draw_and_sample(extra_tex, px4);
    const std::uint32_t err4 = machine.CallFunction(fn_get_error, {});
    tessella::engine::SetAnisotropy(0);
    glDeleteTextures(1, &extra_tex);
    Check(unpack_align == 1 && err_ps == GL_NO_ERROR && err4 == GL_NO_ERROR &&
              glGetError() == GL_NO_ERROR && px4[0] == 0 && px4[1] == 255 && px4[2] == 255,
          "GLES1 HLE glPixelStorei(UNPACK_ALIGNMENT, 1) + 3x2 RGB + ForceAnisotropy zero error");

    // Verify GLES 1.1 HLE live PVRTC 4bpp RGB & 2bpp RGBA upload + sample.
    std::array<unsigned char, 32> live_p4_yellow{};
    const std::uint32_t col_yellow =
        PackPvrtcColWord(0, PackPvrtcOpaqueA(31, 31, 0), PackPvrtcOpaqueB(31, 31, 0));
    for (int i = 0; i < 4; ++i) {
        WriteLe32(live_p4_yellow.data() + i * 8, 0u);
        WriteLe32(live_p4_yellow.data() + i * 8 + 4, col_yellow);
    }
    std::memcpy(arena.Ptr(kDataAddr + 1024), live_p4_yellow.data(), live_p4_yellow.size());

    std::array<unsigned char, 32> live_p2_cyan{};
    const std::uint32_t col_cyan =
        PackPvrtcColWord(0, PackPvrtcTranslucentA(7, 0, 15, 7), PackPvrtcOpaqueB(0, 31, 31));
    for (int i = 0; i < 4; ++i) {
        WriteLe32(live_p2_cyan.data() + i * 8, 0xffffffffu);
        WriteLe32(live_p2_cyan.data() + i * 8 + 4, col_cyan);
    }
    std::memcpy(arena.Ptr(kDataAddr + 1088), live_p2_cyan.data(), live_p2_cyan.size());

    GLuint pvrtc_tex[2] = {};
    glGenTextures(2, pvrtc_tex);
    glBindTexture(GL_TEXTURE_2D, pvrtc_tex[0]);
    machine.CallFunction(fn_compressed,
                         {GL_TEXTURE_2D, 0, kPvrtcRgb4Bpp, 8, 8, 0, 32, kDataAddr + 1024});
    const std::uint32_t err_p4 = machine.CallFunction(fn_get_error, {});
    unsigned char px_p4[4] = {};
    draw_and_sample(pvrtc_tex[0], px_p4);

    glBindTexture(GL_TEXTURE_2D, pvrtc_tex[1]);
    machine.CallFunction(fn_compressed,
                         {GL_TEXTURE_2D, 0, kPvrtcRgba2Bpp, 16, 8, 0, 32, kDataAddr + 1088});
    const std::uint32_t err_p2 = machine.CallFunction(fn_get_error, {});
    unsigned char px_p2[4] = {};
    draw_and_sample(pvrtc_tex[1], px_p2);
    glDeleteTextures(2, pvrtc_tex);
    Check(err_p4 == GL_NO_ERROR && err_p2 == GL_NO_ERROR && glGetError() == GL_NO_ERROR &&
              px_p4[0] >= 250 && px_p4[1] >= 250 && px_p4[2] <= 4 &&
              px_p2[0] <= 4 && px_p2[1] >= 250 && px_p2[2] >= 250,
          "GLES1 HLE PVRTC 4bpp/2bpp upload succeeds and samples yellow/cyan accurately");

    // Verify GLES 1.1 fixed-function cap GL_ALPHA_TEST routes to libGLESv1_CM, not libGLESv2.
    machine.CallFunction(fn_enable, {GL_ALPHA_TEST});
    const std::uint32_t alpha_on = machine.CallFunction(fn_is_enabled, {GL_ALPHA_TEST});
    machine.CallFunction(fn_disable, {GL_ALPHA_TEST});
    const std::uint32_t alpha_off = machine.CallFunction(fn_is_enabled, {GL_ALPHA_TEST});
    const std::uint32_t alpha_err = machine.CallFunction(fn_get_error, {});
    Check(alpha_on == 1 && alpha_off == 0 && alpha_err == GL_NO_ERROR,
          "GLES1 HLE glEnable/glIsEnabled/glDisable(GL_ALPHA_TEST) routes to libGLESv1_CM");

    glDeleteTextures(3, textures);
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(display, context);
    eglDestroySurface(display, surface);
    eglTerminate(display);
}

void TestAtcDecoders() {
    // GL_ATC_RGB_AMD (0x8C92): 8-byte block, method 0, color0=red (31,0,0), color1=blue (0,0,31)
    // indices = all 0 (c0=red) on first 8 pixels, all 3 (c1=blue) on last 8 pixels.
    constexpr unsigned kAtcRgb = 0x8c92;
    constexpr unsigned kAtcRgbaExplicit = 0x8c93;
    constexpr unsigned kAtcRgbaInterpolated = 0x87ee;

    std::array<unsigned char, 8> rgb_blk{};
    const std::uint16_t c0 = static_cast<std::uint16_t>((31u << 10) | (0u << 5) | 0u);  // method=0, red
    const std::uint16_t c1 = static_cast<std::uint16_t>((0u << 11) | (0u << 5) | 31u);  // blue
    rgb_blk[0] = static_cast<unsigned char>(c0 & 0xFF);
    rgb_blk[1] = static_cast<unsigned char>(c0 >> 8);
    rgb_blk[2] = static_cast<unsigned char>(c1 & 0xFF);
    rgb_blk[3] = static_cast<unsigned char>(c1 >> 8);
    // pixels 0..7 => index 0 (0x0000), pixels 8..15 => index 3 (0xFFFF)
    rgb_blk[4] = 0x00;
    rgb_blk[5] = 0x00;
    rgb_blk[6] = 0xFF;
    rgb_blk[7] = 0xFF;

    const auto dec_rgb = tessella::DecodeCompressedTexture(kAtcRgb, rgb_blk.data(), rgb_blk.size(), 4, 4);
    Check(dec_rgb.size() == 64 && dec_rgb[0] == 255 && dec_rgb[1] == 0 && dec_rgb[2] == 0 && dec_rgb[3] == 255 &&
              dec_rgb[8 * 4 + 0] == 0 && dec_rgb[8 * 4 + 1] == 0 && dec_rgb[8 * 4 + 2] == 255 && dec_rgb[8 * 4 + 3] == 255,
          "ATC_RGB (0x8C92) software decode produces exact red/blue RGBA8888 pixels");

    // GL_ATC_RGBA_EXPLICIT_ALPHA_AMD (0x8C93): 8 bytes explicit 4-bit alpha + 8 bytes ATC_RGB
    std::array<unsigned char, 16> exp_blk{};
    exp_blk.fill(0x88);  // alpha 0x8 -> 0x88 (136) for every pixel
    std::copy(rgb_blk.begin(), rgb_blk.end(), exp_blk.begin() + 8);
    const auto dec_exp =
        tessella::DecodeCompressedTexture(kAtcRgbaExplicit, exp_blk.data(), exp_blk.size(), 4, 4);
    Check(dec_exp.size() == 64 && dec_exp[0] == 255 && dec_exp[3] == 0x88 &&
              dec_exp[8 * 4 + 2] == 255 && dec_exp[8 * 4 + 3] == 0x88,
          "ATC_RGBA_EXPLICIT_ALPHA (0x8C93) software decode preserves explicit alpha");

    // GL_ATC_RGBA_INTERPOLATED_ALPHA_AMD (0x87EE): a0=200, a1=40, all index 0 -> alpha=200
    std::array<unsigned char, 16> interp_blk{};
    interp_blk[0] = 200;
    interp_blk[1] = 40;
    std::copy(rgb_blk.begin(), rgb_blk.end(), interp_blk.begin() + 8);
    const auto dec_interp = tessella::DecodeCompressedTexture(
        kAtcRgbaInterpolated, interp_blk.data(), interp_blk.size(), 4, 4);
    Check(dec_interp.size() == 64 && dec_interp[0] == 255 && dec_interp[3] == 200,
          "ATC_RGBA_INTERPOLATED_ALPHA (0x87EE) software decode preserves interpolated alpha");
}

void TestHostGpuQuirks() {
    printf("unit: HostGpuQuirks (Mali ON vs non-Mali OFF)\n");

    const auto mali = tessella::DetectHostGpuQuirks(
        "ARM", "Mali-G615 MC6",
        "GL_OES_packed_depth_stencil GL_OES_compressed_ETC1_RGB8_texture");
    Check(mali.is_arm_mali && !mali.is_adreno && mali.mali_quirks &&
              !mali.native_atc && mali.emulate_atc,
          "Mali-G615 without ATC enables mali_quirks=true and emulate_atc=true");

    const auto adreno = tessella::DetectHostGpuQuirks(
        "Qualcomm", "Adreno (TM) 830",
        "GL_OES_packed_depth_stencil GL_AMD_compressed_ATC_texture GL_EXT_sRGB");
    Check(!adreno.is_arm_mali && adreno.is_adreno && !adreno.mali_quirks &&
              adreno.native_atc && !adreno.emulate_atc,
          "Adreno 830 with native ATC keeps mali_quirks=false and emulate_atc=false");

    const auto powervr = tessella::DetectHostGpuQuirks(
        "Imagination Technologies", "PowerVR Rogue GE8320",
        "GL_IMG_texture_compression_pvrtc");
    Check(!powervr.is_arm_mali && !powervr.is_adreno && !powervr.mali_quirks &&
              !powervr.native_atc && powervr.emulate_atc,
          "Non-Mali GPU without ATC keeps mali_quirks=false while enabling emulate_atc=true");

    const auto xclipse = tessella::DetectHostGpuQuirks(
        "Samsung Electronics Co., Ltd.", "ANGLE (Samsung Xclipse 940) on Vulkan",
        "GL_AMD_compressed_ATC_texture");
    Check(!xclipse.is_arm_mali && !xclipse.mali_quirks && xclipse.native_atc && !xclipse.emulate_atc,
          "Xclipse with native ATC keeps mali_quirks=false and emulate_atc=false");
}

}  // namespace

int main() {
    TestHostGpuQuirks();
    TestS3tcAndEtc1Decoders();
    TestPvrtcDecoders();
    TestAtcDecoders();
    TestGles1HleUploadAndRender();
    printf("%s (%d failures)\n", failures == 0 ? "PASS" : "FAIL", failures);
    return failures == 0 ? 0 : 1;
}
