// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import dev.tessella.ui.theme.ColorMath
import dev.tessella.ui.theme.ThemePalette
import dev.tessella.ui.theme.ThemeSettings
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** As cores que um papel de parede usa, já derivadas do tema ativo. */
internal class WallColors(
    val top: Int,
    val bottom: Int,
    val primary: Int,
    val secondary: Int,
    /** 0..1: quanto as linhas luminosas brilham. */
    val glow: Float,
    val synthwave: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        other is WallColors && top == other.top && bottom == other.bottom &&
            primary == other.primary && secondary == other.secondary &&
            glow == other.glow && synthwave == other.synthwave

    override fun hashCode(): Int =
        ((((top * 31 + bottom) * 31 + primary) * 31 + secondary) * 31 + glow.hashCode()) * 31 + synthwave.hashCode()

    companion object {
        fun from(settings: ThemeSettings): WallColors {
            val p = ThemePalette.compute(settings)
            return WallColors(
                top = p.wallTop,
                bottom = p.wallBottom,
                primary = p.accent,
                secondary = p.secondary,
                glow = settings.glowIntensity.coerceIn(0f, 1f),
                synthwave = !settings.style.usesAccent,
            )
        }
    }
}

/**
 * Base dos papéis de parede. O contrato de desempenho é:
 *
 * - [onPrepare] roda quando o tamanho ou as cores mudam e pode alocar à
 *   vontade (Paths, shaders, FloatArrays, geometria pré-calculada);
 * - [onDraw] roda a cada quadro nos dinâmicos e **não aloca**: só reescreve
 *   arrays e Paths pré-alocados (`rewind`) e reconfigura Paints existentes.
 *
 * Desenha com o Canvas nativo, que aceita lotes (`drawLines`) e matrizes de
 * shader reutilizáveis sem criar objetos.
 */
internal abstract class WallpaperRenderer {
    protected var w = 0f
    protected var h = 0f

    /** 1/1000 da menor dimensão: escala de traço igual em tela cheia e miniatura. */
    protected var unit = 1f
    protected lateinit var colors: WallColors

    private val background = Paint()
    private val vignette = Paint()
    private var preparedFor: WallColors? = null
    private var preparedW = -1f
    private var preparedH = -1f

    fun prepare(width: Float, height: Float, wallColors: WallColors) {
        if (width == preparedW && height == preparedH && wallColors == preparedFor) return
        w = max(1f, width)
        h = max(1f, height)
        unit = min(w, h) / 1000f
        colors = wallColors
        background.shader = LinearGradient(0f, 0f, 0f, h, wallColors.top, wallColors.bottom, Shader.TileMode.CLAMP)
        vignette.shader = RadialGradient(
            w * 0.5f, h * 0.45f, hypot(w, h) * 0.62f,
            intArrayOf(0, 0, ColorMath.withAlpha(ColorMath.BLACK, 0.62f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        onPrepare()
        preparedW = width
        preparedH = height
        preparedFor = wallColors
    }

    fun draw(canvas: Canvas, time: Float) {
        LineBatch.viewport(w, h, max(8f, stroke(8f)))
        canvas.drawRect(0f, 0f, w, h, background)
        onDraw(canvas, time)
        canvas.drawRect(0f, 0f, w, h, vignette)
    }

    protected abstract fun onPrepare()
    protected abstract fun onDraw(canvas: Canvas, t: Float)

    // ------------------------------------------------------------ ajudantes

    /** Espessura de traço em px a partir de "milésimos da menor dimensão". */
    protected fun stroke(milli: Float): Float = max(0.6f, milli * unit)

    /** Multiplicador das linhas luminosas pela intensidade de brilho escolhida. */
    protected val gain: Float get() = 0.55f + 0.45f * colors.glow

    protected fun argbAlpha(color: Int, alpha: Float): Int = ColorMath.withAlpha(color, alpha)

    /**
     * Pincel de traço. Ponta reta de propósito: com 1–2 px a ponta redonda não
     * se vê, mas na GPU uma linha de ponta redonda vira um caminho genérico
     * tesselado na CPU, um por segmento, enquanto a de ponta reta é um
     * retângulo. Para pontos (drawPoints), use [pointPaint].
     */
    protected fun linePaint(color: Int, alpha: Float, widthMilli: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.BUTT
            strokeJoin = Paint.Join.ROUND
            strokeWidth = stroke(widthMilli)
            this.color = ColorMath.withAlpha(color, alpha)
        }

    /** Pincel de pontos redondos (drawPoints desenha cada um como um círculo). */
    protected fun pointPaint(color: Int, alpha: Float, widthMilli: Float): Paint =
        linePaint(color, alpha, widthMilli).apply { strokeCap = Paint.Cap.ROUND }

    protected fun fillPaint(color: Int, alpha: Float = 1f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = ColorMath.withAlpha(color, alpha)
        }
}

/** Lote de segmentos para um único `drawLines`; capacidade fixa, sem alocação por quadro. */
internal class LineBatch(capacitySegments: Int) {
    val points = FloatArray(capacitySegments * 4)
    var size = 0
        private set

    fun clear() {
        size = 0
    }

    fun add(x0: Float, y0: Float, x1: Float, y1: Float) {
        if (size + 4 > points.size) return
        // A segment wholly beyond one edge of the drawing never reaches a
        // pixel, but anti-aliased strokes still cost the render thread their
        // geometry. The perspective meshes are sized for the horizon, so
        // near the camera most of their segments are off screen.
        if ((x0 < minX && x1 < minX) || (x0 > maxX && x1 > maxX) ||
            (y0 < minY && y1 < minY) || (y0 > maxY && y1 > maxY)
        ) return
        points[size] = x0
        points[size + 1] = y0
        points[size + 2] = x1
        points[size + 3] = y1
        size += 4
    }

    fun flush(canvas: Canvas, paint: Paint) {
        if (size > 0) canvas.drawLines(points, 0, size, paint)
        size = 0
    }

    companion object {
        // The area being drawn, with a margin for stroke width. Wallpapers
        // draw on the main thread one at a time, so the renderer sets it
        // before each frame (a thumbnail and the full screen differ in size).
        private var minX = -Float.MAX_VALUE
        private var minY = -Float.MAX_VALUE
        private var maxX = Float.MAX_VALUE
        private var maxY = Float.MAX_VALUE

        fun viewport(width: Float, height: Float, margin: Float) {
            minX = -margin
            minY = -margin
            maxX = width + margin
            maxY = height + margin
        }
    }
}

/**
 * Câmera em perspectiva com guinada (yaw) em torno do eixo vertical e
 * arfagem (pitch). Projeta para tela sem alocar: o resultado fica em
 * [sx], [sy] e [depth].
 */
internal class Camera3 {
    var cx = 0f
    var cy = 0f
    var focal = 1f
    var distance = 5f
    private var cosYaw = 1f
    private var sinYaw = 0f
    private var cosPitch = 1f
    private var sinPitch = 0f

    var sx = 0f
        private set
    var sy = 0f
        private set
    var depth = 0f
        private set

    fun setAngles(yaw: Float, pitch: Float) {
        cosYaw = cos(yaw)
        sinYaw = sin(yaw)
        cosPitch = cos(pitch)
        sinPitch = sin(pitch)
    }

    /**
     * Projeta (x, y, z) do mundo (y para cima, z para longe da câmera).
     * Arfagem positiva = câmera olhando para baixo. Devolve false se o ponto
     * ficar atrás da câmera.
     */
    fun project(x: Float, y: Float, z: Float): Boolean {
        val rx = x * cosYaw + z * sinYaw
        val rz = -x * sinYaw + z * cosYaw
        val ry = y * cosPitch + rz * sinPitch
        val rz2 = -y * sinPitch + rz * cosPitch
        val d = rz2 + distance
        depth = d
        if (d < 0.05f) return false
        sx = cx + focal * rx / d
        sy = cy - focal * ry / d
        return true
    }
}

internal fun createRenderer(id: WallpaperId): WallpaperRenderer = when (id) {
    WallpaperId.TESSELLA_LATTICE -> TessellaLatticeRenderer()
    WallpaperId.HYPERBOLIC_GRID -> HyperbolicGridRenderer()
    WallpaperId.VORONOI_PRISM -> VoronoiPrismRenderer()
    WallpaperId.ORBITAL_MONOLITH -> OrbitalMonolithRenderer()
    WallpaperId.SYNTH_HORIZON -> SynthHorizonRenderer()
    WallpaperId.GOLDEN_RATIO_BLUEPRINT -> GoldenBlueprintRenderer()
    WallpaperId.OBSIDIAN_FACETS -> ObsidianFacetsRenderer()
    WallpaperId.CATENARY_ARCH -> CatenaryArchRenderer()
    WallpaperId.ISOMETRIC_MEGASTRUCTURE -> IsometricMegastructureRenderer()
    WallpaperId.EUCLID_HORIZON -> EuclidHorizonRenderer()
}
