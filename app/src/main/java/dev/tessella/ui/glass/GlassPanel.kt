// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.glass

import android.graphics.BlurMaskFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.TessellaTokens
import dev.tessella.ui.theme.VisualStyle
import kotlin.math.ceil

/**
 * Superfície de vidro do Tessella, desenhada conforme o estilo ativo:
 *
 * - **Liquid Glass**: muito translúcido, desfoque real do fundo com saturação
 *   realçada, brilho especular na borda superior e tinta de refração nas bordas.
 * - **Frosted Glass**: desfoque mais forte e dessaturado, tinta densa e
 *   granulação fina pré-calculada.
 * - **Synthwave**: painel escuro com borda neon em gradiente das duas cores e
 *   brilho externo suave.
 *
 * O desfoque usa o fundo de um [BackdropHost] ancestral. Sem host (por exemplo
 * dentro de um diálogo) ou com o desfoque desligado nas configurações, o
 * painel usa uma tinta mais densa e nenhum efeito.
 *
 * [focused] desenha um anel luminoso na cor de destaque e anima a escala de
 * 1,0 para 1,03; [selected] tinge o vidro e acende a borda.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(LocalTessella.current.radii.large),
    selected: Boolean = false,
    focused: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(LocalTessella.current.spacing.l),
    content: @Composable BoxScope.() -> Unit,
) {
    val tokens = LocalTessella.current
    val backdrop = LocalBackdrop.current
    val focus = animateFloatAsState(if (focused) 1f else 0f, tween(180), label = "glassFocus")
    val selection = animateFloatAsState(if (selected) 1f else 0f, tween(220), label = "glassSelected")
    val origin = remember { mutableStateOf(Offset.Zero) }

    // A caixa externa mede e informa a posição sem escala; a interna escala no
    // foco. Assim o recorte do fundo fica alinhado e o foco vira uma lente sutil.
    Box(
        modifier.onGloballyPositioned { origin.value = it.positionInWindow() },
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    val s = 1f + 0.03f * focus.value
                    scaleX = s
                    scaleY = s
                }
                .glassSurface(tokens, shape, backdrop, origin, focus, selection)
                .padding(contentPadding),
        ) {
            CompositionLocalProvider(LocalContentColor provides tokens.textPrimary) {
                content()
            }
        }
    }
}

/**
 * [GlassPanel] interativo: focável por D-pad, clicável por toque, centro do
 * D-pad/Enter ou botão A. O anel de foco acompanha o foco real.
 */
@Composable
fun GlassCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(LocalTessella.current.radii.large),
    contentPadding: PaddingValues = PaddingValues(LocalTessella.current.spacing.l),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    GlassPanel(
        modifier = modifier.tessellaClickable(source, enabled, onClick = onClick),
        shape = shape,
        selected = selected,
        focused = focused,
        contentPadding = contentPadding,
        content = content,
    )
}

/** Efeito do fundo: desfoque gaussiano seguido de ajuste de saturação (API 31+). */
@RequiresApi(Build.VERSION_CODES.S)
private fun backdropEffect(radiusPx: Float, saturation: Float): androidx.compose.ui.graphics.RenderEffect {
    val blur = RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
    if (saturation == 1f) return blur.asComposeRenderEffect()
    val matrix = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2f)) }
    return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix), blur).asComposeRenderEffect()
}

private fun Color.alpha(a: Float): Color = copy(alpha = a.coerceIn(0f, 1f))

private fun Modifier.glassSurface(
    tokens: TessellaTokens,
    shape: Shape,
    backdrop: BackdropState?,
    origin: MutableState<Offset>,
    focus: State<Float>,
    selection: State<Float>,
): Modifier = drawWithCache {
    // Tudo o que aloca fica aqui: só roda de novo quando o tamanho, o formato
    // ou os tokens mudam, nunca por quadro.
    val style = tokens.style
    val glow = tokens.glowIntensity.coerceIn(0f, 1f)
    val outline = shape.createOutline(size, layoutDirection, this)
    val clip = Path().apply { addOutline(outline) }

    val ringGap = 3.dp.toPx()
    val ringPath = Path().apply {
        addOutline(shape.createOutline(Size(size.width + ringGap * 2, size.height + ringGap * 2), layoutDirection, this@drawWithCache))
        translate(Offset(-ringGap, -ringGap))
    }
    val ringStroke = Stroke(width = 2.dp.toPx())
    val hairline = Stroke(width = 1.dp.toPx())
    val edgeStroke = Stroke(width = 3.dp.toPx())
    val neonStroke = Stroke(width = 1.5.dp.toPx())

    val useBlur = backdrop != null && tokens.blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val blurPx = tokens.blurRadius.toPx().coerceAtLeast(1f)
    val pad = ceil(blurPx * 1.25f)
    val blurLayer = if (useBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        obtainGraphicsLayer().apply { renderEffect = backdropEffect(blurPx, tokens.backdropSaturation) }
    } else {
        null
    }
    val layerSize = IntSize(ceil(size.width + pad * 2).toInt(), ceil(size.height + pad * 2).toInt())
    val tint = if (useBlur) tokens.panelFill else tokens.panelFillFallback

    val accent = tokens.accent
    val secondary = tokens.secondary
    val diagonalStart = Offset.Zero
    val diagonalEnd = Offset(size.width, size.height)

    // Brilho especular: uma faixa clara que morre antes da metade do painel.
    val sheen = Brush.verticalGradient(
        0f to tokens.specular.alpha(tokens.specular.alpha * 0.35f),
        0.45f to Color.Transparent,
        endY = size.height,
    )
    // Aro: claro em cima, discreto embaixo.
    val rim = Brush.verticalGradient(
        0f to tokens.specular,
        0.35f to tokens.panelBorder,
        1f to tokens.panelBorder.alpha(tokens.panelBorder.alpha * 0.55f),
        endY = size.height,
    )
    // Refração nas bordas: o destaque num canto, a segunda cor no oposto.
    val refraction = Brush.linearGradient(
        0f to accent.alpha(0.42f * (0.5f + 0.5f * glow)),
        0.38f to Color.Transparent,
        0.62f to Color.Transparent,
        1f to secondary.alpha(0.36f * (0.5f + 0.5f * glow)),
        start = diagonalStart,
        end = diagonalEnd,
    )
    val neon = Brush.linearGradient(listOf(accent, secondary), start = diagonalStart, end = diagonalEnd)
    val synthInner = Brush.verticalGradient(
        0f to accent.alpha(0.10f * (0.4f + glow)),
        0.5f to Color.Transparent,
        1f to secondary.alpha(0.06f * (0.4f + glow)),
        endY = size.height,
    )

    // Brilhos com BlurMaskFilter (acelerado por hardware desde a API 28).
    val glowRadius = (6.dp.toPx() + 10.dp.toPx() * glow).coerceAtLeast(1f)
    val focusGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.FILL
        color = tokens.focusRing.toArgb()
        maskFilter = BlurMaskFilter(glowRadius + 4.dp.toPx(), BlurMaskFilter.Blur.OUTER)
    }
    val neonGlowPaint = if (style == VisualStyle.SYNTHWAVE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 3.dp.toPx()
            shader = LinearGradient(
                0f, 0f, size.width, size.height,
                accent.toArgb(), secondary.toArgb(), Shader.TileMode.CLAMP,
            )
            maskFilter = BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL)
            alpha = (255 * (0.25f + 0.6f * glow)).toInt().coerceIn(0, 255)
        }
    } else {
        null
    }
    val androidClip = clip.asAndroidPath()
    val androidRing = ringPath.asAndroidPath()

    onDrawBehind {
        val f = focus.value.coerceIn(0f, 1f)
        val sel = selection.value.coerceIn(0f, 1f)

        // Halo de foco por fora do painel.
        if (f > 0.01f) {
            focusGlowPaint.alpha = (255 * f * (0.45f + 0.45f * glow)).toInt().coerceIn(0, 255)
            drawIntoCanvas { it.nativeCanvas.drawPath(androidRing, focusGlowPaint) }
        }
        if (neonGlowPaint != null) {
            drawIntoCanvas { it.nativeCanvas.drawPath(androidClip, neonGlowPaint) }
        }

        // Fundo desfocado: a camada do host, deslocada pela posição do painel.
        if (blurLayer != null && backdrop != null) {
            val o = origin.value
            val b = backdrop.originInWindow
            blurLayer.record(layerSize) {
                translate(pad - (o.x - b.x), pad - (o.y - b.y)) {
                    drawLayer(backdrop.layer)
                }
            }
            clipPath(clip) {
                translate(-pad, -pad) { drawLayer(blurLayer) }
            }
        }
        drawPath(clip, tint)

        when (style) {
            VisualStyle.LIQUID_GLASS -> {
                drawPath(clip, sheen)
                clipPath(clip) { drawPath(clip, refraction, style = edgeStroke) }
                drawPath(clip, rim, style = hairline)
            }
            VisualStyle.FROSTED_GLASS -> {
                drawPath(clip, GrainTexture.brush, alpha = 0.7f)
                drawPath(clip, sheen, alpha = 0.7f)
                drawPath(clip, rim, style = hairline)
            }
            VisualStyle.SYNTHWAVE -> {
                drawPath(clip, synthInner)
                drawPath(clip, neon, style = neonStroke)
            }
        }

        if (sel > 0.01f) {
            drawPath(clip, accent.alpha(0.12f * sel))
            drawPath(clip, accent.alpha(0.85f * sel), style = neonStroke)
        }
        if (f > 0.01f) {
            drawPath(ringPath, tokens.focusRing.alpha(f), style = ringStroke)
        }
    }
}
