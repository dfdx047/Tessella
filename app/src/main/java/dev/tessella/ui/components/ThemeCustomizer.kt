// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.ui.glass.BackdropHost
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.theme.ColorMath
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.TessellaTheme
import dev.tessella.ui.theme.ThemeSettings
import dev.tessella.ui.wallpaper.Wallpaper
import kotlin.math.roundToInt

private enum class PickTarget { ACCENT, SYNTH_PRIMARY, SYNTH_SECONDARY }

/**
 * Seção completa de personalização: estilo, cores, vidro e luz, papel de
 * parede e restaurar padrões. Serve tanto para um passo de onboarding quanto
 * para a tela de Configurações.
 *
 * Adapta-se ao espaço: em paisagem com altura limitada e largura ≥ 600 dp,
 * duas colunas (controles à esquerda, prévia ao vivo à direita); senão uma
 * coluna, com a prévia no topo. Se o pai já rola (altura ilimitada), a seção
 * não cria rolagem própria, então pode ficar dentro de outra lista.
 *
 * Não cria insets: quem monta a tela cheia aplica `statusBarsPadding` etc.
 */
@Composable
fun ThemeCustomizer(
    settings: ThemeSettings,
    onChange: (ThemeSettings) -> Unit,
    modifier: Modifier = Modifier,
    showPreview: Boolean = true,
) {
    val tokens = LocalTessella.current
    var picking by remember { mutableStateOf<PickTarget?>(null) }

    BoxWithConstraints(modifier) {
        val bounded = constraints.hasBoundedHeight
        val twoPane = showPreview && bounded && maxWidth > maxHeight && maxWidth >= 600.dp
        if (twoPane) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xl)) {
                CustomizerControls(
                    settings, onChange, { picking = it },
                    Modifier
                        .weight(0.56f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                )
                ThemePreview(settings, Modifier.weight(0.44f).fillMaxHeight())
            }
        } else {
            Column(
                if (bounded) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()) else Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.l),
            ) {
                if (showPreview) {
                    ThemePreview(settings, Modifier.fillMaxWidth().heightIn(min = 240.dp))
                }
                CustomizerControls(settings, onChange, { picking = it }, Modifier.fillMaxWidth())
            }
        }
    }

    val target = picking
    if (target != null) {
        val initial = ColorMath.fromLong(
            when (target) {
                PickTarget.ACCENT -> settings.accent
                PickTarget.SYNTH_PRIMARY -> settings.synthPrimary
                PickTarget.SYNTH_SECONDARY -> settings.synthSecondary
            },
        )
        ColorPickerDialog(
            initialColor = initial,
            onDismiss = { picking = null },
            onConfirm = { argb ->
                val value = ColorMath.toLong(ColorMath.opaque(argb))
                onChange(
                    when (target) {
                        PickTarget.ACCENT -> settings.copy(accent = value)
                        PickTarget.SYNTH_PRIMARY -> settings.copy(synthPrimary = value)
                        PickTarget.SYNTH_SECONDARY -> settings.copy(synthSecondary = value)
                    },
                )
                picking = null
            },
            title = stringResource(
                when (target) {
                    PickTarget.ACCENT -> R.string.theme_accent
                    PickTarget.SYNTH_PRIMARY -> R.string.theme_synth_primary
                    PickTarget.SYNTH_SECONDARY -> R.string.theme_synth_secondary
                },
            ),
        )
    }
}

@Composable
private fun CustomizerControls(
    settings: ThemeSettings,
    onChange: (ThemeSettings) -> Unit,
    onPick: (PickTarget) -> Unit,
    modifier: Modifier,
) {
    val tokens = LocalTessella.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
        SectionHeader(stringResource(R.string.theme_section_style))
        StylePicker(settings.style, settings, { onChange(settings.copy(style = it)) })

        Spacer(Modifier.height(tokens.spacing.s))
        SectionHeader(stringResource(R.string.theme_section_colors))
        if (settings.style.usesAccent) {
            val current = ColorMath.opaque(ColorMath.fromLong(settings.accent))
            SwatchRowLabel(stringResource(R.string.theme_accent))
            SwatchRow {
                ColorPresets.accents.forEach { preset ->
                    ColorSwatch(
                        color = Color(preset),
                        selected = preset == current,
                        onClick = { onChange(settings.copy(accent = ColorMath.toLong(preset))) },
                        contentDescription = ColorMath.toHex(preset),
                    )
                }
                ColorSwatch(
                    color = Color(current),
                    selected = current !in ColorPresets.accents,
                    onClick = { onPick(PickTarget.ACCENT) },
                    contentDescription = stringResource(R.string.theme_custom_color),
                    rainbow = true,
                )
            }
        } else {
            val primary = ColorMath.opaque(ColorMath.fromLong(settings.synthPrimary))
            val secondary = ColorMath.opaque(ColorMath.fromLong(settings.synthSecondary))
            SwatchRowLabel(stringResource(R.string.theme_synth_pairs))
            SwatchRow {
                ColorPresets.synthPairs.forEach { (a, b) ->
                    ColorSwatch(
                        color = Color(a),
                        secondColor = Color(b),
                        selected = a == primary && b == secondary,
                        onClick = {
                            onChange(settings.copy(synthPrimary = ColorMath.toLong(a), synthSecondary = ColorMath.toLong(b)))
                        },
                        contentDescription = ColorMath.toHex(a) + " " + ColorMath.toHex(b),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.l)) {
                CustomColorField(stringResource(R.string.theme_synth_primary), primary, { onPick(PickTarget.SYNTH_PRIMARY) }, Modifier.weight(1f))
                CustomColorField(stringResource(R.string.theme_synth_secondary), secondary, { onPick(PickTarget.SYNTH_SECONDARY) }, Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(tokens.spacing.s))
        SectionHeader(stringResource(R.string.theme_section_glass))
        TessellaSlider(
            value = settings.glassOpacity,
            onValueChange = { onChange(settings.copy(glassOpacity = it)) },
            label = stringResource(R.string.theme_glass_opacity),
            valueText = stringResource(R.string.theme_percent, (settings.glassOpacity * 100).roundToInt()),
        )
        TessellaSlider(
            value = settings.glowIntensity,
            onValueChange = { onChange(settings.copy(glowIntensity = it)) },
            label = stringResource(R.string.theme_glow_intensity),
            valueText = stringResource(R.string.theme_percent, (settings.glowIntensity * 100).roundToInt()),
        )
        TessellaSwitchRow(
            checked = settings.blurEnabled,
            onCheckedChange = { onChange(settings.copy(blurEnabled = it)) },
            title = stringResource(R.string.theme_blur),
            description = stringResource(R.string.theme_blur_desc),
        )

        Spacer(Modifier.height(tokens.spacing.s))
        SectionHeader(stringResource(R.string.theme_section_wallpaper))
        TessellaSwitchRow(
            checked = settings.animateWallpaper,
            onCheckedChange = { onChange(settings.copy(animateWallpaper = it)) },
            title = stringResource(R.string.theme_animate_wallpaper),
            description = stringResource(R.string.theme_animate_wallpaper_desc),
        )
        WallpaperGallery(settings.wallpaper, settings, { onChange(settings.copy(wallpaper = it)) })

        Spacer(Modifier.height(tokens.spacing.s))
        TessellaButton(
            stringResource(R.string.theme_reset),
            onClick = { onChange(ThemeSettings.Default) },
            modifier = Modifier.align(Alignment.End),
        )
        Spacer(Modifier.height(tokens.spacing.s))
    }
}

@Composable
private fun SwatchRowLabel(text: String) {
    val tokens = LocalTessella.current
    Text(text, style = tokens.type.label, color = tokens.textSecondary, modifier = Modifier.padding(start = tokens.spacing.xs))
}

@Composable
private fun SwatchRow(content: @Composable () -> Unit) {
    val tokens = LocalTessella.current
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = tokens.spacing.s, vertical = tokens.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun CustomColorField(label: String, argb: Int, onClick: () -> Unit, modifier: Modifier) {
    val tokens = LocalTessella.current
    Row(modifier.padding(start = tokens.spacing.s), verticalAlignment = Alignment.CenterVertically) {
        ColorSwatch(
            color = Color(argb),
            selected = false,
            onClick = onClick,
            contentDescription = label,
            rainbow = true,
        )
        Column(Modifier.padding(start = tokens.spacing.m)) {
            Text(label, style = tokens.type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ColorMath.toHex(argb), style = tokens.type.mono, color = tokens.textSecondary)
        }
    }
}

/**
 * Prévia ao vivo e autocontida do tema [settings]: papel de parede (animado
 * se configurado), um painel com título, texto e ação, e dois painéis nos
 * estados de foco e seleção. Tem o próprio [BackdropHost], então funciona
 * dentro de qualquer tela.
 */
@Composable
fun ThemePreview(settings: ThemeSettings, modifier: Modifier = Modifier) {
    TessellaTheme(settings) {
        val tokens = LocalTessella.current
        BackdropHost(
            modifier.clip(RoundedCornerShape(tokens.radii.large)),
            backdrop = { Wallpaper(settings.wallpaper, settings, Modifier.fillMaxSize()) },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(tokens.spacing.l),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.m, Alignment.CenterVertically),
            ) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column {
                        Text(stringResource(R.string.theme_preview).uppercase(), style = tokens.type.overline, color = tokens.accentText)
                        Text(stringResource(R.string.theme_preview_title), style = tokens.type.headline)
                        Text(
                            stringResource(R.string.theme_preview_body),
                            style = tokens.type.bodySmall,
                            color = tokens.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(tokens.spacing.s))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(tokens.radii.medium))
                                .background(tokens.accent)
                                .padding(horizontal = tokens.spacing.l, vertical = tokens.spacing.xs + tokens.spacing.xxs),
                        ) {
                            Text(stringResource(R.string.theme_preview_action), style = tokens.type.label, color = tokens.onAccent)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
                    GlassPanel(
                        Modifier.weight(1f),
                        focused = true,
                        shape = RoundedCornerShape(tokens.radii.medium),
                        contentPadding = PaddingValues(tokens.spacing.m),
                    ) {
                        Text(stringResource(R.string.theme_preview_focused), style = tokens.type.label, maxLines = 1)
                    }
                    GlassPanel(
                        Modifier.weight(1f),
                        selected = true,
                        shape = RoundedCornerShape(tokens.radii.medium),
                        contentPadding = PaddingValues(tokens.spacing.m),
                    ) {
                        Text(stringResource(R.string.theme_preview_selected), style = tokens.type.label, maxLines = 1)
                    }
                }
            }
        }
    }
}
