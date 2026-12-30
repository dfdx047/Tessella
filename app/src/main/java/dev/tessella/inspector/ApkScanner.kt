// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

import java.io.File
import java.util.zip.ZipFile

/** Tabela extensão → categoria de asset, compartilhada com o extrator de strings. */
object AssetCategories {
    const val TEXTURES = "textures"
    const val SHADERS = "shaders"
    const val AUDIO = "audio"
    const val VIDEO = "video"
    const val FONTS = "fonts"
    const val SCRIPTS = "scripts"
    const val DATA = "data"
    const val NATIVE_LIBS = "nativeLibs"
    const val DEX = "dex"
    const val ANDROID_RES = "androidRes"
    const val OTHER = "other"

    val ALL = listOf(TEXTURES, SHADERS, AUDIO, VIDEO, FONTS, SCRIPTS, DATA, NATIVE_LIBS, DEX, ANDROID_RES, OTHER)

    private val byExt: Map<String, String> = HashMap<String, String>().apply {
        fun put(cat: String, vararg exts: String) {
            for (e in exts) this[e] = cat
        }
        put(TEXTURES, "png", "jpg", "jpeg", "webp", "tga", "dds", "pvr", "pvrtc", "pkm", "ktx", "ktx2", "astc",
            "etc", "etc1", "etc2", "bmp", "gif", "psd", "tex", "atc", "s3tc", "dxt")
        put(SHADERS, "glsl", "vert", "frag", "vsh", "fsh", "shader", "cg", "cginc", "hlsl", "spv", "fx",
            "glslv", "glslf", "comp", "geom", "tesc", "tese")
        put(AUDIO, "ogg", "mp3", "wav", "m4a", "aac", "opus", "mid", "midi", "xm", "it", "s3m", "mod", "bank",
            "fsb", "wem", "bnk", "flac", "amr", "caf", "acb", "awb", "aiff", "aif", "mogg")
        put(VIDEO, "mp4", "webm", "m4v", "ogv", "usm", "bik", "bk2", "3gp", "mkv", "avi", "mov")
        put(FONTS, "ttf", "otf", "fnt", "ttc", "woff")
        put(SCRIPTS, "lua", "luac", "js", "jsc", "py", "nut", "gd", "gdc", "cs", "squirrel")
        put(DATA, "json", "xml", "txt", "csv", "ini", "cfg", "dat", "bin", "pak", "obb", "assets", "unity3d",
            "bundle", "ress", "resource", "ab", "plist", "ccbi", "csb", "tmx", "atlas", "mtl", "obj", "fbx",
            "dae", "pck", "zip", "7z", "gz", "db", "sqlite", "sav", "s3e", "group", "icf", "yaml", "yml",
            "properties", "arc", "big", "pkg", "ucas", "utoc", "sig", "lang", "loc", "mesh", "anim", "skel")
    }

    fun ofExtension(ext: String): String? = byExt[ext]

    fun extensionOf(path: String): String {
        val slash = path.lastIndexOf('/')
        val dot = path.lastIndexOf('.')
        if (dot <= slash + 1 || dot == path.length - 1) return ""
        return path.substring(dot + 1).lowercase()
    }

    /** Categoria de um caminho dentro do APK/OBB. */
    fun classify(path: String): String {
        val ext = extensionOf(path)
        if (ext == "so") return NATIVE_LIBS
        val name = path.substringAfterLast('/')
        if (ext == "dex" && !path.contains('/')) return DEX
        if (path.startsWith("res/") || name == "resources.arsc" || path == "AndroidManifest.xml") return ANDROID_RES
        if (path.startsWith("META-INF/")) return OTHER
        byExt[ext]?.let { return it }
        // Unity guarda dados sem extensão (level0, sharedassets, GUIDs) em assets/bin/Data/.
        if (ext.isEmpty() && path.contains("bin/Data/")) return DATA
        return OTHER
    }
}

/** Acumula uma categoria mantendo só os primeiros N caminhos. */
internal class CategoryAccumulator(private val maxPaths: Int) {
    var count = 0
    var bytes = 0L
    val paths = ArrayList<String>()
    var truncated = false

    fun add(path: String, size: Long) {
        count++
        if (size > 0) bytes += size
        if (paths.size < maxPaths) paths.add(path) else truncated = true
    }

    fun toStats() = CategoryStats(count, bytes, paths.toList(), truncated)
}

/**
 * Detecta o motor do jogo juntando indícios (nomes de libs, layout de assets, classes JNI).
 * O motor com mais peso vira [EngineInfo.primary].
 */
class EngineDetector {
    private val evidence = LinkedHashMap<String, LinkedHashSet<String>>()
    private val score = HashMap<String, Int>()
    private val details = LinkedHashMap<String, String>()

    fun add(engine: String, why: String, weight: Int) {
        val set = evidence.getOrPut(engine) { LinkedHashSet() }
        if (set.size < 20 && set.add(why)) score[engine] = (score[engine] ?: 0) + weight
    }

    fun fromLibName(name: String) {
        val n = name.lowercase()
        when {
            n == "libunity.so" -> add("unity", "lib $name", 5)
            n == "libil2cpp.so" -> { add("unity", "lib $name", 3); details["unity.scriptingBackend"] = "il2cpp" }
            n.startsWith("libmono") -> {
                add("unity", "lib $name", 1)
                if (details["unity.scriptingBackend"] == null) details["unity.scriptingBackend"] = "mono"
            }
            n == "libue4.so" || n == "libunreal.so" || n.startsWith("libue3") || n.contains("unrealengine") ->
                add("unreal", "lib $name", 5)
            n.contains("cocos") -> add("cocos2d", "lib $name", 5)
            n == "libgdx.so" || n.startsWith("libgdx-") -> add("libgdx", "lib $name", 5)
            n.startsWith("libgodot") -> add("godot", "lib $name", 5)
            n.startsWith("libs3e") || n.contains("marmalade") -> add("marmalade", "lib $name", 5)
            n == "libyoyo.so" -> add("gamemaker", "lib $name", 5)
            n == "libcorona.so" -> add("corona", "lib $name", 5)
            n == "liblove.so" -> add("love2d", "lib $name", 5)
            n.startsWith("libsdl") -> add("sdl", "lib $name", 2)
        }
    }

    fun fromAssetPath(path: String) {
        when {
            path.startsWith("assets/bin/Data/") -> {
                add("unity", "assets/bin/Data/", 2)
                if (path.endsWith("global-metadata.dat")) details["unity.scriptingBackend"] = "il2cpp"
                else if (path.contains("bin/Data/Managed/") && path.endsWith(".dll") && details["unity.scriptingBackend"] == null) {
                    details["unity.scriptingBackend"] = "mono"
                }
            }
            path.endsWith(".pak") && path.contains("/Paks/") -> add("unreal", "Content/Paks/*.pak", 2)
            path.contains("UE4Game/") || path.endsWith("UE4CommandLine.txt") -> add("unreal", "UE4Game layout", 2)
            path.endsWith(".ccbi") || path.endsWith(".csb") -> add("cocos2d", "cocos assets (.ccbi/.csb)", 1)
            path.endsWith(".pck") || path.endsWith("project.binary") -> add("godot", "godot pack", 2)
            path.endsWith(".s3e") || path.endsWith("app.icf") -> add("marmalade", "marmalade ${path.substringAfterLast('/')}", 2)
            path.endsWith("game.droid") || path.endsWith("game.unx") -> add("gamemaker", "gamemaker data", 2)
        }
    }

    fun fromJniClass(cls: String) {
        when {
            cls.startsWith("com.unity3d.") -> add("unity", "JNI $cls", 3)
            cls.startsWith("com.epicgames.") -> add("unreal", "JNI $cls", 3)
            cls.startsWith("org.cocos2dx.") -> add("cocos2d", "JNI $cls", 3)
            cls.startsWith("com.badlogic.gdx") -> add("libgdx", "JNI $cls", 3)
            cls.startsWith("org.godotengine.") -> add("godot", "JNI $cls", 3)
            cls.startsWith("com.ideaworks3d.marmalade") -> add("marmalade", "JNI $cls", 3)
            cls.startsWith("com.yoyogames.") -> add("gamemaker", "JNI $cls", 3)
            cls.startsWith("org.libsdl.") -> add("sdl", "JNI $cls", 2)
        }
    }

    fun result(): EngineInfo {
        val ranked = score.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        val candidates = ranked.map { EngineCandidate(it.key, evidence[it.key]!!.toList()) }
        return EngineInfo(ranked.firstOrNull()?.key ?: "unknown", candidates, details.toMap())
    }
}

/**
 * Varre o APK e os OBBs, classifica assets por extensão/caminho e lista as libs nativas por
 * ABI. Nada é lido em memória além do diretório central do zip.
 */
class ApkScanner(
    private val maxPathsPerCategory: Int = 500,
    private val maxEntries: Int = 1_000_000,
) {
    class ScanResult(
        val apk: AssetContainer,
        val obbs: List<AssetContainer>,
        val nativeLibs: Map<String, List<NativeLibEntry>>,
        val engine: EngineDetector,
        val warnings: List<String>,
    )

    fun scan(apk: File, obbs: List<File>): ScanResult {
        val warnings = ArrayList<String>()
        val engine = EngineDetector()
        val libs = LinkedHashMap<String, MutableList<NativeLibEntry>>()
        val apkContainer = try {
            ZipFile(apk).use { scanZip(it, apk.name, apk.length(), engine, libs, warnings) }
        } catch (e: Exception) {
            warnings.add("APK ilegível: ${e.javaClass.simpleName}: ${e.message}")
            AssetContainer(apk.name, apk.length(), false, 0, 0, emptyMap())
        }
        return ScanResult(apkContainer, scanObbs(obbs, engine, warnings), libs, engine, warnings)
    }

    fun scanObbs(obbs: List<File>, engine: EngineDetector, warnings: MutableList<String>): List<AssetContainer> =
        obbs.map { obb ->
            val zip = try {
                ZipFile(obb)
            } catch (e: Exception) {
                null
            }
            if (zip == null) {
                AssetContainer(obb.name, obb.length(), false, 0, 0, emptyMap())
            } else {
                zip.use { scanZip(it, obb.name, obb.length(), engine, null, warnings) }
            }
        }

    /** Varre um zip aberto. Com [libsOut] não nulo, registra também as `.so` por ABI. */
    fun scanZip(
        zip: ZipFile,
        name: String,
        size: Long,
        engine: EngineDetector,
        libsOut: MutableMap<String, MutableList<NativeLibEntry>>?,
        warnings: MutableList<String>,
    ): AssetContainer {
        val acc = LinkedHashMap<String, CategoryAccumulator>()
        var count = 0
        var total = 0L
        val it = zip.entries()
        while (it.hasMoreElements()) {
            val e = try {
                it.nextElement()
            } catch (ex: Exception) {
                warnings.add("$name: entrada de zip ilegível (${ex.javaClass.simpleName})")
                break
            }
            if (e.isDirectory) continue
            if (count >= maxEntries) {
                warnings.add("$name: mais de $maxEntries entradas; o resto foi ignorado")
                break
            }
            count++
            val path = e.name
            val sz = e.size
            if (sz > 0) total += sz
            val cat = AssetCategories.classify(path)
            acc.getOrPut(cat) { CategoryAccumulator(maxPathsPerCategory) }.add(path, sz)
            engine.fromAssetPath(path)
            if (cat == AssetCategories.NATIVE_LIBS) {
                val libName = path.substringAfterLast('/')
                engine.fromLibName(libName)
                if (libsOut != null) {
                    val abi = abiOf(path)
                    libsOut.getOrPut(abi) { ArrayList() }.add(NativeLibEntry(path, libName, abi, sz))
                }
            }
        }
        val cats = LinkedHashMap<String, CategoryStats>()
        for (c in AssetCategories.ALL) acc[c]?.let { cats[c] = it.toStats() }
        return AssetContainer(name, size, true, count, total, cats)
    }

    companion object {
        val KNOWN_ABIS = setOf("armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64")
        val ABIS_32BIT_ARM = setOf("armeabi-v7a", "armeabi")

        /** ABI de um caminho: `lib/<abi>/x.so`, ou um segmento de ABI em qualquer lugar; senão "unknown". */
        fun abiOf(path: String): String {
            val segs = path.split('/')
            if (segs.size >= 3 && segs[0] == "lib") return segs[1]
            return segs.dropLast(1).lastOrNull { it in KNOWN_ABIS } ?: "unknown"
        }
    }
}
