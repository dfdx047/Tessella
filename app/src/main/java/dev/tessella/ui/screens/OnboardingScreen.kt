// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.R
import dev.tessella.engine.ExecutionMode
import dev.tessella.ui.components.ThemeCustomizer
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.theme.LocalTessella
import dev.tessella.ui.theme.ThemeSettings

/** Os passos do assistente de primeira execução. */
enum class OnboardingStep(val glyph: Glyph) {
    LANGUAGE(Glyph.Language),
    LOOK(Glyph.Palette),
    ENGINE(Glyph.Engine),
    STORAGE(Glyph.Storage),
    CONTROLLER(Glyph.Controller),
    DONE(Glyph.Check),
}

@Composable
private fun stepTitle(step: OnboardingStep): String = stringResource(
    when (step) {
        OnboardingStep.LANGUAGE -> R.string.ui_ob_language_title
        OnboardingStep.LOOK -> R.string.ui_ob_look_title
        OnboardingStep.ENGINE -> R.string.ui_ob_engine_title
        OnboardingStep.STORAGE -> R.string.ui_ob_storage_title
        OnboardingStep.CONTROLLER -> R.string.ui_ob_controller_title
        OnboardingStep.DONE -> R.string.ui_ob_done_title
    },
)

@Composable
private fun stepBody(step: OnboardingStep): String = stringResource(
    when (step) {
        OnboardingStep.LANGUAGE -> R.string.ui_ob_language_body
        OnboardingStep.LOOK -> R.string.ui_ob_look_body
        OnboardingStep.ENGINE -> R.string.ui_ob_engine_body
        OnboardingStep.STORAGE -> R.string.ui_ob_storage_body
        OnboardingStep.CONTROLLER -> R.string.ui_ob_controller_body
        OnboardingStep.DONE -> R.string.ui_ob_done_body
    },
)

/**
 * Assistente de primeira execução: idioma (aplica na hora), aparência (com o
 * papel de parede do app mudando ao vivo atrás), modo de execução padrão,
 * acesso ao armazenamento + pastas do Tessella, teste do controle e fim.
 * Barra de progresso no topo; voltar/pular/avançar embaixo; L1/R1 também
 * andam entre os passos. [step] fica com quem chama para sobreviver à
 * recriação da Activity quando o idioma muda.
 */
@Composable
fun OnboardingScreen(
    step: Int,
    onStep: (Int) -> Unit,
    localeTag: String,
    onLocale: (String) -> Unit,
    theme: ThemeSettings,
    onTheme: (ThemeSettings) -> Unit,
    globalMode: ExecutionMode,
    onGlobalMode: (ExecutionMode) -> Unit,
    storageReady: Boolean,
    onRequestStorage: () -> Unit,
    folders: List<Pair<String, Boolean>>,
    controllerTest: @Composable () -> Unit,
    onFinish: () -> Unit,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    val steps = OnboardingStep.entries
    val index = step.coerceIn(0, steps.size - 1)
    val current = steps[index]
    val last = index == steps.size - 1
    val nextFocus = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }

    fun go(delta: Int) {
        val target = (index + delta).coerceIn(0, steps.size - 1)
        if (target != index) onStep(target)
    }

    // Voltar recua um passo; no primeiro, fecha (se reaberto) ou deixa o
    // sistema decidir (primeira execução).
    BackHandler(enabled = index > 0) { go(-1) }
    BackHandler(enabled = index == 0 && onClose != null) { onClose?.invoke() }

    LaunchedEffect(current) {
        // O passo do controle começa no próprio teste (para que A/B sejam
        // testados, não "avancem"); os outros, no conteúdo ou no avançar.
        val target = when (current) {
            OnboardingStep.LANGUAGE, OnboardingStep.ENGINE, OnboardingStep.CONTROLLER -> contentFocus
            else -> nextFocus
        }
        if (!target.tryRequestFocus()) nextFocus.tryRequestFocus()
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onShoulderButtons(onPrevious = { go(-1) }, onNext = { if (!last) go(1) }),
    ) {
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Wordmark(compact = !landscape)
                Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.ui_ob_step, index + 1, steps.size),
                    style = tokens.type.label,
                    color = tokens.textSecondary,
                )
                if (onClose != null) {
                    Spacer(Modifier.width(tokens.spacing.m))
                    GlassIconButton(Glyph.Close, stringResource(R.string.ui_close), onClose, size = 38.dp)
                }
            }
            Spacer(Modifier.height(tokens.spacing.s))
            StepProgress(index, steps.size)
            Spacer(Modifier.height(tokens.spacing.m))

            val header = @Composable {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlyphDisc(current.glyph)
                    Spacer(Modifier.width(tokens.spacing.m))
                    Text(stepTitle(current), style = tokens.type.headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(tokens.spacing.s))
                Text(stepBody(current), style = tokens.type.body, color = tokens.textSecondary)
            }

            if (landscape && current != OnboardingStep.LOOK) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xl)) {
                    Column(Modifier.weight(0.36f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        header()
                        Spacer(Modifier.height(tokens.spacing.l))
                        StepList(steps, index)
                    }
                    StepPanel(Modifier.weight(0.64f).fillMaxHeight()) {
                        StepContent(current, localeTag, onLocale, theme, onTheme, globalMode, onGlobalMode, storageReady, onRequestStorage, folders, controllerTest, contentFocus)
                    }
                }
            } else {
                header()
                Spacer(Modifier.height(tokens.spacing.m))
                StepPanel(Modifier.weight(1f).fillMaxWidth()) {
                    StepContent(current, localeTag, onLocale, theme, onTheme, globalMode, onGlobalMode, storageReady, onRequestStorage, folders, controllerTest, contentFocus)
                }
            }

            Spacer(Modifier.height(tokens.spacing.m))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
                if (index > 0) {
                    GlyphButton(stringResource(R.string.ui_ob_back), Glyph.Back, { go(-1) })
                }
                Spacer(Modifier.weight(1f))
                if (landscape) KeyHint(stringResource(R.string.ui_button_lr), stringResource(R.string.ui_hint_step))
                if (!last && current != OnboardingStep.LANGUAGE) {
                    GlyphButton(stringResource(R.string.ui_ob_skip), null, { go(1) })
                }
                GlyphButton(
                    text = stringResource(if (last) R.string.ui_ob_start else R.string.ui_ob_next),
                    glyph = if (last) Glyph.Play else Glyph.Chevron,
                    onClick = { if (last) onFinish() else go(1) },
                    primary = true,
                    focusRequester = nextFocus,
                )
            }
        }
    }
}

@Composable
private fun StepPanel(modifier: Modifier, content: @Composable () -> Unit) {
    val tokens = LocalTessella.current
    GlassPanel(modifier, contentPadding = PaddingValues(tokens.spacing.l)) {
        Box(Modifier.fillMaxSize()) { content() }
    }
}

@Composable
private fun StepContent(
    step: OnboardingStep,
    localeTag: String,
    onLocale: (String) -> Unit,
    theme: ThemeSettings,
    onTheme: (ThemeSettings) -> Unit,
    globalMode: ExecutionMode,
    onGlobalMode: (ExecutionMode) -> Unit,
    storageReady: Boolean,
    onRequestStorage: () -> Unit,
    folders: List<Pair<String, Boolean>>,
    controllerTest: @Composable () -> Unit,
    contentFocus: FocusRequester,
) {
    val tokens = LocalTessella.current
    AnimatedContent(
        targetState = step,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "onboardingStep",
    ) { shown ->
        if (shown == OnboardingStep.LOOK) {
            ThemeCustomizer(theme, onTheme, Modifier.fillMaxSize())
            return@AnimatedContent
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(tokens.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            when (shown) {
                OnboardingStep.LANGUAGE -> LANGUAGE_TAGS.forEach { tag ->
                    SelectRow(
                        languageName(tag),
                        selected = tag == localeTag,
                        onClick = { onLocale(tag) },
                        focusRequester = if (tag == localeTag) contentFocus else null,
                    )
                }

                OnboardingStep.ENGINE -> {
                    ExecutionModeSelector(
                        selected = globalMode,
                        onSelect = { it?.let(onGlobalMode) },
                        firstFocus = contentFocus,
                    )
                    Text(stringResource(R.string.ui_engine_note), style = tokens.type.bodySmall, color = tokens.textDisabled)
                }

                OnboardingStep.STORAGE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GlyphDisc(if (storageReady) Glyph.Check else Glyph.Storage, active = storageReady)
                        Spacer(Modifier.width(tokens.spacing.m))
                        Text(
                            stringResource(if (storageReady) R.string.ui_ob_storage_granted else R.string.ui_ob_storage_missing),
                            style = tokens.type.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!storageReady) {
                        GlyphButton(stringResource(R.string.ui_storage_grant), Glyph.Folder, onRequestStorage, primary = true)
                    }
                    Spacer(Modifier.height(tokens.spacing.xs))
                    Text(stringResource(R.string.ui_ob_storage_folders), style = tokens.type.label, color = tokens.accentText)
                    folders.forEach { (path, exists) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GlyphIcon(if (exists) Glyph.Check else Glyph.Folder, size = 16.dp, color = if (exists) tokens.accentText else tokens.textSecondary)
                            Spacer(Modifier.width(tokens.spacing.s))
                            Text(path, style = tokens.type.mono, color = if (exists) tokens.textPrimary else tokens.textSecondary)
                        }
                    }
                }

                // O slot não recebe um FocusRequester: o grupo entrega o foco ao
                // primeiro elemento focável de dentro.
                OnboardingStep.CONTROLLER -> Box(Modifier.focusRequester(contentFocus).focusGroup()) { controllerTest() }

                OnboardingStep.DONE -> {
                    Box(Modifier.fillMaxWidth().padding(vertical = tokens.spacing.l), contentAlignment = Alignment.Center) {
                        TessellaMark(size = 120.dp)
                    }
                    Text(stringResource(R.string.ui_ob_done_hint), style = tokens.type.body, color = tokens.textSecondary)
                }

                OnboardingStep.LOOK -> Unit
            }
        }
    }
}

@Composable
private fun StepProgress(index: Int, count: Int) {
    val tokens = LocalTessella.current
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val gap = 6.dp.toPx()
        val w = (size.width - gap * (count - 1)) / count
        for (i in 0 until count) {
            val color = when {
                i < index -> tokens.accent.copy(alpha = 0.7f)
                i == index -> tokens.accent
                else -> tokens.textPrimary.copy(alpha = 0.14f)
            }
            drawRoundRect(color, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(size.height / 2f))
        }
    }
}

@Composable
private fun StepList(steps: List<OnboardingStep>, index: Int) {
    val tokens = LocalTessella.current
    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.s)) {
        steps.forEachIndexed { i, step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(
                    if (i < index) Glyph.Check else step.glyph,
                    size = 16.dp,
                    color = if (i <= index) tokens.accentText else tokens.textDisabled,
                )
                Spacer(Modifier.width(tokens.spacing.s))
                Text(
                    stepTitle(step),
                    style = tokens.type.bodySmall,
                    color = if (i == index) tokens.textPrimary else if (i < index) tokens.textSecondary else tokens.textDisabled,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
