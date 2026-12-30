// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.StringTokenizer

/**
 * Processes a guest starts from an ARMv7 program of its own: a Go or chess
 * engine, a puzzle generator, shipped as lib*.so in the archive or copied out of
 * its assets. The phone has no AArch32 to exec one, and the platform would also
 * refuse to exec a file from the data directory (W^X). [GuestDex] sends the
 * guest's ProcessBuilder.start() and Runtime.exec(...) here; a command whose
 * program is an ARMv7 ELF runs through the container's helper,
 * libtessella_exec.so, which emulates it in a process of its own with the same
 * pipes, arguments and environment. Every other command starts unchanged.
 */
object GuestExec {
    private const val HELPER = "libtessella_exec.so"
    private const val EM_ARM = 40

    @Volatile
    private var helper: String? = null

    @Volatile
    private var libraryDir: File? = null

    @Volatile
    private var environment: Map<String, String> = emptyMap()

    /** Called once the guest's libraries are unpacked, before its code runs. */
    fun configure(host: Context, packageName: String, guestLibraryDir: File) {
        val program = File(host.applicationInfo.nativeLibraryDir, HELPER)
        helper = program.absolutePath.takeIf { program.canExecute() }
        if (helper == null) {
            TessellaLog.w("Tessella", "guest exec: $HELPER is not installed as a program")
        }
        libraryDir = guestLibraryDir
        environment = mapOf(
            "TESSELLA_CACHE" to host.codeCacheDir.absolutePath,
            "TESSELLA_DATA_ROOT" to GuestStorage.dataDir(packageName).absolutePath,
            "TESSELLA_OBB_ROOT" to GuestStorage.obbDir(packageName).absolutePath,
            "TESSELLA_PACKAGE" to packageName,
            "TESSELLA_SHARED_ROOT" to GuestStorage.root().absolutePath,
        )
    }

    @JvmStatic
    @Throws(IOException::class)
    fun start(builder: ProcessBuilder): Process {
        val command = builder.command()
        val runner = helper
        val program = command.firstOrNull()?.let { guestProgram(it, builder.directory()) }
        if (runner == null || program == null) {
            return builder.start()
        }
        val original = ArrayList(command)
        val directory = builder.directory()
        builder.command(listOf(runner, program) + original.drop(1))
        builder.directory(workingDirectory(directory, program))
        builder.environment().putAll(environment)
        TessellaLog.i("Tessella", "guest exec: $program (${original.size - 1} arguments)")
        try {
            return builder.start()
        } finally {
            builder.command(original)
            builder.directory(directory)
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun exec(runtime: Runtime, command: String): Process = exec(runtime, command, null, null)

    @JvmStatic
    @Throws(IOException::class)
    fun exec(runtime: Runtime, command: String, envp: Array<String>?): Process =
        exec(runtime, command, envp, null)

    @JvmStatic
    @Throws(IOException::class)
    fun exec(runtime: Runtime, command: String, envp: Array<String>?, dir: File?): Process {
        // Runtime.exec(String) splits on whitespace the same way.
        val tokenizer = StringTokenizer(command)
        val tokens = ArrayList<String>()
        while (tokenizer.hasMoreTokens()) {
            tokens.add(tokenizer.nextToken())
        }
        if (tokens.isEmpty()) {
            return runtime.exec(command, envp, dir)
        }
        return exec(runtime, tokens.toTypedArray(), envp, dir)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun exec(runtime: Runtime, cmdarray: Array<String>): Process = exec(runtime, cmdarray, null, null)

    @JvmStatic
    @Throws(IOException::class)
    fun exec(runtime: Runtime, cmdarray: Array<String>, envp: Array<String>?): Process =
        exec(runtime, cmdarray, envp, null)

    @JvmStatic
    @Throws(IOException::class)
    fun exec(runtime: Runtime, cmdarray: Array<String>, envp: Array<String>?, dir: File?): Process {
        val runner = helper
        val program = cmdarray.firstOrNull()?.let { guestProgram(it, dir) }
        if (runner == null || program == null) {
            return runtime.exec(cmdarray, envp, dir)
        }
        val builder = ProcessBuilder(listOf(runner, program) + cmdarray.drop(1))
            .directory(workingDirectory(dir, program))
        if (envp != null) {
            // Runtime.exec replaces the environment with envp.
            val target = builder.environment()
            target.clear()
            for (entry in envp) {
                val split = entry.indexOf('=')
                if (split > 0) {
                    target[entry.substring(0, split)] = entry.substring(split + 1)
                }
            }
        }
        builder.environment().putAll(environment)
        TessellaLog.i("Tessella", "guest exec: $program (${cmdarray.size - 1} arguments)")
        return builder.start()
    }

    /** File.canExecute(), true as well for an ARMv7 program the helper can run. */
    @JvmStatic
    fun canExecute(file: File): Boolean =
        file.canExecute() || (helper != null && guestProgram(file.path, null) != null)

    /**
     * The working directory a guest asked for, when the host has it. The one
     * it usually names is the library directory it was told about, which
     * exists only as the unpacked libraries: the program's own directory.
     */
    private fun workingDirectory(requested: File?, program: String): File? =
        if (requested == null || requested.isDirectory) requested else File(program).parentFile

    /**
     * The host path of [name] when it is an ARMv7 program, null otherwise. A
     * bare name is a PATH lookup ("sh", "logcat") and belongs to the platform.
     * A file under the library directory the guest was told about does not
     * exist on the host; the unpacked library of the same name is that file.
     */
    private fun guestProgram(name: String, directory: File?): String? {
        if (!name.contains('/')) {
            return null
        }
        val file = File(name).let { if (it.isAbsolute) it else File(directory ?: File("."), name) }
        val candidates = buildList {
            add(file)
            libraryDir?.let { add(File(it, file.name)) }
        }
        return candidates.firstOrNull { isArmProgram(it) }?.absolutePath
    }

    private fun isArmProgram(file: File): Boolean {
        if (!file.isFile) {
            return false
        }
        return try {
            val header = ByteArray(20)
            val read = file.inputStream().use { it.read(header) }
            read == header.size &&
                header[0] == 0x7f.toByte() && header[1] == 'E'.code.toByte() &&
                header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte() &&
                header[4] == 1.toByte() &&
                (header[18].toInt() and 0xff or ((header[19].toInt() and 0xff) shl 8)) == EM_ARM
        } catch (_: IOException) {
            false
        }
    }
}
