// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.mods

import android.content.Context
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import androidx.annotation.RequiresApi
import dev.tessella.runtime.ApkResources
import dev.tessella.runtime.TessellaLog
import dev.tessella.runtime.GuestStorage
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Gerenciador de mods por jogo.
 *
 * Layout em /sdcard/Tessella/mods/<pacote>/<pasta-do-mod>/:
 *
 *     mod.json           metadados, patches binários (vaddr/fileOffset), lista de IPS
 *     assets/...         sobrepõe assets do APK (AssetManager Java e AAssetManager nativo)
 *     files/obb/...      sobrepõe /sdcard/Tessella/android/obb/<pacote>/...
 *     files/data/...     sobrepõe /sdcard/Tessella/android/data/<pacote>/...
 *     patches/<nome>.ips patches IPS (offsets de arquivo da biblioteca indicada)
 *
 * Ordem de carga: o primeiro da lista tem a menor prioridade; o último vence
 * quando dois mods trocam o mesmo arquivo. Nada do APK original é alterado.
 */
object ModManager {
    private const val PREFS = "tessella_mods"
    private const val TAG = "Tessella"

    data class Entry(val folder: File, val info: ModInfo, val enabled: Boolean)

    fun modsRoot(packageName: String): File = File(GuestStorage.root(), "mods/$packageName")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Mods instalados, na ordem de carga, com o estado liga/desliga. */
    fun list(context: Context, packageName: String): List<Entry> {
        val root = modsRoot(packageName)
        val folders = root.listFiles { file -> file.isDirectory && File(file, "mod.json").isFile }
            ?.sortedBy { it.name }.orEmpty()
        val infos = folders.associateWith { folder ->
            val text = runCatching { File(folder, "mod.json").readText() }.getOrDefault("")
            ModParser.parse(folder.name, text)
        }
        val stored = prefs(context).getString("order.$packageName", "").orEmpty()
            .split('\n').filter { it.isNotBlank() }
        val disabled = prefs(context).getStringSet("disabled.$packageName", emptySet()).orEmpty()
        val byName = folders.associateBy { it.name }
        val ordered = stored.mapNotNull { byName[it] } + folders.filter { it.name !in stored }
        return ordered.map { Entry(it, infos.getValue(it), it.name !in disabled) }
    }

    fun setEnabled(context: Context, packageName: String, folderName: String, enabled: Boolean) {
        val key = "disabled.$packageName"
        val current = prefs(context).getStringSet(key, emptySet()).orEmpty().toMutableSet()
        if (enabled) current.remove(folderName) else current.add(folderName)
        prefs(context).edit().putStringSet(key, current).commit()
    }

    fun setOrder(context: Context, packageName: String, folderNames: List<String>) {
        prefs(context).edit().putString("order.$packageName", folderNames.joinToString("\n")).commit()
    }

    fun move(context: Context, packageName: String, folderName: String, delta: Int) {
        val names = list(context, packageName).map { it.folder.name }.toMutableList()
        val index = names.indexOf(folderName)
        if (index < 0) return
        val target = (index + delta).coerceIn(0, names.size - 1)
        names.removeAt(index)
        names.add(target, folderName)
        setOrder(context, packageName, names)
    }

    /**
     * Plugins nativos ARM64 dos mods ligados (`plugins/<nome>.so`), na ordem de carga.
     * O armazenamento compartilhado é montado sem permissão de execução, então cada
     * plugin é copiado para a área privada do app antes do dlopen.
     */
    fun plugins(context: Context, packageName: String): List<File> {
        val target = File(context.codeCacheDir, "tessella_plugins/$packageName").apply {
            deleteRecursively()
            mkdirs()
        }
        val out = mutableListOf<File>()
        for (entry in list(context, packageName).filter { it.enabled }) {
            val files = File(entry.folder, "plugins").listFiles { file -> file.isFile && file.name.endsWith(".so") }
                ?.sortedBy { it.name }.orEmpty()
            for (file in files) {
                runCatching {
                    val copy = File(target, "${entry.info.id}__${file.name}")
                    file.copyTo(copy, overwrite = true)
                    copy.setReadOnly()
                    out += copy
                }.onFailure { TessellaLog.w(TAG, "mods: plugin ${file.name} de ${entry.info.id} não copiado: $it") }
            }
        }
        return out
    }

    /** Tabela de overlay de arquivos (caminho original -> arquivo do mod), último mod vence. */
    fun fileOverlay(context: Context, packageName: String): Map<String, String> {
        val mapping = LinkedHashMap<String, String>()
        val targets = listOf(
            "files/obb" to GuestStorage.obbDir(packageName),
            "files/data" to GuestStorage.dataDir(packageName),
        )
        for (entry in list(context, packageName).filter { it.enabled }) {
            for ((relative, destination) in targets) {
                val source = File(entry.folder, relative)
                if (!source.isDirectory) continue
                source.walkTopDown().filter { it.isFile }.take(20_000).forEach { file ->
                    val inner = file.relativeTo(source).path
                    mapping[File(destination, inner).absolutePath] = file.absolutePath
                }
            }
        }
        return mapping
    }

    /** Patches binários de todos os mods ligados (JSON + IPS), na ordem de carga. */
    fun patches(context: Context, packageName: String): Pair<List<BinaryPatch>, List<String>> {
        val out = mutableListOf<BinaryPatch>()
        val problems = mutableListOf<String>()
        for (entry in list(context, packageName).filter { it.enabled }) {
            out += entry.info.patches
            problems += entry.info.errors.map { "${entry.info.id}: $it" }
            for ((library, path) in entry.info.ipsFiles) {
                val file = File(entry.folder, path)
                runCatching { IpsParser.parse(file.readBytes()) }
                    .onSuccess { records ->
                        records.forEach { out += BinaryPatch(entry.info.id, library, true, it.offset, null, it.data) }
                    }
                    .onFailure { problems += "${entry.info.id}: ${file.name}: ${it.message}" }
            }
        }
        return out to problems
    }

    /**
     * Sobrepõe os assets dos mods ligados ao AssetManager do jogo.
     * - API 30+ (Android 11–17): usa [ResourcesLoader] + [ResourcesProvider].
     * - API 29 (Android 10): empacota os diretórios `assets/` habilitados em um
     *   overlay ZIP temporário e anexa via `AssetManager.addAssetPath`, mantendo
     *   paridade com Java e `AAssetManager` nativo sem `NoClassDefFoundError`.
     */
    fun attachAssets(context: Context, resources: Resources, packageName: String): Int {
        val enabledMods = list(context, packageName).filter { it.enabled && File(it.folder, "assets").isDirectory }
        if (enabledMods.isEmpty()) return 0

        val attached = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            attachAssetsApi30(resources, enabledMods)
        } else {
            attachAssetsApi29(context, resources, packageName, enabledMods)
        }
        if (attached > 0) {
            TessellaLog.i(TAG, "mods: $attached overlay(s) de assets anexado(s)")
            verifyOverlay(context, resources, packageName)
        }
        return attached
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun attachAssetsApi30(resources: Resources, enabledMods: List<Entry>): Int {
        var attached = 0
        for (entry in enabledMods) {
            runCatching {
                val loader = ResourcesLoader()
                loader.addProvider(ResourcesProvider.loadFromDirectory(entry.folder.absolutePath, null))
                resources.addLoaders(loader)
                attached++
            }.onFailure { TessellaLog.w(TAG, "mods: assets de ${entry.info.id} não anexados: $it") }
        }
        return attached
    }

    private fun attachAssetsApi29(
        context: Context,
        resources: Resources,
        packageName: String,
        enabledMods: List<Entry>,
    ): Int {
        val stagingDir = File(context.codeCacheDir, "tessella_mod_assets").apply { mkdirs() }
        val overlayZip = File(stagingDir, "${packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")}_assets.zip")
        var attached = 0
        val written = LinkedHashMap<String, File>()
        for (entry in enabledMods) {
            val assetsDir = File(entry.folder, "assets")
            var hasAny = false
            assetsDir.walkTopDown().filter { it.isFile }.take(20_000).forEach { file ->
                val rel = "assets/" + file.relativeTo(assetsDir).invariantSeparatorsPath
                written[rel] = file
                hasAny = true
            }
            if (hasAny) attached++
        }
        if (written.isEmpty()) return 0
        val ok = runCatching {
            val part = File(stagingDir, overlayZip.name + ".part")
            part.delete()
            ZipOutputStream(part.outputStream().buffered()).use { zip ->
                val buffer = ByteArray(1 shl 15)
                for ((name, source) in written) {
                    val data = source.readBytes()
                    val crc = CRC32().apply { update(data) }.value
                    val entry = ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        compressedSize = data.size.toLong()
                        this.crc = crc
                    }
                    zip.putNextEntry(entry)
                    var offset = 0
                    while (offset < data.size) {
                        val chunk = minOf(buffer.size, data.size - offset)
                        zip.write(data, offset, chunk)
                        offset += chunk
                    }
                    zip.closeEntry()
                }
            }
            overlayZip.delete()
            if (!part.renameTo(overlayZip)) {
                part.copyTo(overlayZip, overwrite = true)
                part.delete()
            }
            ApkResources.addAssetPath(resources.assets, overlayZip.absolutePath)
        }.onFailure {
            TessellaLog.w(TAG, "mods: overlay API 29 falhou: $it")
        }.getOrDefault(false)
        return if (ok) attached else 0
    }

    /**
     * Confere a camada lendo de volta, pelo AssetManager do jogo, um arquivo do último
     * mod ligado (o que tem precedência) e comparando com o arquivo do mod.
     */
    private fun readUpTo(input: java.io.InputStream, limit: Int): ByteArray {
        val buffer = ByteArray(limit)
        var total = 0
        while (total < limit) {
            val count = input.read(buffer, total, limit - total)
            if (count < 0) break
            total += count
        }
        return buffer.copyOf(total)
    }

    private fun verifyOverlay(context: Context, resources: Resources, packageName: String) {
        val last = list(context, packageName).lastOrNull { it.enabled && File(it.folder, "assets").isDirectory } ?: return
        val root = File(last.folder, "assets")
        val sample = root.walkTopDown().firstOrNull { it.isFile } ?: return
        val relative = sample.relativeTo(root).invariantSeparatorsPath
        val expected = sample.inputStream().use { readUpTo(it, 256) }
        val seen = runCatching { resources.assets.open(relative).use { readUpTo(it, 256) } }
        val ok = seen.getOrNull()?.contentEquals(expected) == true
        TessellaLog.i(
            TAG,
            "mods: verificação do overlay ${last.info.id}:$relative -> " +
                if (ok) "OK (AssetManager do jogo devolve o arquivo do mod)" else "FALHOU (${seen.exceptionOrNull() ?: "conteúdo do APK"})",
        )
    }
}
