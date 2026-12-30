// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

/** Programas sintéticos compartilhados pelos testes. Endereços escolhidos à mão. */
object Programs {
    const val ARM_FN = 0x1000L          // símbolo FUNC ARM, tamanho 0x20
    const val ARM_HELPER = 0x1100L      // sem símbolo; só exidx + BL
    const val ARM_HELPER2 = 0x1140L     // alvo de BL dentro do helper (segunda rodada)
    const val THUMB_FN = 0x1200L        // símbolo FUNC Thumb, tamanho 0x40
    const val THUMB_ONLY_BLX = 0x1300L  // sem símbolo; exidx + BLX vindo do ARM
    const val THUMB_LEAF = 0x1340L      // BL vindo de THUMB_ONLY_BLX
    const val ARM_FROM_BLX = 0x1400L    // BLX vindo do Thumb
    const val HEUR_ARM = 0x1480L        // exidx sem modo; prólogo ARM
    const val UNKNOWN = 0x14C0L         // exidx sem modo; zeros
    const val ODD_THUMB = 0x14E2L       // exidx ≡ 2 (mod 4) ⇒ Thumb
    const val LITERAL_FAKE_TARGET = 0x1424L // alvo de um "B" que é na verdade literal

    fun mixed(): TestElfBuilder {
        val b = TestElfBuilder()
        b.soname = "libgame.so"
        b.needed += listOf("libGLESv2.so", "libEGL.so", "liblog.so")

        // ---- ARM_FN (ARM)
        b.arm(0x1000, 0xE92D4010)                                    // push {r4, lr}
        b.arm(0x1004, Asm.armB(0x1004, ARM_HELPER, link = true))     // bl ARM_HELPER
        b.arm(0x1008, Asm.armBlx(0x1008, THUMB_ONLY_BLX or 1))       // blx THUMB_ONLY_BLX
        b.arm(0x100C, Asm.armB(0x100C, 0x1018, cond = 0))            // beq 0x1018
        b.arm(0x1010, 0xE59F0004)                                    // ldr r0, [pc, #4] -> 0x101C
        b.arm(0x1014, 0xE8BD8010)                                    // pop {r4, pc}
        b.arm(0x1018, 0xE12FFF1E)                                    // bx lr
        b.arm(0x101C, Asm.armB(0x101C, LITERAL_FAKE_TARGET))         // literal que parece "b"
        // ---- ARM_HELPER
        b.arm(0x1100, Asm.armB(0x1100, ARM_HELPER2, link = true))    // bl ARM_HELPER2
        b.arm(0x1104, Asm.armB(0x1104, 0x800000, link = true))       // bl fora do código
        b.arm(0x1108, 0xE12FFF1E)
        b.arm(ARM_HELPER2, 0xE12FFF1E)
        // ---- THUMB_FN
        var a = THUMB_FN
        b.thumb(a, 0xB510); a += 2                                   // push {r4, lr}
        b.thumb(a, *Asm.tBW(a, 0x1230)); a += 4                      // b.w 0x1230
        b.thumb(a, *Asm.tBL(a, 0x1280)); a += 4                      // bl 0x1280
        b.thumb(a, *Asm.tBLX(a, ARM_FROM_BLX)); a += 4               // blx ARM_FROM_BLX
        b.thumb(a, *Asm.tBcondW(a, 0x1220, 1)); a += 4               // bne.w 0x1220
        b.thumb(a, Asm.tBcond16(a, 0x1224, 0)); a += 2               // beq 0x1224
        b.thumb(a, Asm.tB16(a, 0x1228)); a += 2                      // b 0x1228
        b.thumb(a, 0xB108); a += 2                                   // cbz r0, a+6
        b.thumb(a, 0xBD10)                                           // pop {r4, pc}
        b.thumb(0x1280, 0x4770)                                      // bx lr
        // ---- THUMB_ONLY_BLX
        b.thumb(THUMB_ONLY_BLX, *Asm.tBL(THUMB_ONLY_BLX, THUMB_LEAF))
        b.thumb(THUMB_ONLY_BLX + 4, 0x4770)
        b.thumb(THUMB_LEAF, 0x4770)
        b.arm(ARM_FROM_BLX, 0xE12FFF1E)
        b.arm(HEUR_ARM, 0xE92D4800)                                  // push {fp, lr}
        b.arm(HEUR_ARM + 4, 0xE8BD8800)

        b.func("arm_fn", ARM_FN, 0x20, thumb = false)
        b.func("thumb_fn", THUMB_FN, 0x40, thumb = true)
        b.func("JNI_OnLoad", THUMB_FN, 0x40, thumb = true)
        b.func("Java_com_example_Game_onTouchEvent", ARM_FN, 0x20, thumb = false)
        b.func("Java_org_cocos2dx_lib_Cocos2dxRenderer_nativeRender", ARM_FN, 0x20, thumb = false)
        b.func("local_static", ARM_FROM_BLX, 4, thumb = false, dynamic = false, bind = Elf32File.STB_LOCAL)
        for (imp in listOf("eglSwapInterval", "eglChooseConfig", "eglQuerySurface", "glViewport", "glShaderSource",
            "glReadPixels", "glCompressedTexImage2D", "ANativeWindow_setBuffersGeometry", "AMotionEvent_getAxisValue",
            "AMotionEvent_getX", "AKeyEvent_getKeyCode", "AInputQueue_getEvent", "AAssetManager_open", "AAsset_read",
            "fopen", "opendir", "stat", "slCreateEngine", "usleep", "clock_gettime", "AConfiguration_getDensity")) {
            b.import(imp)
        }
        b.import("SL_IID_ENGINE", Elf32File.STT_OBJECT)
        b.exidxFunctions += listOf(ARM_FN, ARM_HELPER, THUMB_FN, THUMB_ONLY_BLX, HEUR_ARM, UNKNOWN, ODD_THUMB)
        b.rodata = strings(
            "textures/hero.png", "gl_FragColor = vec4(1.0);", "resolution 1920x1080", "size %dx%d",
            "plain words here", "short", "#version 300 es\nprecision mediump float;",
        )
        return b
    }

    fun strings(vararg s: String): ByteArray {
        val out = LeBuf()
        out.u8At(0, 0)
        for (x in s) {
            out.bytes(x.toByteArray(Charsets.US_ASCII))
            out.u8At(out.size, 0)
        }
        return out.toArray()
    }

    fun parse(bytes: ByteArray): Elf32File = Elf32File.parse(java.nio.ByteBuffer.wrap(bytes))
}
