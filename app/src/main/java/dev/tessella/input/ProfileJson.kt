// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import dev.tessella.mods.MiniJson
import java.io.File
import java.io.FileOutputStream

/*
 * JSON do perfil de controles. Escrita própria (pequena) e leitura com o
 * MiniJson do projeto: org.json é stub nos testes JVM.
 *
 * Esquema (version 1):
 * {
 *   "version": 1,
 *   "mode": "PASSTHROUGH" | "TOUCH_MAPPING" | "BOTH",
 *   "remap": [ { "from": 96, "to": 99 } ],
 *   "axes": { "LEFT_STICK": { "deadzone": 0.12, "curve": "LINEAR"|"QUADRATIC"|"CUBIC"|"CUSTOM",
 *             "exponent": 1.5, "invertX": false, "invertY": false, "sensitivity": 1.0 } },
 *   "bindings": [ { "id": "b1", "source": { "key": 96 } | { "axis": "RIGHT_STICK" },
 *                   "target": { "type": "TAP"|"HOLD"|"SWIPE"|"VIRTUAL_STICK"|"CAMERA_DRAG"|"TOGGLE",
 *                               "x": 0.8, "y": 0.7, "x2":…, "y2":…, "durationMs":…,
 *                               "radius":…, "speed":…, "holdMs":… } } ],
 *   "overlay": { "visible": true, "elements": [ { "id": "o1", "kind": "BUTTON"|"STICK",
 *                "x": 0.9, "y": 0.8, "scale": 1.0, "opacity": 0.6, "label": "A",
 *                "emit": { "key": 96 } | { "binding": "b1" } | { "dpad": true } } ] },
 *   "presets": [ { "name": "Corrida", "setup": { mode, remap, axes, bindings, overlay } } ]
 * }
 *
 * Leitura tolerante: campo desconhecido é ignorado, item inválido é pulado e
 * arquivo ilegível vira o perfil padrão.
 */
object ProfileJson {

    fun encode(profile: ControlProfile): String {
        val w = Json()
        w.obj {
            field("version", ControlProfile.VERSION)
            writeSetupFields(w, profile.setup)
            key("presets")
            w.arr {
                for (preset in profile.presets) {
                    w.obj {
                        field("name", preset.name)
                        key("setup")
                        w.obj { writeSetupFields(w, preset.setup) }
                    }
                }
            }
        }
        return w.toString()
    }

    /** Lê um perfil; lança [MiniJson.ParseException] se o texto não for JSON. */
    fun decode(text: String): ControlProfile {
        val root = MiniJson.parse(text) as? Map<*, *> ?: throw MiniJson.ParseException("raiz não é objeto")
        val presets = (root["presets"] as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val name = (m["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val setup = m["setup"] as? Map<*, *> ?: return@mapNotNull null
            Preset(name.take(PRESET_NAME_MAX), readSetup(setup))
        }.distinctBy { it.name }
        return ControlProfile(readSetup(root), presets)
    }

    /** Perfil do arquivo; padrão se faltar ou estiver corrompido. */
    fun load(file: File): ControlProfile = try {
        if (file.isFile) decode(file.readText()) else ControlProfile()
    } catch (_: Exception) {
        ControlProfile()
    }

    /**
     * Grava de forma atômica: escreve num irmão temporário, faz fsync e
     * renomeia por cima. Um corte de energia deixa o arquivo velho ou o novo.
     */
    fun save(file: File, profile: ControlProfile) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(encode(profile).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            // Alguns sistemas de arquivos (FUSE do /sdcard) recusam renomear
            // por cima de um arquivo existente.
            file.delete()
            if (!tmp.renameTo(file)) {
                tmp.delete()
                throw java.io.IOException("não foi possível gravar ${file.path}")
            }
        }
    }

    const val PRESET_NAME_MAX = 40

    private fun writeSetupFields(w: Json, s: ControlSetup) = with(w) {
        field("mode", s.mode.name)
        key("remap")
        arr {
            for ((from, to) in s.remap.entries.sortedBy { it.key }) {
                obj { field("from", from); field("to", to) }
            }
        }
        key("axes")
        obj {
            for ((src, a) in s.axes.entries.sortedBy { it.key.ordinal }) {
                key(src.name)
                obj {
                    field("deadzone", a.deadzone)
                    field("curve", a.curve.name)
                    field("exponent", a.exponent)
                    field("invertX", a.invertX)
                    field("invertY", a.invertY)
                    field("sensitivity", a.sensitivity)
                    field("sensitivityX", a.sensitivityX)
                    field("sensitivityY", a.sensitivityY)
                }
            }
        }
        key("bindings")
        arr {
            for (b in s.bindings) {
                obj {
                    field("id", b.id)
                    key("source")
                    obj {
                        when (val src = b.source) {
                            is BindingSource.Key -> field("key", src.keyCode)
                            is BindingSource.Axis -> field("axis", src.axis.name)
                        }
                    }
                    key("target")
                    writeTarget(this, b.target)
                }
            }
        }
        key("overlay")
        obj {
            field("visible", s.overlay.visible)
            key("elements")
            arr {
                for (e in s.overlay.elements) {
                    obj {
                        field("id", e.id)
                        field("kind", e.kind.name)
                        field("x", e.x)
                        field("y", e.y)
                        field("scale", e.scale)
                        field("opacity", e.opacity.coerceIn(0f, 1f))
                        field("label", e.label)
                        key("emit")
                        obj {
                            when (val emit = e.emit) {
                                is OverlayEmit.Key -> field("key", emit.keyCode)
                                is OverlayEmit.Binding -> field("binding", emit.bindingId)
                                OverlayEmit.Dpad -> field("dpad", true)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun writeTarget(w: Json, t: TouchTarget) = with(w) {
        obj {
            field("type", t.type.name)
            field("x", t.x)
            field("y", t.y)
            when (t.type) {
                TargetType.SWIPE -> {
                    field("x2", t.x2); field("y2", t.y2); field("durationMs", t.durationMs)
                }
                TargetType.VIRTUAL_STICK -> field("radius", t.radius)
                TargetType.CAMERA_DRAG -> {
                    field("radius", t.radius); field("speed", t.speed); field("recenter", t.recenter)
                }
                TargetType.HOLD -> field("holdMs", t.holdMs)
                TargetType.TAP, TargetType.TOGGLE -> Unit
            }
        }
    }

    private fun readSetup(m: Map<*, *>): ControlSetup {
        val mode = enumOr(m["mode"], ControlMode.PASSTHROUGH)
        val remap = LinkedHashMap<Int, Int>()
        for (item in (m["remap"] as? List<*>).orEmpty()) {
            val e = item as? Map<*, *> ?: continue
            val from = int(e["from"]) ?: continue
            val to = int(e["to"]) ?: continue
            if (from > 0 && to > 0) remap[from] = to
        }
        val axes = LinkedHashMap<AxisSource, AxisSettings>()
        (m["axes"] as? Map<*, *>)?.forEach { (k, v) ->
            val src = AxisSource.entries.firstOrNull { it.name == k } ?: return@forEach
            val a = v as? Map<*, *> ?: return@forEach
            val d = AxisSettings()
            axes[src] = AxisSettings(
                deadzone = float(a["deadzone"]) ?: d.deadzone,
                curve = enumOr(a["curve"], d.curve),
                exponent = float(a["exponent"]) ?: d.exponent,
                invertX = a["invertX"] as? Boolean ?: false,
                invertY = a["invertY"] as? Boolean ?: false,
                sensitivity = float(a["sensitivity"]) ?: d.sensitivity,
                sensitivityX = float(a["sensitivityX"]) ?: d.sensitivityX,
                sensitivityY = float(a["sensitivityY"]) ?: d.sensitivityY,
            ).sanitized()
        }
        val bindings = (m["bindings"] as? List<*>).orEmpty().mapNotNull { readBinding(it as? Map<*, *>) }
        val overlayMap = m["overlay"] as? Map<*, *>
        val elements = (overlayMap?.get("elements") as? List<*>).orEmpty().mapNotNull { readElement(it as? Map<*, *>) }
        val overlay = OverlayLayout(visible = overlayMap?.get("visible") as? Boolean ?: true, elements = elements)
        return ControlSetup(mode, remap, axes, bindings, overlay).sanitized()
    }

    private fun readBinding(m: Map<*, *>?): TouchBinding? {
        m ?: return null
        val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val source = readSource(m["source"] as? Map<*, *>) ?: return null
        val target = readTarget(m["target"] as? Map<*, *>) ?: return null
        return TouchBinding(id, source, target)
    }

    private fun readSource(m: Map<*, *>?): BindingSource? {
        m ?: return null
        int(m["key"])?.let { return if (it > 0) BindingSource.Key(it) else null }
        val axis = AxisSource.entries.firstOrNull { it.name == m["axis"] } ?: return null
        return BindingSource.Axis(axis)
    }

    private fun readTarget(m: Map<*, *>?): TouchTarget? {
        m ?: return null
        val type = TargetType.entries.firstOrNull { it.name == m["type"] } ?: return null
        val x = float(m["x"]) ?: return null
        val y = float(m["y"]) ?: return null
        val d = TouchTarget(type, x, y)
        return TouchTarget(
            type = type, x = x, y = y,
            x2 = float(m["x2"]) ?: x,
            y2 = float(m["y2"]) ?: y,
            durationMs = int(m["durationMs"]) ?: d.durationMs,
            radius = float(m["radius"]) ?: d.radius,
            speed = float(m["speed"]) ?: d.speed,
            holdMs = int(m["holdMs"]) ?: d.holdMs,
            recenter = m["recenter"] as? Boolean ?: d.recenter,
        ).sanitized()
    }

    private fun readElement(m: Map<*, *>?): OverlayElement? {
        m ?: return null
        val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val kind = OverlayKind.entries.firstOrNull { it.name == m["kind"] } ?: return null
        val emitMap = m["emit"] as? Map<*, *> ?: return null
        val emit: OverlayEmit = when {
            int(emitMap["key"]) != null -> OverlayEmit.Key(int(emitMap["key"])!!)
            emitMap["binding"] is String -> OverlayEmit.Binding(emitMap["binding"] as String)
            emitMap["dpad"] == true -> OverlayEmit.Dpad
            else -> return null
        }
        return OverlayElement(
            id = id, kind = kind,
            x = float(m["x"]) ?: return null,
            y = float(m["y"]) ?: return null,
            scale = float(m["scale"]) ?: 1f,
            opacity = (float(m["opacity"]) ?: 0.6f).coerceIn(0f, 1f),
            label = m["label"] as? String ?: "",
            emit = emit,
        ).sanitized()
    }

    private fun int(v: Any?): Int? = when (v) {
        is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) v.toInt() else null
        is Double -> if (v.isFinite()) v.toInt() else null
        else -> null
    }

    private fun float(v: Any?): Float? = (v as? Number)?.toFloat()?.takeIf { it.isFinite() }

    private inline fun <reified E : Enum<E>> enumOr(v: Any?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == v } ?: fallback

    /** Escritor mínimo com vírgulas automáticas. */
    private class Json {
        private val sb = StringBuilder()
        private var needComma = false

        private fun sep() {
            if (needComma) sb.append(',')
            needComma = true
        }

        fun key(name: String) {
            sep()
            sb.append(MiniJson.quote(name)).append(':')
            needComma = false
        }

        fun obj(body: Json.() -> Unit) {
            sep(); sb.append('{'); needComma = false
            body()
            sb.append('}'); needComma = true
        }

        fun arr(body: Json.() -> Unit) {
            sep(); sb.append('['); needComma = false
            body()
            sb.append(']'); needComma = true
        }

        fun field(name: String, value: String) { key(name); sep(); sb.append(MiniJson.quote(value)) }
        fun field(name: String, value: Int) { key(name); sep(); sb.append(value) }
        fun field(name: String, value: Boolean) { key(name); sep(); sb.append(value) }
        fun field(name: String, value: Float) {
            key(name); sep(); sb.append(if (value.isFinite()) value.toString() else "0")
        }

        override fun toString() = sb.toString()
    }
}
