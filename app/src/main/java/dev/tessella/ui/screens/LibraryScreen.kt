// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.tessella.runtime.ApkInfo
import dev.tessella.runtime.R
import dev.tessella.runtime.Updates
import dev.tessella.engine.ExecutionMode
import dev.tessella.ui.components.tessellaFocusRing
import dev.tessella.ui.glass.GlassPanel
import dev.tessella.ui.glass.onGamepadA
import dev.tessella.ui.glass.tessellaClickable
import dev.tessella.ui.theme.LocalTessella

/**
 * A biblioteca: cabeçalho com a marca, busca e ações; grade de jogos que se
 * adapta à orientação (em paisagem, um painel de destaque com o jogo focado
 * à esquerda). A toca/A inicia o jogo, segurar/Y/Menu abre o menu do jogo e X
 * abre a página do jogo.
 */
@Composable
fun LibraryScreen(
    apps: List<ApkInfo>,
    totalCount: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    modes: Map<String, ExecutionMode>,
    overriddenModes: Set<String> = emptySet(),
    running: String?,
    busy: Boolean,
    message: String,
    storageReady: Boolean,
    update: Updates.Update?,
    focusKey: String?,
    viewMode: LibraryViewMode = LibraryViewMode.GRID,
    onViewModeChange: (LibraryViewMode) -> Unit = {},
    onLaunch: (ApkInfo) -> Unit,
    onMenu: (ApkInfo) -> Unit,
    onOpenGame: (ApkInfo) -> Unit,
    onGameSettings: (ApkInfo) -> Unit = onOpenGame,
    onControls: (ApkInfo) -> Unit = onOpenGame,
    onOpenMods: (ApkInfo) -> Unit = onOpenGame,
    onAddApk: () -> Unit,
    onAddData: () -> Unit,
    onSettings: () -> Unit,
    onGrantStorage: () -> Unit,
    onOpenUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    var focused by remember { mutableStateOf<ApkInfo?>(null) }
    val gridState = rememberLazyGridState()
    val requesters = remember { HashMap<String, FocusRequester>() }
    val ctaFocus = remember { FocusRequester() }
    fun requesterFor(app: ApkInfo) = requesters.getOrPut(app.path) { FocusRequester() }

    // Foco inicial: o último jogo aberto (voltando da página dele) ou o
    // primeiro; sem jogos, o botão principal do estado vazio.
    // A grade compõe os itens só depois do layout (e logo após o onboarding a
    // lista chega um pouco depois), então o pedido é repetido por alguns
    // quadros até o alvo existir.
    // Itens clicáveis do Compose não aceitam foco em modo toque: aberto por um
    // toque, o pedido acima falha e o primeiro botão do controle daria o foco
    // ao primeiro item focável (a busca). Por isso o pedido também é refeito
    // quando a entrada passa a ser teclado/controle, até um cartão ter foco.
    val inputMode = LocalInputModeManager.current.inputMode
    var cardEverFocused by remember { mutableStateOf(false) }
    LaunchedEffect(apps.isEmpty(), storageReady, inputMode, viewMode) {
        if (viewMode == LibraryViewMode.CAROUSEL && storageReady && apps.isNotEmpty()) return@LaunchedEffect
        if (inputMode == InputMode.Keyboard && cardEverFocused) return@LaunchedEffect
        if (!storageReady || apps.isEmpty()) {
            repeat(30) {
                withFrameNanos { }
                if (ctaFocus.tryRequestFocus()) return@LaunchedEffect
            }
            return@LaunchedEffect
        }
        val index = apps.indexOfFirst { it.path == focusKey }.coerceAtLeast(0)
        runCatching { gridState.scrollToItem(index) }
        repeat(30) {
            withFrameNanos { }
            if (requesterFor(apps[index]).tryRequestFocus()) return@LaunchedEffect
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val screenWidth = maxWidth
        val landscape = maxWidth > maxHeight && maxWidth >= 600.dp
        val pad = if (landscape) tokens.spacing.xl else tokens.spacing.l
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = tokens.spacing.s)) {
            LibraryHeader(
                count = totalCount,
                landscape = landscape,
                query = query,
                onQueryChange = onQueryChange,
                busy = busy,
                viewMode = viewMode,
                onToggleViewMode = { onViewModeChange(viewMode.toggled()) },
                onAddApk = onAddApk,
                onAddData = onAddData,
                onSettings = onSettings,
            )
            if (!landscape) {
                Spacer(Modifier.height(tokens.spacing.s))
                SearchField(query, onQueryChange, Modifier.fillMaxWidth())
            }
            AnimatedVisibility(update != null) {
                if (update != null) {
                    UpdateBanner(
                        update.version,
                        onOpen = onOpenUpdate,
                        onDismiss = onDismissUpdate,
                        modifier = Modifier.padding(top = tokens.spacing.m),
                    )
                }
            }
            if (message.isNotEmpty()) {
                ErrorNote(message, Modifier.padding(top = tokens.spacing.m))
            }
            Spacer(Modifier.height(tokens.spacing.m))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !storageReady -> EmptyState(
                        glyph = Glyph.Storage,
                        title = stringResource(R.string.storage_access_title),
                        body = stringResource(R.string.storage_access_detail),
                        primary = stringResource(R.string.ui_storage_grant),
                        primaryGlyph = Glyph.Check,
                        onPrimary = onGrantStorage,
                        focus = ctaFocus,
                    )
                    totalCount == 0 -> EmptyState(
                        glyph = Glyph.Grid,
                        title = stringResource(R.string.ui_library_empty_title),
                        body = stringResource(R.string.ui_library_empty_body),
                        primary = stringResource(R.string.ui_add_apk),
                        primaryGlyph = Glyph.Add,
                        onPrimary = onAddApk,
                        secondary = stringResource(R.string.ui_add_data),
                        onSecondary = onAddData,
                        focus = ctaFocus,
                    )
                    apps.isEmpty() -> EmptyState(
                        glyph = Glyph.Search,
                        title = stringResource(R.string.ui_search_empty),
                        body = query,
                        primary = stringResource(R.string.ui_search_clear),
                        primaryGlyph = Glyph.Close,
                        onPrimary = { onQueryChange("") },
                        focus = ctaFocus,
                    )
                    viewMode == LibraryViewMode.CAROUSEL -> LibraryCarousel(
                        apps = apps,
                        modes = modes,
                        overriddenModes = overriddenModes,
                        running = running,
                        landscape = landscape,
                        initialFocusPath = focused?.path ?: focusKey,
                        onSelectedChanged = { focused = it },
                        onLaunch = onLaunch,
                        onGameSettings = onGameSettings,
                        onControls = onControls,
                        onMods = onOpenMods,
                        onOpenGame = onOpenGame,
                        onMenu = onMenu,
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> Row(Modifier.fillMaxSize()) {
                        if (landscape) {
                            val hero = focused?.takeIf { f -> apps.any { it.path == f.path } } ?: apps.first()
                            HeroPanel(
                                app = hero,
                                mode = modes[hero.packageName] ?: ExecutionMode.DYNAMIC_JIT,
                                overridden = hero.packageName in overriddenModes,
                                launching = running == hero.path,
                                modifier = Modifier
                                    .width((screenWidth * 0.30f).coerceIn(240.dp, 340.dp))
                                    .fillMaxHeight()
                                    .padding(top = tokens.spacing.xs, bottom = tokens.spacing.xs),
                            )
                            Spacer(Modifier.width(tokens.spacing.l))
                        }
                        GameGrid(
                            apps = apps,
                            modes = modes,
                            overriddenModes = overriddenModes,
                            running = running,
                            landscape = landscape,
                            narrow = screenWidth < 360.dp,
                            gridState = gridState,
                            requesterFor = ::requesterFor,
                            onFocused = { focused = it; cardEverFocused = true },
                            onLaunch = onLaunch,
                            onMenu = onMenu,
                            onOpenGame = onOpenGame,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }
            if (landscape && storageReady && apps.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = tokens.spacing.s),
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xl, Alignment.End),
                ) {
                    KeyHint(stringResource(R.string.ui_button_a), stringResource(R.string.ui_play))
                    KeyHint(stringResource(R.string.ui_button_x), stringResource(R.string.ui_game_page))
                    KeyHint(stringResource(R.string.ui_button_y), stringResource(R.string.ui_options))
                }
            }
        }
    }
}

@Composable
private fun LibraryHeader(
    count: Int,
    landscape: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    busy: Boolean,
    viewMode: LibraryViewMode,
    onToggleViewMode: () -> Unit,
    onAddApk: () -> Unit,
    onAddData: () -> Unit,
    onSettings: () -> Unit,
) {
    val tokens = LocalTessella.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = tokens.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
    ) {
        Column(if (landscape) Modifier else Modifier.weight(1f)) {
            Wordmark(compact = !landscape)
            Text(
                pluralStringResource(R.plurals.ui_game_count, count, count),
                style = tokens.type.bodySmall,
                color = tokens.textSecondary,
                modifier = Modifier.padding(start = if (landscape) 46.dp else 38.dp),
                maxLines = 1,
            )
        }
        if (landscape) {
            // Ocupa o espaço livre até 280 dp, alinhada à direita: numa tela
            // deitada de celular (640 dp) a largura fixa empurrava o botão de
            // Configurações para fora da tela.
            SearchField(
                query,
                onQueryChange,
                Modifier.weight(1f).wrapContentWidth(Alignment.End).widthIn(max = 280.dp).fillMaxWidth(),
            )
        }
        if (busy) {
            Pill(stringResource(R.string.ui_importing), emphasized = true, glyph = Glyph.Refresh)
        }
        val toggleGlyph = if (viewMode == LibraryViewMode.GRID) Glyph.Carousel else Glyph.Grid
        val toggleLabel = stringResource(
            if (viewMode == LibraryViewMode.GRID) R.string.ui_view_mode_carousel else R.string.ui_view_mode_grid,
        )
        GlassIconButton(
            glyph = toggleGlyph,
            contentDescription = toggleLabel,
            onClick = onToggleViewMode,
            accent = viewMode == LibraryViewMode.CAROUSEL,
        )
        if (landscape) {
            GlyphButton(
                text = stringResource(R.string.ui_add_apk_short),
                glyph = Glyph.Add,
                onClick = onAddApk,
                enabled = !busy,
            )
            GlyphButton(
                text = stringResource(R.string.ui_add_data_short),
                glyph = Glyph.Data,
                onClick = onAddData,
                enabled = !busy,
            )
        } else {
            GlassIconButton(Glyph.Add, stringResource(R.string.ui_add_apk), onAddApk, enabled = !busy)
            GlassIconButton(Glyph.Data, stringResource(R.string.ui_add_data), onAddData, enabled = !busy)
        }
        GlassIconButton(Glyph.Settings, stringResource(R.string.settings), onSettings)
    }
}

/**
 * Campo de busca que não rouba o foco do D-pad: passar por ele não abre o
 * teclado. A/centro (ou um toque) entra no modo de edição; sair do campo
 * volta ao modo botão.
 */
@Composable
fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalTessella.current
    val shape = RoundedCornerShape(tokens.radii.pill)
    val source = remember { MutableInteractionSource() }
    val focusedButton by source.collectIsFocusedAsState()
    var editing by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(editing) {
        if (editing) {
            withFrameNanos { }
            field.tryRequestFocus()
        }
    }

    Row(
        modifier
            .height(44.dp)
            .tessellaFocusRing(focusedButton || fieldFocused, shape)
            .clip(shape)
            .background(tokens.textPrimary.copy(alpha = if (focusedButton || fieldFocused) 0.14f else 0.07f))
            .border(1.dp, if (fieldFocused) tokens.accent else tokens.panelBorder, shape)
            .focusProperties { canFocus = !editing }
            .tessellaClickable(source, role = Role.Button) { editing = true }
            .padding(horizontal = tokens.spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.Search, size = 18.dp, color = tokens.textSecondary)
        Spacer(Modifier.width(tokens.spacing.s))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.search_hint), style = tokens.type.body, color = tokens.textDisabled, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = tokens.type.body.copy(color = tokens.textPrimary),
                cursorBrush = SolidColor(tokens.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(field)
                    .focusProperties { canFocus = editing }
                    .onFocusChanged { state ->
                        fieldFocused = state.isFocused
                        if (!state.isFocused && editing) editing = false
                    },
            )
        }
        if (query.isNotEmpty()) {
            GlassIconButton(Glyph.Close, stringResource(R.string.ui_search_clear), { onQueryChange("") }, size = 30.dp)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun GameGrid(
    apps: List<ApkInfo>,
    modes: Map<String, ExecutionMode>,
    overriddenModes: Set<String>,
    running: String?,
    landscape: Boolean,
    narrow: Boolean,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    requesterFor: (ApkInfo) -> FocusRequester,
    onFocused: (ApkInfo) -> Unit,
    onLaunch: (ApkInfo) -> Unit,
    onMenu: (ApkInfo) -> Unit,
    onOpenGame: (ApkInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    LazyVerticalGrid(
        // Retrato: cartões de pelo menos 150 dp (2 colunas num celular de
        // 360–411 dp, 3+ em tablet); com 3 fixas o nome quebrava no meio.
        columns = if (landscape) GridCells.Adaptive(132.dp) else GridCells.Adaptive(150.dp),
        state = gridState,
        modifier = modifier.focusRestorer(),
        contentPadding = PaddingValues(tokens.spacing.s),
        horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m),
        verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
    ) {
        items(apps, key = { it.path }) { app ->
            GameCard(
                app = app,
                mode = modes[app.packageName] ?: ExecutionMode.DYNAMIC_JIT,
                overridden = app.packageName in overriddenModes,
                launching = running == app.path,
                compact = !landscape,
                focusRequester = requesterFor(app),
                onFocused = { onFocused(app) },
                onLaunch = { onLaunch(app) },
                onMenu = { onMenu(app) },
                onOpenGame = { onOpenGame(app) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameCard(
    app: ApkInfo,
    mode: ExecutionMode,
    overridden: Boolean,
    launching: Boolean,
    compact: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onLaunch: () -> Unit,
    onMenu: () -> Unit,
    onOpenGame: () -> Unit,
) {
    val tokens = LocalTessella.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onKeyEvent { event ->
                val action = when (event.key) {
                    Key.ButtonY, Key.Menu -> onMenu
                    Key.ButtonX -> onOpenGame
                    else -> return@onKeyEvent false
                }
                if (event.type == KeyEventType.KeyUp) action()
                true
            }
            .onGamepadA(action = onLaunch)
            .combinedClickable(
                interactionSource = source,
                indication = null,
                onClickLabel = stringResource(R.string.ui_play),
                onLongClickLabel = stringResource(R.string.ui_options),
                onLongClick = onMenu,
                onClick = onLaunch,
            ),
        shape = RoundedCornerShape(tokens.radii.large),
        focused = focused,
        selected = launching,
        contentPadding = PaddingValues(if (compact) tokens.spacing.s + tokens.spacing.xxs else tokens.spacing.m),
    ) {
        Column(
            Modifier.fillMaxWidth().graphicsLayer { alpha = if (launching) 0.55f else 1f },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GameIcon(app.iconPath, app.label, size = if (compact) 56.dp else 64.dp)
            Spacer(Modifier.height(tokens.spacing.s))
            Text(
                app.label,
                style = tokens.type.titleSmall,
                color = tokens.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                minLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                app.version.ifBlank { app.packageName },
                style = tokens.type.bodySmall,
                color = tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(tokens.spacing.s))
            if (launching) {
                Pill(stringResource(R.string.ui_launching), emphasized = true)
            } else if (app.only64Bit) {
                Pill(stringResource(R.string.ui_only_64bit), warning = true, glyph = Glyph.Info)
            } else {
                ModeBadge(mode, overridden = overridden)
            }
        }
    }
}

/** O jogo focado em destaque (paisagem): só informação, sem foco próprio. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroPanel(
    app: ApkInfo,
    mode: ExecutionMode,
    overridden: Boolean,
    launching: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalTessella.current
    GlassPanel(modifier, contentPadding = PaddingValues(tokens.spacing.l)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.s),
        ) {
            GameIcon(app.iconPath, app.label, size = 88.dp)
            Spacer(Modifier.height(tokens.spacing.xs))
            Text(app.label, style = tokens.type.headline, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(app.packageName, style = tokens.type.mono, color = tokens.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.xs),
            ) {
                if (app.only64Bit) Pill(stringResource(R.string.ui_only_64bit), warning = true, glyph = Glyph.Info)
                ModeBadge(mode, overridden = overridden)
                if (app.version.isNotBlank()) Pill(app.version)
                Pill(sizeLabel(app.sizeBytes))
                abiLabels(app).forEach { Pill(it) }
            }
            if (launching) {
                Spacer(Modifier.height(tokens.spacing.xs))
                Meter(null)
                Text(stringResource(R.string.ui_launching), style = tokens.type.bodySmall, color = tokens.accentText)
            }
        }
    }
}

/** As ABIs de código nativo do arquivo, com a contagem de bibliotecas. */
@Composable
fun abiLabels(app: ApkInfo): List<String> = buildList {
    if (app.armV7.isNotEmpty()) add(stringResource(R.string.ui_abi_count, "v7a", app.armV7.size))
    if (app.armV6.isNotEmpty()) add(stringResource(R.string.ui_abi_count, "v6", app.armV6.size))
    if (app.arm64.isNotEmpty()) add(stringResource(R.string.ui_abi_count, "arm64", app.arm64.size))
}

@Composable
private fun EmptyState(
    glyph: Glyph,
    title: String,
    body: String,
    primary: String,
    primaryGlyph: Glyph,
    onPrimary: () -> Unit,
    focus: FocusRequester,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
) {
    val tokens = LocalTessella.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.widthIn(max = 520.dp).padding(tokens.spacing.s), contentPadding = PaddingValues(tokens.spacing.xl)) {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(tokens.spacing.m),
            ) {
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(tokens.radii.large))
                        .background(tokens.accent.copy(alpha = 0.14f))
                        .border(1.dp, tokens.accent.copy(alpha = 0.4f), RoundedCornerShape(tokens.radii.large)),
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(glyph, size = 34.dp, color = tokens.accentText) }
                Text(title, style = tokens.type.title, textAlign = TextAlign.Center)
                if (body.isNotEmpty()) {
                    Text(body, style = tokens.type.body, color = tokens.textSecondary, textAlign = TextAlign.Center)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.spacing.m)) {
                    GlyphButton(primary, primaryGlyph, onPrimary, primary = true, focusRequester = focus, modifier = Modifier.heightIn(min = 48.dp))
                    if (secondary != null) {
                        GlyphButton(secondary, Glyph.Data, onSecondary, modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
            }
        }
    }
}
