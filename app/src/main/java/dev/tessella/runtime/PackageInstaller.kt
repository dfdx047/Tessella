// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context
import dev.tessella.mods.MiniJson
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Universal installer for Android game packages (.apk, wrapper installer .apk,
 * .xapk, .apks, .apkm, cache/bundle .zip, and .obb expansion files).
 *
 * All inspection and unpacking streams through fixed 64 KB buffers with
 * atomic `.part` writes and Zip Slip canonical path checks so gigabyte-sized
 * installers never spike heap usage.
 */
object PackageInstaller {

    enum class PackageKind {
        STANDALONE_APK,
        WRAPPER_INSTALLER,
        XAPK,
        SPLIT_BUNDLE,
        ZIP_BUNDLE,
        DATA_ONLY_ZIP,
        UNKNOWN,
    }

    enum class InstallStage {
        STAGING,
        INSPECTING,
        EXTRACTING_APK,
        MERGING_SPLITS,
        IMPORTING_APK,
        EXTRACTING_OBB,
        EXTRACTING_DATA,
    }

    data class ApkCandidate(
        val entryName: String,
        val sizeBytes: Long,
        val hasArmV7: Boolean,
        val hasArmV6: Boolean,
        val hasArm64: Boolean,
        val hasDex: Boolean,
        val isSplitHint: Boolean,
    )

    data class EmbeddedObbSpec(
        val entryName: String,
        val outputFileName: String,
        val packageName: String?,
    )

    data class InspectionResult(
        val kind: PackageKind,
        val apkCandidates: List<ApkCandidate>,
        val primaryApk: ApkCandidate?,
        val splitApks: List<ApkCandidate>,
        val obbSpecs: List<EmbeddedObbSpec>,
        val dataEntries: List<String>,
        val hasAutoDataLayout: Boolean,
        val inferredPackageName: String? = null,
        val estimatedExtractBytes: Long = 0L,
    )

    data class InstallSummary(
        val app: ApkInfo?,
        val duplicate: Boolean,
        val kind: PackageKind,
        val obbCount: Int,
        val dataFileCount: Int,
        val splitMerged: Boolean,
        val error: String? = null,
    )

    private const val BUFFER_SIZE = 1 shl 16
    private const val MIN_EMBEDDED_APK_BYTES = 4L * 1024L
    private const val MAX_EMBEDDED_APK_BYTES = 512L * 1024L * 1024L
    private const val MAX_METADATA_JSON_BYTES = 1024L * 1024L
    private const val MAX_EXTRACT_BYTES = 12L * 1024L * 1024L * 1024L
    private const val FREE_MARGIN = 64L * 1024L * 1024L

    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    /** Inspects an already-local package archive (.apk, .xapk, .apks, .apkm, .zip). */
    fun inspectZip(file: File, fileName: String = file.name): InspectionResult {
        if (!file.isFile) {
            return InspectionResult(
                kind = PackageKind.UNKNOWN,
                apkCandidates = emptyList(),
                primaryApk = null,
                splitApks = emptyList(),
                obbSpecs = emptyList(),
                dataEntries = emptyList(),
                hasAutoDataLayout = false,
            )
        }
        return runCatching {
            ZipFile(file).use { zip -> inspectOpenedZip(zip, fileName, file.length()) }
        }.getOrElse {
            InspectionResult(
                kind = PackageKind.UNKNOWN,
                apkCandidates = emptyList(),
                primaryApk = null,
                splitApks = emptyList(),
                obbSpecs = emptyList(),
                dataEntries = emptyList(),
                hasAutoDataLayout = false,
            )
        }
    }

    private fun inspectOpenedZip(zip: ZipFile, fileName: String, fileLength: Long): InspectionResult {
        var hasRootManifest = false
        var rootHasArmV7 = false
        var rootHasArmV6 = false
        var rootHasArm64 = false
        var rootHasOtherLib = false
        var rootHasDex = false

        val regularEntries = ArrayList<ZipEntry>()
        val apkEntries = ArrayList<ZipEntry>()
        var manifestJsonEntry: ZipEntry? = null
        var obbInfoJsonEntry: ZipEntry? = null

        val enumeration = zip.entries()
        while (enumeration.hasMoreElements()) {
            val entry = enumeration.nextElement()
            if (entry.isDirectory) continue
            val safe = GuestData.safePath(entry.name) ?: continue
            if (isJunk(safe)) continue
            regularEntries += entry

            when {
                safe == ApkManifest.FILE -> hasRootManifest = true
                safe.startsWith("classes") && safe.endsWith(".dex") -> rootHasDex = true
                safe.startsWith("lib/") && safe.endsWith(".so") -> {
                    when (safe.split('/').getOrNull(1)) {
                        "armeabi-v7a" -> rootHasArmV7 = true
                        "armeabi" -> rootHasArmV6 = true
                        "arm64-v8a" -> rootHasArm64 = true
                        else -> rootHasOtherLib = true
                    }
                }
                safe.equals("manifest.json", ignoreCase = true) -> manifestJsonEntry = entry
                safe.equals("assets/obb/info.json", ignoreCase = true) -> obbInfoJsonEntry = entry
            }

            if (safe.endsWith(".apk", ignoreCase = true)) {
                apkEntries += entry
            }
        }

        val entryByName = regularEntries.associateBy { it.name }

        if (hasRootManifest) {
            return inspectRootApk(
                zip = zip,
                entries = regularEntries,
                entryByName = entryByName,
                obbInfoJsonEntry = obbInfoJsonEntry,
                rootHasAnyLib = rootHasArmV7 || rootHasArmV6 || rootHasArm64 || rootHasOtherLib,
                fileLength = fileLength,
            )
        }

        return inspectContainerArchive(
            zip = zip,
            fileName = fileName,
            entries = regularEntries,
            entryByName = entryByName,
            apkEntries = apkEntries,
            manifestJsonEntry = manifestJsonEntry,
            fileLength = fileLength,
        )
    }

    private fun inspectRootApk(
        zip: ZipFile,
        entries: List<ZipEntry>,
        entryByName: Map<String, ZipEntry>,
        obbInfoJsonEntry: ZipEntry?,
        rootHasAnyLib: Boolean,
        fileLength: Long,
    ): InspectionResult {
        val candidates = ArrayList<ApkCandidate>()
        // Wrapper installers (e.g. LiteAPKs / Saves Container) wrap a real APK under assets/
        // often disguised as .png/.bin/.dat and ship zero native libs of their own at root.
        if (!rootHasAnyLib) {
            for (entry in entries) {
                val safe = GuestData.safePath(entry.name) ?: continue
                if (!safe.startsWith("assets/", ignoreCase = true)) continue
                val size = entry.size
                if (size in 0 until MIN_EMBEDDED_APK_BYTES || size > MAX_EMBEDDED_APK_BYTES) {
                    continue
                }
                if (!startsWithZipMagic(zip, entry)) continue
                probeInnerApk(zip, entry)?.let { candidates += it }
            }
        }

        if (candidates.isEmpty()) {
            return InspectionResult(
                kind = PackageKind.STANDALONE_APK,
                apkCandidates = emptyList(),
                primaryApk = null,
                splitApks = emptyList(),
                obbSpecs = emptyList(),
                dataEntries = emptyList(),
                hasAutoDataLayout = false,
                estimatedExtractBytes = fileLength + FREE_MARGIN,
            )
        }

        val obbSpecs = ArrayList<EmbeddedObbSpec>()
        val usedObbEntries = HashSet<String>()
        var inferredPkg: String? = null

        if (obbInfoJsonEntry != null) {
            parseWrapperObbInfo(zip, obbInfoJsonEntry, entryByName).forEach { spec ->
                if (usedObbEntries.add(spec.entryName)) {
                    obbSpecs += spec
                    if (inferredPkg == null) inferredPkg = spec.packageName
                }
            }
        }

        val dataEntries = ArrayList<String>()
        for (entry in entries) {
            val safe = GuestData.safePath(entry.name) ?: continue
            if (safe in usedObbEntries) continue
            val baseName = safe.substringAfterLast('/')
            if (baseName.endsWith(".obb", ignoreCase = true)) {
                val exp = GuestData.expansion(baseName)
                val pkg = exp?.packageName ?: packageFromObbPath(safe)
                obbSpecs += EmbeddedObbSpec(safe, baseName, pkg)
                usedObbEntries += safe
                if (inferredPkg == null) inferredPkg = pkg
            } else if (!safe.startsWith("assets/", ignoreCase = true) && GuestData.hasSharedLayout(safe)) {
                dataEntries += safe
            }
        }

        val primary = pickPrimaryApk(candidates)
        val estimated = (primary?.sizeBytes?.coerceAtLeast(0L) ?: 0L) +
            obbSpecs.sumOf { (entryByName[it.entryName]?.size ?: 0L).coerceAtLeast(0L) } +
            dataEntries.sumOf { (entryByName[it]?.size ?: 0L).coerceAtLeast(0L) }

        return InspectionResult(
            kind = PackageKind.WRAPPER_INSTALLER,
            apkCandidates = candidates,
            primaryApk = primary,
            splitApks = emptyList(),
            obbSpecs = obbSpecs,
            dataEntries = dataEntries,
            hasAutoDataLayout = obbSpecs.isNotEmpty() || dataEntries.isNotEmpty(),
            inferredPackageName = inferredPkg,
            estimatedExtractBytes = (if (estimated > 0L) estimated else fileLength * 2L) + FREE_MARGIN,
        )
    }

    private fun inspectContainerArchive(
        zip: ZipFile,
        fileName: String,
        entries: List<ZipEntry>,
        entryByName: Map<String, ZipEntry>,
        apkEntries: List<ZipEntry>,
        manifestJsonEntry: ZipEntry?,
        fileLength: Long,
    ): InspectionResult {
        val candidates = ArrayList<ApkCandidate>()
        for (entry in apkEntries) {
            probeInnerApk(zip, entry)?.let { candidates += it }
        }

        val obbSpecs = ArrayList<EmbeddedObbSpec>()
        val usedObbEntries = HashSet<String>()
        var inferredPkg: String? = null

        if (manifestJsonEntry != null) {
            val (pkg, specs) = parseXapkManifest(zip, manifestJsonEntry, entryByName)
            inferredPkg = pkg
            for (spec in specs) {
                if (usedObbEntries.add(spec.entryName)) {
                    obbSpecs += spec
                    if (inferredPkg == null) inferredPkg = spec.packageName
                }
            }
        }

        val apkEntryNames = candidates.map { it.entryName }.toHashSet()
        val dataEntries = ArrayList<String>()

        for (entry in entries) {
            val safe = GuestData.safePath(entry.name) ?: continue
            if (safe in apkEntryNames || safe in usedObbEntries) continue
            if (safe.equals("manifest.json", ignoreCase = true)) continue

            val baseName = safe.substringAfterLast('/')
            if (baseName.endsWith(".obb", ignoreCase = true)) {
                val exp = GuestData.expansion(baseName)
                val pkg = exp?.packageName ?: packageFromObbPath(safe) ?: inferredPkg
                obbSpecs += EmbeddedObbSpec(safe, baseName, pkg)
                usedObbEntries += safe
                if (inferredPkg == null) inferredPkg = pkg
            } else if (GuestData.hasSharedLayout(safe)) {
                dataEntries += safe
            }
        }

        val primary = pickPrimaryApk(candidates)
        val splits = if (primary != null) pickCompatibleSplits(primary, candidates) else emptyList()

        val ext = fileName.substringAfterLast('.', "").lowercase()
        val kind = when {
            candidates.isEmpty() -> PackageKind.DATA_ONLY_ZIP
            ext == "xapk" || manifestJsonEntry != null -> PackageKind.XAPK
            ext == "apks" || ext == "apkm" || splits.isNotEmpty() -> PackageKind.SPLIT_BUNDLE
            else -> PackageKind.ZIP_BUNDLE
        }

        val estimated = (primary?.sizeBytes?.coerceAtLeast(0L) ?: 0L) +
            splits.sumOf { it.sizeBytes.coerceAtLeast(0L) } +
            obbSpecs.sumOf { (entryByName[it.entryName]?.size ?: 0L).coerceAtLeast(0L) } +
            dataEntries.sumOf { (entryByName[it]?.size ?: 0L).coerceAtLeast(0L) }

        return InspectionResult(
            kind = kind,
            apkCandidates = candidates,
            primaryApk = primary,
            splitApks = splits,
            obbSpecs = obbSpecs,
            dataEntries = dataEntries,
            hasAutoDataLayout = obbSpecs.isNotEmpty() || dataEntries.isNotEmpty(),
            inferredPackageName = inferredPkg,
            estimatedExtractBytes = (if (estimated > 0L) estimated else fileLength * 2L) + FREE_MARGIN,
        )
    }

    /** Returns true when [splitApk] carries a compiled resource table (`resources.arsc`). */
    internal fun hasResourceTable(splitApk: File): Boolean = runCatching {
        ZipFile(splitApk).use { zip -> zip.getEntry("resources.arsc") != null }
    }.getOrDefault(false)

    /**
     * Preserves resource-bearing split APKs (`config.xxhdpi.apk`, `config.<lang>.apk`,
     * feature splits with `resources.arsc`) beside the installed base APK so
     * [ApkResources] can attach every split to `AssetManager` without losing
     * compiled resource tables discarded during [mergeSplits].
     */
    internal fun preserveResourceSplits(
        splitApks: List<File>,
        installedApkPath: String,
    ): Int {
        val resourceSplits = splitApks.filter { it.isFile && hasResourceTable(it) }
        val targetDir = ApkResources.splitsDirFor(installedApkPath)
        targetDir.deleteRecursively()
        if (resourceSplits.isEmpty()) return 0
        if (!targetDir.mkdirs() && !targetDir.isDirectory) return 0
        var preserved = 0
        for ((index, split) in resourceSplits.withIndex()) {
            val safeName = split.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val fileName = if (safeName.endsWith(".apk", ignoreCase = true)) {
                "${index}_$safeName"
            } else {
                "${index}_$safeName.apk"
            }
            val dest = File(targetDir, fileName)
            val part = File(targetDir, "$fileName.part")
            part.delete()
            val ok = runCatching {
                split.copyTo(part, overwrite = true)
                dest.delete()
                part.renameTo(dest)
            }.getOrDefault(false)
            if (ok) {
                preserved++
            } else {
                part.delete()
            }
        }
        return preserved
    }

    /**
     * Merges a base split APK and compatible configuration/feature splits into a
     * single APK archive cleanly readable by GuestLauncher, Library, and ApkResources.
     */
    fun mergeSplits(
        baseApk: File,
        splitApks: List<File>,
        outputApk: File,
        cancelled: () -> Boolean = { false },
    ): Boolean {
        if (!baseApk.isFile) return false
        outputApk.parentFile?.mkdirs()
        val part = File(outputApk.parentFile, outputApk.name + ".part")
        part.delete()
        val writtenEntries = HashSet<String>()
        var nextDexIndex = 2
        val buffer = ByteArray(BUFFER_SIZE)

        return try {
            ZipOutputStream(part.outputStream().buffered(BUFFER_SIZE)).use { out ->
                ZipFile(baseApk).use { baseZip ->
                    val entries = baseZip.entries()
                    while (entries.hasMoreElements()) {
                        if (cancelled()) {
                            part.delete()
                            return false
                        }
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val safe = GuestData.safePath(entry.name) ?: continue
                        if (isSignatureEntry(safe)) continue
                        if (!writtenEntries.add(safe)) continue
                        if (safe.startsWith("classes") && safe.endsWith(".dex")) {
                            val idx = safe.removePrefix("classes").removeSuffix(".dex").toIntOrNull()
                            if (idx != null && idx >= nextDexIndex) {
                                nextDexIndex = idx + 1
                            }
                        }
                        copyZipEntry(baseZip, entry, safe, out, buffer)
                    }
                }

                // Order splits so 32-bit native ABIs always win if multiple ABI splits were passed.
                val orderedSplits = splitApks.sortedBy { split ->
                    when {
                        split.name.contains("armeabi-v7a", ignoreCase = true) -> 0
                        split.name.contains("armeabi", ignoreCase = true) -> 1
                        else -> 2
                    }
                }

                for (split in orderedSplits) {
                    if (!split.isFile) continue
                    ZipFile(split).use { splitZip ->
                        val entries = splitZip.entries()
                        while (entries.hasMoreElements()) {
                            if (cancelled()) {
                                part.delete()
                                return false
                            }
                            val entry = entries.nextElement()
                            if (entry.isDirectory) continue
                            val safe = GuestData.safePath(entry.name) ?: continue
                            if (isSignatureEntry(safe)) continue
                            if (safe == ApkManifest.FILE || safe == "resources.arsc") continue
                            val targetName = if (safe.startsWith("classes") && safe.endsWith(".dex")) {
                                "classes${nextDexIndex++}.dex"
                            } else {
                                safe
                            }
                            if (!writtenEntries.add(targetName)) continue
                            copyZipEntry(splitZip, entry, targetName, out, buffer)
                        }
                    }
                }
            }
            outputApk.delete()
            if (!part.renameTo(outputApk)) {
                part.delete()
                false
            } else {
                true
            }
        } catch (error: Throwable) {
            part.delete()
            false
        }
    }

    /**
     * Streams OBBs and shared data entries from [zipFile] into [storageRoot] with
     * exact destination names preserved (`main.<ver>.<pkg>.obb` and `patch.<ver>.<pkg>.obb`).
     */
    fun extractExtras(
        zipFile: File,
        inspection: InspectionResult,
        storageRoot: File,
        fallbackPackageName: String? = null,
        cancelled: () -> Boolean = { false },
        onProgress: (Int) -> Unit = {},
    ): Pair<Int, Int> {
        val packageName = fallbackPackageName ?: inspection.inferredPackageName
        val obbSpecs = inspection.obbSpecs
        val dataEntries = inspection.dataEntries
        if (obbSpecs.isEmpty() && dataEntries.isEmpty()) {
            return 0 to 0
        }

        val rootCanon = storageRoot.canonicalPath + File.separator
        val buffer = ByteArray(BUFFER_SIZE)
        var obbCount = 0
        var dataCount = 0
        var totalWritten = 0L

        ZipFile(zipFile).use { zip ->
            val totalExpected = (
                obbSpecs.sumOf { (zip.getEntry(it.entryName)?.size ?: 0L).coerceAtLeast(0L) } +
                    dataEntries.sumOf { (zip.getEntry(it)?.size ?: 0L).coerceAtLeast(0L) }
                ).coerceAtLeast(1L)

            fun copyEntryTo(entry: ZipEntry, target: File): Boolean {
                val parent = target.parentFile ?: return false
                parent.mkdirs()
                if (!target.canonicalPath.startsWith(rootCanon)) {
                    throw IOException("unsafe target ${target.name}")
                }
                val part = File(parent, target.name + ".part")
                part.delete()
                zip.getInputStream(entry).use { input ->
                    part.outputStream().buffered(BUFFER_SIZE).use { output ->
                        while (true) {
                            if (cancelled()) {
                                part.delete()
                                return false
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            totalWritten += read
                            if (totalWritten > MAX_EXTRACT_BYTES) {
                                part.delete()
                                throw IOException("archive unpacks past limit")
                            }
                            onProgress(((totalWritten * 100L) / totalExpected).toInt().coerceIn(0, 99))
                        }
                    }
                }
                target.delete()
                if (!part.renameTo(target)) {
                    part.delete()
                    throw IOException("could not place ${target.name}")
                }
                return true
            }

            for (spec in obbSpecs) {
                if (cancelled()) break
                val pkg = spec.packageName ?: packageName ?: continue
                val safeOutName = GuestData.safePath(spec.outputFileName)
                    ?.takeIf { !it.contains('/') } ?: continue
                val entry = zip.getEntry(spec.entryName) ?: continue
                val obbDir = File(storageRoot, "android/obb/$pkg")
                val target = File(obbDir, safeOutName)
                if (!copyEntryTo(entry, target)) {
                    return obbCount to dataCount
                }
                obbCount++
            }

            for (entryName in dataEntries) {
                if (cancelled()) break
                val safe = GuestData.safePath(entryName) ?: continue
                val mapped = GuestData.shared(safe)
                val entry = zip.getEntry(entryName) ?: continue
                val target = File(storageRoot, mapped)
                if (!copyEntryTo(entry, target)) {
                    return obbCount to dataCount
                }
                dataCount++
            }
        }
        onProgress(100)
        return obbCount to dataCount
    }

    /** Installs a staged local file (APK, wrapper APK, XAPK, APKS, APKM, or bundle ZIP). */
    fun installFromFile(
        context: Context,
        library: Library,
        sourceFile: File,
        displayName: String = sourceFile.name,
        storageRoot: File = GuestStorage.root(),
        cancelled: () -> Boolean = { false },
        onProgress: (InstallStage, Int) -> Unit = { _, _ -> },
    ): InstallSummary {
        onProgress(InstallStage.INSPECTING, 5)
        val inspection = inspectZip(sourceFile, displayName)
        if (inspection.kind == PackageKind.UNKNOWN) {
            return InstallSummary(
                app = null,
                duplicate = false,
                kind = PackageKind.UNKNOWN,
                obbCount = 0,
                dataFileCount = 0,
                splitMerged = false,
                error = "unreadable",
            )
        }

        if (inspection.kind == PackageKind.STANDALONE_APK) {
            onProgress(InstallStage.IMPORTING_APK, 50)
            return when (val result = library.importFile(sourceFile, moveSource = false)) {
                is Library.Import.Added -> InstallSummary(
                    app = result.app,
                    duplicate = false,
                    kind = PackageKind.STANDALONE_APK,
                    obbCount = 0,
                    dataFileCount = 0,
                    splitMerged = false,
                )
                is Library.Import.Duplicate -> InstallSummary(
                    app = result.app,
                    duplicate = true,
                    kind = PackageKind.STANDALONE_APK,
                    obbCount = 0,
                    dataFileCount = 0,
                    splitMerged = false,
                )
                Library.Import.Unreadable -> InstallSummary(
                    app = null,
                    duplicate = false,
                    kind = PackageKind.STANDALONE_APK,
                    obbCount = 0,
                    dataFileCount = 0,
                    splitMerged = false,
                    error = "unreadable",
                )
            }
        }

        if (inspection.kind == PackageKind.DATA_ONLY_ZIP) {
            if (!inspection.hasAutoDataLayout) {
                return InstallSummary(
                    app = null,
                    duplicate = false,
                    kind = PackageKind.DATA_ONLY_ZIP,
                    obbCount = 0,
                    dataFileCount = 0,
                    splitMerged = false,
                )
            }
            val stage = if (inspection.obbSpecs.isNotEmpty()) {
                InstallStage.EXTRACTING_OBB
            } else {
                InstallStage.EXTRACTING_DATA
            }
            val (obbs, dataFiles) = extractExtras(
                zipFile = sourceFile,
                inspection = inspection,
                storageRoot = storageRoot,
                fallbackPackageName = inspection.inferredPackageName,
                cancelled = cancelled,
            ) { pct -> onProgress(stage, pct) }
            inspection.inferredPackageName?.let(GuestStorage::ensure)
            return InstallSummary(
                app = null,
                duplicate = false,
                kind = PackageKind.DATA_ONLY_ZIP,
                obbCount = obbs,
                dataFileCount = dataFiles,
                splitMerged = false,
            )
        }

        val primary = inspection.primaryApk ?: return InstallSummary(
            app = null,
            duplicate = false,
            kind = inspection.kind,
            obbCount = 0,
            dataFileCount = 0,
            splitMerged = false,
            error = "no_apk",
        )

        val workDir = File(context.cacheDir, "installer-work-${System.nanoTime()}").apply { mkdirs() }
        try {
            onProgress(InstallStage.EXTRACTING_APK, 10)
            val baseFile = File(workDir, "base.apk")
            if (!extractSingleEntry(sourceFile, primary.entryName, baseFile, cancelled)) {
                return InstallSummary(
                    app = null,
                    duplicate = false,
                    kind = inspection.kind,
                    obbCount = 0,
                    dataFileCount = 0,
                    splitMerged = false,
                    error = if (cancelled()) "cancelled" else "extract_apk_failed",
                )
            }

            var apkToImport = baseFile
            var merged = false
            val extractedSplits = ArrayList<File>(inspection.splitApks.size)
            if (inspection.splitApks.isNotEmpty()) {
                onProgress(InstallStage.MERGING_SPLITS, 30)
                for ((idx, split) in inspection.splitApks.withIndex()) {
                    if (cancelled()) {
                        return InstallSummary(null, false, inspection.kind, 0, 0, false, "cancelled")
                    }
                    val safeHint = split.entryName.substringAfterLast('/')
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val splitOut = File(workDir, "split_${idx}_$safeHint")
                    if (extractSingleEntry(sourceFile, split.entryName, splitOut, cancelled)) {
                        extractedSplits += splitOut
                    }
                }
                if (extractedSplits.isNotEmpty()) {
                    val mergedFile = File(workDir, "merged.apk")
                    if (mergeSplits(baseFile, extractedSplits, mergedFile, cancelled)) {
                        apkToImport = mergedFile
                        merged = true
                    }
                }
            }

            onProgress(InstallStage.IMPORTING_APK, 45)
            val importResult = library.importFile(apkToImport, moveSource = true)
            val app = when (importResult) {
                is Library.Import.Added -> importResult.app
                is Library.Import.Duplicate -> importResult.app
                Library.Import.Unreadable -> return InstallSummary(
                    app = null,
                    duplicate = false,
                    kind = inspection.kind,
                    obbCount = 0,
                    dataFileCount = 0,
                    splitMerged = merged,
                    error = "unreadable",
                )
            }
            val duplicate = importResult is Library.Import.Duplicate
            if (extractedSplits.isNotEmpty()) {
                val preserved = preserveResourceSplits(extractedSplits, app.path)
                if (preserved > 0) {
                    TessellaLog.i(
                        "Tessella",
                        "splits: preserved $preserved resource split(s) for ${app.packageName}",
                    )
                }
            }

            // Always extract OBBs/data even if the APK itself was already present,
            // so re-installing a bundle restores missing expansion files cleanly.
            val (obbCount, dataCount) = if (inspection.obbSpecs.isNotEmpty() || inspection.dataEntries.isNotEmpty()) {
                val extraStage = if (inspection.obbSpecs.isNotEmpty()) {
                    InstallStage.EXTRACTING_OBB
                } else {
                    InstallStage.EXTRACTING_DATA
                }
                extractExtras(
                    zipFile = sourceFile,
                    inspection = inspection,
                    storageRoot = storageRoot,
                    fallbackPackageName = app.packageName,
                    cancelled = cancelled,
                ) { pct ->
                    onProgress(extraStage, 50 + (pct / 2))
                }
            } else {
                0 to 0
            }

            return InstallSummary(
                app = app,
                duplicate = duplicate,
                kind = inspection.kind,
                obbCount = obbCount,
                dataFileCount = dataCount,
                splitMerged = merged,
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun extractSingleEntry(
        zipFile: File,
        entryName: String,
        target: File,
        cancelled: () -> Boolean,
    ): Boolean {
        val part = File(target.parentFile, target.name + ".part")
        part.delete()
        val buffer = ByteArray(BUFFER_SIZE)
        return try {
            ZipFile(zipFile).use { zip ->
                val entry = zip.getEntry(entryName) ?: return false
                zip.getInputStream(entry).use { input ->
                    part.outputStream().buffered(BUFFER_SIZE).use { output ->
                        while (true) {
                            if (cancelled()) {
                                part.delete()
                                return false
                            }
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
            target.delete()
            if (!part.renameTo(target)) {
                part.delete()
                false
            } else {
                true
            }
        } catch (error: Throwable) {
            part.delete()
            false
        }
    }

    private fun startsWithZipMagic(zip: ZipFile, entry: ZipEntry): Boolean {
        return runCatching {
            zip.getInputStream(entry).use { input ->
                val header = ByteArray(4)
                val read = readFully(input, header)
                read == 4 && header.contentEquals(ZIP_MAGIC)
            }
        }.getOrDefault(false)
    }

    private fun readFully(input: InputStream, dst: ByteArray): Int {
        var total = 0
        while (total < dst.size) {
            val n = input.read(dst, total, dst.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun probeInnerApk(zip: ZipFile, outerEntry: ZipEntry): ApkCandidate? {
        var hasManifest = false
        var hasArmV7 = false
        var hasArmV6 = false
        var hasArm64 = false
        var hasDex = false

        val ok = runCatching {
            ZipInputStream(zip.getInputStream(outerEntry).buffered(BUFFER_SIZE)).use { inner ->
                while (true) {
                    val entry = inner.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name
                    when {
                        name == ApkManifest.FILE -> hasManifest = true
                        name.startsWith("classes") && name.endsWith(".dex") -> hasDex = true
                        name.startsWith("lib/") && name.endsWith(".so") -> {
                            when (name.split('/').getOrNull(1)) {
                                "armeabi-v7a" -> hasArmV7 = true
                                "armeabi" -> hasArmV6 = true
                                "arm64-v8a" -> hasArm64 = true
                            }
                        }
                    }
                }
            }
            true
        }.getOrDefault(false)

        if (!ok || !hasManifest) return null
        val fileName = outerEntry.name.substringAfterLast('/').lowercase()
        val isSplitHint = !hasDex ||
            fileName.startsWith("split_") ||
            fileName.startsWith("config.") ||
            fileName.contains(".config.")
        return ApkCandidate(
            entryName = outerEntry.name,
            sizeBytes = outerEntry.size,
            hasArmV7 = hasArmV7,
            hasArmV6 = hasArmV6,
            hasArm64 = hasArm64,
            hasDex = hasDex,
            isSplitHint = isSplitHint,
        )
    }

    private fun pickPrimaryApk(candidates: List<ApkCandidate>): ApkCandidate? {
        if (candidates.isEmpty()) return null
        return candidates.minWithOrNull(
            compareBy<ApkCandidate>(
                { it.isSplitHint },
                { !it.hasDex },
                { !(it.hasArmV7 || it.hasArmV6) },
                { !it.hasArmV7 },
                { it.hasArm64 && !it.hasArmV7 && !it.hasArmV6 },
                { !it.entryName.substringAfterLast('/').equals("base.apk", ignoreCase = true) },
                { -it.sizeBytes.coerceAtLeast(0L) },
            ),
        )
    }

    private fun pickCompatibleSplits(
        primary: ApkCandidate,
        candidates: List<ApkCandidate>,
    ): List<ApkCandidate> {
        val primaryDir = primary.entryName.substringBeforeLast('/', "")
        val companions = candidates.filter { candidate ->
            candidate.entryName != primary.entryName &&
                candidate.entryName.substringBeforeLast('/', "") == primaryDir &&
                (candidate.isSplitHint || primary.entryName.substringAfterLast('/').equals("base.apk", true))
        }
        if (companions.isEmpty()) return emptyList()

        val selected = ArrayList<ApkCandidate>()
        val abiSplits = companions.filter { it.hasArmV7 || it.hasArmV6 || it.hasArm64 }
        val nonAbiSplits = companions.filterNot {
            it.hasArmV7 || it.hasArmV6 || it.hasArm64 ||
                it.entryName.contains("x86", ignoreCase = true)
        }

        // Only add an ABI split if the base APK lacks 32-bit libs itself, or to supply arm32.
        if (abiSplits.isNotEmpty() && !(primary.hasArmV7 || primary.hasArmV6)) {
            val bestAbi = abiSplits.firstOrNull { it.hasArmV7 }
                ?: abiSplits.firstOrNull { it.hasArmV6 }
                ?: abiSplits.firstOrNull { it.hasArm64 }
            if (bestAbi != null) selected += bestAbi
        }

        selected += nonAbiSplits
        return selected
    }

    private fun parseWrapperObbInfo(
        zip: ZipFile,
        infoEntry: ZipEntry,
        entryByName: Map<String, ZipEntry>,
    ): List<EmbeddedObbSpec> {
        if (infoEntry.size > MAX_METADATA_JSON_BYTES) return emptyList()
        val text = runCatching {
            zip.getInputStream(infoEntry).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return emptyList()
        val list = runCatching { MiniJson.parse(text) as? List<*> }.getOrNull() ?: return emptyList()

        val result = ArrayList<EmbeddedObbSpec>(list.size)
        for ((index, rawItem) in list.withIndex()) {
            val obj = rawItem as? Map<*, *> ?: continue
            val rawName = (obj["name"] as? String)?.trim().orEmpty()
            val safeName = GuestData.safePath(rawName)?.takeIf { !it.contains('/') } ?: continue
            val partEntry = entryByName["assets/obb/parts/${index + 1}"]
                ?: entryByName["assets/obb/$safeName"]
                ?: continue
            val pkg = GuestData.expansion(safeName)?.packageName
            result += EmbeddedObbSpec(
                entryName = partEntry.name,
                outputFileName = safeName,
                packageName = pkg,
            )
        }
        return result
    }

    private fun parseXapkManifest(
        zip: ZipFile,
        manifestEntry: ZipEntry,
        entryByName: Map<String, ZipEntry>,
    ): Pair<String?, List<EmbeddedObbSpec>> {
        if (manifestEntry.size > MAX_METADATA_JSON_BYTES) return null to emptyList()
        val text = runCatching {
            zip.getInputStream(manifestEntry).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return null to emptyList()
        val root = runCatching { MiniJson.parse(text) as? Map<*, *> }.getOrNull()
            ?: return null to emptyList()

        val pkgName = (root["package_name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val expansions = root["expansions"] as? List<*> ?: return pkgName to emptyList()

        val specs = ArrayList<EmbeddedObbSpec>()
        for (raw in expansions) {
            val item = raw as? Map<*, *> ?: continue
            val rawFile = (item["file"] as? String)?.trim().orEmpty()
            val safeFile = GuestData.safePath(rawFile) ?: continue
            if (safeFile !in entryByName) continue

            val installPath = (item["install_path"] as? String)?.trim().orEmpty()
            val safeInstall = GuestData.safePath(installPath)
            val candidateName = (safeInstall ?: safeFile).substringAfterLast('/')
            val safeOutName = GuestData.safePath(candidateName)?.takeIf { !it.contains('/') }
                ?: continue
            val specPkg = GuestData.expansion(safeOutName)?.packageName
                ?: packageFromObbPath(safeInstall ?: safeFile)
                ?: pkgName

            specs += EmbeddedObbSpec(
                entryName = safeFile,
                outputFileName = safeOutName,
                packageName = specPkg,
            )
        }
        return pkgName to specs
    }

    private fun packageFromObbPath(safePath: String): String? {
        val parts = safePath.split('/')
        for (i in 0 until parts.size - 2) {
            if (parts[i].equals("android", ignoreCase = true) &&
                parts[i + 1].equals("obb", ignoreCase = true)
            ) {
                val candidate = parts[i + 2]
                if (candidate.contains('.')) return candidate
            }
        }
        return null
    }

    private fun copyZipEntry(
        sourceZip: ZipFile,
        entry: ZipEntry,
        targetName: String,
        out: ZipOutputStream,
        buffer: ByteArray,
    ) {
        val copy = ZipEntry(targetName)
        copy.time = entry.time
        out.putNextEntry(copy)
        sourceZip.getInputStream(entry).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
            }
        }
        out.closeEntry()
    }

    private fun isSignatureEntry(safePath: String): Boolean {
        if (!safePath.startsWith("META-INF/")) return false
        val name = safePath.substringAfter("META-INF/").uppercase()
        return name == "MANIFEST.MF" ||
            name.endsWith(".SF") ||
            name.endsWith(".RSA") ||
            name.endsWith(".DSA") ||
            name.endsWith(".EC")
    }

    private fun isJunk(path: String): Boolean =
        path.startsWith("__MACOSX/") || path.endsWith("/.DS_Store") || path.endsWith("/Thumbs.db")
}
