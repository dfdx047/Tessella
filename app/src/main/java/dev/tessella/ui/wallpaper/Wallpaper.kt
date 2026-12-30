// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.tessella.runtime.R
import dev.tessella.ui.theme.ThemeSettings
import kotlinx.coroutines.isActive

/**
 * Desenha o papel de parede [id] com as cores do tema [settings].
 *
 * Desempenho: o tempo dos dinâmicos vem de `withFrameNanos` e vai para um
 * estado lido **só na fase de desenho**, então não há recomposição por
 * quadro; a geometria é preparada no `drawWithCache` e o desenho por quadro
 * não aloca (ver [WallpaperRenderer]). O papel de parede tem camada própria
 * (`graphicsLayer`): o estático é gravado uma vez e reaproveitado, e o
 * dinâmico só regrava a própria camada.
 *
 * Com [animate] falso, escala de animação do sistema em 0 ou economia de
 * bateria ligada, mostra um quadro parado (bem escolhido) dos dinâmicos.
 */
@Composable
fun Wallpaper(
    id: WallpaperId,
    settings: ThemeSettings,
    modifier: Modifier = Modifier,
    animate: Boolean = settings.animateWallpaper,
) {
    val colors = remember(settings.style, settings.accent, settings.synthPrimary, settings.synthSecondary, settings.glowIntensity) {
        WallColors.from(settings)
    }
    val renderer = remember(id) { createRenderer(id) }
    val motionAllowed = rememberSystemMotionAllowed()
    val running = animate && id.animated && motionAllowed
    val clock = remember { WallpaperClock() }
    if (running) {
        LaunchedEffect(clock) { clock.run() }
    }
    val time = clock.time
    Spacer(
        modifier
            .clipToBounds()
            .graphicsLayer()
            .drawWithCache {
                renderer.prepare(size.width, size.height, colors)
                onDrawBehind {
                    val t = if (running) time.floatValue else STILL_FRAME_SECONDS
                    drawIntoCanvas { renderer.draw(it.nativeCanvas, t) }
                }
            },
    )
}

/** O instante usado como quadro parado: uma pose equilibrada de cada cena. */
private const val STILL_FRAME_SECONDS = 14f

/**
 * Intervalo mínimo entre dois quadros do papel de parede: 30 Hz, com folga
 * para o vsync de 60 Hz não cair a 20 (16,6 ms × 2 = 33,3 ms > 30 ms).
 */
private const val MIN_TICK_NANOS = 30_000_000L

/** Volta do relógio: evita perda de precisão do Float em sessões longas. */
private const val CLOCK_WRAP_SECONDS = 7200.0

/**
 * Relógio dos papéis de parede. O callback de quadro é criado uma vez, e o
 * tempo continua de onde parou quando a animação é retomada.
 */
@Stable
internal class WallpaperClock {
    val time: MutableFloatState = mutableFloatStateOf(0f)
    private var startNanos = Long.MIN_VALUE
    private var resumeAt = 0.0

    private var lastTickNanos = Long.MIN_VALUE

    // The scenes move slowly: 30 updates a second look the same as 60 and
    // halve the render thread's work. A frame without a new time draws
    // nothing, since the time is the only state the drawing reads.
    private val onFrame: (Long) -> Unit = { nanos ->
        if (startNanos == Long.MIN_VALUE) startNanos = nanos - (resumeAt * 1e9).toLong()
        if (lastTickNanos == Long.MIN_VALUE || nanos - lastTickNanos >= MIN_TICK_NANOS) {
            lastTickNanos = nanos
            val seconds = ((nanos - startNanos) / 1e9) % CLOCK_WRAP_SECONDS
            time.floatValue = seconds.toFloat()
        }
    }

    suspend fun run() {
        startNanos = Long.MIN_VALUE
        lastTickNanos = Long.MIN_VALUE
        resumeAt = time.floatValue.toDouble()
        while (kotlin.coroutines.coroutineContext.isActive) {
            withFrameNanos(onFrame)
        }
    }
}

/**
 * Se o sistema permite movimento: escala de animação diferente de zero e
 * economia de bateria desligada. Acompanha as mudanças enquanto há algum
 * papel de parede na tela; um único receptor serve a todos (a galeria tem
 * dez miniaturas).
 */
@Composable
fun rememberSystemMotionAllowed(): Boolean {
    val context = LocalContext.current.applicationContext
    DisposableEffect(context) {
        SystemMotion.acquire(context)
        onDispose { SystemMotion.release(context) }
    }
    return SystemMotion.allowed.value
}

/** Observa escala de animação e economia de bateria; só na thread principal. */
private object SystemMotion {
    val allowed = mutableStateOf(true)
    private var users = 0
    private var receiver: BroadcastReceiver? = null
    private var observer: ContentObserver? = null

    fun acquire(context: Context) {
        users++
        if (users > 1) return
        allowed.value = query(context)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                allowed.value = query(context)
            }
        }
        val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                allowed.value = query(context)
            }
        }
        try {
            ContextCompat.registerReceiver(
                context, r,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiver = r
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, o,
            )
            observer = o
        } catch (_: Exception) {
            // Sem observação o valor lido agora continua valendo.
        }
    }

    fun release(context: Context) {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        observer?.let { runCatching { context.contentResolver.unregisterContentObserver(it) } }
        receiver = null
        observer = null
    }

    private fun query(context: Context): Boolean {
        val scale = try {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        } catch (_: Exception) {
            1f
        }
        val powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        return scale > 0f && !powerSave
    }
}

/** Nome próprio do papel de parede (igual em todos os idiomas). */
@get:StringRes
val WallpaperId.nameRes: Int
    get() = when (this) {
        WallpaperId.TESSELLA_LATTICE -> R.string.wallpaper_tessella_lattice
        WallpaperId.HYPERBOLIC_GRID -> R.string.wallpaper_hyperbolic_grid
        WallpaperId.VORONOI_PRISM -> R.string.wallpaper_voronoi_prism
        WallpaperId.ORBITAL_MONOLITH -> R.string.wallpaper_orbital_monolith
        WallpaperId.SYNTH_HORIZON -> R.string.wallpaper_synth_horizon
        WallpaperId.GOLDEN_RATIO_BLUEPRINT -> R.string.wallpaper_golden_ratio_blueprint
        WallpaperId.OBSIDIAN_FACETS -> R.string.wallpaper_obsidian_facets
        WallpaperId.CATENARY_ARCH -> R.string.wallpaper_catenary_arch
        WallpaperId.ISOMETRIC_MEGASTRUCTURE -> R.string.wallpaper_isometric_megastructure
        WallpaperId.EUCLID_HORIZON -> R.string.wallpaper_euclid_horizon
    }

/** Descrição curta, traduzida. */
@get:StringRes
val WallpaperId.descriptionRes: Int
    get() = when (this) {
        WallpaperId.TESSELLA_LATTICE -> R.string.wallpaper_tessella_lattice_desc
        WallpaperId.HYPERBOLIC_GRID -> R.string.wallpaper_hyperbolic_grid_desc
        WallpaperId.VORONOI_PRISM -> R.string.wallpaper_voronoi_prism_desc
        WallpaperId.ORBITAL_MONOLITH -> R.string.wallpaper_orbital_monolith_desc
        WallpaperId.SYNTH_HORIZON -> R.string.wallpaper_synth_horizon_desc
        WallpaperId.GOLDEN_RATIO_BLUEPRINT -> R.string.wallpaper_golden_ratio_blueprint_desc
        WallpaperId.OBSIDIAN_FACETS -> R.string.wallpaper_obsidian_facets_desc
        WallpaperId.CATENARY_ARCH -> R.string.wallpaper_catenary_arch_desc
        WallpaperId.ISOMETRIC_MEGASTRUCTURE -> R.string.wallpaper_isometric_megastructure_desc
        WallpaperId.EUCLID_HORIZON -> R.string.wallpaper_euclid_horizon_desc
    }
