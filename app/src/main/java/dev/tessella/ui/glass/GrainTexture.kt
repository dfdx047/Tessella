// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.random.Random

/**
 * Granulação do vidro fosco: um ladrilho de ruído de 128 px gerado uma única
 * vez por processo e repetido por um `BitmapShader`. Nada é recalculado por
 * quadro; o pincel é o mesmo objeto para todos os painéis.
 */
internal object GrainTexture {
    private const val SIZE = 128

    val brush: ShaderBrush by lazy {
        val random = Random(0x7E55E11A)
        val pixels = IntArray(SIZE * SIZE) {
            // Metade dos grãos clareia, metade escurece: a média fica neutra.
            val light = random.nextBoolean()
            val a = (random.nextFloat() * random.nextFloat() * 70f).toInt().coerceIn(0, 255)
            val c = if (light) 0xFFFFFF else 0x000000
            (a shl 24) or c
        }
        val bitmap = Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
        ShaderBrush(BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT))
    }
}
