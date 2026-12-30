// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

/** Ações de toque, com os mesmos significados das de MotionEvent. */
enum class TouchAction(val androidAction: Int) {
    DOWN(0), UP(1), MOVE(2), CANCEL(3), POINTER_DOWN(5), POINTER_UP(6),
}

/** Um dedo numa amostra: id estável durante o contato e posição em pixels do jogo. */
data class PointerSample(val id: Int, val x: Float, val y: Float)

/**
 * Um evento de toque como dado puro. [pointers] traz todos os dedos ativos,
 * ordenados por id (inclui o que está saindo num UP/POINTER_UP);
 * [actionIndex] é o índice do dedo da ação nessa lista.
 */
data class SyntheticTouch(
    val action: TouchAction,
    val actionIndex: Int,
    val pointers: List<PointerSample>,
    val downTime: Long,
    val eventTime: Long,
) {
    val actionPointerId: Int get() = pointers[actionIndex].id
}

/** Alocador de ids de dedo num intervalo fechado: sempre o menor livre. */
class PointerAllocator(private val first: Int, private val last: Int) {
    private val used = java.util.BitSet()

    fun acquire(): Int? {
        val bit = used.nextClearBit(0)
        if (first + bit > last) return null
        used.set(bit)
        return first + bit
    }

    fun release(id: Int) {
        if (id in first..last) used.clear(id - first)
    }

    fun inUse(id: Int): Boolean = id in first..last && used[id - first]

    val count: Int get() = used.cardinality()

    fun clear() = used.clear()
}

/**
 * Compõe um único fluxo multitoque com dedos sintéticos (do controle) e reais
 * (da tela), para o jogo ver uma sequência coerente: o primeiro dedo é DOWN, os
 * seguintes POINTER_DOWN com índice, todo MOVE carrega todos os dedos, os que
 * saem são POINTER_UP e o último é UP. O downTime vale do primeiro DOWN até o
 * UP final.
 *
 * Ids: reais e sintéticos compartilham o menor intervalo livre em 0..31 para não
 * estourar o limite de índice de ponteiros em jogos legados (Android 2.x) que
 * assumem IDs baixos e compactos. Movimentos se acumulam até [flush], que emite
 * um só MOVE.
 */
class TouchComposer(
    private val clock: () -> Long,
    private val sink: (SyntheticTouch) -> Unit,
) {
    private val pointers = java.util.TreeMap<Int, PointerSample>()
    private val allocator = PointerAllocator(0, MAX_POINTER_ID)
    private val syntheticIds = HashSet<Int>()
    private val realIds = HashMap<Int, Int>()
    private var downTime = 0L
    private var dirty = false

    val syntheticCount: Int get() = syntheticIds.size
    val realCount: Int get() = realIds.size
    val activeCount: Int get() = pointers.size

    fun position(id: Int): PointerSample? = pointers[id]

    // --- sintéticos ---

    /** Pousa um dedo sintético; null se não há id livre. */
    fun syntheticDown(x: Float, y: Float): Int? {
        val id = allocator.acquire() ?: return null
        syntheticIds += id
        add(id, x, y)
        return id
    }

    fun syntheticMove(id: Int, x: Float, y: Float) {
        if (id !in syntheticIds) return
        move(id, x, y)
    }

    fun syntheticUp(id: Int) {
        if (!syntheticIds.remove(id)) return
        remove(id)
        allocator.release(id)
    }

    /** Levanta todos os dedos sintéticos (abrir o editor, trocar de perfil). */
    fun cancelSynthetic() {
        flush()
        for (id in syntheticIds.toList()) syntheticUp(id)
    }

    // --- reais (ids do host) ---

    fun realDown(hostId: Int, x: Float, y: Float) {
        if (hostId in realIds) {
            realMove(hostId, x, y)
            flush()
            return
        }
        val id = allocator.acquire() ?: return
        realIds[hostId] = id
        add(id, x, y)
    }

    fun realMove(hostId: Int, x: Float, y: Float) {
        val id = realIds[hostId] ?: return
        move(id, x, y)
    }

    fun realUp(hostId: Int) {
        val id = realIds.remove(hostId) ?: return
        remove(id)
        allocator.release(id)
    }

    /**
     * Gesto real cancelado. Sem dedos sintéticos, o jogo recebe CANCEL; com
     * eles, os reais saem um a um como POINTER_UP e o gesto sintético segue.
     */
    fun realCancel() {
        if (realIds.isEmpty()) return
        if (syntheticIds.isEmpty()) {
            emit(TouchAction.CANCEL, 0)
            pointers.clear()
            realIds.clear()
            allocator.clear()
            dirty = false
        } else {
            flush()
            for (host in realIds.keys.toList()) realUp(host)
        }
    }

    /** Emite um MOVE se algum dedo andou desde o último evento. */
    fun flush() {
        if (dirty && pointers.isNotEmpty()) emit(TouchAction.MOVE, 0)
        dirty = false
    }

    private fun move(id: Int, x: Float, y: Float) {
        val old = pointers[id] ?: return
        if (old.x == x && old.y == y) return
        pointers[id] = PointerSample(id, x, y)
        dirty = true
    }

    private fun add(id: Int, x: Float, y: Float) {
        flush()
        val first = pointers.isEmpty()
        if (first) downTime = clock()
        pointers[id] = PointerSample(id, x, y)
        if (first) emit(TouchAction.DOWN, 0) else emit(TouchAction.POINTER_DOWN, pointers.headMap(id).size)
    }

    private fun remove(id: Int) {
        if (id !in pointers) return
        flush()
        if (pointers.size == 1) emit(TouchAction.UP, 0) else emit(TouchAction.POINTER_UP, pointers.headMap(id).size)
        pointers.remove(id)
    }

    private fun emit(action: TouchAction, index: Int) {
        sink(SyntheticTouch(action, index, pointers.values.toList(), downTime, clock()))
    }

    companion object {
        const val MAX_POINTER_ID = 31
    }
}
