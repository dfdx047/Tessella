// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import dev.tessella.input.ProfileEdits.deletePreset
import dev.tessella.input.ProfileEdits.loadPreset
import dev.tessella.input.ProfileEdits.resetSetup
import dev.tessella.input.ProfileEdits.savePreset
import dev.tessella.mods.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProfileJsonTest {

    private fun sample(): ControlProfile {
        val setup = ControlSetup(
            mode = ControlMode.BOTH,
            remap = mapOf(GamepadCodes.BUTTON_A to GamepadCodes.BUTTON_B, GamepadCodes.BUTTON_X to GamepadCodes.BUTTON_Y),
            axes = mapOf(
                AxisSource.LEFT_STICK to AxisSettings(
                    0.2f, CurveType.CUSTOM, 1.75f,
                    invertX = true, invertY = false,
                    sensitivity = 1.5f, sensitivityX = 1.4f, sensitivityY = 0.85f,
                ),
                AxisSource.R2 to AxisSettings(0.05f, CurveType.CUBIC),
            ),
            bindings = listOf(
                TouchBinding("b1", BindingSource.Key(GamepadCodes.BUTTON_A), TouchTarget(TargetType.TAP, 0.8f, 0.7f)),
                TouchBinding("b2", BindingSource.Key(GamepadCodes.BUTTON_B), TouchTarget(TargetType.HOLD, 0.1f, 0.2f, holdMs = 900)),
                TouchBinding("b3", BindingSource.Key(GamepadCodes.BUTTON_Y),
                    TouchTarget(TargetType.SWIPE, 0.5f, 0.8f, x2 = 0.5f, y2 = 0.2f, durationMs = 300)),
                TouchBinding("b4", BindingSource.Axis(AxisSource.LEFT_STICK),
                    TouchTarget(TargetType.VIRTUAL_STICK, 0.15f, 0.75f, radius = 0.1f)),
                TouchBinding("b5", BindingSource.Axis(AxisSource.RIGHT_STICK),
                    TouchTarget(TargetType.CAMERA_DRAG, 0.7f, 0.5f, radius = 0.2f, speed = 1.2f, recenter = false)),
                TouchBinding("b6", BindingSource.Axis(AxisSource.L2), TouchTarget(TargetType.TOGGLE, 0.3f, 0.3f)),
            ),
            overlay = OverlayLayout(
                visible = false,
                elements = listOf(
                    OverlayElement("o1", OverlayKind.BUTTON, 0.9f, 0.8f, 1.2f, 0.5f, "Pulo \"ç\"", OverlayEmit.Key(GamepadCodes.BUTTON_A)),
                    OverlayElement("o2", OverlayKind.STICK, 0.1f, 0.8f, 1f, 0.4f, "", OverlayEmit.Binding("b4")),
                    OverlayElement("o3", OverlayKind.STICK, 0.3f, 0.8f, 0.8f, 1f, "↕", OverlayEmit.Dpad),
                ),
            ),
        )
        return ControlProfile(setup, listOf(Preset("Corrida", setup.copy(mode = ControlMode.TOUCH_MAPPING))))
    }

    @Test
    fun roundTripKeepsEverything() {
        val p = sample()
        val text = ProfileJson.encode(p)
        // O texto é JSON válido para o leitor estrito.
        assertTrue(MiniJson.parse(text) is Map<*, *>)
        val back = ProfileJson.decode(text)
        assertEquals(p, back)
        assertEquals(text, ProfileJson.encode(back))
    }

    @Test
    fun unknownFieldsAreIgnoredAndBadItemsSkipped() {
        val text = """
            {"version": 7, "future": {"x": 1}, "mode": "WHATEVER",
             "remap": [{"from": 96, "to": 97}, {"from": "x"}, 5, {"from": -1, "to": 3}],
             "axes": {"LEFT_STICK": {"deadzone": 9, "sensitivity": "fast"}, "NOPE": {}},
             "bindings": [
               {"id": "ok", "source": {"key": 96}, "target": {"type": "TAP", "x": 1.5, "y": -2}},
               {"id": "nosrc", "target": {"type": "TAP", "x": 0.1, "y": 0.1}},
               {"id": "badtype", "source": {"key": 97}, "target": {"type": "LASER", "x": 0.1, "y": 0.1}},
               {"id": "ok", "source": {"key": 98}, "target": {"type": "TAP", "x": 0.1, "y": 0.1}}
             ],
             "overlay": {"elements": [
               {"id": "e", "kind": "BUTTON", "x": 0.5, "y": 0.5, "opacity": 7, "emit": {"key": 96}},
               {"id": "noemit", "kind": "BUTTON", "x": 0.5, "y": 0.5}
             ]},
             "presets": [{"name": ""}, {"name": "P", "setup": {"mode": "BOTH"}}]}
        """.trimIndent()
        val p = ProfileJson.decode(text)
        assertEquals(ControlMode.PASSTHROUGH, p.setup.mode)
        assertEquals(mapOf(96 to 97), p.setup.remap)
        assertEquals(0.5f, p.setup.axis(AxisSource.LEFT_STICK).deadzone, 0f)
        assertEquals(1f, p.setup.axis(AxisSource.LEFT_STICK).sensitivity, 0f)
        assertEquals(listOf("ok"), p.setup.bindings.map { it.id })
        val t = p.setup.bindings.single().target
        assertEquals(1f, t.x, 0f)
        assertEquals(0f, t.y, 0f)
        val e = p.setup.overlay.elements.single()
        assertEquals(1f, e.opacity, 0f)
        assertTrue(p.setup.overlay.visible)
        assertEquals(listOf("P"), p.presets.map { it.name })
        assertEquals(ControlMode.BOTH, p.presets.single().setup.mode)
    }

    @Test
    fun corruptOrMissingFileFallsBackToDefaults() {
        val dir = scratchDir("corrupt")
        val file = File(dir, "com.example.game.json")
        assertEquals(ControlProfile(), ProfileJson.load(file))
        file.writeText("{\"mode\": \"BOTH\", \"remap\": [")
        assertEquals(ControlProfile(), ProfileJson.load(file))
        file.writeBytes(byteArrayOf(0, -1, 3, 4))
        assertEquals(ControlProfile(), ProfileJson.load(file))
        file.writeText("[1,2,3]")
        assertEquals(ControlProfile(), ProfileJson.load(file))
    }

    @Test
    fun saveIsAtomicAndOverwrites() {
        val dir = scratchDir("atomic")
        val file = File(File(dir, "controls"), "com.example.game.json")
        val p = sample()
        ProfileJson.save(file, p)
        assertEquals(p, ProfileJson.load(file))
        val p2 = p.copy(setup = p.setup.copy(mode = ControlMode.PASSTHROUGH))
        ProfileJson.save(file, p2)
        assertEquals(p2, ProfileJson.load(file))
        // Nenhum temporário sobra ao lado do arquivo.
        assertEquals(listOf(file.name), file.parentFile!!.list()!!.toList())
    }

    @Test
    fun presetsSaveLoadDeleteReset() {
        var p = sample()
        p = p.savePreset("  Meu preset  ")
        assertTrue(p.presets.any { it.name == "Meu preset" })
        val saved = p.setup
        p = p.resetSetup()
        assertEquals(ControlSetup(), p.setup)
        p = p.loadPreset("Meu preset")
        assertEquals(saved, p.setup)
        // Mesmo nome substitui; nome vazio é ignorado.
        val count = p.presets.size
        p = p.savePreset("Meu preset").savePreset("   ")
        assertEquals(count, p.presets.size)
        p = p.deletePreset("Meu preset")
        assertFalse(p.presets.any { it.name == "Meu preset" })
    }

    private fun scratchDir(name: String): File {
        // Temporários do teste ficam no build do módulo, nunca em /tmp.
        val dir = File("build/tmp/input-tests/$name")
        dir.deleteRecursively()
        dir.mkdirs()
        return dir
    }

    @Test
    fun legacyJsonWithoutXySensitivityOrRecenterDecodesWithDefaults() {
        val legacyJson = """
            {
              "version": 1,
              "mode": "TOUCH_MAPPING",
              "axes": {
                "RIGHT_STICK": {
                  "deadzone": 0.15,
                  "curve": "QUADRATIC",
                  "exponent": 1.5,
                  "invertX": false,
                  "invertY": true,
                  "sensitivity": 1.4
                }
              },
              "bindings": [
                {
                  "id": "cam",
                  "source": { "axis": "RIGHT_STICK" },
                  "target": { "type": "CAMERA_DRAG", "x": 0.7, "y": 0.5, "radius": 0.2, "speed": 1.1 }
                }
              ]
            }
        """.trimIndent()
        val decoded = ProfileJson.decode(legacyJson)
        val right = decoded.setup.axis(AxisSource.RIGHT_STICK)
        assertEquals(0.15f, right.deadzone, 0.001f)
        assertEquals(1.4f, right.sensitivity, 0.001f)
        assertEquals(1f, right.sensitivityX, 0.001f)
        assertEquals(1f, right.sensitivityY, 0.001f)
        assertTrue(decoded.setup.binding("cam")!!.target.recenter)
    }
}
