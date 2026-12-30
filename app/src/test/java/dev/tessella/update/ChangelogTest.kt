// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTest {
    private val body = """
        ## English
        - Faster startup
        - New wallpapers

        ## Português
        - Inicialização mais rápida
        - Novos papéis de parede

        <!-- lang:es -->
        - Inicio más rápido
    """.trimIndent()

    @Test fun picksActiveLanguage() {
        assertTrue(Changelog.forLocale(body, "pt-BR").startsWith("- Inicialização"))
        assertTrue(Changelog.forLocale(body, "es-MX").startsWith("- Inicio"))
        assertTrue(Changelog.forLocale(body, "en-US").startsWith("- Faster"))
    }

    @Test fun unsupportedLanguageFallsBackToEnglish() {
        assertTrue(Changelog.forLocale(body, "ja-JP").startsWith("- Faster"))
    }

    @Test fun unmarkedBodyIsUsedForEveryone() {
        assertEquals("- Fix", Changelog.forLocale("- Fix\n", "pt-BR"))
        assertTrue(Changelog.sections("- Fix").isEmpty())
    }

    @Test fun sectionsAreNormalized() {
        assertEquals(setOf("en", "pt-BR", "es"), Changelog.sections(body).keys)
    }

    @Test fun blocksParseHeadingsAndBullets() {
        val blocks = Changelog.blocks("# Title\n\n- one\n* two\ntext a\ntext b")
        assertEquals(Changelog.Block.Heading(1, "Title"), blocks[0])
        assertEquals(Changelog.Block.Bullet("one"), blocks[1])
        assertEquals(Changelog.Block.Bullet("two"), blocks[2])
        assertEquals(Changelog.Block.Paragraph("text a text b"), blocks[3])
    }
}

class TessellaAssetNameTest {
    @Test fun tessellaAssetNamesCarryVersionCode() {
        assertEquals("1.0.1" to 101, dev.tessella.runtime.UpdateRules.versionOf("tessella-1.0.1-101.apk"))
        assertEquals("1.0.1" to 101, dev.tessella.runtime.UpdateRules.versionOf("tessella-1.0.1-101-unsigned.apk"))
    }
}
