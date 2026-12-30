// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestFilesTest {

    @Test
    fun `preserves sole patch obb in android obb folder`() {
        val root = Files.createTempDirectory("guest-files-test").toFile()
        try {
            val obbDir = File(root, "android/obb/com.example.game").apply { mkdirs() }
            val mainObb = File(obbDir, "main.100.com.example.game.obb").apply { writeText("main") }
            val patchObb = File(obbDir, "patch.100.com.example.game.obb").apply { writeText("patch") }
            assertTrue(GuestFiles.shouldPreserveSoleObb(mainObb))
            assertTrue(GuestFiles.shouldPreserveSoleObb(patchObb))
            assertFalse(GuestFiles.delete(patchObb))
            assertTrue(patchObb.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `allows deleting older patch obb when replacement exists`() {
        val root = Files.createTempDirectory("guest-files-test").toFile()
        try {
            val obbDir = File(root, "android/obb/com.example.game").apply { mkdirs() }
            val oldPatch = File(obbDir, "patch.100.com.example.game.obb").apply { writeText("old") }
            File(obbDir, "patch.200.com.example.game.obb").apply { writeText("new") }
            assertFalse(GuestFiles.shouldPreserveSoleObb(oldPatch))
            assertTrue(GuestFiles.delete(oldPatch))
            assertFalse(oldPatch.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `allows deleting non-obb files anywhere`() {
        val root = Files.createTempDirectory("guest-files-test").toFile()
        try {
            val obbDir = File(root, "android/obb/com.example.game").apply { mkdirs() }
            val temp = File(obbDir, "temp.dat").apply { writeText("tmp") }
            assertFalse(GuestFiles.shouldPreserveSoleObb(temp))
            assertTrue(GuestFiles.delete(temp))
            assertFalse(temp.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
