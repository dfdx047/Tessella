// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.io.Writer

/**
 * Escritor JSON mínimo em streaming (RFC 8259). Não usa `org.json` (que é stub nos testes de
 * JVM) nem dependências externas. Saída indentada com 2 espaços para ser legível por modders.
 */
class JsonWriter(private val out: Appendable, private val indent: Boolean = true) {
    private val stack = ArrayList<Char>() // '{' ou '['
    private val firstInScope = ArrayList<Boolean>()
    private var afterName = false

    fun beginObject(): JsonWriter = open('{')
    fun endObject(): JsonWriter = close('{', '}')
    fun beginArray(): JsonWriter = open('[')
    fun endArray(): JsonWriter = close('[', ']')

    fun name(n: String): JsonWriter {
        check(stack.lastOrNull() == '{' && !afterName) { "name() fora de objeto" }
        separator()
        string(n)
        out.append(if (indent) ": " else ":")
        afterName = true
        return this
    }

    fun value(s: String?): JsonWriter {
        if (s == null) return nullValue()
        prefix()
        string(s)
        return this
    }

    fun value(n: Long): JsonWriter {
        prefix()
        out.append(n.toString())
        return this
    }

    fun value(n: Int): JsonWriter = value(n.toLong())

    fun value(b: Boolean): JsonWriter {
        prefix()
        out.append(if (b) "true" else "false")
        return this
    }

    fun nullValue(): JsonWriter {
        prefix()
        out.append("null")
        return this
    }

    fun field(n: String, v: String?) = name(n).value(v)
    fun field(n: String, v: Long) = name(n).value(v)
    fun field(n: String, v: Int) = name(n).value(v)
    fun field(n: String, v: Boolean) = name(n).value(v)

    fun stringArray(n: String, values: Collection<String>): JsonWriter {
        name(n).beginArray()
        for (v in values) value(v)
        return endArray()
    }

    private fun open(c: Char): JsonWriter {
        prefix()
        out.append(c)
        stack.add(c)
        firstInScope.add(true)
        return this
    }

    private fun close(expect: Char, c: Char): JsonWriter {
        check(stack.lastOrNull() == expect && !afterName) { "fechamento '$c' inesperado" }
        val empty = firstInScope.removeAt(firstInScope.size - 1)
        stack.removeAt(stack.size - 1)
        if (!empty) newline()
        out.append(c)
        return this
    }

    /** Antes de um valor: separador em array, nada depois de um nome. */
    private fun prefix() {
        if (afterName) {
            afterName = false
            return
        }
        if (stack.isEmpty()) return
        check(stack.last() == '[') { "valor sem nome dentro de objeto" }
        separator()
    }

    private fun separator() {
        val i = firstInScope.size - 1
        if (!firstInScope[i]) out.append(',')
        firstInScope[i] = false
        newline()
    }

    private fun newline() {
        if (!indent) return
        out.append('\n')
        repeat(stack.size) { out.append("  ") }
    }

    private fun string(s: String) {
        out.append('"')
        for (ch in s) {
            when {
                ch == '"' -> out.append("\\\"")
                ch == '\\' -> out.append("\\\\")
                ch == '\n' -> out.append("\\n")
                ch == '\r' -> out.append("\\r")
                ch == '\t' -> out.append("\\t")
                ch == '\b' -> out.append("\\b")
                ch == '\u000C' -> out.append("\\f")
                ch < ' ' || ch == '\u007F' || ch == ' ' || ch == ' ' || ch.isSurrogate() -> {
                    // Surrogates isolados não são UTF-8 válido; os pares válidos também vão escapados
                    // (continua sendo JSON correto e mantém o arquivo ASCII-seguro nesse ponto).
                    out.append("\\u")
                    val h = Integer.toHexString(ch.code)
                    repeat(4 - h.length) { out.append('0') }
                    out.append(h)
                }
                else -> out.append(ch)
            }
        }
        out.append('"')
    }

    companion object {
        /** Escapa uma string como literal JSON (com aspas). */
        fun quote(s: String): String = StringBuilder().also { JsonWriter(it, false).value(s) }.toString()
    }
}

/** Serializa um [GameMap] no formato `tessella-map/1`. */
object GameMapJson {
    fun write(map: GameMap, out: Writer) {
        val w = JsonWriter(out)
        w.beginObject()
        w.field("schema", map.schema)
        w.field("generatedAt", map.generatedAt)
        w.field("package", map.packageName)
        w.field("versionName", map.versionName)
        w.field("versionCode", map.versionCode)
        w.field("apkSha256", map.apkSha256)
        w.field("executionMode", map.executionMode)
        w.name("engine"); engine(w, map.engine)
        w.name("assets"); assets(w, map.assets)
        w.name("libraries").beginArray()
        for (lib in map.libraries) library(w, lib)
        w.endArray()
        w.stringArray("warnings", map.warnings)
        w.endObject()
        out.write("\n")
        out.flush()
    }

    fun toString(map: GameMap): String = java.io.StringWriter().also { write(map, it) }.toString()

    private fun engine(w: JsonWriter, e: EngineInfo) {
        w.beginObject()
        w.field("primary", e.primary)
        w.name("candidates").beginArray()
        for (c in e.candidates) {
            w.beginObject().field("name", c.name).stringArray("evidence", c.evidence).endObject()
        }
        w.endArray()
        w.name("details").beginObject()
        for ((k, v) in e.details) w.field(k, v)
        w.endObject()
        w.endObject()
    }

    private fun assets(w: JsonWriter, a: AssetReport) {
        w.beginObject()
        w.name("apk"); container(w, a.apk)
        w.name("obbs").beginArray()
        for (o in a.obbs) container(w, o)
        w.endArray()
        w.name("nativeLibs").beginObject()
        for ((abi, libs) in a.nativeLibs) {
            w.name(abi).beginArray()
            for (l in libs) w.beginObject().field("name", l.name).field("path", l.path).field("size", l.size).endObject()
            w.endArray()
        }
        w.endObject()
        w.endObject()
    }

    private fun container(w: JsonWriter, c: AssetContainer) {
        w.beginObject()
        w.field("name", c.name)
        w.field("size", c.size)
        w.field("isZip", c.isZip)
        w.field("entryCount", c.entryCount)
        w.field("uncompressedBytes", c.uncompressedBytes)
        w.name("categories").beginObject()
        for ((cat, s) in c.categories) {
            w.name(cat).beginObject()
            w.field("count", s.count)
            w.field("bytes", s.bytes)
            w.field("pathsTruncated", s.pathsTruncated)
            w.stringArray("paths", s.paths)
            w.endObject()
        }
        w.endObject()
        w.endObject()
    }

    fun hex(v: Long): String = "0x" + java.lang.Long.toHexString(v and 0xFFFFFFFFL)

    private fun library(w: JsonWriter, l: LibraryReport) {
        w.beginObject()
        w.field("name", l.name)
        w.field("path", l.path)
        w.field("abi", l.abi)
        w.field("size", l.size)
        w.field("sha256", l.sha256)
        w.field("soname", l.soname)
        w.stringArray("needed", l.needed)
        w.field("glesVersion", l.glesVersion)
        w.stringArray("glesEvidence", l.glesEvidence)
        w.field("importCount", l.importCount)
        w.field("exportCount", l.exportCount)

        val g = l.graphics
        w.name("graphics").beginObject()
        w.stringArray("egl", g.egl)
        w.stringArray("gles", g.gles)
        w.stringArray("vulkan", g.vulkan)
        w.stringArray("nativeWindow", g.nativeWindow)
        w.stringArray("configuration", g.configuration)
        w.field("resolutionOverridePoint", g.resolutionOverridePoint)
        w.field("queriesSurfaceSize", g.queriesSurfaceSize)
        w.field("readsPixels", g.readsPixels)
        w.field("compressedTextures", g.compressedTextures)
        w.field("compilesShaders", g.compilesShaders)
        w.field("dynamicGlLoading", g.dynamicGlLoading)
        w.name("framePacing").beginObject()
        w.field("swapInterval", g.framePacing.swapInterval)
        w.stringArray("sleeps", g.framePacing.sleeps)
        w.stringArray("clocks", g.framePacing.clocks)
        w.stringArray("choreographer", g.framePacing.choreographer)
        w.endObject()
        w.endObject()

        val i = l.input
        w.name("input").beginObject()
        w.stringArray("inputQueue", i.inputQueue)
        w.stringArray("inputEvent", i.inputEvent)
        w.stringArray("motionEvent", i.motionEvent)
        w.stringArray("keyEvent", i.keyEvent)
        w.field("gamepadAware", i.gamepadAware)
        w.stringArray("jniInputExports", i.jniInputExports)
        w.endObject()

        w.name("assets").beginObject()
        w.stringArray("assetManager", l.files.assetManager)
        w.stringArray("fileCalls", l.files.fileCalls)
        w.endObject()

        w.name("audio").beginObject()
        w.stringArray("openSles", l.audio.openSles)
        w.stringArray("openAl", l.audio.openAl)
        w.stringArray("aaudio", l.audio.aaudio)
        w.stringArray("middleware", l.audio.middleware)
        w.endObject()

        val j = l.jni
        w.name("jni").beginObject()
        w.field("jniOnLoad", j.jniOnLoad)
        w.field("jniOnUnload", j.jniOnUnload)
        w.field("nativeActivityOnCreate", j.nativeActivityOnCreate)
        w.field("androidMain", j.androidMain)
        w.field("likelyRegisterNatives", j.likelyRegisterNatives)
        w.field("exportCount", j.exportCount)
        w.name("exports").beginArray()
        for (e in j.exports) {
            w.beginObject().field("symbol", e.symbol).field("class", e.className).field("method", e.method)
            if (e.signature != null) w.field("signature", e.signature)
            w.endObject()
        }
        w.endArray()
        w.endObject()

        w.field("functionCount", l.functionCount)
        w.field("functionsTruncated", l.functionsTruncated)
        w.name("functions").beginArray()
        for (f in l.functions) {
            w.beginObject().field("name", f.name).field("vaddr", hex(f.vaddr)).field("size", f.size)
                .field("bind", f.bind).field("mode", if (f.thumb) "thumb" else "arm").endObject()
        }
        w.endArray()

        val s = l.strings
        w.name("strings").beginObject()
        w.field("source", s.source)
        w.field("scannedBytes", s.scannedBytes)
        w.field("found", s.found)
        w.field("truncated", s.truncated)
        w.stringArray("paths", s.paths)
        w.stringArray("shaders", s.shaders)
        w.stringArray("resolutions", s.resolutions)
        w.stringArray("sample", s.sample)
        w.endObject()

        val c = l.codeIndex
        w.name("codeIndex").beginObject()
        w.field("entries", c.entries)
        w.field("thumb", c.thumb)
        w.field("arm", c.arm)
        w.field("unknown", c.unknown)
        w.field("capped", c.capped)
        w.field("fromSymbols", c.fromSymbols)
        w.field("fromExidx", c.fromExidx)
        w.field("fromInit", c.fromInit)
        w.field("branchTargets", c.branchTargets)
        w.field("exidxResolvedByBranch", c.exidxResolvedByBranch)
        w.field("exidxResolvedByHeuristic", c.exidxResolvedByHeuristic)
        w.field("modeConflicts", c.modeConflicts)
        w.field("regionsDecoded", c.regionsDecoded)
        w.field("decodedBytes", c.decodedBytes)
        w.endObject()

        w.stringArray("warnings", l.warnings)
        w.endObject()
    }
}
