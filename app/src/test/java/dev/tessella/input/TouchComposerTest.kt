// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TouchComposerTest {
    private var clock = 100L
    private val events = mutableListOf<SyntheticTouch>()
    private val composer = TouchComposer({ clock }) { events += it }

    private fun actions() = events.map { it.action }

    @Test
    fun allocatorHandsOutLowestFreeIdWithinRange() {
        val a = PointerAllocator(10, 12)
        assertEquals(10, a.acquire())
        assertEquals(11, a.acquire())
        assertEquals(12, a.acquire())
        assertNull(a.acquire())
        a.release(11)
        assertEquals(11, a.acquire())
        a.release(99) // fora do intervalo: ignorado
        assertEquals(3, a.count)
    }

    @Test
    fun syntheticSequenceIsDownPointerDownMovePointerUpUp() {
        val a = composer.syntheticDown(10f, 20f)!!
        clock = 110
        val b = composer.syntheticDown(30f, 40f)!!
        composer.syntheticMove(a, 11f, 21f)
        composer.syntheticMove(b, 31f, 41f)
        composer.flush()
        composer.syntheticUp(a)
        composer.syntheticUp(b)

        assertEquals(
            listOf(TouchAction.DOWN, TouchAction.POINTER_DOWN, TouchAction.MOVE, TouchAction.POINTER_UP, TouchAction.UP),
            actions(),
        )
        assertEquals(0, a)
        assertEquals(1, b)
        // POINTER_DOWN aponta o dedo novo pelo índice.
        assertEquals(1, events[1].actionIndex)
        assertEquals(b, events[1].actionPointerId)
        // MOVE leva todos os dedos, numa só emissão.
        assertEquals(listOf(PointerSample(a, 11f, 21f), PointerSample(b, 31f, 41f)), events[2].pointers)
        // POINTER_UP ainda contém o dedo que sai; UP tem só o último.
        assertEquals(0, events[3].actionIndex)
        assertEquals(2, events[3].pointers.size)
        assertEquals(listOf(b), events[4].pointers.map { it.id })
        // downTime é o do primeiro DOWN em todo o gesto.
        events.forEach { assertEquals(100L, it.downTime) }
        assertEquals(0, composer.syntheticCount)
    }

    @Test
    fun moveWithoutChangeEmitsNothing() {
        val a = composer.syntheticDown(1f, 1f)!!
        composer.syntheticMove(a, 1f, 1f)
        composer.flush()
        composer.flush()
        assertEquals(listOf(TouchAction.DOWN), actions())
    }

    @Test
    fun pendingMoveIsFlushedBeforeANewPointer() {
        val a = composer.syntheticDown(1f, 1f)!!
        composer.syntheticMove(a, 5f, 5f)
        composer.syntheticDown(9f, 9f)
        assertEquals(listOf(TouchAction.DOWN, TouchAction.MOVE, TouchAction.POINTER_DOWN), actions())
    }

    @Test
    fun realAndSyntheticShareOneStreamWithoutIdClash() {
        // Dedo real primeiro (id do host 0), depois um sintético.
        composer.realDown(0, 5f, 5f)
        val s = composer.syntheticDown(50f, 50f)!!
        composer.realMove(0, 6f, 6f)
        composer.flush()
        composer.realUp(0) // o host diz UP, mas o sintético segue: vira POINTER_UP
        clock = 200
        composer.realDown(3, 7f, 7f) // novo dedo real entra com o sintético ativo
        composer.syntheticUp(s)
        composer.realUp(3)

        assertEquals(
            listOf(
                TouchAction.DOWN, TouchAction.POINTER_DOWN, TouchAction.MOVE, TouchAction.POINTER_UP,
                TouchAction.POINTER_DOWN, TouchAction.POINTER_UP, TouchAction.UP,
            ),
            actions(),
        )
        assertEquals(0, events[0].actionPointerId)
        assertEquals(s, events[1].actionPointerId)
        // IDs reais e sintéticos ocupam os menores inteiros compactos, ordenados por id.
        assertEquals(listOf(0, s), events[2].pointers.map { it.id })
        assertEquals(0, events[4].actionPointerId)
        assertEquals(0, events[4].actionIndex)
        // O gesto nunca terminou, então o downTime é o do primeiro DOWN.
        assertEquals(100L, events[6].downTime)
    }

    @Test
    fun realAndSyntheticReuseLowestCompactIdsInAndroid2xRange() {
        val s0 = composer.syntheticDown(10f, 10f)!!
        composer.realDown(100, 20f, 20f)
        val s1 = composer.syntheticDown(30f, 30f)!!
        composer.syntheticUp(s0)
        composer.realDown(200, 40f, 40f)
        assertEquals(0, s0)
        assertEquals(2, s1)
        assertEquals(listOf(0, 1, 2), composer.let { listOf(it.position(0)?.id, it.position(1)?.id, it.position(2)?.id) })
    }

    @Test
    fun realCancelWithoutSyntheticIsCancel() {
        composer.realDown(0, 1f, 1f)
        composer.realDown(1, 2f, 2f)
        composer.realCancel()
        assertEquals(listOf(TouchAction.DOWN, TouchAction.POINTER_DOWN, TouchAction.CANCEL), actions())
        assertEquals(0, composer.activeCount)
    }

    @Test
    fun realCancelWithSyntheticKeepsSyntheticGesture() {
        val s = composer.syntheticDown(1f, 1f)!!
        composer.realDown(0, 2f, 2f)
        composer.realCancel()
        assertEquals(listOf(TouchAction.DOWN, TouchAction.POINTER_DOWN, TouchAction.POINTER_UP), actions())
        assertEquals(listOf(s), composer.position(s)?.let { listOf(it.id) })
        composer.cancelSynthetic()
        assertEquals(TouchAction.UP, events.last().action)
    }

    @Test
    fun exhaustedSyntheticIdsReturnNull() {
        val max = TouchComposer.MAX_POINTER_ID + 1
        repeat(max) { composer.syntheticDown(it.toFloat(), 0f)!! }
        assertNull(composer.syntheticDown(0f, 0f))
        assertEquals(TouchComposer.MAX_POINTER_ID, events.last().actionPointerId)
    }
}
