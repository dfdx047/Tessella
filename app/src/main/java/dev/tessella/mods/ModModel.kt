// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.mods

/** Um patch binário já resolvido (bytes decodificados). */
data class BinaryPatch(
    val mod: String,
    val library: String,
    /** true: [address] é offset no arquivo (IPS); false: vaddr do ELF. */
    val fileOffset: Boolean,
    val address: Long,
    val find: ByteArray?,
    val replace: ByteArray,
)

/** Metadados de um mod (pasta /sdcard/Tessella/mods/<pacote>/<id>/ com mod.json). */
data class ModInfo(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val patches: List<BinaryPatch>,
    val ipsFiles: List<Pair<String, String>>, // biblioteca -> caminho relativo do .ips
    val errors: List<String>,
)

object ModParser {
    /** Lê o mod.json; erros não derrubam o mod inteiro, viram [ModInfo.errors]. */
    fun parse(folderName: String, json: String): ModInfo {
        val errors = mutableListOf<String>()
        val root = try {
            MiniJson.parse(json) as? Map<*, *> ?: run { errors += "mod.json não é um objeto"; emptyMap<String, Any?>() }
        } catch (error: MiniJson.ParseException) {
            errors += "mod.json inválido: ${error.message}"
            emptyMap<String, Any?>()
        }
        fun str(key: String, fallback: String = "") = (root[key] as? String) ?: fallback
        val id = str("id", folderName).ifBlank { folderName }
        val patches = mutableListOf<BinaryPatch>()
        (root["patches"] as? List<*>)?.forEachIndexed { index, item ->
            val entry = item as? Map<*, *>
            if (entry == null) { errors += "patches[$index] não é objeto"; return@forEachIndexed }
            val library = entry["library"] as? String
            val vaddr = entry["vaddr"]?.let { parseAddress(it) }
            val offset = entry["fileOffset"]?.let { parseAddress(it) }
            val replace = (entry["replace"] as? String)?.let { parseHex(it) }
            val find = (entry["find"] as? String)?.let { parseHex(it) }
            when {
                library.isNullOrBlank() -> errors += "patches[$index]: falta 'library'"
                vaddr == null && offset == null -> errors += "patches[$index]: falta 'vaddr' ou 'fileOffset'"
                replace == null || replace.isEmpty() -> errors += "patches[$index]: 'replace' hex inválido"
                entry["find"] != null && find == null -> errors += "patches[$index]: 'find' hex inválido"
                else -> patches += BinaryPatch(id, library, offset != null, offset ?: vaddr!!, find, replace)
            }
        }
        val ips = mutableListOf<Pair<String, String>>()
        (root["ips"] as? List<*>)?.forEachIndexed { index, item ->
            val entry = item as? Map<*, *>
            val library = entry?.get("library") as? String
            val file = entry?.get("file") as? String
            if (library.isNullOrBlank() || file.isNullOrBlank() || file.contains("..")) {
                errors += "ips[$index]: precisa de 'library' e 'file' (sem '..')"
            } else {
                ips += library to file
            }
        }
        return ModInfo(
            id = id,
            name = str("name", id),
            version = str("version"),
            author = str("author"),
            description = str("description"),
            patches = patches,
            ipsFiles = ips,
            errors = errors,
        )
    }

    fun parseAddress(value: Any): Long? = when (value) {
        is Long -> value.takeIf { it in 0..0xFFFFFFFFL }
        is Double -> value.toLong().takeIf { it.toDouble() == value && it in 0..0xFFFFFFFFL }
        is String -> {
            val text = value.trim().lowercase()
            val parsed = if (text.startsWith("0x")) text.substring(2).toLongOrNull(16) else text.toLongOrNull()
            parsed?.takeIf { it in 0..0xFFFFFFFFL }
        }
        else -> null
    }

    /** "01 20 70 47", "01207047" ou "01-20-70-47". */
    fun parseHex(text: String): ByteArray? {
        val clean = text.filter { it.isLetterOrDigit() }
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            out[i] = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null
        }
        return out
    }
}

/** Formato IPS clássico: "PATCH", registros (offset 24-bit, tamanho 16-bit / RLE), "EOF". */
object IpsParser {
    data class Record(val offset: Long, val data: ByteArray)

    fun parse(bytes: ByteArray): List<Record> {
        require(bytes.size >= 8 && String(bytes, 0, 5, Charsets.US_ASCII) == "PATCH") { "não é um arquivo IPS" }
        val records = mutableListOf<Record>()
        var pos = 5
        fun u8(at: Int) = bytes[at].toInt() and 0xff
        while (pos + 3 <= bytes.size) {
            if (pos + 3 <= bytes.size && u8(pos) == 'E'.code && u8(pos + 1) == 'O'.code && u8(pos + 2) == 'F'.code) {
                return records
            }
            require(pos + 5 <= bytes.size) { "registro IPS truncado em $pos" }
            val offset = (u8(pos).toLong() shl 16) or (u8(pos + 1).toLong() shl 8) or u8(pos + 2).toLong()
            val size = (u8(pos + 3) shl 8) or u8(pos + 4)
            pos += 5
            if (size == 0) {
                require(pos + 3 <= bytes.size) { "RLE IPS truncado em $pos" }
                val count = (u8(pos) shl 8) or u8(pos + 1)
                val value = bytes[pos + 2]
                pos += 3
                records += Record(offset, ByteArray(count) { value })
            } else {
                require(pos + size <= bytes.size) { "dados IPS truncados em $pos" }
                records += Record(offset, bytes.copyOfRange(pos, pos + size))
                pos += size
            }
        }
        throw IllegalArgumentException("IPS sem marcador EOF")
    }
}
