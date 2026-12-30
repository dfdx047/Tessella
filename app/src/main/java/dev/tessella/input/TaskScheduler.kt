// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.input

/** Tarefa agendada que pode ser cancelada. */
fun interface Cancellable {
    fun cancel()
}

/**
 * Relógio e temporizador do motor. No aparelho é um Handler na thread principal
 * (uptimeMillis); nos testes, um relógio manual que avança sob comando.
 * Tudo roda numa thread só: as tarefas são chamadas na mesma thread dos eventos.
 */
interface TaskScheduler {
    fun now(): Long
    fun schedule(delayMs: Long, task: () -> Unit): Cancellable
}

/**
 * Agendador manual e determinístico (usado pelos testes; útil também em
 * prévias). [advanceBy] roda, em ordem de horário, tudo o que vencer.
 */
class ManualScheduler(start: Long = 0L) : TaskScheduler {
    private var time = start
    private var seq = 0L

    private data class Entry(val at: Long, val seq: Long, val task: () -> Unit) {
        var cancelled = false
    }

    private val queue = java.util.PriorityQueue<Entry>(compareBy<Entry>({ it.at }, { it.seq }))

    override fun now(): Long = time

    override fun schedule(delayMs: Long, task: () -> Unit): Cancellable {
        val e = Entry(time + delayMs.coerceAtLeast(0), seq++, task)
        queue.add(e)
        return Cancellable { e.cancelled = true }
    }

    fun advanceBy(ms: Long) = advanceTo(time + ms)

    fun advanceTo(target: Long) {
        while (true) {
            val next = queue.peek() ?: break
            if (next.at > target) break
            queue.poll()
            time = maxOf(time, next.at)
            if (!next.cancelled) next.task()
        }
        time = maxOf(time, target)
    }

    val pending: Int get() = queue.count { !it.cancelled }
}
