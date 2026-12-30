// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

/*
 * Modelo de controles por jogo. Puro Kotlin: nada de tipos Android aqui, para
 * que o perfil, o JSON e o motor de mapeamento rodem nos testes JVM.
 *
 * Coordenadas de alvo de toque são normalizadas (0..1) sobre a resolução
 * virtual do jogo; as do overlay são normalizadas sobre o contêiner (a tela).
 */

/** Como os eventos físicos chegam ao jogo. */
enum class ControlMode {
    /** Eventos físicos vão ao jogo como estão (com a tabela de remapeamento). */
    PASSTHROUGH,

    /** Eventos físicos com vínculo viram toques sintéticos e não chegam como tecla. */
    TOUCH_MAPPING,

    /** As duas coisas: toque sintético e a tecla (remapeada) ao mesmo tempo. */
    BOTH,
}

/** Fontes analógicas. DPAD junta as quatro setas (teclas ou HAT) num vetor digital. */
enum class AxisSource {
    LEFT_STICK, RIGHT_STICK, DPAD, L2, R2;

    val isStick: Boolean get() = this == LEFT_STICK || this == RIGHT_STICK || this == DPAD
    val isTrigger: Boolean get() = this == L2 || this == R2
}

enum class CurveType { LINEAR, QUADRATIC, CUBIC, CUSTOM }

/** Ajustes de um analógico ou gatilho. Use [sanitized] antes de confiar nos valores. */
data class AxisSettings(
    val deadzone: Float = DEFAULT_DEADZONE,
    val curve: CurveType = CurveType.LINEAR,
    /** Expoente usado só com [CurveType.CUSTOM]. */
    val exponent: Float = 1.5f,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val sensitivity: Float = 1f,
    val sensitivityX: Float = 1f,
    val sensitivityY: Float = 1f,
) {
    /** Expoente efetivo da curva. */
    val effectiveExponent: Float
        get() = when (curve) {
            CurveType.LINEAR -> 1f
            CurveType.QUADRATIC -> 2f
            CurveType.CUBIC -> 3f
            CurveType.CUSTOM -> exponent.finiteOr(1f).coerceIn(EXPONENT_MIN, EXPONENT_MAX)
        }

    fun sanitized(): AxisSettings = copy(
        deadzone = deadzone.finiteOr(DEFAULT_DEADZONE).coerceIn(0f, DEADZONE_MAX),
        exponent = exponent.finiteOr(1.5f).coerceIn(EXPONENT_MIN, EXPONENT_MAX),
        sensitivity = sensitivity.finiteOr(1f).coerceIn(SENSITIVITY_MIN, SENSITIVITY_MAX),
        sensitivityX = sensitivityX.finiteOr(1f).coerceIn(SENSITIVITY_MIN, SENSITIVITY_MAX),
        sensitivityY = sensitivityY.finiteOr(1f).coerceIn(SENSITIVITY_MIN, SENSITIVITY_MAX),
    )

    companion object {
        const val DEFAULT_DEADZONE = 0.12f
        const val DEADZONE_MAX = 0.5f
        const val EXPONENT_MIN = 0.3f
        const val EXPONENT_MAX = 5f
        const val SENSITIVITY_MIN = 0.1f
        const val SENSITIVITY_MAX = 3f
    }
}

/** O que dispara um vínculo de toque. */
sealed interface BindingSource {
    data class Key(val keyCode: Int) : BindingSource
    data class Axis(val axis: AxisSource) : BindingSource
}

enum class TargetType { TAP, HOLD, SWIPE, VIRTUAL_STICK, CAMERA_DRAG, TOGGLE }

/**
 * Alvo de toque em coordenadas normalizadas do jogo.
 *
 * Um único tipo com todos os parâmetros: o editor troca o [type] sem perder o
 * ponto, e o JSON grava só o que o tipo usa.
 * - TAP: aperta = down, solta = up (contato mínimo de [TAP_MIN_MS]).
 * - HOLD: igual ao TAP, mas o dedo fica ao menos [holdMs] (toque longo).
 * - SWIPE: de (x,y) para (x2,y2) em [durationMs]; soltar não interrompe.
 * - VIRTUAL_STICK: centro (x,y) e [radius]; o analógico arrasta o dedo em volta.
 * - CAMERA_DRAG: âncora (x,y); o analógico arrasta o dedo a [speed] por segundo
 *   e o recentra ao passar de [radius] (olhar em jogos de câmera por toque).
 * - TOGGLE: cada aperto alterna entre dedo pousado e levantado.
 *
 * [radius] é fração do lado menor do jogo, para o círculo continuar redondo.
 */
data class TouchTarget(
    val type: TargetType,
    val x: Float,
    val y: Float,
    val x2: Float = x,
    val y2: Float = y,
    val durationMs: Int = 250,
    val radius: Float = 0.12f,
    val speed: Float = 0.6f,
    val holdMs: Int = 500,
    val recenter: Boolean = true,
) {
    fun sanitized(): TouchTarget = copy(
        x = x.unit(), y = y.unit(), x2 = x2.unit(), y2 = y2.unit(),
        durationMs = durationMs.coerceIn(DURATION_MIN, DURATION_MAX),
        radius = radius.finiteOr(0.12f).coerceIn(RADIUS_MIN, RADIUS_MAX),
        speed = speed.finiteOr(0.6f).coerceIn(SPEED_MIN, SPEED_MAX),
        holdMs = holdMs.coerceIn(0, HOLD_MAX),
    )

    companion object {
        const val TAP_MIN_MS = 40L
        const val DURATION_MIN = 16
        const val DURATION_MAX = 5000
        const val RADIUS_MIN = 0.02f
        const val RADIUS_MAX = 0.5f
        const val SPEED_MIN = 0.05f
        const val SPEED_MAX = 5f
        const val HOLD_MAX = 5000
    }
}

data class TouchBinding(
    val id: String,
    val source: BindingSource,
    val target: TouchTarget,
)

enum class OverlayKind { BUTTON, STICK }

/** O que um controle na tela emite. */
sealed interface OverlayEmit {
    /** Uma tecla (botão) ou, num analógico, a tecla enquanto inclinado. */
    data class Key(val keyCode: Int) : OverlayEmit

    /** Aciona um vínculo de toque; num analógico, alimenta VIRTUAL_STICK/CAMERA_DRAG. */
    data class Binding(val bindingId: String) : OverlayEmit

    /** Analógico da tela que emite as quatro setas do D-pad. */
    data object Dpad : OverlayEmit
}

/**
 * Controle desenhado sobre o jogo. Posição normalizada sobre o contêiner
 * (centro do controle); [opacity] sempre em 0..1.
 */
data class OverlayElement(
    val id: String,
    val kind: OverlayKind,
    val x: Float,
    val y: Float,
    val scale: Float = 1f,
    val opacity: Float = 0.6f,
    val label: String = "",
    val emit: OverlayEmit,
) {
    fun sanitized(): OverlayElement = copy(
        x = x.unit(), y = y.unit(),
        scale = scale.finiteOr(1f).coerceIn(SCALE_MIN, SCALE_MAX),
        opacity = opacity.finiteOr(0.6f).coerceIn(0f, 1f),
        label = label.take(LABEL_MAX),
    )

    companion object {
        const val SCALE_MIN = 0.4f
        const val SCALE_MAX = 3f
        const val LABEL_MAX = 16
    }
}

data class OverlayLayout(
    val visible: Boolean = true,
    val elements: List<OverlayElement> = emptyList(),
)

/** Tudo o que um preset guarda: a configuração ativa de um jogo. */
data class ControlSetup(
    val mode: ControlMode = ControlMode.PASSTHROUGH,
    /** Tecla física → tecla entregue ao jogo (modos PASSTHROUGH e BOTH). */
    val remap: Map<Int, Int> = emptyMap(),
    val axes: Map<AxisSource, AxisSettings> = emptyMap(),
    val bindings: List<TouchBinding> = emptyList(),
    val overlay: OverlayLayout = OverlayLayout(),
) {
    fun axis(source: AxisSource): AxisSettings = axes[source] ?: AxisSettings()

    fun binding(id: String): TouchBinding? = bindings.firstOrNull { it.id == id }

    fun sanitized(): ControlSetup = copy(
        axes = axes.mapValues { it.value.sanitized() },
        bindings = bindings.distinctBy { it.id }.map { it.copy(target = it.target.sanitized()) },
        overlay = overlay.copy(elements = overlay.elements.distinctBy { it.id }.map { it.sanitized() }),
    )
}

data class Preset(val name: String, val setup: ControlSetup)

/** Perfil de um jogo: configuração ativa e presets salvos. */
data class ControlProfile(
    val setup: ControlSetup = ControlSetup(),
    val presets: List<Preset> = emptyList(),
) {
    companion object {
        const val VERSION = 1
    }
}

internal fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

internal fun Float.unit(): Float = finiteOr(0.5f).coerceIn(0f, 1f)

/** Códigos de tecla Android usados pelo núcleo (mesmos valores de KeyEvent). */
object GamepadCodes {
    const val BACK = 4
    const val DPAD_UP = 19
    const val DPAD_DOWN = 20
    const val DPAD_LEFT = 21
    const val DPAD_RIGHT = 22
    const val DPAD_CENTER = 23
    const val ENTER = 66
    const val BUTTON_A = 96
    const val BUTTON_B = 97
    const val BUTTON_C = 98
    const val BUTTON_X = 99
    const val BUTTON_Y = 100
    const val BUTTON_Z = 101
    const val BUTTON_L1 = 102
    const val BUTTON_R1 = 103
    const val BUTTON_L2 = 104
    const val BUTTON_R2 = 105
    const val BUTTON_THUMBL = 106
    const val BUTTON_THUMBR = 107
    const val BUTTON_START = 108
    const val BUTTON_SELECT = 109
    const val BUTTON_MODE = 110

    fun isDpad(code: Int): Boolean = code in DPAD_UP..DPAD_RIGHT

    /** Botões que o painel de teste e o editor mostram, na ordem de exibição. */
    val STANDARD_BUTTONS = intArrayOf(
        BUTTON_A, BUTTON_B, BUTTON_X, BUTTON_Y, BUTTON_L1, BUTTON_R1, BUTTON_L2, BUTTON_R2,
        BUTTON_THUMBL, BUTTON_THUMBR, BUTTON_SELECT, BUTTON_START,
        DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT,
    )
}
