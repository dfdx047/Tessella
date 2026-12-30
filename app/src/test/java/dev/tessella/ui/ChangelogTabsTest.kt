// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui

import dev.tessella.ui.screens.changelogTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTabsTest {

    private val notes = """
        <!-- lang:es -->
        - Arreglos
        <!-- lang:en -->
        - Fixes
        <!-- lang:pt-BR -->
        - Correções
    """.trimIndent()

    @Test
    fun activeLanguageComesFirstThenEnglish() {
        assertEquals(listOf("pt-BR", "en", "es"), changelogTabs(notes, "pt-BR").map { it.first })
        assertEquals(listOf("es", "en", "pt-BR"), changelogTabs(notes, "es-419").map { it.first })
        assertEquals("- Correções", changelogTabs(notes, "pt").first().second)
    }

    @Test
    fun unknownLanguageFallsBackToEnglish() {
        assertEquals("en", changelogTabs(notes, "de-DE").first().first)
    }

    @Test
    fun unmarkedBodyHasNoTabs() {
        assertTrue(changelogTabs("- only english", "pt-BR").isEmpty())
    }
}
