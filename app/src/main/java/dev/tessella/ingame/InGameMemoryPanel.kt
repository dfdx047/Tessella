// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ingame

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tessella.runtime.GuestCheats
import dev.tessella.runtime.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Compact in-game Memory Scanner & Editor panel opened from [InGameDrawer]
 * without leaving the running guest activity.
 */
@Composable
fun InGameMemoryPanel(
    visible: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var width by remember { mutableStateOf(GuestCheats.Width.INT) }
    var valueText by remember { mutableStateOf("") }
    var editText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var hasScan by remember { mutableStateOf(false) }
    var hitCount by remember { mutableStateOf(0L) }
    var hits by remember { mutableStateOf<List<GuestCheats.Hit>>(emptyList()) }
    var frozen by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    var statusText by remember { mutableStateOf<String?>(null) }

    val scrimColor = remember { Color.Black.copy(alpha = 0.58f.coerceIn(0f, 1f)) }
    val panelBg = remember { Color(0xFF12161F).copy(alpha = 0.96f.coerceIn(0f, 1f)) }
    val cardBg = remember { Color.White.copy(alpha = 0.06f.coerceIn(0f, 1f)) }
    val borderColor = remember { Color.White.copy(alpha = 0.16f.coerceIn(0f, 1f)) }
    val mutedText = remember { Color(0xFFB5BECC) }
    val accentBg = remember(accentColor) { accentColor.copy(alpha = 0.24f.coerceIn(0f, 1f)) }
    val accentBorder = remember(accentColor) { accentColor.copy(alpha = 0.65f.coerceIn(0f, 1f)) }

    val invalidValueMsg = stringResource(R.string.cheats_invalid_value)
    val unavailableMsg = stringResource(R.string.cheats_unavailable)
    val writeOkMsg = stringResource(R.string.cheats_write_ok)
    val writeFailedMsg = stringResource(R.string.cheats_write_failed)

    fun parseInput(text: String): Long? = GuestCheats.encodeValue(width, text)

    fun runScan(isNew: Boolean, compare: GuestCheats.Compare) {
        if (busy) return
        val needsValue = compare == GuestCheats.Compare.EQUAL
        val parsed = if (needsValue) parseInput(valueText) else 0L
        if (needsValue && parsed == null) {
            statusText = invalidValueMsg
            return
        }
        busy = true
        statusText = null
        scope.launch {
            val (count, list) = withContext(Dispatchers.IO) {
                val n = if (isNew) {
                    GuestCheats.search(width, compare, parsed ?: 0L)
                } else {
                    GuestCheats.refine(compare, parsed ?: 0L)
                }
                val fetched = if (n in 1..2000) GuestCheats.hits(64) else emptyList()
                n to fetched
            }
            busy = false
            if (count < 0L) {
                hasScan = false
                hitCount = 0L
                hits = emptyList()
                statusText = unavailableMsg
            } else {
                hasScan = true
                hitCount = count
                hits = list
            }
        }
    }

    fun refreshHits() {
        if (busy || hits.isEmpty()) return
        busy = true
        scope.launch {
            val addrs = hits.map { it.address }
            val updated = withContext(Dispatchers.IO) {
                GuestCheats.readAddresses(addrs, width)
            }
            busy = false
            hits = updated
        }
    }

    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .widthIn(min = 310.dp, max = 420.dp)
                    .fillMaxWidth(0.86f)
                    .background(panelBg)
                    .border(1.dp, borderColor)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.ingame_memory_cheats),
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (frozen.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.cheats_frozen_count, frozen.size),
                                color = accentColor,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    CompactChip(
                        label = stringResource(R.string.cheats_close),
                        selected = false,
                        accentBg = accentBg,
                        accentBorder = accentBorder,
                        cardBg = cardBg,
                        borderColor = borderColor,
                        onClick = onDismiss,
                    )
                }

                // Type selector: Int32, Float, Int16
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val types = listOf(
                        GuestCheats.Width.INT to "Int32",
                        GuestCheats.Width.FLOAT to "Float",
                        GuestCheats.Width.SHORT to "Int16",
                    )
                    for ((w, label) in types) {
                        CompactChip(
                            label = label,
                            selected = width == w,
                            accentBg = accentBg,
                            accentBorder = accentBorder,
                            cardBg = cardBg,
                            borderColor = borderColor,
                            onClick = {
                                if (!busy) width = w
                            },
                        )
                    }
                    if (frozen.isNotEmpty()) {
                        CompactChip(
                            label = stringResource(R.string.cheats_unfreeze_all),
                            selected = false,
                            accentBg = accentBg,
                            accentBorder = accentBorder,
                            cardBg = cardBg,
                            borderColor = borderColor,
                            onClick = {
                                scope.launch(Dispatchers.IO) { GuestCheats.unfreezeAll() }
                                frozen = emptyMap()
                            },
                        )
                    }
                }

                // Value input + New Scan / Reset
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(cardBg)
                            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        if (valueText.isEmpty()) {
                            Text(
                                text = stringResource(R.string.cheats_value_hint),
                                color = mutedText,
                                fontSize = 13.sp,
                            )
                        }
                        BasicTextField(
                            value = valueText,
                            onValueChange = { valueText = GuestCheats.sanitizeInput(width, it) },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = Color.White,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                            ),
                            cursorBrush = SolidColor(accentColor),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (width == GuestCheats.Width.FLOAT) KeyboardType.Decimal else KeyboardType.Number,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    CompactChip(
                        label = stringResource(R.string.cheats_search),
                        selected = true,
                        accentBg = accentBg,
                        accentBorder = accentBorder,
                        cardBg = cardBg,
                        borderColor = borderColor,
                        onClick = { runScan(isNew = true, compare = GuestCheats.Compare.EQUAL) },
                    )
                    CompactChip(
                        label = stringResource(R.string.cheats_reset),
                        selected = false,
                        accentBg = accentBg,
                        accentBorder = accentBorder,
                        cardBg = cardBg,
                        borderColor = borderColor,
                        onClick = {
                            if (!busy) {
                                scope.launch(Dispatchers.IO) { GuestCheats.reset() }
                                hasScan = false
                                hitCount = 0L
                                hits = emptyList()
                                statusText = null
                            }
                        },
                    )
                }

                // Refine actions
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val refines = listOf(
                        GuestCheats.Compare.EQUAL to stringResource(R.string.cheats_equal),
                        GuestCheats.Compare.CHANGED to stringResource(R.string.cheats_changed),
                        GuestCheats.Compare.UNCHANGED to stringResource(R.string.cheats_unchanged),
                        GuestCheats.Compare.INCREASED to stringResource(R.string.cheats_increased),
                        GuestCheats.Compare.DECREASED to stringResource(R.string.cheats_decreased),
                    )
                    for ((cmp, label) in refines) {
                        CompactChip(
                            label = label,
                            selected = false,
                            accentBg = accentBg,
                            accentBorder = accentBorder,
                            cardBg = cardBg,
                            borderColor = borderColor,
                            onClick = {
                                if (hasScan) {
                                    runScan(isNew = false, compare = cmp)
                                } else if (cmp == GuestCheats.Compare.EQUAL) {
                                    runScan(isNew = true, compare = cmp)
                                }
                            },
                        )
                    }
                    if (hits.isNotEmpty()) {
                        CompactChip(
                            label = stringResource(R.string.cheats_refresh),
                            selected = false,
                            accentBg = accentBg,
                            accentBorder = accentBorder,
                            cardBg = cardBg,
                            borderColor = borderColor,
                            onClick = { refreshHits() },
                        )
                    }
                }

                // Status / summary line
                val summary = when {
                    busy -> stringResource(R.string.cheats_busy)
                    statusText != null -> statusText!!
                    !hasScan -> stringResource(R.string.cheats_none_yet)
                    hitCount > 2000L -> stringResource(R.string.cheats_count_many, hitCount)
                    else -> stringResource(R.string.cheats_count, hitCount)
                }
                Text(
                    text = summary,
                    color = accentColor.copy(alpha = 0.92f.coerceIn(0f, 1f)),
                    fontSize = 12.sp,
                )

                // Edit value input (applied when tapping Write / Freeze on any result row)
                if (hits.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.cheats_value),
                            color = mutedText,
                            fontSize = 12.sp,
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(cardBg)
                                .border(1.dp, borderColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            if (editText.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.cheats_write),
                                    color = mutedText,
                                    fontSize = 12.sp,
                                )
                            }
                            BasicTextField(
                                value = editText,
                                onValueChange = { editText = GuestCheats.sanitizeInput(width, it) },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                ),
                                cursorBrush = SolidColor(accentColor),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = if (width == GuestCheats.Width.FLOAT) KeyboardType.Decimal else KeyboardType.Number,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                // Bounded candidate list (max 64 hits to keep memory overhead minimal)
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(hits, key = { it.address }) { hit ->
                        val isFrozen = frozen.containsKey(hit.address)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(cardBg)
                                .border(1.dp, if (isFrozen) accentBorder else borderColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = hit.place,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = GuestCheats.formatValue(width, hit.value),
                                    color = mutedText,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                CompactChip(
                                    label = stringResource(R.string.cheats_write),
                                    selected = false,
                                    accentBg = accentBg,
                                    accentBorder = accentBorder,
                                    cardBg = cardBg,
                                    borderColor = borderColor,
                                    onClick = {
                                        val targetVal = parseInput(editText) ?: parseInput(valueText)
                                        if (targetVal == null) {
                                            statusText = invalidValueMsg
                                            return@CompactChip
                                        }
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                GuestCheats.write(hit.address, width, targetVal)
                                            }
                                            statusText = if (ok) writeOkMsg else writeFailedMsg
                                            if (ok) {
                                                hits = hits.map {
                                                    if (it.address == hit.address) it.copy(value = targetVal) else it
                                                }
                                            }
                                        }
                                    },
                                )
                                CompactChip(
                                    label = stringResource(if (isFrozen) R.string.cheats_unfreeze else R.string.cheats_freeze),
                                    selected = isFrozen,
                                    accentBg = accentBg,
                                    accentBorder = accentBorder,
                                    cardBg = cardBg,
                                    borderColor = borderColor,
                                    onClick = {
                                        val nextOn = !isFrozen
                                        val targetVal = parseInput(editText) ?: hit.value
                                        scope.launch(Dispatchers.IO) {
                                            GuestCheats.freeze(hit.address, width, targetVal, nextOn)
                                        }
                                        frozen = if (nextOn) {
                                            frozen + (hit.address to targetVal)
                                        } else {
                                            frozen - hit.address
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun CompactChip(
    label: String,
    selected: Boolean,
    accentBg: Color,
    accentBorder: Color,
    cardBg: Color,
    borderColor: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accentBg else cardBg)
            .border(1.dp, if (selected) accentBorder else borderColor, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
