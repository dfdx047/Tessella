// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

/**
 * Modelo do `tessella_map.json` (schema `tessella-map/1`). Só dados; a serialização fica em
 * [GameMapJson]. Todas as listas já chegam limitadas por quem as monta ([GameInspector.Limits]).
 */
data class GameMap(
    val schema: String = SCHEMA,
    val generatedAt: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val apkSha256: String,
    val executionMode: String,
    val engine: EngineInfo,
    val assets: AssetReport,
    val libraries: List<LibraryReport>,
    val warnings: List<String>,
) {
    companion object {
        const val SCHEMA = "tessella-map/1"
    }
}

data class EngineCandidate(val name: String, val evidence: List<String>)

/** [primary] é o motor mais provável ("unity", "unreal", "cocos2d", "libgdx", "godot", "marmalade", "unknown"). */
data class EngineInfo(val primary: String, val candidates: List<EngineCandidate>, val details: Map<String, String> = emptyMap())

/** Contagem, bytes e os primeiros caminhos de uma categoria de asset. */
data class CategoryStats(val count: Int, val bytes: Long, val paths: List<String>, val pathsTruncated: Boolean)

/** Um contêiner varrido (o APK ou um OBB). */
data class AssetContainer(
    val name: String,
    val size: Long,
    val isZip: Boolean,
    val entryCount: Int,
    val uncompressedBytes: Long,
    val categories: Map<String, CategoryStats>,
)

data class NativeLibEntry(val path: String, val name: String, val abi: String, val size: Long)

data class AssetReport(
    val apk: AssetContainer,
    val obbs: List<AssetContainer>,
    /** abi → libs (`lib/<abi>/` e `.so` achadas em `assets/`). */
    val nativeLibs: Map<String, List<NativeLibEntry>>,
)

data class FramePacing(
    val swapInterval: Boolean,
    val sleeps: List<String>,
    val clocks: List<String>,
    val choreographer: List<String>,
)

data class GraphicsInfo(
    val egl: List<String>,
    val gles: List<String>,
    val vulkan: List<String>,
    val nativeWindow: List<String>,
    val configuration: List<String>,
    /** `ANativeWindow_setBuffersGeometry` importado: ponto natural para forçar resolução. */
    val resolutionOverridePoint: Boolean,
    val queriesSurfaceSize: Boolean,
    val readsPixels: Boolean,
    val compressedTextures: Boolean,
    val compilesShaders: Boolean,
    /** `eglGetProcAddress`/`dlsym` importados: GL pode ser carregado em runtime, imports não contam tudo. */
    val dynamicGlLoading: Boolean,
    val framePacing: FramePacing,
)

data class InputInfo(
    val inputQueue: List<String>,
    val inputEvent: List<String>,
    val motionEvent: List<String>,
    val keyEvent: List<String>,
    /** Lê eixos (`AMotionEvent_getAxisValue`...) ⇒ provavelmente entende gamepad. */
    val gamepadAware: Boolean,
    val jniInputExports: List<String>,
)

data class FileAccessInfo(val assetManager: List<String>, val fileCalls: List<String>)

data class AudioInfo(
    val openSles: List<String>,
    val openAl: List<String>,
    val aaudio: List<String>,
    val middleware: List<String>,
)

data class JniExport(val symbol: String, val className: String, val method: String, val signature: String?)

data class JniInfo(
    val jniOnLoad: Boolean,
    val jniOnUnload: Boolean,
    val nativeActivityOnCreate: Boolean,
    val androidMain: Boolean,
    val exportCount: Int,
    val exports: List<JniExport>,
    /** `JNI_OnLoad` presente e nenhum `Java_*`: provavelmente usa `RegisterNatives`. */
    val likelyRegisterNatives: Boolean,
)

data class FunctionInfo(val name: String, val vaddr: Long, val size: Long, val bind: String, val thumb: Boolean)

data class StringsInfo(
    val scannedBytes: Long,
    val found: Int,
    val truncated: Boolean,
    val source: String,
    val sample: List<String>,
    val paths: List<String>,
    val shaders: List<String>,
    val resolutions: List<String>,
)

data class CodeIndexInfo(
    val entries: Int,
    val thumb: Int,
    val arm: Int,
    val unknown: Int,
    val capped: Boolean,
    val fromSymbols: Int,
    val fromExidx: Int,
    val fromInit: Int,
    val branchTargets: Int,
    val exidxResolvedByBranch: Int,
    val exidxResolvedByHeuristic: Int,
    val modeConflicts: Int,
    val regionsDecoded: Int,
    val decodedBytes: Long,
)

data class LibraryReport(
    val name: String,
    val path: String,
    val abi: String,
    val size: Long,
    val sha256: String,
    val soname: String?,
    val needed: List<String>,
    val glesVersion: String,
    val glesEvidence: List<String>,
    val importCount: Int,
    val exportCount: Int,
    val graphics: GraphicsInfo,
    val input: InputInfo,
    val files: FileAccessInfo,
    val audio: AudioInfo,
    val jni: JniInfo,
    val functionCount: Int,
    val functionsTruncated: Boolean,
    val functions: List<FunctionInfo>,
    val strings: StringsInfo,
    val codeIndex: CodeIndexInfo,
    val warnings: List<String>,
)
