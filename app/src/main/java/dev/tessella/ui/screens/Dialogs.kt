// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.focusProperties
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.tessella.runtime.ApkInfo
import dev.tessella.runtime.GuestData
import dev.tessella.runtime.R
import dev.tessella.engine.ExecutionMode
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.LocalBackdrop
import dev.tessella.ui.theme.LocalTessella

/**
 * Janela modal do Tessella: um painel de vidro centralizado numa janela
 * própria (o foco do D-pad fica preso nela). Como é outra janela, o fundo da
 * Activity não está disponível para desfoque e o painel usa a tinta densa.
 * B do controle e voltar fecham quando [dismissible].
 */
@Composable
fun TessellaDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 460.dp,
    dismissible: Boolean = true,
    dismissOnOutside: Boolean = dismissible,
    content: @Composable ColumnScope.() -> Unit,
) {
    val latestDismiss by rememberUpdatedState(onDismiss)
    Dialog(
        onDismissRequest = { if (dismissible) latestDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissOnOutside,
        ),
    ) {
        GamepadDialogWindow()
        CompositionLocalProvider(LocalBackdrop provides null) {
            val tokens = LocalTessella.current
            val outside = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .fillMaxSize()
                    .onKeyEvent { event ->
                        if (event.key != Key.ButtonB) return@onKeyEvent false
                        if (event.type == KeyEventType.KeyUp && dismissible) latestDismiss()
                        true
                    }
                    // O fundo só serve ao toque: focável, ele virava o primeiro
                    // alvo do D-pad e o A fechava o diálogo como "fora".
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = outside, indication = null) {
                        if (dismissOnOutside) latestDismiss()
                    }
                    .padding(tokens.spacing.l),
                contentAlignment = Alignment.Center,
            ) {
                GlassPanel(
                    modifier
                        .widthIn(max = maxWidth)
                        .fillMaxWidth()
                        // O painel engole os toques: só fora dele a janela fecha.
                        .pointerInput(Unit) { detectTapGestures { } },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(tokens.spacing.xl),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(tokens.spacing.m), content = content)
                }
            }
        }
    }
}

@Composable
private fun DialogTitle(title: String, subtitle: String? = null) {
    val tokens = LocalTessella.current
    Column {
        Text(title, style = tokens.type.title, color = tokens.textPrimary)
        if (!subtitle.isNullOrEmpty()) {
            Spacer(Modifier.height(tokens.spacing.xxs))
            Text(subtitle, style = tokens.type.bodySmall, color = tokens.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DialogButtons(content: @Composable () -> Unit) {
    val tokens = LocalTessella.current
    Row(
        Modifier.fillMaxWidth().padding(top = tokens.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** Aviso com uma resposta só. */
@Composable
fun MessageDialog(title: String, text: String?, onDismiss: () -> Unit) {
    val tokens = LocalTessella.current
    val focus = remember { FocusRequester() }
    TessellaDialog(onDismiss) {
        DialogTitle(title)
        if (!text.isNullOrEmpty()) {
            Text(text, style = tokens.type.body, color = tokens.textSecondary)
        }
        DialogButtons {
            GlyphButton(stringResource(R.string.ok), null, onDismiss, primary = true, focusRequester = focus)
        }
    }
    InitialFocus(focus, Unit)
}

/** Pergunta destrutiva: o foco começa em "cancelar". */
@Composable
fun ConfirmDialog(
    title: String,
    text: String?,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmGlyph: Glyph = Glyph.Trash,
    danger: Boolean = true,
) {
    val tokens = LocalTessella.current
    val focus = remember { FocusRequester() }
    TessellaDialog(onDismiss) {
        DialogTitle(title)
        if (!text.isNullOrEmpty()) {
            Text(text, style = tokens.type.body, color = tokens.textSecondary)
        }
        DialogButtons {
            GlyphButton(stringResource(R.string.ui_cancel), null, onDismiss, focusRequester = focus)
            GlyphButton(confirm, confirmGlyph, onConfirm, danger = danger)
        }
    }
    InitialFocus(focus, Unit)
}

/** Lista de escolhas exclusivas; o foco começa na opção atual. */
@Composable
fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    descriptions: Map<T, String> = emptyMap(),
) {
    val tokens = LocalTessella.current
    val focus = remember { FocusRequester() }
    val maxHeight = windowHeight() * 0.55f
    TessellaDialog(onDismiss) {
        DialogTitle(title)
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(tokens.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
        ) {
            for ((value, label) in options) {
                SelectRow(
                    title = label,
                    description = descriptions[value],
                    selected = value == selected,
                    onClick = { onPick(value) },
                    focusRequester = if (value == selected) focus else null,
                )
            }
        }
        DialogButtons {
            GlyphButton(stringResource(R.string.ui_cancel), null, onDismiss)
        }
    }
    InitialFocus(focus, Unit)
}

/**
 * O menu de um jogo (pressionar e segurar, Y ou a tecla de menu na
 * biblioteca): jogar, página do jogo, ajustes, controles, atalho e apagar.
 */
@Composable
fun GameMenuDialog(
    app: ApkInfo,
    mode: ExecutionMode,
    overridden: Boolean = false,
    onPlay: () -> Unit,
    onOpenGame: () -> Unit,
    onSettings: () -> Unit,
    onControls: () -> Unit,
    onShortcut: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalTessella.current
    val focus = remember { FocusRequester() }
    val maxHeight = windowHeight() * 0.62f
    fun then(action: () -> Unit): () -> Unit = {
        onDismiss()
        action()
    }
    TessellaDialog(onDismiss, maxWidth = 420.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GameIcon(app.iconPath, app.label, size = 52.dp)
            Spacer(Modifier.width(tokens.spacing.m))
            Column(Modifier.weight(1f)) {
                Text(app.label, style = tokens.type.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(app.packageName, style = tokens.type.bodySmall, color = tokens.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ModeBadge(mode, overridden = overridden)
        }
        Column(
            Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(tokens.spacing.xs),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.xxs),
        ) {
            NavRow(stringResource(R.string.ui_play), then(onPlay), glyph = Glyph.Play, showChevron = false, focusRequester = focus)
            NavRow(stringResource(R.string.ui_game_page), then(onOpenGame), glyph = Glyph.Info)
            NavRow(stringResource(R.string.ui_game_settings), then(onSettings), glyph = Glyph.Sliders)
            NavRow(stringResource(R.string.ui_controls), then(onControls), glyph = Glyph.Controller)
            NavRow(stringResource(R.string.menu_shortcut), then(onShortcut), glyph = Glyph.Home, showChevron = false)
            NavRow(stringResource(R.string.menu_delete), then(onDelete), glyph = Glyph.Trash, danger = true, showChevron = false)
        }
    }
    InitialFocus(focus, Unit)
}

/**
 * Para onde vai um zip de dados. O arquivo mantém o layout de pastas em que
 * foi empacotado; três destinos são endereços dentro de um jogo, então pedem
 * o jogo como segunda metade do endereço.
 */
@Composable
fun DataDialog(
    fileName: String,
    apps: List<ApkInfo>,
    app: ApkInfo?,
    target: GuestData.Target,
    onApp: (ApkInfo) -> Unit,
    onTarget: (GuestData.Target) -> Unit,
    onUnpack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalTessella.current
    var chooseApp by remember { mutableStateOf(false) }
    var chooseTarget by remember { mutableStateOf(false) }
    var pendingTarget by remember { mutableStateOf(GuestData.Target.ROOT) }
    val focus = remember { FocusRequester() }
    val needsApp = target != GuestData.Target.ROOT
    val ready = !needsApp || app != null
    val targetOptions = listOf(
        GuestData.Target.ROOT to stringResource(R.string.data_target_root),
        GuestData.Target.INTERNAL to stringResource(R.string.data_target_internal),
        GuestData.Target.EXTERNAL to stringResource(R.string.data_target_external),
        GuestData.Target.DATA to stringResource(R.string.data_target_data),
    )
    val targetLabel = targetOptions.first { it.first == target }.second
    val summary = if (needsApp) {
        stringResource(R.string.ui_data_target_for, targetLabel, app?.label ?: stringResource(R.string.ui_none))
    } else {
        targetLabel
    }

    TessellaDialog(onDismiss) {
        DialogTitle(stringResource(R.string.data_unpack_title), fileName)
        Text(
            stringResource(R.string.data_obb_auto_hint),
            style = tokens.type.bodySmall,
            color = tokens.textSecondary,
        )
        NavRow(
            title = stringResource(R.string.data_unpack_where),
            summary = summary,
            glyph = Glyph.Folder,
            onClick = { chooseTarget = true },
            focusRequester = focus,
        )
        if (!ready) ErrorNote(stringResource(R.string.data_unpack_need_app))
        DialogButtons {
            GlyphButton(stringResource(R.string.ui_cancel), null, onDismiss)
            GlyphButton(stringResource(R.string.ui_add), Glyph.Data, onUnpack, primary = true, enabled = ready)
        }
    }
    InitialFocus(focus, Unit)

    if (chooseTarget) {
        ChoiceDialog(
            title = stringResource(R.string.data_unpack_where),
            options = targetOptions,
            selected = target,
            onPick = { picked ->
                chooseTarget = false
                when {
                    // O layout do próprio arquivo não precisa de dono.
                    picked == GuestData.Target.ROOT -> onTarget(picked)
                    // Um destino dentro de um jogo é aplicado junto com o jogo.
                    apps.isNotEmpty() -> {
                        pendingTarget = picked
                        chooseApp = true
                    }
                    else -> onTarget(picked)
                }
            },
            onDismiss = { chooseTarget = false },
        )
    }

    if (chooseApp) {
        ChoiceDialog(
            title = stringResource(R.string.data_unpack_app),
            options = apps.map { it.packageName to it.label },
            selected = app?.packageName.orEmpty(),
            onPick = { packageName ->
                chooseApp = false
                apps.firstOrNull { it.packageName == packageName }?.let { picked ->
                    onApp(picked)
                    onTarget(pendingTarget)
                }
            },
            onDismiss = { chooseApp = false },
        )
    }
}

/** Uma cópia em andamento; o painel é o único jeito de pará-la. */
@Composable
fun DataProgressDialog(
    name: String,
    percent: Int,
    detail: String = "",
    onCancel: () -> Unit,
) {
    val tokens = LocalTessella.current
    val focus = remember { FocusRequester() }
    TessellaDialog(onCancel, dismissOnOutside = false) {
        DialogTitle(stringResource(R.string.data_progress_title), name)
        if (detail.isNotBlank()) {
            Text(
                detail,
                style = tokens.type.bodySmall,
                color = tokens.textSecondary,
            )
        }
        Meter(percent.coerceIn(0, 100) / 100f)
        Text(
            stringResource(R.string.data_progress_percent, percent.coerceIn(0, 100)),
            style = tokens.type.mono,
            color = tokens.accentText,
        )
        DialogButtons {
            GlyphButton(stringResource(R.string.ui_cancel), Glyph.Close, onCancel, focusRequester = focus)
        }
    }
    InitialFocus(focus, Unit)
}

/**
 * A janela do diálogo recebe as teclas antes da activity, então as duas
 * regras do MainActivity valem aqui também: um botão do controle tira a
 * janela do modo toque (senão R1/L1 e companhia não chegam a lugar nenhum
 * depois de um toque), e botões que o diálogo não usou são consumidos, para
 * o Android não trocá-los pela tecla reserva (X vira DPAD_CENTER e clicaria
 * o botão focado; Y vira BACK).
 */
@Composable
private fun GamepadDialogWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        val original = window?.callback
        if (window != null && original != null) {
            window.callback = object : android.view.Window.Callback by original {
                override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                    val gamepad = android.view.KeyEvent.isGamepadButton(event.keyCode)
                    if (gamepad && event.action == android.view.KeyEvent.ACTION_DOWN && view.isInTouchMode) {
                        view.requestFocusFromTouch()
                    }
                    if (original.dispatchKeyEvent(event)) return true
                    return gamepad &&
                        event.keyCode != android.view.KeyEvent.KEYCODE_BUTTON_A &&
                        event.keyCode != android.view.KeyEvent.KEYCODE_BUTTON_B
                }
            }
        }
        onDispose { if (window != null && original != null) window.callback = original }
    }
}
