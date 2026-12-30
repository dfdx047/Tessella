// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.ui.glass.BackdropHost
import dev.tessella.ui.glass.GlassCard
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.TessellaTheme
import dev.tessella.ui.theme.ThemeSettings
import dev.tessella.ui.theme.VisualStyle
import dev.tessella.ui.wallpaper.Wallpaper
import dev.tessella.ui.wallpaper.WallpaperId
import dev.tessella.ui.wallpaper.nameRes

/**
 * Galeria dos 10 papéis de parede em miniaturas vivas (com as cores do tema
 * atual). Só a miniatura com foco anima, para dez cenas não disputarem a GPU;
 * as outras mostram o quadro parado. Grade sem lazy: pode ficar dentro de uma
 * coluna rolável.
 */
@Composable
fun WallpaperGallery(
    selected: WallpaperId,
    settings: ThemeSettings,
    onSelect: (WallpaperId) -> Unit,
    modifier: Modifier = Modifier,
    minTileWidth: Dp = 150.dp,
) {
    val tokens = LocalTessella.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = (maxWidth / minTileWidth).toInt().coerceIn(2, 5)
        Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
            WallpaperId.entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
                    row.forEach { id ->
                        WallpaperTile(id, id == selected, settings, onSelect, Modifier.weight(1f))
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun WallpaperTile(
    id: WallpaperId,
    isSelected: Boolean,
    settings: ThemeSettings,
    onSelect: (WallpaperId) -> Unit,
    modifier: Modifier,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    GlassCard(
        onClick = { onSelect(id) },
        modifier = modifier.semantics { selected = isSelected },
        selected = isSelected,
        shape = RoundedCornerShape(tokens.radii.medium),
        contentPadding = PaddingValues(tokens.spacing.s),
        interactionSource = source,
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(tokens.radii.small)),
            ) {
                Wallpaper(id, settings, Modifier.fillMaxSize(), animate = focused && settings.animateWallpaper)
                if (isSelected) {
                    SelectedMark(Modifier.align(Alignment.TopEnd).padding(tokens.spacing.xs))
                }
            }
            Spacer(Modifier.height(tokens.spacing.s))
            Text(
                stringResource(id.nameRes),
                style = tokens.type.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(tokens.spacing.xs))
            MotionBadge(
                stringResource(if (id.animated) R.string.theme_badge_dynamic else R.string.theme_badge_static),
                dynamic = id.animated,
            )
        }
    }
}

/** Marca de selecionado: disco na cor de destaque com um visto. */
@Composable
internal fun SelectedMark(modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    Canvas(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(tokens.accent),
    ) {
        val r = size.minDimension / 2f
        val p = Path().apply {
            moveTo(r * 0.58f, r * 1.02f)
            lineTo(r * 0.88f, r * 1.32f)
            lineTo(r * 1.42f, r * 0.72f)
        }
        drawPath(p, tokens.onAccent, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
    }
}

/**
 * Os três estilos lado a lado, cada um com uma prévia viva: o papel de parede
 * atual com um painel daquele estilo por cima.
 */
@Composable
fun StylePicker(
    selected: VisualStyle,
    settings: ThemeSettings,
    onSelect: (VisualStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val compact = maxWidth < 440.dp
        Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
            VisualStyle.entries.forEach { style ->
                StyleCard(style, style == selected, settings, onSelect, compact, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StyleCard(
    style: VisualStyle,
    isSelected: Boolean,
    settings: ThemeSettings,
    onSelect: (VisualStyle) -> Unit,
    compact: Boolean,
    modifier: Modifier,
) {
    val tokens = LocalTessella.current
    GlassCard(
        onClick = { onSelect(style) },
        modifier = modifier.semantics { selected = isSelected },
        selected = isSelected,
        shape = RoundedCornerShape(tokens.radii.medium),
        contentPadding = PaddingValues(tokens.spacing.s),
    ) {
        Column {
            StyleMiniPreview(
                settings.copy(style = style),
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(tokens.radii.small)),
            )
            Spacer(Modifier.height(tokens.spacing.s))
            Text(stringResource(style.nameRes), style = tokens.type.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!compact) {
                Text(
                    stringResource(style.descriptionRes),
                    style = tokens.type.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Miniatura de um estilo: papel de parede parado e um painel daquele estilo. */
@Composable
fun StyleMiniPreview(previewSettings: ThemeSettings, modifier: Modifier = Modifier) {
    TessellaTheme(previewSettings) {
        val tokens = LocalTessella.current
        BackdropHost(
            modifier,
            backdrop = { Wallpaper(previewSettings.wallpaper, previewSettings, Modifier.fillMaxSize(), animate = false) },
        ) {
            GlassPanel(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.72f),
                shape = RoundedCornerShape(tokens.radii.small),
                contentPadding = PaddingValues(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth(0.45f).height(5.dp).clip(CircleShape).background(tokens.accent))
                    Box(Modifier.fillMaxWidth(0.9f).height(4.dp).clip(CircleShape).background(tokens.textSecondary.copy(alpha = 0.7f)))
                    Box(Modifier.fillMaxWidth(0.65f).height(4.dp).clip(CircleShape).background(tokens.textSecondary.copy(alpha = 0.5f)))
                }
            }
        }
    }
}

/** Nome do estilo (nome próprio, igual em todos os idiomas). */
val VisualStyle.nameRes: Int
    get() = when (this) {
        VisualStyle.LIQUID_GLASS -> R.string.theme_style_liquid
        VisualStyle.FROSTED_GLASS -> R.string.theme_style_frosted
        VisualStyle.SYNTHWAVE -> R.string.theme_style_synthwave
    }

/** Descrição curta do estilo, traduzida. */
val VisualStyle.descriptionRes: Int
    get() = when (this) {
        VisualStyle.LIQUID_GLASS -> R.string.theme_style_liquid_desc
        VisualStyle.FROSTED_GLASS -> R.string.theme_style_frosted_desc
        VisualStyle.SYNTHWAVE -> R.string.theme_style_synthwave_desc
    }
