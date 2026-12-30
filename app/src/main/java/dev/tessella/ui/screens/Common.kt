// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.tessella.runtime.R
import dev.tessella.runtime.rememberApkIcon
import dev.tessella.engine.ExecutionMode
import dev.tessella.ui.components.SectionHeader
import dev.tessella.ui.components.tessellaFocusRing
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.tessellaClickable
import dev.tessella.ui.theme.LocalTessella
import java.util.Locale

/** Altura da janela em dp (limita listas dentro de diálogos). */
@Composable
fun windowHeight(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }

/** Pede foco sem derrubar a tela se o alvo ainda não estiver na composição. */
fun FocusRequester.tryRequestFocus(): Boolean {
    // Lança se o alvo ainda não foi composto; em versões novas do Compose
    // também devolve false quando o foco não pôde ser dado.
    val result: Any? = runCatching { requestFocus() }.getOrElse { return false }
    return result != false
}

/**
 * Foco inicial de uma tela. Itens clicáveis do Compose não aceitam foco em
 * modo toque, então uma tela aberta por toque fica sem foco e o primeiro
 * botão do controle não teria onde cair. O pedido é repetido por alguns
 * quadros (o alvo pode ainda não estar composto) e refeito quando a entrada
 * passa a ser controle/teclado, uma vez por [keys].
 */
@Composable
fun InitialFocus(requester: FocusRequester, vararg keys: Any?) {
    val inputMode = LocalInputModeManager.current.inputMode
    var settled by remember(*keys) { mutableStateOf(false) }
    LaunchedEffect(*keys, inputMode) {
        if (settled) return@LaunchedEffect
        repeat(30) {
            withFrameNanos { }
            if (requester.tryRequestFocus()) {
                if (inputMode == InputMode.Keyboard) settled = true
                return@LaunchedEffect
            }
        }
    }
}

private fun Modifier.optionalFocus(requester: FocusRequester?): Modifier =
    if (requester != null) focusRequester(requester) else this

/**
 * L1/R1 do controle (e PageUp/PageDown do teclado) trocam de aba ou de
 * seção. Fica na raiz da tela, em pré-visualização, para funcionar seja qual
 * for o elemento focado.
 */
fun Modifier.onShoulderButtons(onPrevious: () -> Unit, onNext: () -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.ButtonL1, Key.PageUp -> -1
            Key.ButtonR1, Key.PageDown -> 1
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyUp) {
            if (direction < 0) onPrevious() else onNext()
        }
        true
    }

/** Botão redondo de vidro com um glifo; focável e ativável por toque, D-pad ou A. */
@Composable
fun GlassIconButton(
    glyph: Glyph,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
    size: Dp = 44.dp,
    focusRequester: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(160), label = "iconButton")
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.4f
            }
            .tessellaFocusRing(focused, CircleShape)
            .optionalFocus(focusRequester)
            .clip(CircleShape)
            .background(if (accent) tokens.accent else tokens.textPrimary.copy(alpha = if (focused) 0.16f else 0.08f))
            .border(1.dp, if (accent) tokens.accent else tokens.panelBorder, CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .tessellaClickable(source, enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, size = size * 0.46f, color = if (accent) tokens.onAccent else tokens.textPrimary)
    }
}

/** Botão com glifo e texto; [primary] preenche com o destaque. */
@Composable
fun GlyphButton(
    text: String,
    glyph: Glyph?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    large: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.03f else 1f, tween(160), label = "glyphButton")
    val shape = RoundedCornerShape(tokens.radii.medium)
    val error = MaterialTheme.colorScheme.error
    val fill = when {
        primary -> tokens.accent
        danger -> error.copy(alpha = if (focused) 0.22f else 0.12f)
        else -> tokens.textPrimary.copy(alpha = if (focused) 0.14f else 0.07f)
    }
    val content = when {
        primary -> tokens.onAccent
        danger -> error
        else -> tokens.textPrimary
    }
    Row(
        modifier
            .heightIn(min = if (large) 56.dp else 44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .tessellaFocusRing(focused, shape)
            .optionalFocus(focusRequester)
            .clip(shape)
            .background(fill)
            .border(1.dp, if (primary) tokens.accent else if (danger) error.copy(alpha = 0.5f) else tokens.panelBorder, shape)
            .tessellaClickable(source, enabled, onClick = onClick)
            .padding(horizontal = tokens.spacing.l, vertical = tokens.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.s, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) GlyphIcon(glyph, size = if (large) 22.dp else 18.dp, color = content)
        Text(
            text,
            style = if (large) tokens.type.titleSmall.copy(fontWeight = FontWeight.SemiBold) else tokens.type.label,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Barra superior das telas internas: voltar, título, subtítulo e ações. */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    backFocus: FocusRequester? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val tokens = LocalTessella.current
    Row(
        modifier.fillMaxWidth().padding(vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
    ) {
        if (onBack != null) {
            GlassIconButton(Glyph.Back, stringResource(R.string.ui_back), onBack, focusRequester = backFocus)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = tokens.type.headline, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = tokens.type.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

/** Painel de vidro com cabeçalho de seção. */
@Composable
fun SectionPanel(
    title: String,
    modifier: Modifier = Modifier,
    glyph: Glyph? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalTessella.current
    GlassPanel(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (glyph != null) {
                    GlyphIcon(glyph, size = 16.dp, color = tokens.accentText)
                    Spacer(Modifier.width(tokens.spacing.s))
                }
                SectionHeader(title, Modifier.weight(1f))
                trailing()
            }
            content()
        }
    }
}

/** Linha de opção exclusiva (rádio) com título e explicação de uma linha. */
@Composable
fun SelectRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    focusRequester: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.medium)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .tessellaFocusRing(focused, shape)
            .optionalFocus(focusRequester)
            .clip(shape)
            .background(
                when {
                    selected -> tokens.accent.copy(alpha = 0.14f)
                    focused -> tokens.textPrimary.copy(alpha = 0.08f)
                    else -> tokens.textPrimary.copy(alpha = 0.0f)
                },
            )
            .tessellaClickable(source, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioMark(selected)
        Spacer(Modifier.width(tokens.spacing.m))
        Column(Modifier.weight(1f)) {
            Text(title, style = tokens.type.titleSmall, color = tokens.textPrimary)
            if (description != null) {
                Text(description, style = tokens.type.bodySmall, color = tokens.textSecondary)
            }
        }
    }
}

@Composable
fun RadioMark(selected: Boolean, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    val amount by animateFloatAsState(if (selected) 1f else 0f, tween(160), label = "radio")
    Canvas(modifier.size(20.dp)) {
        val r = size.minDimension / 2f
        drawCircle(
            if (selected) tokens.accent else tokens.textSecondary,
            radius = r - 1.dp.toPx(),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()),
        )
        if (amount > 0.01f) drawCircle(tokens.accent, radius = (r - 5.dp.toPx()) * amount)
    }
}

/** Linha que abre algo: glifo, título, valor atual e uma seta. */
@Composable
fun NavRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    glyph: Glyph? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(tokens.radii.medium)
    val tint = if (danger) MaterialTheme.colorScheme.error else tokens.textPrimary
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .tessellaFocusRing(focused, shape)
            .optionalFocus(focusRequester)
            .clip(shape)
            .background(tokens.textPrimary.copy(alpha = if (focused) 0.08f else 0f))
            .tessellaClickable(source, enabled, onClick = onClick)
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(tokens.radii.small))
                    .background((if (danger) tint else tokens.accent).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(glyph, size = 18.dp, color = if (danger) tint else tokens.accentText)
            }
            Spacer(Modifier.width(tokens.spacing.m))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = tokens.type.titleSmall, color = tint)
            if (!summary.isNullOrEmpty()) {
                Text(summary, style = tokens.type.bodySmall, color = tokens.textSecondary)
            }
        }
        if (showChevron) {
            Spacer(Modifier.width(tokens.spacing.s))
            GlyphIcon(Glyph.Chevron, size = 16.dp, color = tokens.textSecondary)
        }
    }
}

/** Etiqueta pequena em pílula. */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    glyph: Glyph? = null,
    warning: Boolean = false,
) {
    val tokens = LocalTessella.current
    val error = MaterialTheme.colorScheme.error
    val background = when {
        warning -> error.copy(alpha = 0.16f)
        emphasized -> tokens.accent.copy(alpha = 0.18f)
        else -> tokens.textPrimary.copy(alpha = 0.08f)
    }
    val outline = when {
        warning -> error.copy(alpha = 0.6f)
        emphasized -> tokens.accent.copy(alpha = 0.55f)
        else -> tokens.textPrimary.copy(alpha = 0.10f)
    }
    val content = when {
        warning -> error
        emphasized -> tokens.accentText
        else -> tokens.textSecondary
    }
    Row(
        modifier
            .clip(RoundedCornerShape(tokens.radii.pill))
            .background(background)
            .border(1.dp, outline, RoundedCornerShape(tokens.radii.pill))
            .padding(horizontal = tokens.spacing.s + tokens.spacing.xxs, vertical = tokens.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
    ) {
        if (glyph != null) GlyphIcon(glyph, size = 12.dp, color = content)
        Text(
            text,
            style = tokens.type.overline.copy(letterSpacing = 0.08.em),
            color = content,
            maxLines = 1,
        )
    }
}

/** Nome curto de um modo, para selos. */
@Composable
fun modeShortLabel(mode: ExecutionMode): String = stringResource(
    when (mode) {
        ExecutionMode.DYNAMIC_JIT -> R.string.ui_mode_short_jit
        ExecutionMode.STATIC_RECOMP_FULL -> R.string.ui_mode_short_static
        ExecutionMode.HYBRID_AUTO -> R.string.ui_mode_short_hybrid
    },
)

@Composable
fun modeTitle(mode: ExecutionMode): String = stringResource(
    when (mode) {
        ExecutionMode.DYNAMIC_JIT -> R.string.ui_mode_jit
        ExecutionMode.STATIC_RECOMP_FULL -> R.string.ui_mode_static
        ExecutionMode.HYBRID_AUTO -> R.string.ui_mode_hybrid
    },
)

@Composable
fun modeDescription(mode: ExecutionMode): String = stringResource(
    when (mode) {
        ExecutionMode.DYNAMIC_JIT -> R.string.ui_mode_jit_desc
        ExecutionMode.STATIC_RECOMP_FULL -> R.string.ui_mode_static_desc
        ExecutionMode.HYBRID_AUTO -> R.string.ui_mode_hybrid_desc
    },
)

@Composable
fun ModeBadge(mode: ExecutionMode, modifier: Modifier = Modifier, overridden: Boolean = false) {
    val short = modeShortLabel(mode)
    Pill(
        if (overridden) stringResource(R.string.ui_mode_override_pill, short) else short,
        modifier,
        emphasized = mode != ExecutionMode.DYNAMIC_JIT || overridden,
        glyph = when (mode) {
            ExecutionMode.DYNAMIC_JIT -> Glyph.Engine
            ExecutionMode.STATIC_RECOMP_FULL -> Glyph.Map
            ExecutionMode.HYBRID_AUTO -> Glyph.Layers
        },
    )
}

/**
 * Ícone do jogo num ladrilho arredondado; sem ícone, um monograma sobre um
 * gradiente das cores do tema.
 */
@Composable
fun GameIcon(iconPath: String?, label: String, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val tokens = LocalTessella.current
    val icon = rememberApkIcon(iconPath)
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(tokens.accent.copy(alpha = 0.35f), tokens.secondary.copy(alpha = 0.25f)),
                ),
            )
            .border(1.dp, tokens.textPrimary.copy(alpha = 0.12f), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Image(icon, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                label.take(1).uppercase(Locale.getDefault()),
                style = tokens.type.headline,
                color = tokens.textPrimary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A marca do Tessella (o cubo monocromático do ícone) tingida com o destaque. */
@Composable
fun TessellaMark(modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val tokens = LocalTessella.current
    Image(
        painter = painterResource(R.drawable.ic_tessella_monochrome),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tokens.accentText),
        modifier = modifier.size(size),
    )
}

/** O logotipo: marca + nome em caixa-alta espaçada. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, compact: Boolean = false) {
    val tokens = LocalTessella.current
    val locale = Locale.getDefault()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TessellaMark(size = if (compact) 34.dp else 42.dp)
        Spacer(Modifier.width(tokens.spacing.xs))
        Text(
            stringResource(R.string.ui_wordmark).uppercase(locale),
            // Compacto (retrato): menos espaçamento e corpo menor, para caber
            // ao lado dos três botões num celular de 360 dp sem cortar.
            style = if (compact) {
                tokens.type.title.copy(letterSpacing = 0.14.em, fontWeight = FontWeight.Light, fontSize = tokens.type.title.fontSize * 0.8f)
            } else {
                tokens.type.title.copy(letterSpacing = 0.28.em, fontWeight = FontWeight.Light)
            },
            color = tokens.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Barra de progresso fina. [progress] nulo = indeterminada (um segmento
 * corre pela barra).
 */
@Composable
fun Meter(progress: Float?, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val tokens = LocalTessella.current
    val sweep = if (progress == null) {
        val transition = rememberInfiniteTransition(label = "meter")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "sweep").value
    } else {
        0f
    }
    val animated by animateFloatAsState((progress ?: 0f).coerceIn(0f, 1f), tween(240), label = "meterValue")
    Canvas(modifier.fillMaxWidth().height(height)) {
        val corner = CornerRadius(size.height / 2f)
        drawRoundRect(tokens.textPrimary.copy(alpha = 0.12f), cornerRadius = corner)
        val brush = Brush.horizontalGradient(listOf(tokens.secondary, tokens.accent))
        if (progress == null) {
            val w = size.width * 0.3f
            val x = -w + (size.width + w) * sweep
            drawRoundRect(brush, Offset(x.coerceAtLeast(0f), 0f), Size((w + x.coerceAtMost(0f)).coerceAtMost(size.width - x.coerceAtLeast(0f)).coerceAtLeast(0f), size.height), corner)
        } else {
            drawRoundRect(brush, Offset.Zero, Size(size.width * animated, size.height), corner)
        }
    }
}

/** Par rótulo/valor em destaque, para resumos numéricos. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    Column(
        modifier
            .clip(RoundedCornerShape(tokens.radii.small))
            .background(tokens.textPrimary.copy(alpha = 0.06f))
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
    ) {
        Text(value, style = tokens.type.title, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = tokens.type.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Linha de informação: rótulo à esquerda, valor à direita. */
@Composable
fun InfoLine(label: String, value: String, modifier: Modifier = Modifier, mono: Boolean = false) {
    val tokens = LocalTessella.current
    Row(modifier.fillMaxWidth().padding(vertical = tokens.spacing.xxs), verticalAlignment = Alignment.Top) {
        Text(label, style = tokens.type.bodySmall, color = tokens.textSecondary, modifier = Modifier.width(120.dp))
        Text(
            value,
            style = if (mono) tokens.type.mono else tokens.type.bodySmall,
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Mensagem de erro em destaque. */
@Composable
fun ErrorNote(text: String, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    val error = MaterialTheme.colorScheme.error
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(tokens.radii.small))
            .background(error.copy(alpha = 0.12f))
            .border(1.dp, error.copy(alpha = 0.4f), RoundedCornerShape(tokens.radii.small))
            .padding(horizontal = tokens.spacing.m, vertical = tokens.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.Info, size = 16.dp, color = error)
        Spacer(Modifier.width(tokens.spacing.s))
        Text(text, style = tokens.type.bodySmall, color = tokens.textPrimary)
    }
}

/** Dica de botão do controle: o botão num círculo e a ação ao lado. */
@Composable
fun KeyHint(button: String, label: String, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .border(1.5.dp, tokens.textSecondary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(button, style = tokens.type.overline.copy(letterSpacing = 0.em), color = tokens.textPrimary)
        }
        Spacer(Modifier.width(tokens.spacing.xs + tokens.spacing.xxs))
        Text(label, style = tokens.type.bodySmall, color = tokens.textSecondary)
    }
}
