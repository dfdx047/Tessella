// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodImplementation
import com.android.tools.smali.util.ExceptionWithContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Contract tests for [GuestDex.rewrite], register width accounting, and
 * [GuestDexScan.containsAny] pre-filtering using synthetic DEX bytecode built
 * with dexlib2.
 */
class GuestDexRewriteTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    @Test
    fun moveTaskToBackIsRewrittenGenericallyRegardlessOfOfflineLicense() {
        val videoMethod = ImmutableMethodReference(
            "Lcom/gameloft/android/GAND/GloftAVHP/MyVideoView;",
            "moveTaskToBack",
            listOf("Z"),
            "Z",
        )
        val superMethod = ImmutableMethodReference(
            "Landroid/app/Activity;",
            "moveTaskToBack",
            listOf("Z"),
            "Z",
        )
        val sandstormMethod = ImmutableMethodReference(
            "Lcom/gameloft/android/GAND/GloftMCHP/Sandstorm;",
            "moveTaskToBack",
            listOf("Z"),
            "Z",
        )

        val videoClass = ImmutableClassDef(
            "Lcom/gameloft/android/GAND/GloftAVHP/MyVideoView;",
            PUBLIC,
            "Landroid/app/Activity;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/GAND/GloftAVHP/MyVideoView;",
                    name = "onWindowFocusChanged",
                    params = listOf("Z"),
                    returnType = "V",
                    registerCount = 20,
                    instructions = listOf(
                        ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0, videoMethod),
                        ImmutableInstruction3rc(Opcode.INVOKE_SUPER_RANGE, 18, 2, superMethod),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val sandstormClass = ImmutableClassDef(
            "Lcom/gameloft/android/GAND/GloftMCHP/Sandstorm;",
            PUBLIC,
            "Landroid/app/Activity;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/GAND/GloftMCHP/Sandstorm;",
                    name = "SandstormPause",
                    params = listOf("Z"),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(
                        ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 2, 3, 0, 0, 0, sandstormMethod),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )

        val dexFile = writeDex("task.dex", listOf(videoClass, sandstormClass))
        rewriteDex(dexFile, offlineLicense = false, dataExists = false)

        val loaded = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
        val videoInsns = instructionsOf(loaded, "Lcom/gameloft/android/GAND/GloftAVHP/MyVideoView;", "onWindowFocusChanged")
        val first = videoInsns[0] as Instruction35c
        val firstRef = first.reference as MethodReference
        assertEquals(Opcode.INVOKE_STATIC, first.opcode)
        assertEquals(0, first.registerC)
        assertEquals(1, first.registerD)
        assertEquals("Ldev/tessella/runtime/GuestTask;", firstRef.definingClass)
        assertEquals("moveTaskToBack", firstRef.name)
        assertEquals(listOf("Ljava/lang/Object;", "Z"), firstRef.parameterTypes.map { it.toString() })
        assertEquals("Z", firstRef.returnType)

        val second = videoInsns[1] as Instruction3rc
        val secondRef = second.reference as MethodReference
        assertEquals(Opcode.INVOKE_STATIC_RANGE, second.opcode)
        assertEquals(18, second.startRegister)
        assertEquals(2, second.registerCount)
        assertEquals("Ldev/tessella/runtime/GuestTask;", secondRef.definingClass)
        assertEquals("moveTaskToBack", secondRef.name)

        val sandInsns = instructionsOf(loaded, "Lcom/gameloft/android/GAND/GloftMCHP/Sandstorm;", "SandstormPause")
        val third = sandInsns[0] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, third.opcode)
        assertEquals(2, third.registerC)
        assertEquals(3, third.registerD)
        assertEquals("Ldev/tessella/runtime/GuestTask;", (third.reference as MethodReference).definingClass)
    }

    @Test
    fun drmGateFollowsOfflineLicenseWithoutDataDirAndPreservesWideAndHighRegisters() {
        val policyType = "Lcom/gameloft/android/ANMP/GloftN3HM/installer/GDRMPolicy;"
        val installerType = "Lcom/gameloft/android/ANMP/GloftN3HM/installer/GameInstaller;"
        val billingType = "Lcom/gameloft/android/ANMP/GloftN3HM/iab/InAppBilling;"
        val gameType = "Lcom/gameloft/android/ANMP/GloftN3HM/GLGame;"
        val checkerType = "Lcom/google/android/vending/licensing/LicenseChecker;"

        val calls = listOf(
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0,
                ImmutableMethodReference(policyType, "getConstString", listOf("I"), "Ljava/lang/String;"),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 3, 0, 1, 2, 0, 0,
                ImmutableMethodReference(policyType, "nativeAllow", listOf("J"), "I"),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 4, 0, 1, 2, 3, 0,
                ImmutableMethodReference(policyType, "setLongConst", listOf("I", "J"), "V"),
            ),
            ImmutableInstruction3rc(
                Opcode.INVOKE_VIRTUAL_RANGE, 16, 3,
                ImmutableMethodReference(policyType, "setTime", listOf("J"), "V"),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                ImmutableMethodReference(installerType, "nativeStart", emptyList(), "V"),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_STATIC, 1, 4, 0, 0, 0, 0,
                ImmutableMethodReference(billingType, "nativeInit", listOf("Landroid/content/Context;"), "V"),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0,
                ImmutableMethodReference(gameType, "nativeIsActiveInAppBilling", emptyList(), "I"),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 2, 0, 4, 0, 0, 0,
                ImmutableMethodReference(
                    checkerType,
                    "checkAccess",
                    listOf("Lcom/google/android/vending/licensing/LicenseCheckerCallback;"),
                    "V",
                ),
            ),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )

        val holderClass = ImmutableClassDef(
            "Lcom/gameloft/android/ANMP/GloftN3HM/Bridge;",
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/GloftN3HM/Bridge;",
                    name = "runAll",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 20,
                    instructions = calls,
                ),
            ),
        )

        // When offlineLicense is false, none of the DRM or LVL calls may be rewritten.
        val untouchedDex = writeDex("drm-off.dex", listOf(holderClass))
        rewriteDex(untouchedDex, offlineLicense = false, dataExists = true)
        val untouchedInsns = instructionsOf(
            DexFileFactory.loadDexFile(untouchedDex, Opcodes.getDefault()),
            "Lcom/gameloft/android/ANMP/GloftN3HM/Bridge;",
            "runAll",
        )
        assertEquals(policyType, ((untouchedInsns[0] as ReferenceInstruction).reference as MethodReference).definingClass)
        assertEquals(checkerType, ((untouchedInsns[7] as ReferenceInstruction).reference as MethodReference).definingClass)

        // When offlineLicense is true, drmGate applies even when the data folder does not exist yet.
        val rewrittenDex = writeDex("drm-on.dex", listOf(holderClass))
        rewriteDex(rewrittenDex, offlineLicense = true, dataExists = false)
        val rewrittenInsns = instructionsOf(
            DexFileFactory.loadDexFile(rewrittenDex, Opcodes.getDefault()),
            "Lcom/gameloft/android/ANMP/GloftN3HM/Bridge;",
            "runAll",
        )

        val getConst = rewrittenInsns[0] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, getConst.opcode)
        assertEquals("drmConstString", (getConst.reference as MethodReference).name)
        assertEquals(listOf("Ljava/lang/Object;", "I"), (getConst.reference as MethodReference).parameterTypes.map { it.toString() })

        val allow = rewrittenInsns[1] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, allow.opcode)
        assertEquals(3, allow.registerCount)
        assertEquals("drmNativeAllow", (allow.reference as MethodReference).name)
        assertEquals(listOf("Ljava/lang/Object;", "J"), (allow.reference as MethodReference).parameterTypes.map { it.toString() })

        val setLong = rewrittenInsns[2] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, setLong.opcode)
        assertEquals(4, setLong.registerCount)
        assertEquals("drmSetLongConst", (setLong.reference as MethodReference).name)
        assertEquals(listOf("Ljava/lang/Object;", "I", "J"), (setLong.reference as MethodReference).parameterTypes.map { it.toString() })

        val setTime = rewrittenInsns[3] as Instruction3rc
        assertEquals(Opcode.INVOKE_STATIC_RANGE, setTime.opcode)
        assertEquals(16, setTime.startRegister)
        assertEquals(3, setTime.registerCount)
        assertEquals("drmSetTime", (setTime.reference as MethodReference).name)
        assertEquals(listOf("Ljava/lang/Object;", "J"), (setTime.reference as MethodReference).parameterTypes.map { it.toString() })

        val nativeStart = rewrittenInsns[4] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, nativeStart.opcode)
        assertEquals("drmNativeStart", (nativeStart.reference as MethodReference).name)

        val billingInit = rewrittenInsns[5] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, billingInit.opcode)
        assertEquals("drmBillingInit", (billingInit.reference as MethodReference).name)

        val billingActive = rewrittenInsns[6] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, billingActive.opcode)
        assertEquals("drmBillingActive", (billingActive.reference as MethodReference).name)

        val checkAccess = rewrittenInsns[7] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, checkAccess.opcode)
        assertEquals("Ldev/tessella/runtime/GuestLicense;", (checkAccess.reference as MethodReference).definingClass)
        assertEquals("checkAccess", (checkAccess.reference as MethodReference).name)
        assertEquals(listOf("Ljava/lang/Object;", "Ljava/lang/Object;"), (checkAccess.reference as MethodReference).parameterTypes.map { it.toString() })
    }

    @Test
    fun methodRewriterUsesHighRegisterRangesAndWideRegisterCountingIsExact() {
        assertEquals(0, GuestDex.parameterRegisterCount(emptyList()))
        assertEquals(1, GuestDex.parameterRegisterCount(listOf("I")))
        assertEquals(2, GuestDex.parameterRegisterCount(listOf("J")))
        assertEquals(2, GuestDex.parameterRegisterCount(listOf("D")))
        assertEquals(5, GuestDex.parameterRegisterCount(listOf("I", "J", "D")))
        assertEquals(14, GuestDex.receiverRegister(20, listOf("I", "J", "D")))

        val anmpSetContentView = ImmutableMethodReference(
            "Lcom/gameloft/android/ANMP/Gloft9M/installer/GameInstaller;",
            "setContentView",
            listOf("I"),
            "V",
        )
        val anmpScreen = ImmutableClassDef(
            "Lcom/gameloft/android/ANMP/Gloft9M/installer/s;",
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/Gloft9M/installer/s;",
                    name = "run",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 20,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL,
                            2,
                            0, 1, 0, 0, 0,
                            anmpSetContentView,
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val avhpInstaller = ImmutableClassDef(
            "Lcom/gameloft/android/GAND/GloftAVHP/installer/GameInstaller;",
            PUBLIC,
            "Landroid/app/Activity;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/GAND/GloftAVHP/installer/GameInstaller;",
                    name = "k",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 18,
                    instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                ),
                method(
                    definingClass = "Lcom/gameloft/android/GAND/GloftAVHP/installer/GameInstaller;",
                    name = "b",
                    params = listOf("I"),
                    returnType = "V",
                    registerCount = 22,
                    instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                ),
            ),
        )

        val bbhpInstaller = ImmutableClassDef(
            "Lcom/gameloft/android/GAND/GloftBPHP/ML/installer/GameInstaller;",
            PUBLIC,
            "Landroid/app/Activity;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/GAND/GloftBPHP/ML/installer/GameInstaller;",
                    name = "k",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                ),
                method(
                    definingClass = "Lcom/gameloft/android/GAND/GloftBPHP/ML/installer/GameInstaller;",
                    name = "b",
                    params = listOf("I"),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                ),
            ),
        )
        val nonGandInstaller = ImmutableClassDef(
            "Lcom/gameloft/android/ANMP/Gloft9M/installer/GameInstaller;",
            PUBLIC,
            "Landroid/app/Activity;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/Gloft9M/installer/GameInstaller;",
                    name = "k",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 2,
                    instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                ),
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/Gloft9M/installer/GameInstaller;",
                    name = "b",
                    params = listOf("I"),
                    returnType = "V",
                    registerCount = 2,
                    instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                ),
            ),
        )

        val dexFile = writeDex("methods.dex", listOf(anmpScreen, avhpInstaller, bbhpInstaller, nonGandInstaller))
        rewriteDex(dexFile, offlineLicense = true, dataExists = false)
        val loaded = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())

        val runInsns = instructionsOf(loaded, "Lcom/gameloft/android/ANMP/Gloft9M/installer/s;", "run")
        assertEquals(2, runInsns.size)
        val runInvoke = runInsns[0] as Instruction3rc
        assertEquals(Opcode.INVOKE_STATIC_RANGE, runInvoke.opcode)
        assertEquals(19, runInvoke.startRegister)
        assertEquals(1, runInvoke.registerCount)
        assertEquals("skipInstaller", (runInvoke.reference as MethodReference).name)
        assertEquals(Opcode.RETURN_VOID, runInsns[1].opcode)

        val kInsns = instructionsOf(loaded, "Lcom/gameloft/android/GAND/GloftAVHP/installer/GameInstaller;", "k")
        val kInvoke = kInsns[0] as Instruction3rc
        assertEquals(17, kInvoke.startRegister)
        assertEquals(1, kInvoke.registerCount)
        assertEquals("skipUpdateCheck", (kInvoke.reference as MethodReference).name)

        val bInsns = instructionsOf(loaded, "Lcom/gameloft/android/GAND/GloftAVHP/installer/GameInstaller;", "b")
        val bInvoke = bInsns[0] as Instruction3rc
        assertEquals(20, bInvoke.startRegister)
        assertEquals(2, bInvoke.registerCount)
        assertEquals("skipInstallerDialog", (bInvoke.reference as MethodReference).name)
        assertEquals(listOf("Ljava/lang/Object;", "I"), (bInvoke.reference as MethodReference).parameterTypes.map { it.toString() })

        val bbhpKInsns = instructionsOf(loaded, "Lcom/gameloft/android/GAND/GloftBPHP/ML/installer/GameInstaller;", "k")
        assertEquals("skipUpdateCheck", ((bbhpKInsns[0] as Instruction3rc).reference as MethodReference).name)
        val bbhpBInsns = instructionsOf(loaded, "Lcom/gameloft/android/GAND/GloftBPHP/ML/installer/GameInstaller;", "b")
        assertEquals("skipInstallerDialog", ((bbhpBInsns[0] as Instruction3rc).reference as MethodReference).name)

        val nonGandKInsns = instructionsOf(loaded, "Lcom/gameloft/android/ANMP/Gloft9M/installer/GameInstaller;", "k")
        assertEquals(listOf(Opcode.RETURN_VOID), nonGandKInsns.map { it.opcode })
        val nonGandBInsns = instructionsOf(loaded, "Lcom/gameloft/android/ANMP/Gloft9M/installer/GameInstaller;", "b")
        assertEquals(listOf(Opcode.RETURN_VOID), nonGandBInsns.map { it.opcode })
    }

    @Test
    fun anmpInstallerScreenRewritesInstallScreenButPreservesDialogDismissRunnable() {
        val mm9SetContentView = ImmutableMethodReference(
            "Lcom/gameloft/android/ANMP/Gloft9MHM/installer/GameInstaller;",
            "setContentView",
            listOf("I"),
            "V",
        )
        val mc3DialogDismiss = ImmutableMethodReference(
            "Landroid/app/ProgressDialog;",
            "dismiss",
            emptyList(),
            "V",
        )
        val mixedDialogDismiss = ImmutableMethodReference(
            "Landroid/app/Dialog;",
            "dismiss",
            emptyList(),
            "V",
        )

        val realInstallScreen = ImmutableClassDef(
            "Lcom/gameloft/android/ANMP/Gloft9MHM/installer/s;",
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/Gloft9MHM/installer/s;",
                    name = "run",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL,
                            2,
                            0, 1, 0, 0, 0,
                            mm9SetContentView,
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val mc3DismissRunner = ImmutableClassDef(
            "Lcom/gameloft/android/ANMP/GloftM3HM/installer/s;",
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/GloftM3HM/installer/s;",
                    name = "run",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL,
                            1,
                            0, 0, 0, 0, 0,
                            mc3DialogDismiss,
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val mixedDismissScreen = ImmutableClassDef(
            "Lcom/gameloft/android/ANMP/GloftMIX/installer/s;",
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/gameloft/android/ANMP/GloftMIX/installer/s;",
                    name = "run",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL,
                            2,
                            0, 1, 0, 0, 0,
                            mm9SetContentView,
                        ),
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL,
                            1,
                            2, 0, 0, 0, 0,
                            mixedDialogDismiss,
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )

        val dexFile = writeDex(
            "installer_screen.dex",
            listOf(realInstallScreen, mc3DismissRunner, mixedDismissScreen),
        )
        rewriteDex(dexFile, offlineLicense = true, dataExists = true)
        val loaded = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())

        val mm9Insns = instructionsOf(loaded, "Lcom/gameloft/android/ANMP/Gloft9MHM/installer/s;", "run")
        assertEquals(2, mm9Insns.size)
        val mm9Invoke = mm9Insns[0] as Instruction3rc
        assertEquals(Opcode.INVOKE_STATIC_RANGE, mm9Invoke.opcode)
        assertEquals(3, mm9Invoke.startRegister)
        assertEquals(1, mm9Invoke.registerCount)
        assertEquals("skipInstaller", (mm9Invoke.reference as MethodReference).name)
        assertEquals(Opcode.RETURN_VOID, mm9Insns[1].opcode)

        val mc3Insns = instructionsOf(loaded, "Lcom/gameloft/android/ANMP/GloftM3HM/installer/s;", "run")
        assertEquals(2, mc3Insns.size)
        val mc3Invoke = mc3Insns[0] as Instruction35c
        assertEquals(Opcode.INVOKE_VIRTUAL, mc3Invoke.opcode)
        assertEquals("Landroid/app/ProgressDialog;", (mc3Invoke.reference as MethodReference).definingClass)
        assertEquals("dismiss", (mc3Invoke.reference as MethodReference).name)

        val mixedInsns = instructionsOf(loaded, "Lcom/gameloft/android/ANMP/GloftMIX/installer/s;", "run")
        assertEquals(3, mixedInsns.size)
        assertFalse(
            mixedInsns.any { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                ref?.name == "skipInstaller"
            },
        )
    }

    @Test
    fun preFilterCatchesIsolatedMultidexTargetsAndSkipsUnrelatedDex() {
        val data = temp.newFolder("data")
        val obb = temp.newFolder("obb")
        val ext = temp.newFolder("ext").absolutePath

        fun prefixes(offline: Boolean) =
            GuestDex.scanPrefixes("com.example.game", data, obb, "/tmp/cpuinfo", offline, ext)

        val moveTaskDex = writeDex(
            "m1.dex",
            listOf(
                singleCallClass(
                    "Lcom/example/Video;",
                    ImmutableMethodReference("Landroid/app/Activity;", "moveTaskToBack", listOf("Z"), "Z"),
                ),
            ),
        )
        assertTrue(GuestDexScan.containsAny(moveTaskDex, prefixes(offline = false)))

        val avhpDex = writeDex(
            "m2.dex",
            listOf(
                ImmutableClassDef(
                    "Lcom/gameloft/android/GAND/GloftAVHP/installer/GameInstaller;",
                    PUBLIC,
                    "Landroid/app/Activity;",
                    null,
                    null,
                    null,
                    null,
                    emptyList(),
                ),
            ),
        )
        assertTrue(GuestDexScan.containsAny(avhpDex, prefixes(offline = true)))

        val bphpDex = writeDex(
            "m2_bphp.dex",
            listOf(
                ImmutableClassDef(
                    "Lcom/gameloft/android/GAND/GloftBPHP/ML/installer/GameInstaller;",
                    PUBLIC,
                    "Landroid/app/Activity;",
                    null,
                    null,
                    null,
                    null,
                    emptyList(),
                ),
            ),
        )
        assertTrue(GuestDexScan.containsAny(bphpDex, prefixes(offline = true)))

        val anmpScreenDex = writeDex(
            "m3.dex",
            listOf(
                ImmutableClassDef(
                    "Lcom/gameloft/android/ANMP/Gloft9M/installer/s;",
                    PUBLIC,
                    "Ljava/lang/Object;",
                    null,
                    null,
                    null,
                    null,
                    emptyList(),
                ),
            ),
        )
        assertTrue(GuestDexScan.containsAny(anmpScreenDex, prefixes(offline = true)))

        val gandDrmDex = writeDex(
            "m4.dex",
            listOf(
                singleCallClass(
                    "Lcom/example/Caller;",
                    ImmutableMethodReference(
                        "Lcom/gameloft/android/GAND/GloftXX/installer/GDRMPolicy;",
                        "getConstString",
                        listOf("I"),
                        "Ljava/lang/String;",
                    ),
                ),
            ),
        )
        assertTrue(GuestDexScan.containsAny(gandDrmDex, prefixes(offline = true)))

        val unrelatedDex = writeDex(
            "clean.dex",
            listOf(
                ImmutableClassDef(
                    "Lcom/example/PureMath;",
                    PUBLIC,
                    "Ljava/lang/Object;",
                    null,
                    null,
                    null,
                    null,
                    listOf(
                        method(
                            definingClass = "Lcom/example/PureMath;",
                            name = "noop",
                            params = emptyList(),
                            returnType = "V",
                            registerCount = 1,
                            instructions = listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
                        ),
                    ),
                ),
            ),
        )
        assertFalse(GuestDexScan.containsAny(unrelatedDex, prefixes(offline = false)))
        assertFalse(GuestDexScan.containsAny(unrelatedDex, prefixes(offline = true)))
    }

    @Test
    fun motionEventMethodsAreRewrittenAndIncludedInScanPrefixes() {
        val targetX = ImmutableMethodReference("Landroid/view/MotionEvent;", "getX", listOf("I"), "F")
        val targetY = ImmutableMethodReference("Landroid/view/MotionEvent;", "getY", listOf("I"), "F")
        val targetId = ImmutableMethodReference("Landroid/view/MotionEvent;", "getPointerId", listOf("I"), "I")
        val dex = writeDex(
            "motion_event.dex",
            listOf(
                ImmutableClassDef(
                    "Lcom/example/TouchCaller;",
                    PUBLIC,
                    "Ljava/lang/Object;",
                    null,
                    null,
                    null,
                    null,
                    listOf(
                        method(
                            definingClass = "Lcom/example/TouchCaller;",
                            name = "readPointers",
                            params = emptyList(),
                            returnType = "V",
                            registerCount = 4,
                            instructions = listOf(
                                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0, targetX),
                                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0, targetY),
                                ImmutableInstruction35c(Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0, targetId),
                                ImmutableInstruction10x(Opcode.RETURN_VOID),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val scan = GuestDex.scanPrefixes(
            "com.example.game",
            temp.newFolder("scan-data"),
            temp.newFolder("scan-obb"),
            "/tmp/cpuinfo",
            offlineLicense = false,
            externalRoot = temp.newFolder("scan-ext").absolutePath,
        )
        assertTrue(GuestDexScan.containsAny(dex, scan))
        rewriteDex(dex, offlineLicense = false, dataExists = true)
        val rewritten = DexFileFactory.loadDexFile(dex, Opcodes.getDefault())
        val calls = instructionsOf(rewritten, "Lcom/example/TouchCaller;", "readPointers")
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        assertEquals(3, calls.size)
        assertTrue(calls.all { it.definingClass == "Ldev/tessella/runtime/GuestMotionEvent;" })
        assertEquals(listOf("getX", "getY", "getPointerId"), calls.map { it.name })
        assertEquals(listOf("Landroid/view/MotionEvent;", "I"), calls[0].parameterTypes)
        assertEquals("F", calls[0].returnType)
        assertEquals("F", calls[1].returnType)
        assertEquals("I", calls[2].returnType)
    }

    @Test
    fun resolvePointerIndexMapsIdsAndClampsLegacyIndices() {
        assertEquals(-1, GuestMotionEvent.resolvePointerIndex(0, 0) { -1 })
        assertEquals(1, GuestMotionEvent.resolvePointerIndex(2, 1) { -1 })
        // Stale caller passes pointer ID 5 when active pointerCount=2 and ID 5 is at index 1.
        assertEquals(1, GuestMotionEvent.resolvePointerIndex(2, 5) { id -> if (id == 5) 1 else -1 })
        // Unknown out-of-range index clamps into [0, count - 1].
        assertEquals(1, GuestMotionEvent.resolvePointerIndex(2, 10) { -1 })
        assertEquals(0, GuestMotionEvent.resolvePointerIndex(2, -3) { -1 })
    }

    @Test
    fun egl14ChooseConfigAndSwapIntervalRewriteToGuestPresent() {
        val chooseConfig = ImmutableMethodReference(
            "Landroid/opengl/EGL14;",
            "eglChooseConfig",
            listOf(
                "Landroid/opengl/EGLDisplay;",
                "[I",
                "I",
                "[Landroid/opengl/EGLConfig;",
                "I",
                "I",
                "[I",
                "I",
            ),
            "Z",
        )
        val swapInterval = ImmutableMethodReference(
            "Landroid/opengl/EGL14;",
            "eglSwapInterval",
            listOf("Landroid/opengl/EGLDisplay;", "I"),
            "Z",
        )
        val dex = writeDex(
            "egl14_tweaks.dex",
            listOf(
                ImmutableClassDef(
                    "Lcom/example/Egl14User;",
                    PUBLIC,
                    "Ljava/lang/Object;",
                    null,
                    null,
                    null,
                    null,
                    listOf(
                        method(
                            definingClass = "Lcom/example/Egl14User;",
                            name = "initEgl",
                            params = emptyList(),
                            returnType = "V",
                            registerCount = 10,
                            instructions = listOf(
                                ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE, 0, 8, chooseConfig),
                                ImmutableInstruction35c(Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0, swapInterval),
                                ImmutableInstruction10x(Opcode.RETURN_VOID),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertTrue(GuestDexScan.containsAny(dex, GuestDex.scanPrefixes(
            "com.example.game",
            temp.newFolder("egl14-data"),
            temp.newFolder("egl14-obb"),
            "/tmp/cpuinfo",
            offlineLicense = false,
            externalRoot = temp.newFolder("egl14-ext").absolutePath,
        )))
        rewriteDex(dex, offlineLicense = false, dataExists = true)
        val rewritten = DexFileFactory.loadDexFile(dex, Opcodes.getDefault())
        val calls = instructionsOf(rewritten, "Lcom/example/Egl14User;", "initEgl")
            .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
        assertEquals(2, calls.size)
        assertTrue(calls.all { it.definingClass == "Ldev/tessella/runtime/GuestPresent;" })
        assertEquals(listOf("eglChooseConfig", "eglSwapInterval"), calls.map { it.name })
    }

    @Test
    fun guestPresentWithSamplesRespectsNonZeroOffsetAndReplacesExistingSamples() {
        val oldMsaa = GuestPresent.msaaSamples
        try {
            GuestPresent.msaaSamples = 4
            val raw = intArrayOf(
                999, 999, // ignored prefix before offset=2
                javax.microedition.khronos.egl.EGL10.EGL_RED_SIZE, 8,
                javax.microedition.khronos.egl.EGL10.EGL_SAMPLES, 0,
                javax.microedition.khronos.egl.EGL10.EGL_SAMPLE_BUFFERS, 0,
                javax.microedition.khronos.egl.EGL10.EGL_NONE,
            )
            val updated = GuestPresent.withSamples(raw, offset = 2)!!
            assertEquals(
                listOf(
                    javax.microedition.khronos.egl.EGL10.EGL_RED_SIZE, 8,
                    javax.microedition.khronos.egl.EGL10.EGL_SAMPLE_BUFFERS, 1,
                    javax.microedition.khronos.egl.EGL10.EGL_SAMPLES, 4,
                    javax.microedition.khronos.egl.EGL10.EGL_NONE,
                ),
                updated.toList(),
            )
            assertEquals(null, GuestPresent.withSamples(raw, offset = raw.size))
        } finally {
            GuestPresent.msaaSamples = oldMsaa
        }
    }

    @Test
    fun contentQueriesAreRewrittenGenericallyAndWildcardProjectionIsSanitized() {
        val queryParams = listOf(
            "Landroid/net/Uri;",
            "[Ljava/lang/String;",
            "Ljava/lang/String;",
            "[Ljava/lang/String;",
            "Ljava/lang/String;",
        )
        val managedRef = ImmutableMethodReference(
            "Lcom/gameloft/android/GAND/GloftBPHP/ML/Game;",
            "managedQuery",
            queryParams,
            "Landroid/database/Cursor;",
        )
        val resolverRef = ImmutableMethodReference(
            "Landroid/content/ContentResolver;",
            "query",
            queryParams,
            "Landroid/database/Cursor;",
        )
        val callerClass = ImmutableClassDef(
            "Lcom/example/PlaylistReader;",
            PUBLIC,
            "Landroid/app/Activity;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/example/PlaylistReader;",
                    name = "readPlaylists",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 8,
                    instructions = listOf(
                        ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE, 0, 6, managedRef),
                        ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE, 0, 6, resolverRef),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val dexFile = writeDex("content-query.dex", listOf(callerClass))
        val data = temp.newFolder("cq-data")
        val obb = temp.newFolder("cq-obb")
        val prefixes = GuestDex.scanPrefixes(
            "com.example.game",
            data,
            obb,
            "/tmp/cpuinfo",
            offlineLicense = false,
            externalRoot = temp.newFolder("cq-ext").absolutePath,
        )
        assertTrue(GuestDexScan.containsAny(dexFile, prefixes))

        rewriteDex(dexFile, offlineLicense = false, dataExists = true)
        val rewritten = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
        val insns = instructionsOf(rewritten, "Lcom/example/PlaylistReader;", "readPlaylists")
        val first = insns[0] as Instruction3rc
        val second = insns[1] as Instruction3rc
        assertEquals(Opcode.INVOKE_STATIC_RANGE, first.opcode)
        val firstRef = first.reference as MethodReference
        assertEquals("Ldev/tessella/runtime/GuestContentQuery;", firstRef.definingClass)
        assertEquals("managedQuery", firstRef.name)
        assertEquals(listOf("Ljava/lang/Object;") + queryParams, firstRef.parameterTypes.map { it.toString() })

        assertEquals(Opcode.INVOKE_STATIC_RANGE, second.opcode)
        val secondRef = second.reference as MethodReference
        assertEquals("Ldev/tessella/runtime/GuestContentQuery;", secondRef.definingClass)
        assertEquals("query", secondRef.name)
        assertEquals(
            listOf("Landroid/content/ContentResolver;") + queryParams,
            secondRef.parameterTypes.map { it.toString() },
        )

        assertNull(GuestContentQuery.sanitizeProjection(arrayOf("*")))
        assertNull(GuestContentQuery.sanitizeProjection(null))
        val columns = arrayOf("_id", "name")
        assertEquals(columns.toList(), GuestContentQuery.sanitizeProjection(columns)?.toList())
    }

    private fun rewriteDex(file: File, offlineLicense: Boolean, dataExists: Boolean) {
        val data = if (dataExists) temp.newFolder("data-${file.name}") else File(temp.root, "missing-${file.name}")
        val obb = File(temp.root, "obb-${file.name}")
        val ext = File(temp.root, "ext-root").absolutePath
        GuestDex.rewrite(
            file = file,
            packageName = "com.example.game",
            data = data,
            obb = obb,
            cpuInfo = "/tmp/cpuinfo",
            offlineLicense = offlineLicense,
            externalRoot = ext,
        )
    }

    private fun writeDex(name: String, classes: List<ImmutableClassDef>): File {
        val file = File(temp.root, name)
        val dex = ImmutableDexFile(Opcodes.getDefault(), classes)
        DexFileFactory.writeDexFile(file.absolutePath, dex)
        return file
    }

    private fun singleCallClass(type: String, target: ImmutableMethodReference): ImmutableClassDef =
        ImmutableClassDef(
            type,
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = type,
                    name = "call",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL,
                            1 + target.parameterTypes.size,
                            0, 1, 2, 3, 0,
                            target,
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )

    private fun method(
        definingClass: String,
        name: String,
        params: List<String>,
        returnType: String,
        registerCount: Int,
        instructions: List<Instruction>,
    ): ImmutableMethod = ImmutableMethod(
        definingClass,
        name,
        params.map { ImmutableMethodParameter(it, null, null) },
        returnType,
        PUBLIC,
        null,
        null,
        ImmutableMethodImplementation(registerCount, instructions, null, null),
    )

    private fun instructionsOf(
        dex: com.android.tools.smali.dexlib2.iface.DexFile,
        className: String,
        methodName: String,
    ): List<Instruction> = dex.classes
        .first { it.type == className }
        .methods
        .first { it.name == methodName }
        .implementation!!
        .instructions
        .toList()

    @Test
    fun replacesTruncatedAntiDecompilerMethodsWithValidStubsForEachReturnType() {
        val brokenImpl = object : MethodImplementation {
            override fun getRegisterCount() = 2
            override fun getInstructions(): Iterable<Instruction> = Iterable {
                object : Iterator<Instruction> {
                    override fun hasNext() = true
                    override fun next(): Instruction =
                        throw ExceptionWithContext("The last instruction in method is truncated")
                }
            }
            override fun getTryBlocks() = emptyList<com.android.tools.smali.dexlib2.iface.TryBlock<com.android.tools.smali.dexlib2.iface.ExceptionHandler>>()
            override fun getDebugItems() = emptyList<com.android.tools.smali.dexlib2.iface.debug.DebugItem>()
        }

        fun brokenMethod(name: String, returnType: String, isStatic: Boolean = false): Method = object : Method {
            override fun getDefiningClass() = "La/a;"
            override fun getName() = name
            override fun getParameterTypes() = listOf("I")
            override fun getParameters() = listOf(ImmutableMethodParameter("I", null, null))
            override fun getReturnType() = returnType
            override fun getAccessFlags() = PUBLIC or if (isStatic) 0x0008 else 0
            override fun getAnnotations() = emptySet<com.android.tools.smali.dexlib2.iface.Annotation>()
            override fun getHiddenApiRestrictions() = emptySet<com.android.tools.smali.dexlib2.HiddenApiRestriction>()
            override fun getImplementation() = brokenImpl
            override fun validateReference() {}
            override fun compareTo(other: com.android.tools.smali.dexlib2.iface.reference.MethodReference) = 0
        }

        val voidStub = GuestDex.sanitizeTruncatedMethod(brokenMethod("v", "V"))
        assertEquals(listOf(Opcode.RETURN_VOID), voidStub.implementation!!.instructions.map { it.opcode })

        val strStub = GuestDex.sanitizeTruncatedMethod(brokenMethod("s", "Ljava/lang/String;"))
        assertEquals(
            listOf(Opcode.CONST_4, Opcode.RETURN_OBJECT),
            strStub.implementation!!.instructions.map { it.opcode },
        )

        val intStub = GuestDex.sanitizeTruncatedMethod(brokenMethod("i", "I", isStatic = true))
        assertEquals(
            listOf(Opcode.CONST_4, Opcode.RETURN),
            intStub.implementation!!.instructions.map { it.opcode },
        )

        val longStub = GuestDex.sanitizeTruncatedMethod(brokenMethod("j", "J"))
        assertEquals(
            listOf(Opcode.CONST_WIDE_16, Opcode.RETURN_WIDE),
            longStub.implementation!!.instructions.map { it.opcode },
        )

        val valid = method(
            "La/a;",
            "ok",
            emptyList(),
            "V",
            1,
            listOf(ImmutableInstruction10x(Opcode.RETURN_VOID)),
        )
        assertTrue(GuestDex.sanitizeTruncatedMethod(valid) === valid)
    }

    @Test
    fun replacesMethodWithOutOfBoundsFieldReferenceDuringSanitize() {
        val brokenFieldRef = object : FieldReference {
            override fun getDefiningClass(): String =
                throw IndexOutOfBoundsException("Invalid field index 5213, not in [0, 5120)")
            override fun getName(): String = "broken"
            override fun getType(): String = "I"
            override fun validateReference() {}
            override fun compareTo(other: FieldReference): Int = 0
        }
        val badInsn = object : ReferenceInstruction {
            override fun getOpcode(): Opcode = Opcode.SGET
            override fun getCodeUnits(): Int = 2
            override fun getReference(): FieldReference = brokenFieldRef
            override fun getReferenceType(): Int = com.android.tools.smali.dexlib2.ReferenceType.FIELD
        }
        val badImpl = object : MethodImplementation {
            override fun getRegisterCount() = 2
            override fun getInstructions(): Iterable<Instruction> = listOf(badInsn)
            override fun getTryBlocks() =
                emptyList<com.android.tools.smali.dexlib2.iface.TryBlock<com.android.tools.smali.dexlib2.iface.ExceptionHandler>>()
            override fun getDebugItems() = emptyList<com.android.tools.smali.dexlib2.iface.debug.DebugItem>()
        }
        val brokenMethod = object : Method {
            override fun getDefiningClass() = "La/a;"
            override fun getName() = "badField"
            override fun getParameterTypes() = listOf("I")
            override fun getParameters() = listOf(ImmutableMethodParameter("I", null, null))
            override fun getReturnType() = "Z"
            override fun getAccessFlags() = PUBLIC
            override fun getAnnotations() = emptySet<com.android.tools.smali.dexlib2.iface.Annotation>()
            override fun getHiddenApiRestrictions() = emptySet<com.android.tools.smali.dexlib2.HiddenApiRestriction>()
            override fun getImplementation() = badImpl
            override fun validateReference() {}
            override fun compareTo(other: MethodReference) = 0
        }
        val sanitized = GuestDex.sanitizeTruncatedMethod(brokenMethod)
        assertEquals(
            listOf(Opcode.CONST_4, Opcode.RETURN),
            sanitized.implementation!!.instructions.map { it.opcode },
        )
    }

    @Test
    fun inputDeviceIdentityCallsAreRewrittenToGuestInputDevice() {
        val idClass = "Landroid/view/InputDevice;"
        val callerClass = ImmutableClassDef(
            "Lcom/example/ControllerProbe;",
            PUBLIC,
            "Ljava/lang/Object;",
            null,
            null,
            null,
            null,
            listOf(
                method(
                    definingClass = "Lcom/example/ControllerProbe;",
                    name = "probe",
                    params = listOf(idClass),
                    returnType = "V",
                    registerCount = 4,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL, 1, 2, 0, 0, 0, 0,
                            ImmutableMethodReference(idClass, "getName", emptyList(), "Ljava/lang/String;"),
                        ),
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL, 1, 2, 0, 0, 0, 0,
                            ImmutableMethodReference(idClass, "getVendorId", emptyList(), "I"),
                        ),
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL, 1, 2, 0, 0, 0, 0,
                            ImmutableMethodReference(idClass, "getProductId", emptyList(), "I"),
                        ),
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL, 1, 2, 0, 0, 0, 0,
                            ImmutableMethodReference(idClass, "getSources", emptyList(), "I"),
                        ),
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL, 2, 2, 3, 0, 0, 0,
                            ImmutableMethodReference(idClass, "supportsSource", listOf("I"), "Z"),
                        ),
                        // Non-identity call stays on android.view.InputDevice.
                        ImmutableInstruction35c(
                            Opcode.INVOKE_VIRTUAL, 1, 2, 0, 0, 0, 0,
                            ImmutableMethodReference(idClass, "getId", emptyList(), "I"),
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val dexFile = writeDex("input_device.dex", listOf(callerClass))
        rewriteDex(dexFile, offlineLicense = false, dataExists = false)

        val loaded = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
        val insns = instructionsOf(loaded, "Lcom/example/ControllerProbe;", "probe")
        val names = listOf("getName", "getVendorId", "getProductId", "getSources", "supportsSource")
        for ((index, expectedName) in names.withIndex()) {
            val insn = insns[index] as Instruction35c
            val ref = insn.reference as MethodReference
            assertEquals(Opcode.INVOKE_STATIC, insn.opcode)
            assertEquals("Ldev/tessella/runtime/GuestInputDevice;", ref.definingClass)
            assertEquals(expectedName, ref.name)
            assertEquals(idClass, ref.parameterTypes.first().toString())
        }
        val getIdInsn = insns[5] as Instruction35c
        val getIdRef = getIdInsn.reference as MethodReference
        assertEquals(Opcode.INVOKE_VIRTUAL, getIdInsn.opcode)
        assertEquals(idClass, getIdRef.definingClass)
        assertEquals("getId", getIdRef.name)
    }

    @Test
    fun legacyAnmpGameInstallerRunWithHasSdCardIsBypassedToSkipMasterFileCheck() {
        val r6Installer = "Lcom/gameloft/android/ANMP/GloftR6HP/installer/GameInstaller;"
        val r6Run = method(
            definingClass = r6Installer,
            name = "run",
            params = emptyList(),
            returnType = "V",
            registerCount = 2,
            instructions = listOf(
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference("Landroid/os/Looper;", "prepare", emptyList(), "V"),
                ),
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference(r6Installer, "hasSDCard", emptyList(), "I"),
                ),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ),
        )
        val modernInstaller = "Lcom/gameloft/android/ANMP/GloftM3HM/installer/GameInstaller;"
        val modernRun = method(
            definingClass = modernInstaller,
            name = "run",
            params = emptyList(),
            returnType = "V",
            registerCount = 2,
            instructions = listOf(
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference("Landroid/os/Looper;", "prepare", emptyList(), "V"),
                ),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ),
        )
        assertTrue(GuestDex.isLegacyMasterFileCheck(r6Run))
        assertFalse(GuestDex.isLegacyMasterFileCheck(modernRun))
    }

    @Test
    fun wildBloodAnmpGameInstallerRunWithHdidfvAndSbStartedIsBypassed() {
        val wbInstaller = "Lcom/gameloft/android/ANMP/GloftWBHM/installer/GameInstaller;"
        val wbRun = method(
            definingClass = wbInstaller,
            name = "run",
            params = emptyList(),
            returnType = "V",
            registerCount = 2,
            instructions = listOf(
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference("Landroid/os/Looper;", "prepare", emptyList(), "V"),
                ),
                com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c(
                    Opcode.CONST_STRING, 0,
                    com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference("HDIDFV_sent"),
                ),
                com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c(
                    Opcode.SGET_BOOLEAN, 0,
                    com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(
                        wbInstaller, "sbStarted", "Z",
                    ),
                ),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ),
        )
        assertTrue(GuestDex.isLegacyMasterFileCheck(wbRun))
    }

    @Test
    fun rewritesUserManagerPendingResultThreadSleepAndTbfvInstallerRun() {
        val callerClass = "Lcom/example/ContainerCompatCaller;"
        val calls = listOf(
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 2, 0, 1, 0, 0, 0,
                ImmutableMethodReference(
                    "Landroid/os/UserManager;",
                    "getApplicationRestrictions",
                    listOf("Ljava/lang/String;"),
                    "Landroid/os/Bundle;",
                ),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_VIRTUAL, 1, 0, 0, 0, 0, 0,
                ImmutableMethodReference(
                    "Landroid/content/BroadcastReceiver\$PendingResult;",
                    "finish",
                    emptyList(),
                    "V",
                ),
            ),
            ImmutableInstruction35c(
                Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0,
                ImmutableMethodReference(
                    "Ljava/lang/Thread;",
                    "sleep",
                    listOf("J"),
                    "V",
                ),
            ),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val holderClass = ImmutableClassDef(
            callerClass,
            PUBLIC,
            "Ljava/lang/Object;",
            null, null, null, null,
            listOf(
                method(
                    definingClass = callerClass,
                    name = "probe",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 4,
                    instructions = calls,
                ),
            ),
        )
        val dex = writeDex("container-compat.dex", listOf(holderClass))
        rewriteDex(dex, offlineLicense = false, dataExists = false)
        val insns = instructionsOf(
            DexFileFactory.loadDexFile(dex, Opcodes.getDefault()),
            callerClass,
            "probe",
        )
        val um = insns[0] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, um.opcode)
        assertEquals("Ldev/tessella/runtime/GuestUserManager;", (um.reference as MethodReference).definingClass)
        assertEquals("getApplicationRestrictions", (um.reference as MethodReference).name)

        val pr = insns[1] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, pr.opcode)
        assertEquals("Ldev/tessella/runtime/GuestBroadcast;", (pr.reference as MethodReference).definingClass)
        assertEquals("finish", (pr.reference as MethodReference).name)

        val sl = insns[2] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, sl.opcode)
        assertEquals("Ldev/tessella/runtime/GuestSleep;", (sl.reference as MethodReference).definingClass)
        assertEquals("sleep", (sl.reference as MethodReference).name)

        // Verify main-thread sleep clamping preserves background threads untouched.
        assertEquals(5000L, GuestSleep.clampDuration(5000L, isMainThread = false))
        assertEquals(100L, GuestSleep.clampDuration(100L, isMainThread = true))
        assertEquals(GuestSleep.MAX_MAIN_THREAD_SLEEP_MS, GuestSleep.clampDuration(5000L, isMainThread = true))
        GuestBroadcast.finish(null)

        // TBFV legacy GameInstaller.run() calling Looper.prepare() + hasSDCard()I is matched.
        val tbfvInstaller = "Lcom/gameloft/android/TBFV/GloftNOHP/ML/installer/GameInstaller;"
        val tbfvRun = method(
            definingClass = tbfvInstaller,
            name = "run",
            params = emptyList(),
            returnType = "V",
            registerCount = 2,
            instructions = listOf(
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference("Landroid/os/Looper;", "prepare", emptyList(), "V"),
                ),
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference(tbfvInstaller, "hasSDCard", emptyList(), "I"),
                ),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ),
        )
        assertTrue(GuestDex.isLegacyMasterFileCheck(tbfvRun))
    }

    @Test
    fun systemExitIsRedirectedAndAnmpObbUnpackerIsNotSkipped() {
        val callerClass = "Ljavax/microedition/midlet/MIDlet;"
        val exitHolder = ImmutableClassDef(
            callerClass,
            PUBLIC,
            "Ljava/lang/Object;",
            null, null, null, null,
            listOf(
                method(
                    definingClass = callerClass,
                    name = "onDestroy",
                    params = emptyList(),
                    returnType = "V",
                    registerCount = 2,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0,
                            ImmutableMethodReference("Ljava/lang/System;", "exit", listOf("I"), "V"),
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val dex = writeDex("system-exit.dex", listOf(exitHolder))
        rewriteDex(dex, offlineLicense = false, dataExists = false)
        val insns = instructionsOf(
            DexFileFactory.loadDexFile(dex, Opcodes.getDefault()),
            callerClass,
            "onDestroy",
        )
        val call = insns[0] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, call.opcode)
        assertEquals("Ldev/tessella/runtime/GuestNatives;", (call.reference as MethodReference).definingClass)
        assertEquals("exit", (call.reference as MethodReference).name)

        // Settings.canDrawOverlays(Context) redirects to GuestSettings.canDrawOverlays(Context)
        // so guests cannot loop on Android Settings overlay prompts for uninstalled packages.
        val overlayClass = "Lcom/example/OverlayGate;"
        val overlayHolder = ImmutableClassDef(
            overlayClass,
            PUBLIC,
            "Ljava/lang/Object;",
            null, null, null, null,
            listOf(
                method(
                    definingClass = overlayClass,
                    name = "checkOverlay",
                    params = listOf("Landroid/content/Context;"),
                    returnType = "V",
                    registerCount = 2,
                    instructions = listOf(
                        ImmutableInstruction35c(
                            Opcode.INVOKE_STATIC, 1, 1, 0, 0, 0, 0,
                            ImmutableMethodReference(
                                "Landroid/provider/Settings;",
                                "canDrawOverlays",
                                listOf("Landroid/content/Context;"),
                                "Z",
                            ),
                        ),
                        ImmutableInstruction10x(Opcode.RETURN_VOID),
                    ),
                ),
            ),
        )
        val overlayDex = writeDex("overlay-gate.dex", listOf(overlayHolder))
        rewriteDex(overlayDex, offlineLicense = false, dataExists = false)
        val overlayInsns = instructionsOf(
            DexFileFactory.loadDexFile(overlayDex, Opcodes.getDefault()),
            overlayClass,
            "checkOverlay",
        )
        val overlayCall = overlayInsns[0] as Instruction35c
        assertEquals(Opcode.INVOKE_STATIC, overlayCall.opcode)
        assertEquals("Ldev/tessella/runtime/GuestSettings;", (overlayCall.reference as MethodReference).definingClass)
        assertEquals("canDrawOverlays", (overlayCall.reference as MethodReference).name)
        assertEquals(true, GuestSettings.canDrawOverlays(null))

        // ANMP OBB-unpacking installer (hasSDCard + getHeaderInt) must NOT be skipped
        // by isLegacyMasterFileCheck so its patch OBB extraction runs normally.
        val obbInstaller = "Lcom/gameloft/android/ANMP/GloftN3HM/installer/GameInstaller;"
        val obbRun = method(
            definingClass = obbInstaller,
            name = "run",
            params = emptyList(),
            returnType = "V",
            registerCount = 2,
            instructions = listOf(
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference("Landroid/os/Looper;", "prepare", emptyList(), "V"),
                ),
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference(obbInstaller, "hasSDCard", emptyList(), "I"),
                ),
                ImmutableInstruction35c(
                    Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                    ImmutableMethodReference(obbInstaller, "getHeaderInt", emptyList(), "I"),
                ),
                ImmutableInstruction10x(Opcode.RETURN_VOID),
            ),
        )
        assertFalse(GuestDex.isLegacyMasterFileCheck(obbRun))
    }

    private companion object {
        const val PUBLIC = 0x0001
    }
}
