// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.glass

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow

/**
 * O fundo que os painéis de vidro desfocam.
 *
 * O [BackdropHost] grava o próprio conteúdo (o papel de parede) em [layer], um
 * `GraphicsLayer` (RenderNode por baixo). Cada [GlassPanel] desenha essa mesma
 * camada, recortada no seu formato e deslocada pela sua posição na janela,
 * dentro de uma camada própria com `RenderEffect` de desfoque.
 *
 * Como o painel guarda uma referência ao RenderNode do fundo, e não uma cópia,
 * um papel de parede animado atualiza o vidro sem redesenhar o painel: o
 * HWUI recompõe a árvore de RenderNodes a cada quadro e o desfoque acompanha.
 */
@Stable
class BackdropState internal constructor(val layer: GraphicsLayer) {
    /** Canto superior esquerdo do host na janela, em px. */
    var originInWindow: Offset by mutableStateOf(Offset.Zero)
        internal set
}

/**
 * O fundo disponível para desfoque, ou `null` quando não há (dentro de um
 * diálogo, fora de um [BackdropHost]): aí o [GlassPanel] usa uma tinta mais
 * densa no lugar do desfoque.
 */
val LocalBackdrop = staticCompositionLocalOf<BackdropState?> { null }

/**
 * Hospeda um fundo desfocável: desenha [backdrop] ocupando o host inteiro e
 * por cima [content], cujos [GlassPanel] desfocam esse fundo.
 *
 * O [backdrop] não pode conter painéis que desfoquem este mesmo host (seria
 * um ciclo); painéis dentro de [content] podem conter outros hosts.
 */
@Composable
fun BackdropHost(
    modifier: Modifier = Modifier,
    backdrop: @Composable BoxScope.() -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val layer = rememberGraphicsLayer()
    // Offscreen: the backdrop is rasterized once per frame into a texture,
    // and every panel that draws this layer samples that texture. Without it,
    // each panel replayed the wallpaper's whole display list (hundreds of
    // anti-aliased paths) before blurring, so an animated wallpaper cost its
    // scene once per panel per frame.
    layer.compositingStrategy = CompositingStrategy.Offscreen
    val state = remember(layer) { BackdropState(layer) }
    Box(modifier) {
        Box(
            Modifier
                .matchParentSize()
                .onGloballyPositioned { state.originInWindow = it.positionInWindow() }
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
            content = backdrop,
        )
        CompositionLocalProvider(LocalBackdrop provides state) {
            content()
        }
    }
}
