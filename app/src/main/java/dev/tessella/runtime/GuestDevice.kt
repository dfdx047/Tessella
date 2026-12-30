// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.runtime

import android.content.Context
import android.os.Build

/**
 * O aparelho que um jogo enxerga.
 *
 * Jogos de 2012-2013 (os da Gameloft, por exemplo) escolhem dados de
 * interface e qualidade por uma tabela de modelos (GT-I9300 →
 * gameswf_i9300.gla); um modelo moderno cai no caso genérico. O lado nativo
 * do container já se apresenta como um Samsung (ver
 * guest_properties.cpp); o lado Java, até aqui, devolvia o modelo deste
 * aparelho. Um perfil escolhido aqui vale para os dois lados: os campos de
 * android.os.Build (no processo do jogo) e as propriedades ro.product.*.
 *
 * Nenhum dado de conta ou identificador é falsificado: só o nome do modelo.
 */
object GuestDevice {
    private const val PREFS = "tessella.device"

    enum class Profile(
        val stored: String,
        val manufacturer: String,
        val brand: String,
        val model: String,
        val device: String,
        val product: String,
        val board: String,
    ) {
        /** O modelo deste aparelho no lado Java; o perfil do container no nativo. */
        REAL("real", "", "", "", "", "", ""),

        /** Galaxy J5 (2015): o mesmo aparelho que o lado nativo já descreve. */
        GALAXY_J5("j5", "samsung", "samsung", "SM-J500F", "j5lte", "j5ltexx", "msm8916"),

        /** Galaxy S III: o topo de linha que os jogos de 2012-2013 conhecem. */
        GALAXY_S3("s3", "samsung", "samsung", "GT-I9300", "m0", "m0xx", "smdk4x12"),

        /** Galaxy Note II. */
        GALAXY_NOTE2("note2", "samsung", "samsung", "GT-N7100", "t03g", "t03gxx", "smdk4x12"),
        ;

        companion object {
            fun of(text: String?): Profile? = entries.firstOrNull { it.stored == text }
        }
    }

    fun profile(context: Context, packageName: String): Profile =
        override(context, packageName) ?: Profile.REAL

    fun override(context: Context, packageName: String): Profile? =
        Profile.of(prefs(context).getString(packageName, null))

    fun setOverride(context: Context, packageName: String, value: Profile?) {
        val editor = prefs(context).edit()
        if (value == null) editor.remove(packageName) else editor.putString(packageName, value.stored)
        editor.commit()
    }

    /** Aplica o perfil no processo do jogo, antes de o código dele rodar. */
    fun apply(context: Context, packageName: String) {
        val profile = profile(context, packageName)
        if (profile == Profile.REAL) {
            GuestNatives.deviceProperties(emptyArray())
            return
        }
        setBuild("MANUFACTURER", profile.manufacturer)
        setBuild("BRAND", profile.brand)
        setBuild("MODEL", profile.model)
        setBuild("DEVICE", profile.device)
        setBuild("PRODUCT", profile.product)
        setBuild("BOARD", profile.board)
        GuestNatives.deviceProperties(
            arrayOf(
                "ro.product.manufacturer", profile.manufacturer,
                "ro.product.brand", profile.brand,
                "ro.product.model", profile.model,
                "ro.product.device", profile.device,
                "ro.product.name", profile.product,
                "ro.product.board", profile.board,
                "ro.build.product", profile.device,
            ),
        )
        TessellaLog.i("Tessella", "aparelho informado a $packageName: ${profile.model} (${Build.MODEL})")
    }

    private fun setBuild(name: String, value: String) {
        runCatching {
            val field = Build::class.java.getField(name)
            field.isAccessible = true
            field.set(null, value)
        }.onFailure { TessellaLog.w("Tessella", "Build.$name não pôde ser trocado: $it") }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
