package de.dokumentenpilot.app

internal object FamilienStandby {
    data class Aufschub(val dauer: Long, val pruefung: Long)

    fun aufschub(restzeiten: List<Long?>): Aufschub? {
        val aktiv = restzeiten.filter { it == null || it > 0L }
        if (aktiv.isEmpty()) return null
        val bisAblauf = aktiv.filterNotNull().minOrNull() ?: Long.MAX_VALUE
        return Aufschub(minOf(bisAblauf, 600_000L), minOf(bisAblauf, 540_000L))
    }

    fun wartezeit(fehler: Int): Long =
        (1_000L shl (fehler.coerceIn(1, 7) - 1)).coerceAtMost(60_000L)
}
