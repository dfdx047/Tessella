// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.mods

/**
 * Leitor JSON mínimo (RFC 8259) para mod.json e estado dos mods.
 *
 * org.json existe no Android mas é um stub nos testes JVM; este leitor é puro
 * Kotlin para que o parsing dos mods seja testado sem aparelho. Objetos viram
 * [Map], arrays viram [List], números viram [Double] ou [Long].
 */
object MiniJson {
    class ParseException(message: String) : IllegalArgumentException(message)

    fun parse(text: String): Any? {
        val reader = Reader(text)
        reader.skipSpace()
        val value = reader.value(0)
        reader.skipSpace()
        if (!reader.atEnd()) throw ParseException("conteúdo após o fim na posição ${reader.pos}")
        return value
    }

    fun quote(text: String): String {
        val out = StringBuilder(text.length + 2)
        out.append('"')
        for (c in text) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c < ' ' -> out.append(String.format("\\u%04x", c.code))
                else -> out.append(c)
            }
        }
        return out.append('"').toString()
    }

    private class Reader(val text: String) {
        var pos = 0

        fun atEnd() = pos >= text.length

        fun skipSpace() {
            while (pos < text.length && text[pos] in " \t\r\n") pos++
        }

        fun value(depth: Int): Any? {
            if (depth > 64) throw ParseException("aninhamento profundo demais")
            if (atEnd()) throw ParseException("fim inesperado")
            return when (val c = text[pos]) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw ParseException("caractere '$c' inesperado em $pos")
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!text.startsWith(word, pos)) throw ParseException("literal inválido em $pos")
            pos += word.length
            return result
        }

        private fun number(): Any {
            val start = pos
            if (text[pos] == '-') pos++
            while (pos < text.length && (text[pos].isDigit() || text[pos] in ".eE+-")) pos++
            val raw = text.substring(start, pos)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: throw ParseException("número inválido '$raw'")
        }

        private fun string(): String {
            pos++ // aspas
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw ParseException("string sem fim")
                val c = text[pos++]
                when (c) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (atEnd()) throw ParseException("escape sem fim")
                        when (val e = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw ParseException("\\u incompleto")
                                out.append(text.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw ParseException("escape '\\$e' inválido")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun array(depth: Int): List<Any?> {
            pos++
            val out = ArrayList<Any?>()
            skipSpace()
            if (!atEnd() && text[pos] == ']') { pos++; return out }
            while (true) {
                skipSpace()
                out.add(value(depth + 1))
                skipSpace()
                if (atEnd()) throw ParseException("array sem fim")
                when (text[pos++]) {
                    ',' -> continue
                    ']' -> return out
                    else -> throw ParseException("esperado ',' ou ']' em ${pos - 1}")
                }
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            pos++
            val out = LinkedHashMap<String, Any?>()
            skipSpace()
            if (!atEnd() && text[pos] == '}') { pos++; return out }
            while (true) {
                skipSpace()
                if (atEnd() || text[pos] != '"') throw ParseException("esperada chave em $pos")
                val key = string()
                skipSpace()
                if (atEnd() || text[pos++] != ':') throw ParseException("esperado ':' em ${pos - 1}")
                skipSpace()
                out[key] = value(depth + 1)
                skipSpace()
                if (atEnd()) throw ParseException("objeto sem fim")
                when (text[pos++]) {
                    ',' -> continue
                    '}' -> return out
                    else -> throw ParseException("esperado ',' ou '}' em ${pos - 1}")
                }
            }
        }
    }
}
