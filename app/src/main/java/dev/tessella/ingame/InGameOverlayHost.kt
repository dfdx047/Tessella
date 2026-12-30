// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ingame

import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.tessella.runtime.GuestNatives
import dev.tessella.runtime.GuestPresent
import dev.tessella.runtime.R
import dev.tessella.engine.TessellaSession
import dev.tessella.monitor.HardwareMetrics
import dev.tessella.monitor.HardwareMonitorHud
import dev.tessella.monitor.HardwareMonitorSettings
import dev.tessella.monitor.HardwareTelemetrySampler
import dev.tessella.monitor.MonitorOrientation
import dev.tessella.ui.theme.TessellaTokens
import dev.tessella.ui.theme.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Hosts the draggable Hardware Monitor HUD, discrete side pull-handle, and In-Game Side Menu
 * directly above `stageRoot`. Passes all touches straight to the guest surface unless the drawer
 * is open or the initial `ACTION_DOWN` lands on the HUD or drawer handle.
 */
class InGameOverlayHost(
    private val context: Context,
    private val packageName: String,
    private val guestTitle: String,
    private val onEditControls: () -> Unit,
    private val onExitGame: () -> Unit,
    private val onRestartGame: () -> Unit,
    private val onRefreshRateUpdate: (Boolean, Int) -> Unit = { _, _ -> },
    private val nativeHost: Boolean = false,
) {
    private var snapshot by mutableStateOf(InGameMenuStore.loadSnapshot(context, packageName))
    private var liveNotices by mutableStateOf<List<String>>(emptyList())
    private var panelOverlayOpen by mutableStateOf(false)
    private var memoryPanelOpen by mutableStateOf(false)
    private var container: TouchPassThroughFrameLayout? = null
    private var hudRect: Rect = Rect.Zero
    private var handleRect: Rect = Rect.Zero

    val isMenuOpen: Boolean
        get() = snapshot.menuOpen || memoryPanelOpen

    fun attach(stageRoot: ViewGroup) {
        val existing = container
        if (existing != null && existing.parent === stageRoot) {
            existing.bringToFront()
            return
        }
        existing?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val hostView = TouchPassThroughFrameLayout(stageRoot.context, this)
        stageRoot.addView(
            hostView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        container = hostView
    }

    fun detach() {
        container?.let { (it.parent as? ViewGroup)?.removeView(it) }
        container = null
        hudRect = Rect.Zero
        handleRect = Rect.Zero
    }

    fun setControlsOverlayOpen(open: Boolean) {
        panelOverlayOpen = open
        if (open && snapshot.menuOpen) {
            snapshot = snapshot.copy(menuOpen = false)
        }
    }

    fun openMenu() {
        memoryPanelOpen = false
        liveNotices = refreshLiveNotices()
        snapshot = InGameMenuStore.loadSnapshot(context, packageName).copy(menuOpen = true)
    }

    private fun refreshLiveNotices(): List<String> = runCatching {
        dev.tessella.engine.EnhancementDiagnostics
            .collectLive(context, packageName, nativeHost)
            .map { dev.tessella.engine.EnhancementDiagnostics.format(context, it) }
    }.getOrDefault(emptyList())

    fun closeMenu() {
        memoryPanelOpen = false
        snapshot = snapshot.copy(menuOpen = false)
    }

    fun openMemoryPanel() {
        snapshot = snapshot.copy(menuOpen = false)
        memoryPanelOpen = true
    }

    fun toggleMenu() {
        if (snapshot.menuOpen) closeMenu() else openMenu()
    }

    fun configureMonitorDebug(enabled: Boolean?, orientation: MonitorOrientation?) {
        var next = snapshot
        if (enabled != null) {
            next = InGameMenuStore.applyLiveMonitorEnabled(next, context, packageName, enabled)
        }
        if (orientation != null) {
            next = InGameMenuStore.applyLiveMonitorOrientation(next, context, packageName, orientation)
        }
        snapshot = next
    }

    @Composable
    internal fun Content() {
        val state = snapshot
        val accent = remember {
            ThemeStore.init(context)
            TessellaTokens.from(ThemeStore.current).accent
        }
        val sampler = remember { HardwareTelemetrySampler(context) }
        var metrics by remember { mutableStateOf(HardwareMetrics()) }

        LaunchedEffect(state.hwMonitor.enabled) {
            if (!state.hwMonitor.enabled) return@LaunchedEffect
            sampler.resetBaseline()
            while (isActive) {
                val next = withContext(Dispatchers.IO) { sampler.sample() }
                metrics = next
                delay(500L)
            }
        }

        LaunchedEffect(state.menuOpen) {
            if (!state.menuOpen) return@LaunchedEffect
            while (isActive) {
                liveNotices = withContext(Dispatchers.IO) { refreshLiveNotices() }
                delay(2000L)
            }
        }

        Box(Modifier.fillMaxSize()) {
            if (state.hwMonitor.enabled) {
                HardwareMonitorHud(
                    config = state.hwMonitor,
                    metrics = metrics,
                    engineMode = TessellaSession.lastMode,
                    onPersistPosition = { xFrac, yFrac ->
                        HardwareMonitorSettings.savePosition(context, packageName, xFrac, yFrac)
                        InGamePrefsSync.record(context, packageName, hwPosX = xFrac, hwPosY = yFrac)
                        snapshot = snapshot.copy(
                            hwMonitor = HardwareMonitorSettings.effective(context, packageName),
                        )
                    },
                    onBoundsChanged = { rect -> hudRect = rect },
                )
            } else {
                hudRect = Rect.Zero
            }

            if (!state.menuOpen && !panelOverlayOpen && !memoryPanelOpen) {
                // Keep the handle near the upper-right edge so it stays clear of
                // handheld system sidebars (e.g. AYN Odin Game Assistant / Odin Hub
                // at CenterEnd) and Android edge-back zones.
                EdgePullHandle(
                    accentColor = accent,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(top = 48.dp, end = 4.dp),
                    onBoundsChanged = { rect -> handleRect = rect },
                    onClick = { openMenu() },
                )
            } else {
                handleRect = Rect.Zero
            }

            InGameDrawer(
                visible = state.menuOpen,
                guestTitle = guestTitle,
                snapshot = state,
                accentColor = accent,
                notices = liveNotices,
                onDismiss = { closeMenu() },
                onSelectTargetFps = { fps ->
                    GuestNatives.setTargetFps(fps)
                    snapshot = InGameMenuStore.applyLiveTargetFps(snapshot, context, packageName, fps)
                    onRefreshRateUpdate(snapshot.fpsUnlocked, fps)
                },
                onToggleFpsUnlocked = { unlocked ->
                    GuestNatives.setFpsUnlocked(unlocked)
                    GuestPresent.fpsUnlocked = unlocked
                    snapshot = InGameMenuStore.applyLiveFpsUnlocked(snapshot, context, packageName, unlocked)
                    onRefreshRateUpdate(unlocked, snapshot.targetFps)
                },
                onToggleMonitorEnabled = { enabled ->
                    snapshot = InGameMenuStore.applyLiveMonitorEnabled(snapshot, context, packageName, enabled)
                },
                onSelectMonitorOrientation = { orientation ->
                    snapshot = InGameMenuStore.applyLiveMonitorOrientation(snapshot, context, packageName, orientation)
                },
                onResetMonitorPosition = {
                    snapshot = InGameMenuStore.resetMonitorPosition(snapshot, context, packageName)
                },
                onEditControls = {
                    closeMenu()
                    onEditControls()
                },
                onOpenMemory = {
                    openMemoryPanel()
                },
                onExitGame = {
                    closeMenu()
                    onExitGame()
                },
                onUpdateDraft = { transform ->
                    snapshot = InGameMenuStore.updateDraft(snapshot, transform)
                },
                onApplyAndRestart = {
                    snapshot = InGameMenuStore.commitRestartDraft(snapshot, context, packageName)
                    closeMenu()
                    onRestartGame()
                },
            )

            InGameMemoryPanel(
                visible = memoryPanelOpen,
                accentColor = accent,
                onDismiss = { memoryPanelOpen = false },
            )
        }
    }

    internal fun shouldCaptureTouchDown(x: Float, y: Float): Boolean {
        if (snapshot.menuOpen || memoryPanelOpen) return true
        val p = Offset(x, y)
        if (snapshot.hwMonitor.enabled && !hudRect.isEmpty && hudRect.contains(p)) return true
        if (!panelOverlayOpen && !handleRect.isEmpty && handleRect.contains(p)) return true
        return false
    }
}

@Composable
private fun EdgePullHandle(
    accentColor: Color,
    modifier: Modifier = Modifier,
    onBoundsChanged: (Rect) -> Unit,
    onClick: () -> Unit,
) {
    val handleDesc = stringResource(R.string.ingame_handle_desc)
    val pillBg = remember { Color.Black.copy(alpha = 0.45f.coerceIn(0f, 1f)) }
    val pillBorder = remember { Color.White.copy(alpha = 0.25f.coerceIn(0f, 1f)) }
    val barColor = remember(accentColor) { accentColor.copy(alpha = 0.85f.coerceIn(0f, 1f)) }

    Box(
        modifier
            .width(32.dp)
            .height(56.dp)
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .semantics {
                contentDescription = handleDesc
            }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            Modifier
                .width(14.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                .background(pillBg)
                .border(1.dp, pillBorder, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor),
            )
        }
    }
}

private class TouchPassThroughFrameLayout(
    context: Context,
    private val host: InGameOverlayHost,
) : FrameLayout(context) {
    private var ownOwner: InGameStandaloneOwner? = null
    private var capturingGesture = false
    private val compose = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
    }

    init {
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        isFocusable = false
        isClickable = false
        compose.setContent { host.Content() }
        addView(compose, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        if (findViewTreeLifecycleOwner() == null || findViewTreeSavedStateRegistryOwner() == null) {
            val owner = InGameStandaloneOwner()
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            ownOwner = owner
        }
        super.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        ownOwner?.destroy()
        ownOwner = null
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (host.isMenuOpen) {
            super.dispatchTouchEvent(ev)
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                capturingGesture = host.shouldCaptureTouchDown(ev.x, ev.y)
                if (!capturingGesture) return false
                super.dispatchTouchEvent(ev)
                return true
            }
            MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_POINTER_UP -> {
                if (!capturingGesture) return false
                super.dispatchTouchEvent(ev)
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                if (!capturingGesture) return false
                capturingGesture = false
                super.dispatchTouchEvent(ev)
                return true
            }
            else -> return false
        }
    }
}

private class InGameStandaloneOwner : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    init {
        controller.performAttach()
        controller.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}
