package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import android.widget.Toast

internal class MappenOberflaeche(
    private val activity: Activity,
    private val dokumente: List<Pair<String, String>>,
    private val ocrTexte: Map<String, String>,
    private val dokumentOeffnen: (String) -> Unit,
    private val kategorien: List<String>,
    private val kategorieVon: (String) -> String,
    private val dokumenteTeilen: (List<String>) -> Unit,
    private val privateDokumenteBereinigen: (List<String>) -> Unit = {},
    private val zugriffErlaubt: () -> Boolean = { false },
    private val familienfreigabe: ((String) -> Unit)? = null,
    private val familienfreigabeVorhanden: (String) -> Boolean = { false },
    private val geteiltMit: (String, () -> Unit) -> Unit = { _, _ -> },
    private val fenster: AssistentFenster,
    private val ocrStarten: ((List<String>) -> Unit)?,
    private val importieren: (String) -> Unit = {}
) {
    private val verwaltung = UnterlagenMappen(activity)
    private fun archivDokumente() = MappenImportRegeln.nachweise(dokumente, kategorieVon)

    private fun AlertDialog.Builder.sicherZeigen() = fenster.zeigen(create())
    private fun AlertDialog.sicherZeigen() = fenster.zeigen(this)
    private fun Toast.sicherZeigen() = show()

    fun anzeigen() {
        val mappen = verwaltung.laden()
        val namen = mappen.map {
            "📁 ${it.name} (${it.dokumentIds.size})" + if (familienfreigabeVorhanden(it.id)) "  ♧" else ""
        }.toTypedArray()

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_048))
            .setItems(namen) { _, position ->
                mappeOeffnen(mappen[position])
            }
            .setPositiveButton(activity.getString(R.string.ui_text_049)) { _, _ ->
                val eingabe = EditText(activity)
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.ui_text_049))
                    .setView(eingabe)
                    .setPositiveButton(activity.getString(R.string.ui_text_005)) { _, _ ->
                        val name = eingabe.text.toString().trim()
                        if (name.isNotEmpty()) {
                            mappen.add(verwaltung.neueMappe(name))
                            verwaltung.speichern(mappen)
                            anzeigen()
                        }
                    }
                    .setNegativeButton(activity.getString(R.string.ui_text_000), null)
                    .sicherZeigen()
            }
            .setNegativeButton(activity.getString(R.string.ui_text_001), null)
            .sicherZeigen()
    }

    private fun mappeOeffnen(mappe: UnterlagenMappe) {
        val ids = mappe.dokumentIds.toSet()
        val inhalt = dokumente.filter { it.first in ids }.distinctBy { it.first }
            .sortedByDescending { kategorieVon(it.first) == MappenImportRegeln.KATEGORIE }

        val nachweise = MappenImportRegeln.nachweise(inhalt, kategorieVon)
        val anforderungen = anforderungenFuer(mappe)
        val texte = ocrTexte.toMap()
        val dokumentNamen = inhalt.map { (if (kategorieVon(it.first) == MappenImportRegeln.KATEGORIE) "📋 Suchgrundlage: " else "📄 ") + it.second }
        val namen = (dokumentNamen +
            anforderungen.map { "… ${it.dokumentenart}" }).toMutableList()
        val adapter = android.widget.ArrayAdapter(activity, android.R.layout.simple_list_item_1, namen)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(mappe.name)
            .setAdapter(adapter) { _, position ->
                if (!zugriffErlaubt()) return@setAdapter
                if (position < inhalt.size) {
                    dokumentAktionen(mappe, inhalt[position])
                } else {
                    val index = position - inhalt.size
                    nachweisAnzeigen(
                        mappe,
                        anforderungen[index]
                    )
                }
            }
            .setPositiveButton(activity.getString(R.string.ui_text_007)) { _, _ ->
                AlertDialog.Builder(activity).setTitle(R.string.import_add)
                    .setItems(arrayOf(activity.getString(R.string.import_add), activity.getString(R.string.import_from_archive))) { _, index ->
                        if (!zugriffErlaubt()) return@setItems
                        if (index == 0) importieren(mappe.id) else dokumenteHinzufuegen(mappe)
                    }.setNegativeButton(android.R.string.cancel, null).sicherZeigen()
            }
            .setNeutralButton(activity.getString(R.string.ui_text_009)) { _, _ ->
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.ui_text_050))
                    .setItems(
                        (listOf("🔎 Passende Unterlagen suchen", "📤 Unterlagen versenden", "⚙️ Mappe verwalten") +
                            listOfNotNull(familienfreigabe?.let {
                                if (familienfreigabeVorhanden(mappe.id)) "♧ Geteilt mit" else "Mit Familie freigeben"
                            })).toTypedArray()
                    ) { _, position ->
                        if (position == 0) {
                            passendeDokumenteSuchen(mappe)
                        } else if (position == 1) {
                            mappeTeilen(mappe)
                        } else if (position == 2) {
                            mappenAktionen(mappe)
                        } else if (zugriffErlaubt()) {
                            if (familienfreigabeVorhanden(mappe.id)) geteiltMit(mappe.id) { mappeOeffnen(mappe) }
                            else familienfreigabe?.invoke(mappe.id)
                        }
                    }
                    .sicherZeigen()
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                anzeigen()
            }
            .sicherZeigen()
        if (anforderungen.isEmpty()) return
        val arbeit = Thread {
            val vorlagenIds = mutableSetOf<String>()
            val ergebnis = runCatching {
                val cache = mutableMapOf<String, Boolean>()
                nachweise.forEach { dokument ->
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    if (cache.getOrPut(dokument.first) { UnterlagenSuche.istAnforderungsschreiben(dokument.second, texte[dokument.first].orEmpty()) }) vorlagenIds.add(dokument.first)
                }
                val vorhandeneIds = nachweise.map { it.first }.toSet()
                anforderungen.map { anforderung ->
                    val art = anforderung.dokumentenart
                    val vorhanden = mappe.manuelleNachweise[art].orEmpty().distinct().count {
                        it in vorhandeneIds && mappe.nachweisErlaubt(art, it)
                    }
                    val benoetigt = anforderung.anzahl ?: 1
                    val status = if (vorhanden >= benoetigt) "✓" else "○"
                    val anzahl = if (anforderung.anzahl != null) " ($vorhanden/$benoetigt)" else ""
                    "$status $art$anzahl"
                }
            }
            activity.runOnUiThread {
                if (!dialog.isShowing || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (!zugriffErlaubt()) {
                    dialog.dismiss()
                    return@runOnUiThread
                }
                adapter.clear()
                adapter.addAll(inhalt.mapIndexed { index, dokument ->
                    if (dokument.first in vorlagenIds) "📋 Suchgrundlage: ${dokument.second}" else dokumentNamen[index]
                } +
                    (ergebnis.getOrNull() ?: anforderungen.map { a -> "? ${a.dokumentenart}" }).map { "📋 $it" })
            }
        }
        dialog.setOnDismissListener { arbeit.interrupt() }
        arbeit.start()
    }

    private fun nachweisAnzeigen(mappe: UnterlagenMappe, anforderung: UnterlagenAnforderung) {
        if (!zugriffErlaubt()) return
        val dokumente = archivDokumente()
        val texte = ocrTexte.toMap()
        val art = anforderung.dokumentenart
        val bestaetigt = mappe.manuelleNachweise[art].orEmpty().toSet()
        val ausgeschlossen = mappe.ausgeschlosseneNachweise[art].orEmpty().toSet()
        val inMappe = mappe.dokumentIds.toSet()
        val anzeige = AssistentArbeitsanzeige(activity)
        anzeige.phase(R.string.assistant_existing)
        val dialog = AlertDialog.Builder(activity).setTitle(art).setView(anzeige.layout)
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }.sicherZeigen()
        val arbeit = Thread {
            val ergebnis = runCatching {
                ChecklistenZuordnung.kandidaten(dokumente, texte, anforderung, inMappe, ausgeschlossen, bestaetigt)
            }
            activity.runOnUiThread {
                if (!dialog.isShowing || !zugriffErlaubt() || activity.isDestroyed) return@runOnUiThread
                dialog.dismiss()
                ergebnis.onSuccess { nachweisAuswahl(mappe, anforderung, it, bestaetigt) }
                    .onFailure { Toast.makeText(activity, R.string.assistant_work_failed, Toast.LENGTH_SHORT).sicherZeigen() }
            }
        }
        dialog.setOnDismissListener { arbeit.interrupt() }
        arbeit.start()
    }

    private fun nachweisAuswahl(
        mappe: UnterlagenMappe, anforderung: UnterlagenAnforderung,
        kandidaten: List<ChecklistenZuordnung.Kandidat>, bisher: Set<String>
    ) {
        val markiert = bisher.toMutableSet()
        val abgelehnt = mutableSetOf<String>()
        val inhalt = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        val suche = android.widget.EditText(activity).apply {
            setHint(R.string.checklist_filter)
            setSingleLine()
        }
        val liste = android.widget.ListView(activity).apply {
            choiceMode = android.widget.ListView.CHOICE_MODE_MULTIPLE
        }
        inhalt.addView(suche)
        inhalt.addView(liste, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        val dialog = AlertDialog.Builder(activity).setTitle(anforderung.dokumentenart).setView(inhalt)
            .setPositiveButton(R.string.ui_text_005) { _, _ ->
                if (zugriffErlaubt()) {
                    val ids = kandidaten.filter { it.id in markiert }.map { it.id }
                    runCatching {
                        verwaltung.aendern(mappe.id) { aktuell ->
                            ((bisher - markiert) + (abgelehnt - markiert)).forEach {
                                aktuell.nachweisEntfernen(anforderung.dokumentenart, it)
                            }
                            aktuell.nachweiseZuordnen(anforderung.dokumentenart, ids)
                            aktuell.dokumentIds.addAll(ids.filterNot { it in aktuell.dokumentIds })
                        }
                    }.onSuccess { aktuell -> if (aktuell != null) mappeOeffnen(aktuell) else anzeigen() }
                        .onFailure { Toast.makeText(activity, R.string.assistant_work_failed, Toast.LENGTH_SHORT).sicherZeigen() }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }
            .sicherZeigen()
        dialog.window?.setLayout(-1, (activity.resources.displayMetrics.heightPixels * 0.78f).toInt())
        var arbeit: Thread? = null
        var aktionsdialog: AlertDialog? = null
        var sichtbar = kandidaten
        fun aktualisieren(neu: List<ChecklistenZuordnung.Kandidat>) {
            sichtbar = neu
            liste.adapter = android.widget.ArrayAdapter(activity, android.R.layout.simple_list_item_multiple_choice,
                neu.map {
                    val label = when {
                        it.id in bisher -> R.string.checklist_selected
                        it.vorschlag && it.id !in abgelehnt -> R.string.checklist_suggestion
                        else -> null
                    }
                    val details = listOfNotNull(label, R.string.checklist_in_folder.takeIf { _ -> it.inMappe })
                        .joinToString(" · ") { res -> activity.getString(res) }
                    if (details.isBlank()) it.titel else "${it.titel}\n$details"
                })
            neu.forEachIndexed { index, kandidat -> liste.setItemChecked(index, kandidat.id in markiert) }
        }
        liste.setOnItemClickListener { _, _, position, _ ->
            val id = sichtbar[position].id
            if (liste.isItemChecked(position)) markiert.add(id) else markiert.remove(id)
        }
        liste.setOnItemLongClickListener { _, _, position, _ ->
            if (!zugriffErlaubt()) return@setOnItemLongClickListener true
            val kandidat = sichtbar[position]
            val aktionen = buildList {
                add(activity.getString(R.string.ui_text_012))
                if (kandidat.vorschlag || kandidat.id in markiert) add(activity.getString(R.string.checklist_reject))
            }
            // Keep the picker open so unsaved selections survive document inspection.
            aktionsdialog = AlertDialog.Builder(activity).setTitle(kandidat.titel).setItems(aktionen.toTypedArray()) { _, index ->
                if (!zugriffErlaubt()) return@setItems
                if (index == 0) dokumentOeffnen(kandidat.id)
                else {
                    markiert.remove(kandidat.id)
                    abgelehnt.add(kandidat.id)
                    aktualisieren(sichtbar)
                }
            }.setNegativeButton(android.R.string.cancel, null).create().also {
                it.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                it.show()
            }
            true
        }
        aktualisieren(kandidaten)
        suche.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString()
                arbeit?.interrupt()
                arbeit = Thread {
                    val woerter = ChecklistenZuordnung.suchwoerter(query)
                    val treffer = kandidaten.filter {
                        if (Thread.currentThread().isInterrupted) return@Thread
                        it.passt(woerter)
                    }
                    activity.runOnUiThread {
                        if (dialog.isShowing && zugriffErlaubt() && suche.text.toString() == query) aktualisieren(treffer)
                    }
                }.apply { start() }
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        dialog.setOnDismissListener {
            arbeit?.interrupt()
            aktionsdialog?.dismiss()
        }
    }

    private fun dokumentAktionen(
        mappe: UnterlagenMappe,
        dokument: Pair<String, String>
    ) {
        AlertDialog.Builder(activity)
            .setTitle(dokument.second)
            .setItems(
                arrayOf("📄 Öffnen", "🗑️ Aus Mappe entfernen")
            ) { _, auswahl ->
                if (auswahl == 0) {
                    dokumentOeffnen(dokument.first)
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.ui_text_052))
                        .setMessage(
                            "Das Original bleibt im DokumentenPilot-Archiv."
                        )
                        .setPositiveButton(activity.getString(R.string.ui_text_008)) { _, _ ->
                            mappe.dokumentIds.remove(dokument.first)
                            mappe.manuelleNachweise.values.forEach { it.removeAll { id -> id == dokument.first } }
                            mappe.ausgeschlosseneNachweise.values.forEach { it.removeAll { id -> id == dokument.first } }
                            speichern(mappe)
                            mappeOeffnen(mappe)
                        }
                        .setNegativeButton(activity.getString(R.string.ui_text_000), null)
                        .sicherZeigen()
                }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                mappeOeffnen(mappe)
            }
            .sicherZeigen()
    }



    private fun anforderungenFuer(mappe: UnterlagenMappe): List<UnterlagenAnforderung> =
        (mappe.angeforderteUnterlagen + mappe.anforderungen.map { it.dokumentenart })
            .distinct()
            .map { art ->
                val anforderung = mappe.anforderungen.find { it.dokumentenart == art }
                    ?: UnterlagenAnforderung(art, null, false)
                if (art == "Gehaltsabrechnungen") {
                    anforderung.copy(anzahl = anforderung.anzahl ?: 3, neuesteZuerst = true)
                } else {
                    anforderung
                }
            }

    private fun passendeDokumenteSuchen(mappe: UnterlagenMappe) {
        if (!zugriffErlaubt()) return
        val kandidaten = archivDokumente().distinctBy { it.first }
        val gesichert = ocrTexte.toMap()
        val fehlend = kandidaten.map { it.first }.filterNot { gesichert.containsKey(it) }
        val anzeige = AssistentArbeitsanzeige(activity)
        anzeige.fehlendeTexte(fehlend.size)
        anzeige.phase(R.string.assistant_request)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.ui_text_053)
            .setView(anzeige.layout)
            .setNegativeButton(R.string.assistant_stop_work, null)
            .setPositiveButton(R.string.assistant_open_results, null)
            .setNeutralButton(R.string.assistant_index_now, null)
            .create()
        dialog.sicherZeigen()
        val weiter = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val ocr = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        weiter.visibility = android.view.View.GONE
        ocr.visibility = android.view.View.GONE
        val arbeit = Thread {
            val fortschritt = AssistentFortschritt(kandidaten.size, { phase, geprueft, gesamt, namen ->
                activity.runOnUiThread {
                    if (dialog.isShowing && zugriffErlaubt()) {
                        anzeige.phase(phase, geprueft.takeIf { it >= 0 }, gesamt.takeIf { it > 0 })
                        anzeige.zwischenstand(namen)
                    }
                }
            })
            val ergebnis = runCatching {
                fortschritt.phase(R.string.assistant_required)
                val anforderungen = anforderungenFuer(mappe)
                fortschritt.phase(R.string.assistant_existing)
                kandidaten.forEach {
                    AssistentFortschritt.abbruchPruefen()
                    fortschritt.dokument(it)
                }
                fortschritt.phase(R.string.assistant_assign)
                val zugeordnet = AutomatischeUnterlagen.vorschlagen(kandidaten, gesichert, mappe,
                    anforderungen, fortschritt::kandidat)
                fortschritt.phase(R.string.assistant_list)
                zugeordnet
            }
            activity.runOnUiThread {
                if (!dialog.isShowing || !zugriffErlaubt()) return@runOnUiThread
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText(android.R.string.cancel)
                weiter.visibility = android.view.View.VISIBLE
                ergebnis.fold(onSuccess = { treffer ->
                    anzeige.fertig(if (treffer.isEmpty()) {
                        if (fehlend.isEmpty()) R.string.assistant_not_found else R.string.assistant_no_verified_hit
                    } else R.string.assistant_analysis_done)
                    weiter.setOnClickListener { dialog.dismiss(); suchErgebnisAnzeigen(mappe, treffer, fehlend.size) }
                    if (fehlend.isNotEmpty() && ocrStarten != null) {
                        ocr.visibility = android.view.View.VISIBLE
                        ocr.setOnClickListener {
                            if (zugriffErlaubt()) { ocrStarten.invoke(fehlend); ocr.visibility = android.view.View.GONE }
                        }
                    }
                }, onFailure = {
                    anzeige.fertig(R.string.assistant_work_failed)
                    weiter.setText(R.string.assistant_retry)
                    weiter.setOnClickListener { dialog.dismiss(); passendeDokumenteSuchen(mappe) }
                })
            }
        }
        dialog.setOnDismissListener { arbeit.interrupt() }
        arbeit.start()
    }

    private fun suchErgebnisAnzeigen(mappe: UnterlagenMappe, treffer: List<AutomatischeUnterlagen.Vorschlag>, fehlend: Int) {
        if (!zugriffErlaubt()) return

        if (treffer.isEmpty()) {
            Toast.makeText(
                activity,
                activity.getString(if (fehlend == 0) R.string.assistant_not_found else R.string.assistant_no_verified_hit),
                Toast.LENGTH_LONG
            ).sicherZeigen()
            mappeOeffnen(mappe)
            return
        }

        val markiert = BooleanArray(treffer.size)

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_053))
            .setMultiChoiceItems(
                treffer.map { vorschlag ->
                    val details = if (vorschlag.arten.size == 1) vorschlag.arten.single()
                        else activity.getString(R.string.assistant_uncertain_label)
                    val ort = if (vorschlag.inMappe) " · " + activity.getString(R.string.checklist_in_folder) else ""
                    "${vorschlag.titel}\n$details$ort"
                }.toTypedArray(),
                markiert
            ) { _, position, ausgewaehlt ->
                markiert[position] = ausgewaehlt
            }
            .setPositiveButton(activity.getString(R.string.ui_text_054)) { _, _ ->
                if (!zugriffErlaubt()) return@setPositiveButton
                val auswahl = treffer.filterIndexed { index, _ -> markiert[index] }
                if (auswahl.isEmpty()) {
                    mappeOeffnen(mappe)
                    return@setPositiveButton
                }
                val ids = archivDokumente().map { it.first }.toSet()
                runCatching {
                    verwaltung.aendern(mappe.id) { aktuell ->
                        AutomatischeUnterlagen.uebernehmen(aktuell, auswahl, ids)
                    }
                }.onSuccess { aktuell -> if (aktuell == null) anzeigen() else mappeOeffnen(aktuell) }
                    .onFailure { Toast.makeText(activity, R.string.assistant_work_failed, Toast.LENGTH_SHORT).sicherZeigen() }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_000)) { _, _ ->
                mappeOeffnen(mappe)
            }
            .sicherZeigen()
    }

    private fun dokumenteHinzufuegen(mappe: UnterlagenMappe) {
        val verfuegbar = archivDokumente().filter {
            it.first !in mappe.dokumentIds
        }

        val ordner = (
            kategorien + archivDokumente().map { kategorieVon(it.first) }
        ).distinct().filter { it.isNotBlank() }
            .sorted()

        if (ordner.isNotEmpty()) {
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.ui_text_025))
                .setItems(
                    (listOf("📄 Alle Dokumente") + ordner.map { "📁 $it" }).toTypedArray()
                ) { _, position ->
                    if (position == 0) {
                        alleDokumenteHinzufuegen(mappe)
                    } else {
                        dokumenteAusKategorieHinzufuegen(
                            mappe,
                            ordner[position - 1]
                        )
                    }
                }
                .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                    mappeOeffnen(mappe)
                }
                .sicherZeigen()
            return
        }

        if (verfuegbar.isEmpty()) {
            Toast.makeText(
                activity,
                "Keine weiteren Dokumente vorhanden",
                Toast.LENGTH_SHORT
            ).sicherZeigen()
            mappeOeffnen(mappe)
            return
        }

        val ausgewaehlt = BooleanArray(verfuegbar.size)

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_055))
            .setMultiChoiceItems(
                verfuegbar.map { it.second }.toTypedArray(),
                ausgewaehlt
            ) { _, position, markiert ->
                ausgewaehlt[position] = markiert
            }
            .setPositiveButton(activity.getString(R.string.ui_text_007)) { _, _ ->
                verfuegbar.forEachIndexed { index, dokument ->
                    if (ausgewaehlt[index]) {
                        mappe.dokumentIds.add(dokument.first)
                    }
                }
                speichern(mappe)
                mappeOeffnen(mappe)
            }
            .setNegativeButton(activity.getString(R.string.ui_text_000)) { _, _ ->
                mappeOeffnen(mappe)
            }
            .sicherZeigen()
    }


    private fun alleDokumenteHinzufuegen(mappe: UnterlagenMappe) {
        val auswahl = archivDokumente().filter {
            it.first !in mappe.dokumentIds
        }
        if (auswahl.isEmpty()) {
            Toast.makeText(
                activity,
                "Keine weiteren Dokumente vorhanden",
                Toast.LENGTH_SHORT
            ).sicherZeigen()
            mappeOeffnen(mappe)
            return
        }

        val markiert = BooleanArray(auswahl.size)
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_056))
            .setMultiChoiceItems(
                auswahl.map { it.second }.toTypedArray(),
                markiert
            ) { _, position, ausgewaehlt ->
                markiert[position] = ausgewaehlt
            }
            .setPositiveButton(activity.getString(R.string.ui_text_007)) { _, _ ->
                auswahl.forEachIndexed { index, dokument ->
                    if (markiert[index]) {
                        mappe.dokumentIds.add(dokument.first)
                    }
                }
                speichern(mappe)
                mappeOeffnen(mappe)
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                dokumenteHinzufuegen(mappe)
            }
            .sicherZeigen()
    }

    private fun dokumenteAusKategorieHinzufuegen(
        mappe: UnterlagenMappe,
        kategorie: String
    ) {
        val auswahl = archivDokumente().filter {
            kategorieVon(it.first) == kategorie &&
            it.first !in mappe.dokumentIds
        }

        if (auswahl.isEmpty()) {
            Toast.makeText(
                activity,
                "Keine weiteren Dokumente in dieser Kategorie",
                Toast.LENGTH_SHORT
            ).sicherZeigen()
            dokumenteHinzufuegen(mappe)
            return
        }

        val markiert = BooleanArray(auswahl.size)

        AlertDialog.Builder(activity)
            .setTitle("📁 $kategorie")
            .setMultiChoiceItems(
                auswahl.map { it.second }.toTypedArray(),
                markiert
            ) { _, position, istMarkiert ->
                markiert[position] = istMarkiert
            }
            .setPositiveButton(activity.getString(R.string.ui_text_007)) { _, _ ->
                var anzahl = 0

                auswahl.forEachIndexed { index, dokument ->
                    if (markiert[index]) {
                        mappe.dokumentIds.add(dokument.first)
                        anzahl++
                    }
                }

                if (anzahl > 0) {
                    speichern(mappe)
                }

                Toast.makeText(
                    activity,
                    "$anzahl Dokumente hinzugefügt",
                    Toast.LENGTH_SHORT
                ).sicherZeigen()

                mappeOeffnen(mappe)
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                dokumenteHinzufuegen(mappe)
            }
            .sicherZeigen()
    }


    private fun mappeTeilen(mappe: UnterlagenMappe) {
        val inhalt = dokumente.filter {
            it.first in mappe.dokumentIds
        }

        if (inhalt.isEmpty()) {
            Toast.makeText(
                activity,
                "Diese Mappe enthält noch keine Dokumente",
                Toast.LENGTH_LONG
            ).sicherZeigen()
            mappeOeffnen(mappe)
            return
        }

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_057))
            .setItems(
                arrayOf(
                    "📁 Komplette Mappe versenden",
                    "📄 Einzelne Unterlagen auswählen"
                )
            ) { _, position ->
                if (position == 0) {
                    dokumenteTeilen(inhalt.map { it.first })
                } else {
                    einzelneDokumenteTeilen(mappe, inhalt)
                }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                mappeOeffnen(mappe)
            }
            .sicherZeigen()
    }

    private fun einzelneDokumenteTeilen(
        mappe: UnterlagenMappe,
        inhalt: List<Pair<String, String>>
    ) {
        val markiert = BooleanArray(inhalt.size)

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_058))
            .setMultiChoiceItems(
                inhalt.map { it.second }.toTypedArray(),
                markiert
            ) { _, position, ausgewaehlt ->
                markiert[position] = ausgewaehlt
            }
            .setPositiveButton(activity.getString(R.string.ui_text_010)) { _, _ ->
                val auswahl = inhalt.filterIndexed { index, _ ->
                    markiert[index]
                }.map { it.first }

                if (auswahl.isEmpty()) {
                    Toast.makeText(
                        activity,
                        "Bitte mindestens ein Dokument auswählen",
                        Toast.LENGTH_SHORT
                    ).sicherZeigen()
                    mappeOeffnen(mappe)
                } else {
                    dokumenteTeilen(auswahl)
                }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                mappeTeilen(mappe)
            }
            .sicherZeigen()
    }

    private fun mappenAktionen(mappe: UnterlagenMappe) {
        AlertDialog.Builder(activity)
            .setTitle(mappe.name)
            .setItems(
                arrayOf("✏️ Umbenennen", "🗑️ Mappe löschen")
            ) { _, auswahl ->
                if (auswahl == 0) {
                    val eingabe = EditText(activity)
                    eingabe.setText(mappe.name)

                    AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.ui_text_059))
                        .setView(eingabe)
                        .setPositiveButton(activity.getString(R.string.ui_text_004)) { _, _ ->
                            val neuerName = eingabe.text.toString().trim()
                            if (neuerName.isNotEmpty()) {
                                val mappen = verwaltung.laden()
                                val index = mappen.indexOfFirst {
                                    it.id == mappe.id
                                }
                                if (index >= 0) {
                                    mappen[index] = mappe.copy(name = neuerName)
                                    verwaltung.speichern(mappen)
                                }
                                anzeigen()
                            }
                        }
                        .setNegativeButton(activity.getString(R.string.ui_text_000), null)
                        .sicherZeigen()
                } else {
                    AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.ui_text_060))
                        .setMessage(
                            "Die Mappe wird gelöscht. " +
                            "Deine Originaldokumente bleiben erhalten."
                        )
                        .setPositiveButton(activity.getString(R.string.ui_text_006)) { _, _ ->
                            val mappen = verwaltung.laden()
                            mappen.removeAll { it.id == mappe.id }
                            verwaltung.speichern(mappen)
                            privateDokumenteBereinigen(mappe.dokumentIds.filter { id ->
                                mappen.none { id in it.dokumentIds }
                            })
                            anzeigen()
                        }
                        .setNegativeButton(activity.getString(R.string.ui_text_000), null)
                        .sicherZeigen()
                }
            }
            .setNegativeButton(activity.getString(R.string.ui_text_002)) { _, _ ->
                mappeOeffnen(mappe)
            }
            .sicherZeigen()
    }

    private fun speichern(mappe: UnterlagenMappe) {
        val mappen = verwaltung.laden()
        val index = mappen.indexOfFirst { it.id == mappe.id }
        if (index >= 0) {
            mappen[index] = mappe
            verwaltung.speichern(mappen)
        }
    }
}
