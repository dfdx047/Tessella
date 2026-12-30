// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.GuestCheats
import dev.tessella.runtime.GuestCheats.Compare
import dev.tessella.runtime.GuestCheats.Width
import dev.tessella.runtime.R
import kotlinx.coroutines.delay

/** Estado do painel de cheats (thread principal; o trabalho pesado vai para GuestCheats.worker). */
@Stable
internal class CheatsState(val packageName: String) {
    var width by mutableStateOf(Width.INT)
    var valueText by mutableStateOf("")
    var count by mutableLongStateOf(-2L) // -2: nenhuma busca ainda
    var busy by mutableStateOf(false)
    var hits by mutableStateOf<List<GuestCheats.Hit>>(emptyList())
    var saved by mutableStateOf(GuestCheats.load(packageName))
    var frozen by mutableStateOf<Set<Long>>(emptySet())
    var message by mutableStateOf<String?>(null)

    val value: Long? get() = GuestCheats.encodeValue(width, valueText)

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun run(job: () -> Long) {
        if (busy) return
        busy = true
        message = null
        GuestCheats.worker.execute {
            val n = runCatching(job).getOrDefault(-1L)
            val list = if (n in 1..MAX_SHOWN) GuestCheats.hits(MAX_SHOWN) else emptyList()
            main.post {
                count = n
                hits = list
                busy = false
            }
        }
    }

    fun newSearch(unknown: Boolean) {
        val v = value
        if (!unknown && v == null) return
        run { GuestCheats.search(width, if (unknown) Compare.UNKNOWN else Compare.EQUAL, v ?: 0L) }
    }

    fun refine(compare: Compare) {
        val v = value
        if (compare == Compare.EQUAL && v == null) return
        run { GuestCheats.refine(compare, v ?: 0L) }
    }

    fun reset() {
        GuestCheats.worker.execute { GuestCheats.reset() }
        count = -2
        hits = emptyList()
    }

    /** Relê os valores da lista mostrada (o jogo continua rodando por baixo). */
    fun refreshValues() {
        if (busy || hits.isEmpty()) return
        GuestCheats.worker.execute {
            val list = GuestCheats.hits(MAX_SHOWN)
            main.post { if (!busy) hits = list }
        }
    }

    fun write(hit: GuestCheats.Hit) {
        val v = value ?: return
        val ok = GuestCheats.write(hit.address, width, v)
        message = if (ok) null else "!"
        refreshValues()
    }

    fun toggleFreeze(hit: GuestCheats.Hit) {
        val on = hit.address !in frozen
        val v = value ?: hit.value
        GuestCheats.freeze(hit.address, width, v, on)
        frozen = if (on) frozen + hit.address else frozen - hit.address
    }

    fun save(hit: GuestCheats.Hit) {
        val entry = GuestCheats.Saved(
            name = "${hit.place} (${width.name.lowercase()})",
            place = hit.place,
            width = width,
            value = value ?: hit.value,
            frozen = true,
        )
        saved = saved.filterNot { it.place == entry.place } + entry
        GuestCheats.store(packageName, saved)
    }

    fun toggleSaved(entry: GuestCheats.Saved) {
        val address = GuestCheats.resolve(entry.place)
        val updated = entry.copy(frozen = !entry.frozen)
        if (address != null) GuestCheats.freeze(address, entry.width, entry.value, updated.frozen)
        saved = saved.map { if (it.place == entry.place) updated else it }
        GuestCheats.store(packageName, saved)
    }

    fun deleteSaved(entry: GuestCheats.Saved) {
        GuestCheats.resolve(entry.place)?.let { GuestCheats.freeze(it, entry.width, entry.value, false) }
        saved = saved.filterNot { it.place == entry.place }
        GuestCheats.store(packageName, saved)
    }

    fun bump(delta: Double) {
        valueText = GuestCheats.bumpText(width, valueText, delta)
    }

    fun setWidthSafe(next: Width) {
        if (width != next) {
            width = next
            valueText = GuestCheats.sanitizeInput(next, valueText)
            reset()
        }
    }

    companion object {
        const val MAX_SHOWN = 40
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CheatsPanel(state: CheatsState, onClose: () -> Unit) {
    val c = LocalGlass.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    // Os valores na lista acompanham o jogo enquanto o painel está aberto.
    LaunchedEffect(state) {
        while (true) {
            delay(700)
            state.refreshValues()
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth(0.92f)
                .glassPanel()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.cheats_title), color = c.text, fontSize = 20.sp, modifier = Modifier.weight(1f))
                GlassButton(stringResource(R.string.cheats_close), onClose, compact = true)
            }
            HintText(stringResource(R.string.cheats_hint))

            SectionTitle(stringResource(R.string.cheats_value))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Width.entries.forEachIndexed { i, w ->
                    GlassChip(
                        text = when (w) {
                            Width.BYTE -> "1 byte"
                            Width.SHORT -> "2 bytes"
                            Width.INT -> "4 bytes"
                            Width.FLOAT -> "float"
                        },
                        selected = state.width == w,
                        onClick = { state.setWidthSafe(w) },
                        focusRequester = if (i == 0) first else null,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassTextField(
                    state.valueText,
                    { t -> state.valueText = GuestCheats.sanitizeInput(state.width, t) },
                    stringResource(R.string.cheats_value_hint),
                    Modifier.width(160.dp),
                    maxLength = 16,
                )
                val deltas = if (state.width == Width.FLOAT) {
                    listOf(-10.0 to "-10", -1.0 to "-1", -0.5 to "-0.5", 0.5 to "+0.5", 1.0 to "+1", 10.0 to "+10")
                } else {
                    listOf(-100.0 to "-100", -10.0 to "-10", -1.0 to "-1", 1.0 to "+1", 10.0 to "+10", 100.0 to "+100")
                }
                for ((d, label) in deltas) {
                    GlassButton(label, { state.bump(d) }, compact = true)
                }
            }

            SectionTitle(stringResource(R.string.cheats_search))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassButton(stringResource(R.string.cheats_new_exact), { state.newSearch(false) }, primary = true, enabled = !state.busy && state.value != null, compact = true)
                GlassButton(stringResource(R.string.cheats_new_unknown), { state.newSearch(true) }, enabled = !state.busy, compact = true)
                val refining = !state.busy && state.count > 0
                GlassButton(stringResource(R.string.cheats_equal), { state.refine(Compare.EQUAL) }, enabled = refining && state.value != null, compact = true)
                GlassButton(stringResource(R.string.cheats_changed), { state.refine(Compare.CHANGED) }, enabled = refining, compact = true)
                GlassButton(stringResource(R.string.cheats_unchanged), { state.refine(Compare.UNCHANGED) }, enabled = refining, compact = true)
                GlassButton(stringResource(R.string.cheats_increased), { state.refine(Compare.INCREASED) }, enabled = refining, compact = true)
                GlassButton(stringResource(R.string.cheats_decreased), { state.refine(Compare.DECREASED) }, enabled = refining, compact = true)
            }
            HintText(
                when {
                    state.busy -> stringResource(R.string.cheats_busy)
                    state.count == -2L -> stringResource(R.string.cheats_none_yet)
                    state.count < 0 -> stringResource(R.string.cheats_unavailable)
                    state.count > CheatsState.MAX_SHOWN -> stringResource(R.string.cheats_count_many, state.count)
                    else -> stringResource(R.string.cheats_count, state.count)
                },
            )
            for (hit in state.hits) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hit.place, color = c.textDim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    Text(GuestCheats.formatValue(state.width, hit.value), color = c.text, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(4.dp))
                    GlassButton(stringResource(R.string.cheats_write), { state.write(hit) }, enabled = state.value != null, compact = true)
                    GlassButton(
                        stringResource(if (hit.address in state.frozen) R.string.cheats_unfreeze else R.string.cheats_freeze),
                        { state.toggleFreeze(hit) },
                        primary = hit.address in state.frozen,
                        compact = true,
                    )
                    GlassButton(stringResource(R.string.cheats_save), { state.save(hit) }, compact = true)
                }
            }

            if (state.saved.isNotEmpty()) {
                SectionTitle(stringResource(R.string.cheats_saved))
                for (entry in state.saved) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(entry.name, color = c.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("= ${GuestCheats.formatValue(entry.width, entry.value)}", color = c.textDim, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        GlassToggle(stringResource(R.string.cheats_freeze), entry.frozen, { state.toggleSaved(entry) })
                        GlassButton(stringResource(R.string.cheats_delete), { state.deleteSaved(entry) }, danger = true, compact = true)
                    }
                }
            }
        }
    }
}
