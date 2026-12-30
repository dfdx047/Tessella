// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

/**
 * Decodifica nomes de exports JNI (`Java_<classe>_<método>[__<assinatura>]`) segundo a regra
 * de mangling da especificação JNI: `_` separa componentes, `_1` = `_`, `_2` = `;`, `_3` = `[`,
 * `_0xxxx` = caractere Unicode, e `__` inicia a assinatura de argumentos (sobrecarga).
 *
 * Limite: um método cujo nome começa com `_` (mangled `_1...`) logo depois da classe produz
 * `__1...`, que é lido como início de assinatura — a mesma ambiguidade que a JVM resolve tentando
 * as duas formas; aqui fica a primeira.
 */
object JniNames {
    fun decode(symbol: String): JniExport? {
        if (!symbol.startsWith("Java_")) return null
        val s = symbol.substring(5)
        val parts = ArrayList<String>()
        val cur = StringBuilder()
        var sig: StringBuilder? = null
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val target = sig ?: cur
            if (c != '_') {
                target.append(c)
                i++
                continue
            }
            val n = if (i + 1 < s.length) s[i + 1] else '\u0000'
            when {
                n == '1' -> { target.append('_'); i += 2 }
                n == '2' -> { target.append(';'); i += 2 }
                n == '3' -> { target.append('['); i += 2 }
                n == '0' && i + 6 <= s.length && isHex(s, i + 2, i + 6) -> {
                    target.append(s.substring(i + 2, i + 6).toInt(16).toChar())
                    i += 6
                }
                n == '_' && sig == null -> {
                    parts.add(cur.toString())
                    cur.setLength(0)
                    sig = StringBuilder()
                    i += 2
                }
                else -> {
                    if (sig != null) sig.append('/') else {
                        parts.add(cur.toString())
                        cur.setLength(0)
                    }
                    i++
                }
            }
        }
        if (sig == null) parts.add(cur.toString())
        if (parts.size < 2 || parts.any { it.isEmpty() }) return null
        return JniExport(
            symbol = symbol,
            className = parts.dropLast(1).joinToString("."),
            method = parts.last(),
            signature = sig?.let { "($it)" },
        )
    }

    private fun isHex(s: String, from: Int, to: Int): Boolean {
        for (k in from until to) if (Character.digit(s[k], 16) < 0) return false
        return true
    }
}

/**
 * Extrai strings ASCII imprimíveis (terminadas em NUL) de dados só-leitura: seções `.rodata*`;
 * sem seções, PT_LOAD só-leitura não executável; sem isso, PT_LOAD não graváveis (em libs
 * antigas o `.rodata` mora no segmento R+X).
 */
object StringScanner {
    class Result(val info: StringsInfo, val markers: Set<String>)

    private val RESOLUTION = Regex("(?<![0-9])[0-9]{3,4}x[0-9]{3,4}(?![0-9])")
    private val SHADER_STRONG = listOf("gl_FragColor", "gl_Position", "gl_FragData", "gl_FragCoord", "#version ")
    private val SHADER_WEAK = listOf("precision ", "uniform ", "attribute ", "varying ")
    private val GLSL_TYPES = listOf("vec2", "vec3", "vec4", "mat3", "mat4", "sampler", "float", "highp", "mediump", "lowp")

    /**
     * Fonte de shader: marcador forte (`gl_Position`, `#version`...) ou um qualificador GLSL
     * (`precision`/`uniform`...) junto de `;` e de um tipo GLSL — evita casar mensagens de erro
     * como "allocating uniform buffers".
     */
    fun looksLikeShader(s: String): Boolean =
        SHADER_STRONG.any { s.contains(it) } ||
            (s.contains(';') && SHADER_WEAK.any { s.contains(it) } && GLSL_TYPES.any { s.contains(it) })

    fun scan(elf: Elf32File, limits: GameInspector.Limits, markers: List<String> = emptyList()): Result {
        val regions = ArrayList<Pair<Long, Long>>() // offset, size
        var source = "none"
        val ro = elf.sections.filter {
            it.name.startsWith(".rodata") && it.type == Elf32File.SHT_PROGBITS && !it.isExecutable && !it.isWritable
        }
        if (ro.isNotEmpty()) {
            source = "sections:" + ro.joinToString(",") { it.name }
            ro.forEach { regions.add(Pair(it.offset, it.size)) }
        } else {
            val segs = elf.programHeaders.filter { it.isLoad && !it.isExecutable && !it.isWritable && it.fileSize > 0 }
            if (segs.isNotEmpty()) {
                source = "segments:r"
                segs.forEach { regions.add(Pair(it.offset, it.fileSize)) }
            } else {
                val rx = elf.programHeaders.filter { it.isLoad && !it.isWritable && it.fileSize > 0 }
                if (rx.isNotEmpty()) {
                    source = "segments:rx"
                    rx.forEach { regions.add(Pair(it.offset, it.fileSize)) }
                }
            }
        }
        val sample = ArrayList<String>()
        val paths = ArrayList<String>()
        val shaders = ArrayList<String>()
        val resolutions = ArrayList<String>()
        val foundMarkers = HashSet<String>()
        var found = 0
        var scanned = 0L
        var stopped = false
        val maxLen = limits.maxStringLength.coerceAtLeast(limits.minStringLength)
        val bytes = ByteArray(maxLen)
        outer@ for ((off, sizeIn) in regions) {
            val budget = limits.maxStringScanBytes - scanned
            if (budget <= 0) {
                stopped = true
                break
            }
            val size = minOf(sizeIn, budget, (elf.length - off).coerceAtLeast(0))
            val buf = elf.slice(off, size) ?: continue
            scanned += size
            var runStart = -1
            var n = 0
            val limit = size.toInt()
            for (p in 0..limit) {
                val b = if (p < limit) buf.get(p).toInt() and 0xFF else 0
                val printable = (b in 0x20..0x7E) || b == 0x09 || b == 0x0A || b == 0x0D
                if (printable) {
                    if (runStart < 0) {
                        runStart = p
                        n = 0
                    }
                    if (n < maxLen) bytes[n] = b.toByte()
                    n++
                    continue
                }
                if (runStart >= 0 && b == 0 && n >= limits.minStringLength) {
                    val s = String(bytes, 0, minOf(n, maxLen), Charsets.US_ASCII)
                    found++
                    if (sample.size < limits.maxStringsPerLib) sample.add(s)
                    classify(s, paths, shaders, resolutions, limits.maxCategoryStrings)
                    for (m in markers) if (m !in foundMarkers && s.contains(m)) foundMarkers.add(m)
                    if (found >= limits.maxStringsScanned) {
                        stopped = true
                        break@outer
                    }
                }
                runStart = -1
            }
        }
        val info = StringsInfo(
            scannedBytes = scanned, found = found, truncated = stopped || found > sample.size, source = source,
            sample = sample, paths = paths, shaders = shaders, resolutions = resolutions,
        )
        return Result(info, foundMarkers)
    }

    private fun classify(s: String, paths: MutableList<String>, shaders: MutableList<String>, res: MutableList<String>, cap: Int) {
        val isShader = looksLikeShader(s)
        if (isShader) {
            if (shaders.size < cap) shaders.add(s)
        } else if (paths.size < cap && looksLikePath(s)) {
            paths.add(s)
        }
        if (res.size < cap && (s.contains("%dx%d") || (s.contains('x') && RESOLUTION.containsMatchIn(s)))) res.add(s)
    }

    fun looksLikePath(s: String): Boolean {
        if (s.contains('/')) return true
        val dot = s.lastIndexOf('.')
        if (dot <= 0 || dot == s.length - 1 || s.length - dot > 8) return false
        val ext = s.substring(dot + 1).lowercase()
        return AssetCategories.ofExtension(ext) != null
    }
}

/**
 * Classifica uma `.so` de 32 bits pelos símbolos importados (indefinidos) e exportados, e monta
 * o [LibraryReport] e o índice de código.
 */
object LibraryAnalyzer {
    class Output(val report: LibraryReport, val index: ElfFunctionIndex.Index)

    private val GLES3_ONLY = setOf(
        "glBindVertexArray", "glGenVertexArrays", "glTexStorage2D", "glTexStorage3D", "glDrawBuffers",
        "glMapBufferRange", "glBlitFramebuffer", "glGetStringi", "glTexImage3D", "glDrawArraysInstanced",
        "glDrawElementsInstanced", "glVertexAttribDivisor", "glFenceSync", "glClientWaitSync",
        "glGenSamplers", "glBindBufferBase", "glUniformBlockBinding", "glInvalidateFramebuffer",
        "glRenderbufferStorageMultisample", "glReadBuffer", "glProgramBinary", "glDispatchCompute",
    )
    private val GLES1_ONLY = setOf(
        "glMatrixMode", "glLoadIdentity", "glVertexPointer", "glTexCoordPointer", "glColorPointer",
        "glNormalPointer", "glEnableClientState", "glDisableClientState", "glTexEnvf", "glTexEnvi",
        "glOrthof", "glOrthox", "glFrustumf", "glPushMatrix", "glPopMatrix", "glColor4f", "glColor4ub",
        "glTranslatef", "glRotatef", "glScalef", "glLoadMatrixf", "glMultMatrixf", "glShadeModel",
        "glAlphaFunc", "glPointSizePointerOES",
    )
    private val GLES2 = setOf(
        "glShaderSource", "glCreateProgram", "glCreateShader", "glCompileShader", "glLinkProgram",
        "glUseProgram", "glVertexAttribPointer", "glGetUniformLocation", "glUniformMatrix4fv",
    )
    private val SLEEPS = setOf("usleep", "nanosleep", "clock_nanosleep", "sleep", "sched_yield")
    private val CLOCKS = setOf("clock_gettime", "gettimeofday", "clock", "time")
    private val FILE_CALLS = setOf(
        "fopen", "fopen64", "freopen", "fdopen", "open", "open64", "openat", "__open_2", "__openat_2",
        "opendir", "fdopendir", "readdir", "readdir64", "stat", "stat64", "lstat", "lstat64", "fstat",
        "fstat64", "fstatat", "access", "mkdir", "unlink", "remove", "rename", "mmap", "mmap64",
    )
    private val INPUT_WORDS = listOf(
        "touch", "keydown", "keyup", "onkey", "keyevent", "keypress", "joystick", "gamepad", "motionevent",
    )
    val GLES_MARKERS = listOf(
        "#version 300 es", "#version 310 es", "#version 320 es", "libGLESv3.so", "libGLESv2.so",
        "libGLESv1_CM.so", "libvulkan.so",
    )

    fun analyze(
        elf: Elf32File,
        name: String,
        path: String,
        abi: String,
        size: Long,
        sha256: String,
        limits: GameInspector.Limits,
    ): Output {
        val importSet = java.util.TreeSet<String>()
        for (s in elf.allSymbols) if (s.isImport) importSet.add(s.name)
        val exportSet = java.util.TreeSet<String>()
        for (s in elf.dynamicSymbols) if (s.isDefined && s.isGlobal && s.name.isNotEmpty()) exportSet.add(s.name)
        val definedNames = HashSet<String>()
        for (s in elf.allSymbols) if (s.isDefined && s.name.isNotEmpty()) definedNames.add(s.name)
        val cap = limits.maxFeatureList
        fun imp(pred: (String) -> Boolean) = importSet.asSequence().filter(pred).take(cap).toList()

        val strings = StringScanner.scan(elf, limits, GLES_MARKERS)

        // ---- gráficos
        val gles = imp { it.length > 2 && it.startsWith("gl") && it[2].isUpperCase() }
        val glesAll = importSet.filter { it.length > 2 && it.startsWith("gl") && it[2].isUpperCase() }.toSet()
        val dynamicGl = "eglGetProcAddress" in importSet ||
            ("dlsym" in importSet && glesAll.isEmpty() && strings.markers.any { it.startsWith("libGLES") })
        val graphics = GraphicsInfo(
            egl = imp { it.startsWith("egl") },
            gles = gles,
            vulkan = imp { it.startsWith("vk") && it.length > 2 && it[2].isUpperCase() },
            nativeWindow = imp { it.startsWith("ANativeWindow_") },
            configuration = imp { it.startsWith("AConfiguration_") },
            resolutionOverridePoint = "ANativeWindow_setBuffersGeometry" in importSet,
            queriesSurfaceSize = "eglQuerySurface" in importSet || "ANativeWindow_getWidth" in importSet ||
                "ANativeWindow_getHeight" in importSet,
            readsPixels = "glReadPixels" in importSet,
            compressedTextures = importSet.any { it.startsWith("glCompressedTex") },
            compilesShaders = "glShaderSource" in importSet,
            dynamicGlLoading = dynamicGl,
            framePacing = FramePacing(
                swapInterval = "eglSwapInterval" in importSet,
                sleeps = importSet.filter { it in SLEEPS },
                clocks = importSet.filter { it in CLOCKS },
                choreographer = imp { it.startsWith("AChoreographer_") },
            ),
        )
        val (glesVersion, glesEvidence) = guessGles(elf.needed, glesAll, strings.markers)

        // ---- entrada
        val input = InputInfo(
            inputQueue = imp { it.startsWith("AInputQueue_") },
            inputEvent = imp { it.startsWith("AInputEvent_") },
            motionEvent = imp { it.startsWith("AMotionEvent_") },
            keyEvent = imp { it.startsWith("AKeyEvent_") },
            gamepadAware = "AMotionEvent_getAxisValue" in importSet || "AMotionEvent_getHistoricalAxisValue" in importSet,
            jniInputExports = exportSet.asSequence().filter { n ->
                val l = n.lowercase()
                (n.startsWith("Java_") || l.contains("native")) && INPUT_WORDS.any { l.contains(it) }
            }.take(cap).toList(),
        )

        val files = FileAccessInfo(
            assetManager = imp { it.startsWith("AAssetManager_") || it.startsWith("AAsset_") || it.startsWith("AAssetDir_") },
            fileCalls = importSet.filter { it in FILE_CALLS },
        )

        val audio = AudioInfo(
            openSles = imp { it == "slCreateEngine" || it.startsWith("SL_IID_") },
            openAl = imp { (it.startsWith("alc") && it.length > 3 && it[3].isUpperCase()) || (it.startsWith("al") && it.length > 2 && it[2].isUpperCase()) },
            aaudio = imp { it.startsWith("AAudio") },
            middleware = audioMiddleware(name, elf.needed, definedNames),
        )

        // ---- JNI
        val javaExports = exportSet.filter { it.startsWith("Java_") }
        val decoded = javaExports.asSequence().mapNotNull { JniNames.decode(it) }.take(limits.maxJniExports).toList()
        val jniOnLoad = "JNI_OnLoad" in exportSet
        val jni = JniInfo(
            jniOnLoad = jniOnLoad,
            jniOnUnload = "JNI_OnUnload" in exportSet,
            nativeActivityOnCreate = "ANativeActivity_onCreate" in exportSet,
            androidMain = "android_main" in definedNames,
            exportCount = javaExports.size,
            exports = decoded,
            likelyRegisterNatives = jniOnLoad && javaExports.isEmpty(),
        )

        // ---- funções patcháveis
        val seen = HashSet<String>()
        val fnList = ArrayList<FunctionInfo>()
        for (s in elf.allSymbols) {
            if (!s.isDefined || s.type != Elf32File.STT_FUNC || s.name.isEmpty() || s.name.startsWith("$")) continue
            if (!seen.add(s.name + "@" + s.value)) continue
            fnList.add(FunctionInfo(s.name, s.value, s.size, s.bindName, s.isThumb))
        }
        fnList.sortWith(compareBy<FunctionInfo> { it.name }.thenBy { it.vaddr })
        val functions = if (fnList.size > limits.maxFunctionsPerLib) fnList.subList(0, limits.maxFunctionsPerLib).toList() else fnList

        // ---- índice de código
        val index = ElfFunctionIndex.build(
            elf,
            ElfFunctionIndex.Options(includeBranchTargets = limits.includeBranchTargets, maxEntries = limits.maxCodeEntries),
        )
        val codeIndex = CodeIndexInfo(
            entries = index.entries.size, thumb = index.thumbCount, arm = index.armCount,
            unknown = index.unknownMode.size, capped = index.capped, fromSymbols = index.fromSymbols,
            fromExidx = index.fromExidx, fromInit = index.fromInit, branchTargets = index.branchTargets,
            exidxResolvedByBranch = index.exidxResolvedByBranch, exidxResolvedByHeuristic = index.exidxResolvedByHeuristic,
            modeConflicts = index.modeConflicts, regionsDecoded = index.regionsDecoded, decodedBytes = index.decodedBytes,
        )

        val report = LibraryReport(
            name = name, path = path, abi = abi, size = size, sha256 = sha256, soname = elf.soname,
            needed = elf.needed, glesVersion = glesVersion, glesEvidence = glesEvidence,
            importCount = importSet.size, exportCount = exportSet.size,
            graphics = graphics, input = input, files = files, audio = audio, jni = jni,
            functionCount = fnList.size, functionsTruncated = fnList.size > functions.size, functions = functions,
            strings = strings.info, codeIndex = codeIndex,
            warnings = (elf.warnings + index.warnings).take(100),
        )
        return Output(report, index)
    }

    /** Palpite de versão GLES: "3.x", "2.0", "1.x", "none" (sem indício) ou "unknown". */
    fun guessGles(needed: List<String>, glImports: Set<String>, markers: Set<String>): Pair<String, List<String>> {
        val ev = ArrayList<String>()
        var level = 0
        fun bump(l: Int, why: String) {
            ev.add(why)
            if (l > level) level = l
        }
        if ("libGLESv3.so" in needed) bump(3, "DT_NEEDED libGLESv3.so")
        if ("libGLESv2.so" in needed) bump(2, "DT_NEEDED libGLESv2.so")
        if ("libGLESv1_CM.so" in needed) bump(1, "DT_NEEDED libGLESv1_CM.so")
        glImports.filter { it in GLES3_ONLY }.take(5).forEach { bump(3, "import $it") }
        glImports.filter { it in GLES2 }.take(3).forEach { bump(2, "import $it") }
        glImports.filter { it in GLES1_ONLY }.take(3).forEach { bump(1, "import $it") }
        for (m in markers) {
            when {
                m.startsWith("#version 3") -> bump(3, "string \"$m\"")
                m == "libGLESv3.so" -> bump(3, "string $m")
                m == "libGLESv2.so" -> bump(2, "string $m")
                m == "libGLESv1_CM.so" -> bump(1, "string $m")
            }
        }
        val v = when (level) {
            3 -> "3.x"
            2 -> "2.0"
            1 -> "1.x"
            else -> if (glImports.isEmpty()) "none" else "unknown"
        }
        return Pair(v, ev)
    }

    private fun audioMiddleware(name: String, needed: List<String>, defined: Set<String>): List<String> {
        val out = java.util.TreeSet<String>()
        val libs = needed + name
        fun lib(sub: String) = libs.any { it.contains(sub, ignoreCase = true) }
        fun sym(pred: (String) -> Boolean) = defined.any(pred)
        if (lib("fmod") || sym { it.startsWith("FMOD_") || it.contains("4FMOD") }) out.add("fmod")
        if (lib("AkSoundEngine") || sym { it.startsWith("_ZN2AK") }) out.add("wwise")
        if (sym { it.contains("4oboe") }) out.add("oboe")
        if (lib("openal") || sym { it == "alcOpenDevice" }) out.add("openal")
        if (sym { it == "Mix_OpenAudio" }) out.add("sdl_mixer")
        if (lib("libSDL2") || sym { it == "SDL_Init" }) out.add("sdl")
        if (lib("libmiles") || sym { it.startsWith("AIL_") }) out.add("miles")
        if (lib("libcri") || sym { it.startsWith("criAtom") }) out.add("criware")
        return out.toList()
    }
}
