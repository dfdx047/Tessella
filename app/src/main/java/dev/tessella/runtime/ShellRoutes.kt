// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.tessella.engine.EngineSettings
import dev.tessella.engine.ExecutionMode
import dev.tessella.engine.InspectorAnalyzer
import dev.tessella.engine.LastRunReport
import dev.tessella.engine.SessionStats
import dev.tessella.engine.TessellaSession
import dev.tessella.inspector.GameInspector
import dev.tessella.mods.ModManager
import dev.tessella.ui.screens.GamePageScreen
import dev.tessella.ui.screens.GameSettingsScreen
import dev.tessella.ui.screens.MapState
import dev.tessella.ui.screens.SilenceEditorScreen
import dev.tessella.ui.screens.glApiLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/*
 * Tessella: as "rotas" do Shell. As telas em dev.tessella.ui.screens não têm
 * estado nem fazem E/S; aqui fica o que cada uma lê e grava (preferências,
 * cache do jogo, mods, inspector), do lado do app.
 */

/** A página do jogo com o estado que ela mostra: modo, mapa, mods e última sessão. */
@Composable
internal fun GamePageRoute(
    app: ApkInfo,
    launching: Boolean,
    launchError: String,
    onPlay: () -> Unit,
    onBack: () -> Unit,
    onGameSettings: () -> Unit,
    onControls: () -> Unit,
    onDelete: () -> Unit,
    onModeChanged: () -> Unit,
    dataVersion: Int = 0,
    onImportData: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pkg = app.packageName
    val cacheDir = remember(pkg) { TessellaSession.cacheDir(pkg) }
    val mapFile = remember(pkg) { File(cacheDir, GameInspector.FILE_NAME) }
    val globalMode = remember { EngineSettings.globalMode(context) }
    var modeOverride by remember(pkg) { mutableStateOf(EngineSettings.gameOverride(context, pkg)) }
    var mapState by remember(pkg) { mutableStateOf<MapState>(MapState.Idle(null)) }
    var mods by remember(pkg) { mutableStateOf<List<ModManager.Entry>?>(null) }
    var modsVersion by remember(pkg) { mutableStateOf(0) }

    // O que o jogo desenha: o registro de uma execução vence; sem ele, o
    // arquivo é lido (leva um instante, daí fora da thread principal).
    val glApi by produceState<GuestImage.Detection?>(null, app.path, launching) {
        value = withContext(Dispatchers.IO) { runCatching { GuestImage.detect(context, app) }.getOrNull() }
    }
    val session by produceState<SessionStats?>(null, pkg, launching) {
        value = withContext(Dispatchers.IO) { SessionStats.load(cacheDir) }
    }
    val lastRunReport by produceState<LastRunReport?>(null, pkg, launching) {
        value = withContext(Dispatchers.IO) { LastRunReport.load(cacheDir) }
    }
    val obbFiles by produceState<List<String>>(emptyList(), pkg, launching, dataVersion) {
        value = withContext(Dispatchers.IO) {
            runCatching { GuestData.listInstalledObbs(pkg).map { it.name } }.getOrDefault(emptyList())
        }
    }
    LaunchedEffect(pkg) {
        val mapped = withContext(Dispatchers.IO) { mapFile.takeIf { it.isFile }?.lastModified() }
        if (mapState is MapState.Idle) mapState = MapState.Idle(mapped)
    }
    LaunchedEffect(pkg, modsVersion) {
        mods = withContext(Dispatchers.IO) { runCatching { ModManager.list(context, pkg) }.getOrDefault(emptyList()) }
    }

    GamePageScreen(
        app = app,
        launching = launching,
        launchError = launchError,
        glApi = glApi?.let { glApiLabel(it) },
        globalMode = globalMode,
        modeOverride = modeOverride,
        onModeOverride = { mode: ExecutionMode? ->
            modeOverride = mode
            EngineSettings.setGameOverride(context, pkg, mode)
            onModeChanged()
        },
        mapState = mapState,
        mapPath = mapFile.absolutePath,
        onMapGame = {
            if (mapState != MapState.Running) {
                mapState = MapState.Running
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            InspectorAnalyzer.map(context, File(app.path), pkg, EngineSettings.modeFor(context, pkg), cacheDir)
                        }
                    }
                    mapState = result.fold(
                        onSuccess = { MapState.Done(it) },
                        onFailure = {
                            TessellaLog.w("Tessella", "mapear jogo falhou: $it")
                            MapState.Failed(it.message ?: it.javaClass.simpleName)
                        },
                    )
                }
            }
        },
        mods = mods,
        modsPath = ModManager.modsRoot(pkg).absolutePath,
        onToggleMod = { entry, enabled ->
            ModManager.setEnabled(context, pkg, entry.folder.name, enabled)
            modsVersion++
        },
        onMoveMod = { entry, delta ->
            ModManager.move(context, pkg, entry.folder.name, delta)
            modsVersion++
        },
        onRefreshMods = { modsVersion++ },
        session = session,
        onPlay = onPlay,
        onBack = onBack,
        onGameSettings = onGameSettings,
        onControls = onControls,
        onDelete = onDelete,
        onOpenAotMap = onGameSettings,
        obbFiles = obbFiles,
        onImportData = onImportData,
        lastRunReport = lastRunReport,
    )
}

/** Os ajustes de um jogo (antes PackageSettingsScreen), lidos e gravados aqui. */
@Composable
internal fun GameSettingsRoute(
    app: ApkInfo,
    onSilence: () -> Unit,
    onControls: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val pkg = app.packageName
    var resolution by remember(pkg) { mutableStateOf(GuestScreen.resolutionOverride(context, pkg)) }
    var refreshRate by remember(pkg) { mutableStateOf(GuestScreen.refreshOverride(context, pkg)) }
    var aspect by remember(pkg) { mutableStateOf(GuestScreen.aspectOverride(context, pkg)) }
    var targetFps by remember(pkg) { mutableStateOf(GuestScreen.targetFpsOverride(context, pkg)) }
    var fpsUnlocked by remember(pkg) { mutableStateOf(GuestScreen.fpsUnlockedOverride(context, pkg)) }
    var msaa by remember(pkg) { mutableStateOf(GuestScreen.msaaOverride(context, pkg)) }
    var anisotropy by remember(pkg) { mutableStateOf(GuestScreen.anisotropyOverride(context, pkg)) }
    var imageMode by remember(pkg) { mutableStateOf(GuestImage.modeOverride(context, pkg)) }
    var hwMonitorEnabled by remember(pkg) { mutableStateOf(dev.tessella.monitor.HardwareMonitorSettings.enabledOverride(context, pkg)) }
    var hwMonitorOrientation by remember(pkg) { mutableStateOf(dev.tessella.monitor.HardwareMonitorSettings.orientationOverride(context, pkg)) }
    val globalHwMonitor = remember(pkg) { dev.tessella.monitor.HardwareMonitorSettings.global(context) }
    var device by remember(pkg) { mutableStateOf(GuestDevice.override(context, pkg)) }
    var networkEnabled by remember(pkg) { mutableStateOf(GuestNetwork.enabledOverride(context, pkg)) }
    var offlineLicense by remember(pkg) { mutableStateOf(GuestLicense.enabledOverride(context, pkg)) }
    var controllerMode by remember(pkg) { mutableStateOf(GuestController.modeOverride(context, pkg)) }
    var frameworkShown by remember(pkg) { mutableStateOf(GuestServicesFramework.shown(context, pkg)) }
    val silenceState = remember(pkg) { Silence.state(pkg) }
    val scope = rememberCoroutineScope()
    val cacheDir = remember(pkg) { TessellaSession.cacheDir(pkg) }
    var aotSummary by remember(pkg) { mutableStateOf<dev.tessella.inspector.AotMapSummary?>(null) }
    var aotBusy by remember(pkg) { mutableStateOf(false) }
    var aotError by remember(pkg) { mutableStateOf<String?>(null) }
    val lastRunReport by produceState<LastRunReport?>(null, pkg) {
        value = withContext(Dispatchers.IO) { LastRunReport.load(cacheDir) }
    }
    LaunchedEffect(pkg) {
        aotSummary = withContext(Dispatchers.IO) {
            runCatching { InspectorAnalyzer.loadStructuredSummary(pkg, cacheDir) }.getOrNull()
        }
    }

    GameSettingsScreen(
        app = app,
        resolution = resolution,
        globalResolution = GuestScreen.resolution(context, null),
        onResolution = {
            resolution = it
            GuestScreen.setResolution(context, pkg, it)
        },
        refreshRate = refreshRate,
        globalRefreshRate = GuestScreen.refreshRate(context, null),
        refreshChoices = GuestScreen.refreshChoices(context, refreshRate ?: GuestScreen.AUTO_RATE),
        onRefreshRate = {
            refreshRate = it
            GuestScreen.setRefreshRate(context, pkg, it)
        },
        aspect = aspect,
        globalAspect = GuestScreen.aspect(context, null),
        onAspect = {
            aspect = it
            GuestScreen.setAspect(context, pkg, it)
        },
        targetFps = targetFps,
        globalTargetFps = GuestScreen.targetFps(context, null),
        onTargetFps = {
            targetFps = it
            GuestScreen.setTargetFps(context, pkg, it)
        },
        fpsUnlocked = fpsUnlocked,
        globalFpsUnlocked = GuestScreen.fpsUnlocked(context, null),
        onFpsUnlocked = {
            fpsUnlocked = it
            GuestScreen.setFpsUnlocked(context, pkg, it)
        },
        msaa = msaa,
        globalMsaa = GuestScreen.msaa(context, null),
        onMsaa = {
            msaa = it
            GuestScreen.setMsaa(context, pkg, it)
        },
        anisotropy = anisotropy,
        globalAnisotropy = GuestScreen.anisotropy(context, null),
        onAnisotropy = {
            anisotropy = it
            GuestScreen.setAnisotropy(context, pkg, it)
        },
        imageMode = imageMode,
        globalImageMode = GuestImage.mode(context, null),
        onImageMode = {
            imageMode = it
            GuestImage.setMode(context, pkg, it)
        },
        hwMonitorEnabled = hwMonitorEnabled,
        globalHwMonitorEnabled = globalHwMonitor.enabled,
        onHwMonitorEnabled = {
            hwMonitorEnabled = it
            dev.tessella.monitor.HardwareMonitorSettings.setOverrideEnabled(context, pkg, it)
        },
        hwMonitorOrientation = hwMonitorOrientation,
        globalHwMonitorOrientation = globalHwMonitor.orientation,
        onHwMonitorOrientation = {
            hwMonitorOrientation = it
            dev.tessella.monitor.HardwareMonitorSettings.setOverrideOrientation(context, pkg, it)
        },
        onResetHwMonitorPos = {
            dev.tessella.monitor.HardwareMonitorSettings.resetPosition(context, pkg)
        },
        device = device,
        onDevice = {
            device = it
            GuestDevice.setOverride(context, pkg, it)
        },
        networkEnabled = networkEnabled,
        globalNetworkEnabled = GuestNetwork.globalEnabled(context),
        onNetwork = {
            networkEnabled = it
            GuestNetwork.setEnabled(context, pkg, it)
        },
        offlineLicense = offlineLicense,
        globalOfflineLicense = GuestLicense.globalEnabled(context),
        onOfflineLicense = {
            offlineLicense = it
            GuestLicense.setEnabled(context, pkg, it)
        },
        controllerMode = controllerMode,
        globalControllerMode = GuestController.globalMode(context),
        onControllerMode = {
            controllerMode = it
            GuestController.setMode(context, pkg, it)
        },
        frameworkShown = frameworkShown,
        onFramework = {
            frameworkShown = it
            GuestServicesFramework.setShown(context, pkg, it)
        },
        silenceState = silenceState,
        onSilence = onSilence,
        onControls = onControls,
        onBack = onBack,
        aotMapSummary = aotSummary,
        aotMapBusy = aotBusy,
        aotMapError = aotError,
        onAnalyzeAotMap = {
            if (!aotBusy) {
                aotBusy = true
                aotError = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            InspectorAnalyzer.map(context, File(app.path), pkg, EngineSettings.modeFor(context, pkg), cacheDir)
                            InspectorAnalyzer.loadStructuredSummary(pkg, cacheDir)
                        }
                    }
                    result.fold(
                        onSuccess = { loaded ->
                            aotSummary = loaded
                            aotBusy = false
                        },
                        onFailure = { err ->
                            aotError = err.message ?: err.javaClass.simpleName
                            aotBusy = false
                        },
                    )
                }
            }
        },
        onExportAotJson = { summary ->
            runCatching { InspectorAnalyzer.exportSummaryJson(pkg, summary).absolutePath }
                .onFailure { aotError = it.message ?: it.javaClass.simpleName }
                .getOrNull()
        },
        lastRunReport = lastRunReport,
    )
}

/** O editor das entradas de silêncio de um pacote. */
@Composable
internal fun SilenceRoute(app: ApkInfo, onDone: () -> Unit) {
    val initial = remember(app.packageName) { Silence.effective(app.packageName) ?: "" }
    SilenceEditorScreen(
        title = app.label,
        packageName = app.packageName,
        initialText = initial,
        onSave = { text ->
            Silence.save(app.packageName, text)
            onDone()
        },
        onReset = {
            // Apagar o arquivo devolve o pacote ao padrão de fábrica; o campo
            // passa a mostrar o que de fato vai rodar.
            Silence.reset(app.packageName)
            Silence.effective(app.packageName) ?: ""
        },
        onBack = onDone,
    )
}
