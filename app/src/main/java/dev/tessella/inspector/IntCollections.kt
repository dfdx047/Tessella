// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.inspector

/**
 * Coleções primitivas mínimas para o índice de funções: guardam endereços de 32 bits como
 * "chaves" (`addr xor Int.MIN_VALUE`), de modo que a ordem com sinal das chaves é a ordem sem
 * sinal dos endereços. Evitam boxing quando há milhões de alvos de desvio.
 */
internal object AddrKey {
    fun of(addr: Long): Int = addr.toInt() xor Int.MIN_VALUE
    fun addr(key: Int): Long = (key xor Int.MIN_VALUE).toLong() and 0xFFFFFFFFL
}

internal class IntList(initial: Int = 16) {
    var data = IntArray(maxOf(initial, 4))
        private set
    var size = 0
        private set

    fun add(v: Int) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    operator fun get(i: Int) = data[i]

    fun clear() {
        size = 0
    }

    /** Ordena e remove duplicatas no lugar. */
    fun sortUnique() {
        java.util.Arrays.sort(data, 0, size)
        var w = 0
        for (r in 0 until size) if (w == 0 || data[w - 1] != data[r]) data[w++] = data[r]
        size = w
    }

    fun toArray(): IntArray = data.copyOf(size)
}

/** Conjunto de Int com endereçamento aberto; [EMPTY] não pode ser inserido. */
internal class IntHashSet(expected: Int = 64) {
    private var table: IntArray
    private var count = 0

    init {
        var cap = 16
        while (cap < expected * 2 && cap < (1 shl 30)) cap = cap shl 1
        table = IntArray(cap) { EMPTY }
    }

    val size get() = count

    fun add(v: Int): Boolean {
        if (v == EMPTY) return false
        if ((count + 1) * 2 > table.size) grow()
        return insert(table, v).also { if (it) count++ }
    }

    operator fun contains(v: Int): Boolean {
        if (v == EMPTY) return false
        val mask = table.size - 1
        var i = mix(v) and mask
        while (true) {
            val t = table[i]
            if (t == EMPTY) return false
            if (t == v) return true
            i = (i + 1) and mask
        }
    }

    private fun insert(tab: IntArray, v: Int): Boolean {
        val mask = tab.size - 1
        var i = mix(v) and mask
        while (true) {
            val t = tab[i]
            if (t == EMPTY) {
                tab[i] = v
                return true
            }
            if (t == v) return false
            i = (i + 1) and mask
        }
    }

    private fun grow() {
        val n = IntArray(table.size * 2) { EMPTY }
        for (t in table) if (t != EMPTY) insert(n, t)
        table = n
    }

    private fun mix(v: Int): Int {
        var h = v * -0x61c88647
        h = h xor (h ushr 16)
        return h
    }

    companion object {
        const val EMPTY = Int.MAX_VALUE // chave do endereço 0xFFFFFFFF, nunca uma entrada válida
    }
}
