package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.Spinner
import android.widget.TextView
import de.dokumentenpilot.app.FamilienBerechtigungen.Aktion
import de.dokumentenpilot.app.FamilienBerechtigungen.Freigabe
import de.dokumentenpilot.app.FamilienFreigabeUebersicht.Zugriff

internal object FamilienDokumentAnzeige {
    enum class Gruppierung { KATEGORIEN, MAPPEN, ALLE }
    data class Gruppe(val id: String, val name: String, val dokumente: List<Zugriff>)

    private val leerraum = Regex("""\s+""")
    private fun suchtext(text: String) = SynonymKatalog.normalisieren(text).replace(leerraum, " ").trim()

    class Bestand(zugriffe: List<Zugriff>) {
        private val dokumente = zugriffe.distinctBy { it.eintrag.dokument.id }
            .sortedWith(compareBy<Zugriff, String>(String.CASE_INSENSITIVE_ORDER) { it.eintrag.titel }
                .thenBy { it.eintrag.dokument.id })
        private val suchtexte = dokumente.associate {
            it.eintrag.dokument.id to suchtext(it.eintrag.titel)
        }

        fun gruppen(modus: Gruppierung, suche: String, ohneMappe: String,
                    kategorieName: (String) -> String): List<Gruppe> {
            val query = suchtext(suche)
            val sichtbar = dokumente.filter { suchtexte.getValue(it.eintrag.dokument.id).contains(query) }
            if (modus == Gruppierung.ALLE) return listOf(Gruppe("", "", sichtbar))
            val gruppen = mutableMapOf<Pair<String, String>, MutableList<Zugriff>>()
            for (eintrag in sichtbar) {
                val kategorien = eintrag.eintrag.dokument.kategorie
                val schluessel = when (modus) {
                    Gruppierung.KATEGORIEN -> listOf(kategorien to kategorieName(kategorien))
                    Gruppierung.MAPPEN -> eintrag.eintrag.mappen.toList().ifEmpty { listOf("" to ohneMappe) }
                    Gruppierung.ALLE -> emptyList()
                }
                schluessel.forEach { gruppen.getOrPut(it) { mutableListOf() }.add(eintrag) }
            }
            return gruppen.map { (key, werte) -> Gruppe(key.first, key.second, werte) }
                .sortedWith(compareBy<Gruppe, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id })
        }
    }

    fun ausnahmen(katalog: List<FamilienArchivDaten.Eintrag>, regeln: FamilienArchivFreigaben.Regeln) =
        katalog.distinctBy { it.dokument.id }.filter { regeln.ausgeschlossen(it.dokument) }
            .sortedWith(compareBy<FamilienArchivDaten.Eintrag, String>(String.CASE_INSENSITIVE_ORDER) { it.titel }
                .thenBy { it.dokument.id })
}

internal class FamilienFreigabeAnzeige(
    private val activity: Activity,
    private val hintergrund: Int,
    private val flaeche: Int,
    private val schrift: Int,
    private val nebenfarbe: Int,
    private val gruen: Int,
    private val zugriffErlaubt: () -> Boolean
) {
    class Navigation {
        var mitgliederPosition = 0
        var mitgliederOffset = 0
        val details = mutableMapOf<String, Zustand>()
    }
    class Zustand {
        val offen = mutableSetOf("regeln")
        val offeneRegeln = mutableSetOf<Pair<FamilienBerechtigungen.Bereich, String>>()
        val offeneGruppen = mutableSetOf<Pair<FamilienDokumentAnzeige.Gruppierung, String>>()
        var modus = FamilienDokumentAnzeige.Gruppierung.KATEGORIEN
        var suche = ""
        var position = 0
        var offset = 0
    }

    private fun dp(wert: Int) = (wert * activity.resources.displayMetrics.density).toInt()
    private fun text(id: Int, vararg args: Any) = activity.getString(id, *args)
    private fun label(wert: String, farbe: Int = schrift, fett: Boolean = false) = TextView(activity).apply {
        this.text = wert
        textSize = if (fett) 16f else 14f
        setTextColor(farbe)
        if (fett) setTypeface(null, Typeface.BOLD)
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    private fun karte() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
        background = GradientDrawable().apply { color = android.content.res.ColorStateList.valueOf(flaeche); cornerRadius = dp(12).toFloat() }
    }
    private fun knopf(wert: String, aktion: () -> Unit) =
        Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
            text = wert
            isAllCaps = false
            setTextColor(schrift)
            minimumHeight = dp(48)
            setOnClickListener { if (zugriffErlaubt()) aktion() }
        }

    private class Zeilen : BaseAdapter() {
        var eintraege = emptyList<() -> View>()
        override fun getCount() = eintraege.size
        override fun getItem(position: Int) = eintraege[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun isEnabled(position: Int) = false
        override fun areAllItemsEnabled() = false
        override fun getView(position: Int, convertView: View?, parent: ViewGroup) = getItem(position)()
    }

    private fun liste(adapter: Zeilen) = ListView(activity).apply {
        divider = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        dividerHeight = dp(6)
        setPadding(dp(10), dp(6), dp(10), dp(8))
        this.adapter = adapter
    }

    data class Mitglied(val peer: String, val name: String, val regeln: Int, val dokumente: Int, val hintergrund: String)

    fun mitglieder(mitglieder: List<Mitglied>, navigation: Navigation, oeffnen: (String) -> Unit): AlertDialog {
        val adapter = Zeilen()
        val liste = liste(adapter)
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.family_outgoing)
            .setView(liste).setNegativeButton(android.R.string.cancel, null).create()
        adapter.eintraege = mitglieder.map { mitglied ->
            {
                karte().apply {
                    addView(knopf(mitglied.name) {
                        navigation.mitgliederPosition = liste.firstVisiblePosition
                        navigation.mitgliederOffset = liste.getChildAt(0)?.top ?: 0
                        dialog.dismiss()
                        oeffnen(mitglied.peer)
                    })
                    addView(label(text(R.string.family_rule_count, mitglied.regeln), nebenfarbe))
                    addView(label(text(R.string.family_access_count, mitglied.dokumente), nebenfarbe))
                    addView(label(text(R.string.family_background_line, mitglied.hintergrund), nebenfarbe))
                }
            }
        }
        adapter.notifyDataSetChanged()
        liste.setSelectionFromTop(navigation.mitgliederPosition, navigation.mitgliederOffset)
        return dialog
    }

    private val merkmale = listOf(
        Triple("◉", R.string.family_right_view, setOf(Aktion.ANSEHEN)),
        Triple("✎", R.string.family_right_edit, setOf(Aktion.UMBENENNEN, Aktion.VERSCHIEBEN, Aktion.BEARBEITEN)),
        Triple("⇩", R.string.family_right_copy, setOf(Aktion.UEBERNEHMEN)),
        Triple("➤", R.string.family_right_send, setOf(Aktion.WEITERGEBEN)),
        Triple("⌕", R.string.family_right_search, setOf(Aktion.SUCHEN)),
        Triple("✦", R.string.family_right_assistant, setOf(Aktion.ASSISTENT)),
        Triple("↗", R.string.family_right_export, setOf(Aktion.EXPORTIEREN)),
        Triple("⊘", R.string.family_right_delete, setOf(Aktion.LOESCHEN))
    )

    fun details(
        name: String, hintergrundStatus: String, zustand: Zustand,
        regeln: List<Freigabe>, zugriffe: List<Zugriff>, privat: List<FamilienArchivDaten.Eintrag>,
        umfangName: (Freigabe) -> String, kategorieName: (String) -> String,
        hinzufuegen: () -> Unit, privatVerwalten: () -> Unit, geteiltMit: () -> Unit,
        bearbeiten: (Freigabe) -> Unit, widerrufen: (Freigabe) -> Unit,
        dokumentDetails: (Zugriff, AlertDialog) -> Unit, dokumentVerwalten: (Zugriff) -> Unit, zurueck: () -> Unit
    ): AlertDialog {
        val adapter = Zeilen()
        val liste = liste(adapter)
        val bestand = FamilienDokumentAnzeige.Bestand(zugriffe)
        val inhalt = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(hintergrund) }
        inhalt.addView(label(text(R.string.family_background_line, hintergrundStatus), nebenfarbe))
        val filter = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }
        val modus = Spinner(activity).apply {
            contentDescription = text(R.string.family_access_grouping)
            this.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
                listOf(text(R.string.family_by_categories), text(R.string.family_by_folders), text(R.string.family_all_documents)))
            setSelection(zustand.modus.ordinal)
            minimumHeight = dp(48)
        }
        val suche = EditText(activity).apply {
            hint = text(R.string.family_access_search)
            setSingleLine()
            setText(zustand.suche)
        }
        filter.addView(modus)
        filter.addView(suche)
        inhalt.addView(filter)
        inhalt.addView(liste, LinearLayout.LayoutParams(-1, 0, 1f))
        val dialog = AlertDialog.Builder(activity).setTitle(name).setView(inhalt)
            .setNegativeButton(R.string.ui_text_002) { _, _ -> zurueck() }.setOnCancelListener { zurueck() }.create()

        fun positionMerken() {
            zustand.position = liste.firstVisiblePosition
            zustand.offset = liste.getChildAt(0)?.top ?: 0
        }
        fun wechseln(aktion: () -> Unit) {
            positionMerken()
            dialog.dismiss()
            aktion()
        }
        fun sammlungUmklappen(sammlung: MutableSet<String>, key: String) {
            if (!sammlung.remove(key)) sammlung.add(key)
        }
        fun rendern() {
            filter.visibility = if ("dokumente" in zustand.offen) View.VISIBLE else View.GONE
            adapter.eintraege = buildList {
                fun abschnitt(key: String, name: String) {
                    add { knopf((if (key in zustand.offen) "▾  " else "▸  ") + name) {
                        positionMerken()
                        sammlungUmklappen(zustand.offen, key)
                        rendern()
                    } }
                }
                add { knopf(text(R.string.family_add_share)) { wechseln(hinzufuegen) } }
                abschnitt("regeln", text(R.string.family_rule_count, regeln.size))
                if ("regeln" in zustand.offen) for (regel in regeln) {
                    val key = regel.bereich to regel.bereichId
                    add {
                        karte().apply {
                            val offen = key in zustand.offeneRegeln
                            addView(knopf((if (offen) "▾  " else "▸  ") + umfangName(regel)) {
                                positionMerken()
                                if (!zustand.offeneRegeln.remove(key)) zustand.offeneRegeln.add(key)
                                rendern()
                            })
                            if (offen) {
                                fun recht(symbol: String, labelId: Int, erlaubt: Boolean) = addView(
                                    label("$symbol  ${text(labelId)}  ${text(if (erlaubt) R.string.family_allowed else R.string.family_not_allowed)}",
                                        if (erlaubt) gruen else nebenfarbe))
                                merkmale.forEach { (symbol, labelId, aktionen) ->
                                    recht(symbol, labelId, aktionen.any { it in regel.erlaubteAktionen })
                                }
                                recht("✎", R.string.ui_text_013, Aktion.UMBENENNEN in regel.erlaubteAktionen)
                                recht("↔", R.string.ui_text_015, Aktion.VERSCHIEBEN in regel.erlaubteAktionen)
                                if (Aktion.IMPORTIEREN in regel.erlaubteAktionen)
                                    recht("+", R.string.family_right_submit, true)
                                recht("＋", R.string.family_future_documents, regel.neueDokumenteAutomatisch)
                                addView(knopf(text(R.string.family_edit_rule)) { wechseln { bearbeiten(regel) } })
                                addView(knopf(text(R.string.family_revoke_rule)) { wechseln { widerrufen(regel) } })
                            }
                        }
                    }
                }
                abschnitt("dokumente", text(R.string.family_access_count, zugriffe.size))
                if ("dokumente" in zustand.offen) {
                    add { label(merkmale.joinToString("  ·  ") { (symbol, res, _) -> "$symbol ${text(res)}" }, nebenfarbe) }
                    val gruppen = bestand.gruppen(zustand.modus, zustand.suche, text(R.string.family_without_folder), kategorieName)
                    if (gruppen.none { it.dokumente.isNotEmpty() }) add { label(text(R.string.family_no_results), nebenfarbe) }
                    for (gruppe in gruppen) {
                        val key = zustand.modus to gruppe.id
                        val alle = zustand.modus == FamilienDokumentAnzeige.Gruppierung.ALLE
                        if (!alle) add {
                            val offen = key in zustand.offeneGruppen
                            knopf((if (offen) "▾  " else "▸  ") + "${gruppe.name} (${gruppe.dokumente.size})") {
                                positionMerken()
                                if (!zustand.offeneGruppen.remove(key)) zustand.offeneGruppen.add(key)
                                rendern()
                            }
                        }
                        if (alle || key in zustand.offeneGruppen) for (zugriff in gruppe.dokumente) {
                            add {
                                karte().apply {
                                    val zeile = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
                                    val titel = LinearLayout(activity).apply {
                                        orientation = LinearLayout.VERTICAL
                                        addView(label(zugriff.eintrag.titel, fett = true))
                                        val rechte = merkmale.filter { (_, _, aktionen) -> aktionen.any { it in zugriff.rechte } }
                                        addView(label(rechte.joinToString("  ") { it.first }, gruen).apply {
                                            contentDescription = rechte.joinToString(", ") { text(it.second) }
                                        })
                                    }
                                    zeile.addView(titel, LinearLayout.LayoutParams(0, -2, 1f))
                                    zeile.addView(knopf("⋮") {}.apply {
                                        contentDescription = text(R.string.document_actions_for, zugriff.eintrag.titel)
                                        setOnClickListener {
                                            if (!zugriffErlaubt()) return@setOnClickListener
                                            PopupMenu(activity, this).apply {
                                                menu.add(0, 0, 0, R.string.family_effective_rights)
                                                menu.add(0, 1, 1, R.string.family_edit_rule)
                                                setOnMenuItemClickListener { eintrag ->
                                                    if (zugriffErlaubt()) {
                                                        when (eintrag.itemId) {
                                                            0 -> dokumentDetails(zugriff, dialog)
                                                            1 -> wechseln { dokumentVerwalten(zugriff) }
                                                        }
                                                    }
                                                    true
                                                }
                                            }.show()
                                        }
                                    }, LinearLayout.LayoutParams(dp(54), -2))
                                    addView(zeile)
                                }
                            }
                        }
                    }
                }
                abschnitt("privat", text(R.string.family_private_count, privat.size))
                if ("privat" in zustand.offen) {
                    add { knopf(text(R.string.family_manage_private)) { wechseln(privatVerwalten) } }
                    privat.forEach { eintrag -> add { karte().apply { addView(label(eintrag.titel)) } } }
                }
                add { knopf(text(R.string.document_shared_with)) { wechseln(geteiltMit) } }
            }
            adapter.notifyDataSetChanged()
            if (adapter.count != 0) liste.setSelectionFromTop(zustand.position.coerceAtMost(adapter.count - 1), zustand.offset)
        }
        modus.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val neu = FamilienDokumentAnzeige.Gruppierung.entries[position]
                if (zustand.modus == neu) return
                zustand.modus = neu
                positionMerken()
                rendern()
            }
        }
        suche.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: Editable?) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                zustand.suche = s.toString()
                positionMerken()
                rendern()
            }
        })
        rendern()
        dialog.setOnShowListener {
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.82).toInt())
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            inhalt.isFocusableInTouchMode = true
            inhalt.requestFocus()
        }
        return dialog
    }
}
