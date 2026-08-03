// Copyright 2026 TeknoParrot Project
// SPDX-License-Identifier: GPL-2.0-or-later

package org.dolphinemu.dolphinemu.teknoparrot

internal enum class TeknoParrotArcadeLayout {
    MARIO_KART,
    F_ZERO,
    VIRTUA_STRIKER_3,
    VIRTUA_STRIKER_4
}

internal data class TeknoParrotSupportedGame(
    val gameId: String,
    val fileName: String,
    val layout: TeknoParrotArcadeLayout
)

/** The complete Android support boundary. No other Dolphin profile is admitted. */
internal object TeknoParrotSupportedGames {
    private val games = listOf(
        TeknoParrotSupportedGame(
            "MarioKartGP",
            "Mario Kart Arcade GP (MKA3A1) (Oct 11 2005 151605)(E).iso",
            TeknoParrotArcadeLayout.MARIO_KART
        ),
        TeknoParrotSupportedGame(
            "MarioKartGP2",
            "Mario Kart Arcade GP 2 (MK2100-4-NA-MPRO-B00) (20-08-2007 094721) (E).iso",
            TeknoParrotArcadeLayout.MARIO_KART
        ),
        TeknoParrotSupportedGame(
            "FZeroAX",
            "F-Zero AX (Triforce) (Rev E) [JAP][SBGG].iso",
            TeknoParrotArcadeLayout.F_ZERO
        ),
        TeknoParrotSupportedGame(
            "VirtuaStriker3",
            "Virtua Striker 2002 (Export).gcm",
            TeknoParrotArcadeLayout.VIRTUA_STRIKER_3
        ),
        TeknoParrotSupportedGame(
            "VirtuaStriker4",
            "Virtua Striker 4 Ver.2006 (Export).gcm",
            TeknoParrotArcadeLayout.VIRTUA_STRIKER_4
        )
    )

    fun findByGameId(gameId: String): TeknoParrotSupportedGame? =
        games.firstOrNull { it.gameId == gameId }

    fun findByFileName(fileName: String): TeknoParrotSupportedGame? =
        games.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }

    fun all(): List<TeknoParrotSupportedGame> = games

    fun resolve(gameId: String, fileName: String): TeknoParrotSupportedGame? =
        findByGameId(gameId)?.takeIf { it.fileName.equals(fileName, ignoreCase = true) }

    fun isSupportedFileName(fileName: String): Boolean =
        findByFileName(fileName) != null
}
