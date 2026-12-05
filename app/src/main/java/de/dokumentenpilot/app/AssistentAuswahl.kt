package de.dokumentenpilot.app
internal class AssistentAuswahl(allowed: List<String>) {
    private val erlaubt = allowed.toCollection(linkedSetOf())
    private val selected = mutableSetOf<String>()
    fun set(id: String, checked: Boolean) {
        if (id !in erlaubt) return
        if (checked) selected.add(id) else selected.remove(id)
    }
    fun ids(): List<String> = erlaubt.filter { it in selected }
    fun anzahl() = selected.size
    fun ausgewaehlt(id: String) = id in selected
    fun alleAuswaehlen() { selected.addAll(erlaubt) }
    fun zuruecksetzen() { selected.clear() }
}
