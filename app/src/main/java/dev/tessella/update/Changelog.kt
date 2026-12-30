// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.update

/**
 * Changelog multilíngue de uma release do GitHub.
 *
 * O corpo da release pode trazer uma seção por idioma, marcada por um comentário
 * `<!-- lang:pt-BR -->` ou por um título `## English` / `## Português` / `## Español`
 * (também `## EN`, `## PT-BR`, `## ES`). Sem marcação, o corpo inteiro vale para
 * todos os idiomas. O idioma ativo escolhe a seção; sem ela, inglês; sem inglês, a
 * primeira seção.
 */
object Changelog {
    const val EN = "en"
    const val PT = "pt-BR"
    const val ES = "es"
    val LANGUAGES = listOf(EN, PT, ES)

    private val COMMENT = Regex("""^\s*<!--\s*lang\s*:\s*([A-Za-z-]+)\s*-->\s*$""", RegexOption.IGNORE_CASE)
    private val HEADING = Regex("""^\s*#{1,3}\s*(English|EN|Inglês|Português|Portugues|PT-BR|PT|Español|Espanol|ES)\s*(\(.*\))?\s*$""", RegexOption.IGNORE_CASE)

    fun normalize(tag: String): String? {
        val t = tag.trim().lowercase()
        return when {
            t == "en" || t.startsWith("en-") || t == "english" || t == "inglês" -> EN
            t == "pt" || t.startsWith("pt-") || t == "pt_br" || t.startsWith("portugu") -> PT
            t == "es" || t.startsWith("es-") || t.startsWith("espa") -> ES
            else -> null
        }
    }

    /** Seções por idioma (normalizado); mapa vazio = corpo sem marcação. */
    fun sections(body: String): Map<String, String> {
        val out = LinkedHashMap<String, StringBuilder>()
        var current: String? = null
        for (line in body.replace("\r\n", "\n").split('\n')) {
            val marker = COMMENT.matchEntire(line)?.groupValues?.get(1)
                ?: HEADING.matchEntire(line)?.groupValues?.get(1)
            val language = marker?.let { normalize(it) }
            if (language != null) {
                current = language
                out.getOrPut(language) { StringBuilder() }
                continue
            }
            current?.let { out.getValue(it).append(line).append('\n') }
        }
        return out.mapValues { it.value.toString().trim() }.filterValues { it.isNotEmpty() }
    }

    /** Texto para o idioma [locale] (tag BCP-47), com o fallback descrito acima. */
    fun forLocale(body: String, locale: String): String {
        val all = sections(body)
        if (all.isEmpty()) return body.trim()
        val wanted = normalize(locale) ?: EN
        return all[wanted] ?: all[EN] ?: all.values.first()
    }

    /** Elementos de markdown simples para renderização (títulos, itens, parágrafos). */
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Bullet(val text: String) : Block
        data class Paragraph(val text: String) : Block
    }

    fun blocks(markdown: String): List<Block> {
        val out = mutableListOf<Block>()
        val paragraph = StringBuilder()
        fun flush() {
            if (paragraph.isNotBlank()) out += Block.Paragraph(paragraph.toString().trim())
            paragraph.clear()
        }
        for (raw in markdown.split('\n')) {
            val line = raw.trimEnd()
            when {
                line.isBlank() -> flush()
                line.trimStart().startsWith("#") -> {
                    flush()
                    val level = line.trimStart().takeWhile { it == '#' }.length.coerceIn(1, 3)
                    out += Block.Heading(level, line.trimStart().drop(level).trim())
                }
                line.trimStart().let { it.startsWith("- ") || it.startsWith("* ") || it.startsWith("• ") } -> {
                    flush()
                    out += Block.Bullet(line.trimStart().drop(2).trim())
                }
                else -> paragraph.append(line.trim()).append(' ')
            }
        }
        flush()
        return out
    }
}
