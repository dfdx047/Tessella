// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestDexDynamicStagingTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun buildDynamicDex(file: File): File {
        val envCall = ImmutableMethodReference(
            "Landroid/os/Environment;",
            "getExternalStorageDirectory",
            emptyList(),
            "Ljava/io/File;",
        )
        val cls = ImmutableClassDef(
            "Lcom/example/dynamic/Plugin;",
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                ImmutableMethod(
                    "Lcom/example/dynamic/Plugin;",
                    "run",
                    emptyList(),
                    "V",
                    AccessFlags.PUBLIC.value,
                    null,
                    null,
                    ImmutableMethodImplementation(
                        2,
                        listOf(
                            ImmutableInstruction21c(
                                Opcode.CONST_STRING,
                                0,
                                ImmutableStringReference("/sdcard/MyPlugin/save.dat"),
                            ),
                            ImmutableInstruction35c(
                                Opcode.INVOKE_STATIC,
                                0,
                                0, 0, 0, 0, 0,
                                envCall,
                            ),
                            ImmutableInstruction10x(Opcode.RETURN_VOID),
                        ),
                        null,
                        null,
                    ),
                ),
            ),
        )
        DexFileFactory.writeDexFile(file.absolutePath, ImmutableDexFile(Opcodes.getDefault(), listOf(cls)))
        return file
    }

    @Test
    fun stageEntryRewritesDynamicDexAndMarksReadOnly() {
        val sourceDex = buildDynamicDex(File(temp.root, "plugin.dex"))
        val cacheRoot = temp.newFolder("guest-dex-cache")
        val dataDir = temp.newFolder("data")
        val obbDir = temp.newFolder("obb")
        val extRoot = File(temp.root, "TessellaRoot").absolutePath

        val config = GuestDexRuntime.GuestRewriteConfig(
            packageName = "com.example.game",
            dataDir = dataDir,
            obbDir = obbDir,
            cpuInfo = File(temp.root, "cpuinfo").absolutePath,
            offlineLicense = false,
            externalRoot = extRoot,
        )

        val staged = GuestDexRuntime.stageEntry(
            source = sourceDex,
            root = cacheRoot,
            config = config,
            enforceReadOnlyStat = false,
        )
        assertTrue(staged.isFile)
        assertFalse("Staged dynamic dex must be read-only", staged.canWrite())

        val dex = DexFileFactory.loadDexFile(staged, Opcodes.getDefault())
        val method = dex.classes.first().methods.first()
        val instructions = method.implementation!!.instructions.toList()
        val strRef = (instructions[0] as ReferenceInstruction).reference as StringReference
        val callRef = (instructions[1] as ReferenceInstruction).reference as MethodReference

        assertEquals("$extRoot/MyPlugin/save.dat", strRef.string)
        assertEquals("Ldev/tessella/runtime/GuestEnvironment;", callRef.definingClass)
        assertEquals("getExternalStorageDirectory", callRef.name)

        // Changing package must produce a distinct cache digest.
        val otherDigest = GuestDexRuntime.cacheDigest("abc", config.copy(packageName = "com.other.game"))
        val sameDigest = GuestDexRuntime.cacheDigest("abc", config)
        assertNotEquals(sameDigest, otherDigest)
    }

    @Test
    fun stageEntryRewritesDynamicJarArchive() {
        val rawDex = buildDynamicDex(File(temp.root, "inner.dex"))
        val jarFile = File(temp.root, "dynamic_sdk.jar")
        ZipOutputStream(jarFile.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(rawDex.readBytes())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("assets/info.txt"))
            zip.write("hello".toByteArray())
            zip.closeEntry()
        }

        val cacheRoot = temp.newFolder("guest-jar-cache")
        val extRoot = File(temp.root, "TessellaRootJar").absolutePath
        val config = GuestDexRuntime.GuestRewriteConfig(
            packageName = "com.example.game",
            dataDir = temp.newFolder("data2"),
            obbDir = temp.newFolder("obb2"),
            cpuInfo = File(temp.root, "cpuinfo2").absolutePath,
            offlineLicense = false,
            externalRoot = extRoot,
        )

        val stagedJar = GuestDexRuntime.stageEntry(
            source = jarFile,
            root = cacheRoot,
            config = config,
            enforceReadOnlyStat = false,
        )
        assertTrue(stagedJar.isFile)
        assertFalse(stagedJar.canWrite())

        val extracted = File(temp.root, "extracted.dex")
        ZipFile(stagedJar).use { zip ->
            val dexEntry = zip.getEntry("classes.dex")!!
            zip.getInputStream(dexEntry).use { input ->
                extracted.outputStream().use { output -> input.copyTo(output) }
            }
            assertEquals("hello", zip.getInputStream(zip.getEntry("assets/info.txt")!!).bufferedReader().readText())
        }

        val dex = DexFileFactory.loadDexFile(extracted, Opcodes.getDefault())
        val instructions = dex.classes.first().methods.first().implementation!!.instructions.toList()
        val strRef = (instructions[0] as ReferenceInstruction).reference as StringReference
        assertEquals("$extRoot/MyPlugin/save.dat", strRef.string)
    }
}
