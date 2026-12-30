// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeFeaturesTest {

    @Test
    fun decodesSimpleJniName() {
        val e = JniNames.decode("Java_com_example_Game_nativeInit")!!
        assertEquals("com.example.Game", e.className)
        assertEquals("nativeInit", e.method)
        assertNull(e.signature)
    }

    @Test
    fun decodesUnderscoreEscapes() {
        val e = JniNames.decode("Java_com_example_my_1game_Main_on_1Touch")!!
        assertEquals("com.example.my_game.Main", e.className)
        assertEquals("on_Touch", e.method)
    }

    @Test
    fun decodesOverloadSignature() {
        val e = JniNames.decode("Java_com_example_Main_nativeSet__ILjava_lang_String_2")!!
        assertEquals("com.example.Main", e.className)
        assertEquals("nativeSet", e.method)
        assertEquals("(ILjava/lang/String;)", e.signature)
        assertEquals("([I)", JniNames.decode("Java_a_B_arr___3I")!!.signature)
    }

    @Test
    fun decodesUnicodeEscape() {
        val e = JniNames.decode("Java_com_example_Caf_000e9_run")!!
        assertEquals("com.example.Café", e.className)
        assertEquals("run", e.method)
    }

    @Test
    fun rejectsNonJniNames() {
        assertNull(JniNames.decode("Java_onlyone"))
        assertNull(JniNames.decode("JNI_OnLoad"))
        assertNull(JniNames.decode("Java__x"))
    }

    @Test
    fun classifiesImportsAndExports() {
        val b = Programs.mixed()
        val elf = Programs.parse(b.build())
        val out = LibraryAnalyzer.analyze(elf, "libgame.so", "lib/armeabi-v7a/libgame.so", "armeabi-v7a", 1, "ab", GameInspector.Limits())
        val r = out.report
        val g = r.graphics
        assertTrue(g.resolutionOverridePoint)
        assertTrue(g.queriesSurfaceSize)
        assertTrue(g.readsPixels)
        assertTrue(g.compressedTextures)
        assertTrue(g.compilesShaders)
        assertTrue(g.framePacing.swapInterval)
        assertEquals(listOf("usleep"), g.framePacing.sleeps)
        assertEquals(listOf("clock_gettime"), g.framePacing.clocks)
        assertTrue("eglChooseConfig" in g.egl)
        assertTrue("glViewport" in g.gles)
        assertEquals(listOf("AConfiguration_getDensity"), g.configuration)
        // libGLESv2 em DT_NEEDED + "#version 300 es" nas strings ⇒ 3.x
        assertEquals("3.x", r.glesVersion)
        assertTrue(r.glesEvidence.any { it.contains("libGLESv2.so") })

        assertTrue(r.input.gamepadAware)
        assertEquals(listOf("AInputQueue_getEvent"), r.input.inputQueue)
        assertEquals(listOf("AKeyEvent_getKeyCode"), r.input.keyEvent)
        assertEquals(listOf("Java_com_example_Game_onTouchEvent"), r.input.jniInputExports)

        assertEquals(listOf("AAssetManager_open", "AAsset_read"), r.files.assetManager)
        assertEquals(listOf("fopen", "opendir", "stat"), r.files.fileCalls)
        assertEquals(listOf("SL_IID_ENGINE", "slCreateEngine"), r.audio.openSles)

        assertTrue(r.jni.jniOnLoad)
        assertFalse(r.jni.likelyRegisterNatives)
        assertEquals(2, r.jni.exportCount)
        assertEquals(setOf("com.example.Game", "org.cocos2dx.lib.Cocos2dxRenderer"), r.jni.exports.map { it.className }.toSet())

        // funções: dinâmicas + .symtab, ordenadas por nome, com modo
        val names = r.functions.map { it.name }
        assertEquals(names.sorted(), names)
        assertTrue("local_static" in names)
        val tf = r.functions.single { it.name == "thumb_fn" }
        assertTrue(tf.thumb)
        assertEquals(0x1201L, tf.vaddr)

        assertEquals("libgame.so", r.soname)
        assertEquals(out.index.entries.size, r.codeIndex.entries)
        assertEquals(1, r.codeIndex.unknown)
    }

    @Test
    fun functionListIsCapped() {
        val elf = Programs.parse(Programs.mixed().build())
        val r = LibraryAnalyzer.analyze(elf, "x", "x", "armeabi-v7a", 1, "", GameInspector.Limits(maxFunctionsPerLib = 2)).report
        assertEquals(2, r.functions.size)
        assertTrue(r.functionsTruncated)
        assertTrue(r.functionCount > 2)
    }

    @Test
    fun extractsAndClassifiesStrings() {
        val elf = Programs.parse(Programs.mixed().build())
        val s = StringScanner.scan(elf, GameInspector.Limits(), LibraryAnalyzer.GLES_MARKERS)
        val info = s.info
        assertEquals("sections:.rodata", info.source)
        assertTrue("short" !in info.sample) // < 6 caracteres
        assertTrue("plain words here" in info.sample)
        assertEquals(listOf("textures/hero.png"), info.paths)
        assertEquals(2, info.shaders.size)
        assertEquals(listOf("resolution 1920x1080", "size %dx%d"), info.resolutions)
        assertTrue("#version 300 es" in s.markers)
        assertFalse(info.truncated)
    }

    @Test
    fun stringsFallBackToReadOnlySegmentWithoutSections() {
        val b = Programs.mixed()
        b.withSections = false
        val info = StringScanner.scan(Programs.parse(b.build()), GameInspector.Limits()).info
        assertEquals("segments:r", info.source)
        assertTrue("textures/hero.png" in info.paths)
        // nomes de símbolos moram no mesmo segmento e também aparecem
        assertTrue(info.sample.any { it == "eglSwapInterval" })
    }

    @Test
    fun stringLimitsAreRespected() {
        val elf = Programs.parse(Programs.mixed().build())
        val info = StringScanner.scan(elf, GameInspector.Limits(maxStringsPerLib = 2, maxCategoryStrings = 1)).info
        assertEquals(2, info.sample.size)
        assertTrue(info.truncated)
        assertEquals(1, info.shaders.size)
        assertEquals(1, info.resolutions.size)
    }

    @Test
    fun shaderDetectionNeedsGlslShape() {
        assertTrue(StringScanner.looksLikeShader("uniform mat4 u_mvp;\nattribute vec4 a_pos;"))
        assertTrue(StringScanner.looksLikeShader("precision mediump float;"))
        assertTrue(StringScanner.looksLikeShader("void main(){ gl_Position = p; }"))
        assertFalse(StringScanner.looksLikeShader("Out of memory, allocating uniform buffers on host memory!"))
        assertFalse(StringScanner.looksLikeShader("textures/hero.png"))
    }

    @Test
    fun glesGuess() {
        assertEquals("1.x", LibraryAnalyzer.guessGles(listOf("libGLESv1_CM.so"), setOf("glMatrixMode"), emptySet()).first)
        assertEquals("2.0", LibraryAnalyzer.guessGles(listOf("libGLESv2.so"), setOf("glShaderSource"), emptySet()).first)
        assertEquals("3.x", LibraryAnalyzer.guessGles(listOf("libGLESv2.so"), setOf("glBindVertexArray"), emptySet()).first)
        assertEquals("none", LibraryAnalyzer.guessGles(emptyList(), emptySet(), emptySet()).first)
        assertEquals("3.x", LibraryAnalyzer.guessGles(emptyList(), emptySet(), setOf("libGLESv3.so")).first)
    }
}
