// SPDX-License-Identifier: Apache-2.0
// Copyright (c) 2026 DFD (dfdx047)

package dev.tessella.ui.wallpaper

/**
 * Os papéis de parede do Tessella. A ordem é a da galeria: primeiro os
 * dinâmicos, depois os estáticos. O nome da constante é o que vai para as
 * preferências, então não renomear sem migração.
 *
 * Este arquivo é puro (sem tipos do Android) para que a serialização das
 * configurações possa ser testada na JVM.
 */
enum class WallpaperId(val animated: Boolean) {
    TESSELLA_LATTICE(animated = true),
    HYPERBOLIC_GRID(animated = true),
    VORONOI_PRISM(animated = true),
    ORBITAL_MONOLITH(animated = true),
    SYNTH_HORIZON(animated = true),
    GOLDEN_RATIO_BLUEPRINT(animated = false),
    OBSIDIAN_FACETS(animated = false),
    CATENARY_ARCH(animated = false),
    ISOMETRIC_MEGASTRUCTURE(animated = false),
    EUCLID_HORIZON(animated = false),
    ;

    companion object {
        val Default: WallpaperId = TESSELLA_LATTICE

        /** Busca pelo nome guardado; qualquer valor desconhecido vira o padrão. */
        fun fromName(name: String?): WallpaperId =
            entries.firstOrNull { it.name == name } ?: Default
    }
}
