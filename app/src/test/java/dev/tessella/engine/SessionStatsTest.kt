// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SessionStatsTest {

    private val stats = """
        {
          "schema": "tessella-aot-stats/2",
          "mode": "static_recomp_full",
          "precompiledBlocks": 900,
          "precompileMs": 1234.5,
          "fallbackJitBlocks": 100,
          "skippedUnmapped": 0,
          "libraries": [
            {"file": "libgame.so", "key": "k", "loaded": true, "bias": "0x00000000", "staticEntries": 10, "hotEntries": 2, "hotFromDisk": 0, "threadRoles": {}},
            {"file": "libfmod.so", "key": "k2", "loaded": false, "bias": "0x00000000", "staticEntries": 1, "hotEntries": 0, "hotFromDisk": 0, "threadRoles": {"main": 1}}
          ]
        }
    """.trimIndent()

    private val mods = """
        {
          "schema": "tessella-mods-report/1",
          "overlayFiles": 12,
          "overlayRedirects": 40,
          "patches": [
            {"mod": "fps", "library": "libgame.so", "guestAddress": "0x00001000", "bytes": 4, "status": "aplicado"},
            {"mod": "fps", "library": "libgame.so", "guestAddress": "0x00002000", "bytes": 2, "status": "bytes originais não conferem"}
          ]
        }
    """.trimIndent()

    @Test
    fun parsesRecompStats() {
        val parsed = SessionStats.parseStats(stats)
        assertNotNull(parsed)
        parsed!!
        assertEquals("static_recomp_full", parsed.mode)
        assertEquals(900L, parsed.precompiledBlocks)
        assertEquals(100L, parsed.fallbackJitBlocks)
        assertEquals(1234.5, parsed.precompileMs, 0.001)
        assertEquals(2, parsed.libraries)
        assertEquals(0.9f, parsed.coverage!!, 0.0001f)
    }

    @Test
    fun parsesModsReport() {
        val parsed = SessionStats.parseMods(mods)!!
        assertEquals(12L, parsed.overlayFiles)
        assertEquals(40L, parsed.overlayRedirects)
        assertEquals(1, parsed.patchesApplied)
        assertEquals(1, parsed.patchesFailed)
        assertEquals(1, parsed.failures.size)
    }

    @Test
    fun rejectsOtherSchemas() {
        assertNull(SessionStats.parseStats("""{"schema": "tessella-map/1"}"""))
        assertNull(SessionStats.parseMods("""{"schema": "tessella-aot-stats/2"}"""))
        assertNull(SessionStats.parseStats("[]"))
    }

    @Test
    fun loadsWhateverExists() {
        val dir = Files.createTempDirectory(File("build").apply { mkdirs() }.toPath(), "session").toFile()
        try {
            assertNull(SessionStats.load(dir))
            File(dir, SessionStats.MODS_FILE).writeText(mods)
            val onlyMods = SessionStats.load(dir)!!
            assertNull(onlyMods.mode)
            assertNull(onlyMods.coverage)
            assertEquals(1, onlyMods.mods!!.patchesApplied)
            File(dir, SessionStats.STATS_FILE).writeText(stats)
            val both = SessionStats.load(dir)!!
            assertEquals("static_recomp_full", both.mode)
            assertNotNull(both.mods)
            // Um arquivo corrompido não derruba o outro.
            File(dir, SessionStats.STATS_FILE).writeText("{ quebrado")
            assertNotNull(SessionStats.load(dir)!!.mods)
        } finally {
            dir.deleteRecursively()
        }
    }
}
