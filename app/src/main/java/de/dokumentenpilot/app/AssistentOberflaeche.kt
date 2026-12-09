package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

internal class AssistentOberflaeche(
    private val activity: Activity,
    private val dokumente: List<Pair<String, String>>,
    private val ocrTexte: Map<String, String>,
    private val dokumentOeffnen: (String) -> Unit,
    private val dokumenteTeilen: (List<String>) -> Unit,
    private val fenster: AssistentFenster,
    private val ocrStarten: ((List<String>) -> Unit)?,
    private val indexIds: () -> Set<String>,
    private val indexText: (String) -> String?
) {
    fun anzeigen() {
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val rand = (16 * activity.resources.displayMetrics.density).toInt()
            setPadding(rand, rand, rand, rand)
        }
        layout.addView(TextView(activity).apply {
            text = activity.getString(R.string.ui_text_061)
            textSize = 17f
        })
        val eingabe = EditText(activity).apply {
            hint = activity.getString(R.string.ui_text_062)
            minLines = 2
            filters = arrayOf(android.text.InputFilter.LengthFilter(12_000))
        }
        layout.addView(eingabe)
        val anzeige = AssistentArbeitsanzeige(activity)
        anzeige.layout.visibility = android.view.View.GONE
        layout.addView(anzeige.layout)
        val ocr = android.widget.Button(activity).apply {
            setText(R.string.assistant_index_now)
            visibility = android.view.View.GONE
        }
        layout.addView(ocr)
        val ergebnisKnopf = android.widget.Button(activity).apply {
            setText(R.string.assistant_open_results)
            visibility = android.view.View.GONE
        }
        layout.addView(ergebnisKnopf)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.ui_text_063)
            .setView(android.widget.ScrollView(activity).apply { addView(layout) })
            .setPositiveButton(R.string.ui_text_064, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        var arbeit: Thread? = null
        fun abbrechen() {
            val alt = arbeit ?: return
            arbeit = null
            alt.interrupt()
            anzeige.fertig(R.string.assistant_cancelled)
            eingabe.isEnabled = true
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = true
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setText(android.R.string.cancel)
        }
        dialog.setOnDismissListener { abbrechen() }
        dialog.setOnShowListener {
            val starten = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val stopp = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            stopp.setOnClickListener { if (arbeit == null) dialog.dismiss() else abbrechen() }
            starten.setOnClickListener {
                if (arbeit != null || !fenster.erlaubt()) return@setOnClickListener
                val frage = eingabe.text.toString().trim()
                if (frage.isBlank()) { eingabe.error = activity.getString(R.string.ui_text_070); return@setOnClickListener }
                val texte = ocrTexte.toMap()
                val indexiert = indexIds()
                val fehlend = dokumente.map { it.first }.filterNot { it in texte || it in indexiert }.distinct()
                val neu = Thread {
                    val aktuell = Thread.currentThread()
                    val fortschritt = AssistentFortschritt(dokumente.size, { phase, geprueft, gesamt, namen ->
                        activity.runOnUiThread {
                            if (arbeit === aktuell && dialog.isShowing && fenster.erlaubt()) {
                                anzeige.phase(phase, geprueft.takeIf { it >= 0 }, gesamt.takeIf { it > 0 })
                                anzeige.zwischenstand(namen)
                            }
                        }
                    })
                    val berechnet = runCatching {
                        suchen(frage, texte, fehlend.isNotEmpty(), fortschritt) { id ->
                            if (id in indexiert) indexText(id) else null
                        }
                    }
                    activity.runOnUiThread {
                        if (arbeit !== aktuell || !dialog.isShowing || !fenster.erlaubt()) return@runOnUiThread
                        arbeit = null
                        eingabe.isEnabled = true
                        starten.isEnabled = true
                        stopp.setText(android.R.string.cancel)
                        val resultat = berechnet.getOrNull()
                        if (berechnet.isFailure) {
                            anzeige.fertig(R.string.assistant_work_failed)
                            starten.setText(R.string.assistant_retry)
                        } else if (resultat == null) {
                            anzeige.fertig(R.string.ui_text_070)
                        } else {
                            anzeige.fertig(if (resultat.treffer.isEmpty() && resultat.zusammenfassung == null)
                                if (fehlend.isEmpty()) R.string.assistant_not_found else R.string.assistant_no_verified_hit
                            else R.string.assistant_search_done)
                            if (resultat.treffer.isNotEmpty() || resultat.zusammenfassung != null) {
                                ergebnisKnopf.visibility = android.view.View.VISIBLE
                                ergebnisKnopf.setOnClickListener { ergebnisAnzeigen(resultat, fehlend.size) }
                            }
                        }
                        if (fehlend.isNotEmpty() && ocrStarten != null) {
                            ocr.visibility = android.view.View.VISIBLE
                            ocr.setOnClickListener {
                                if (fenster.erlaubt()) { ocrStarten.invoke(fehlend); ocr.visibility = android.view.View.GONE }
                            }
                        }
                    }
                }
                arbeit = neu
                starten.isEnabled = false
                starten.setText(R.string.ui_text_064)
                eingabe.isEnabled = false
                stopp.setText(R.string.assistant_stop_work)
                ocr.visibility = android.view.View.GONE
                ergebnisKnopf.visibility = android.view.View.GONE
                ergebnisKnopf.setOnClickListener(null)
                anzeige.layout.visibility = android.view.View.VISIBLE
                anzeige.fehlendeTexte(fehlend.size)
                anzeige.phase(R.string.assistant_question)
                neu.start()
            }
        }
        fenster.zeigen(dialog)
    }

    private fun monat(art: String, dokument: Pair<String, String>, texte: Map<String, String>): Int? {
        val ocr = texte[dokument.first].orEmpty()
        return when (art) {
            "Gehaltsabrechnungen" -> AssistentDatum.abrechnungsmonat(dokument.second, ocr)
            "Kontoauszüge" -> AssistentDatum.kontoauszugsmonat(dokument.second, ocr)
            else -> AssistentDatum.dokumentMonat(dokument.second, ocr)
        }
    }

    private data class Ergebnis(val treffer: List<Pair<String, String>>, val zusammenfassung: String? = null)

    private fun suchen(
        text: String, bekannteTexte: Map<String, String>, unvollstaendig: Boolean, fortschritt: AssistentFortschritt,
        indexLesen: (String) -> String?
    ): Ergebnis? {
        if (AssistentSuche.reineDokumentenart(text)) {
            fortschritt.phase(R.string.assistant_scan)
            val treffer = AssistentSuche.dokumenteDurchsuchen(dokumente, bekannteTexte, text,
                fortschritt::dokument, fortschritt::kandidat, indexLesen)
            return Ergebnis(treffer, treffer.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.second })
        }
        if (AssistentErkennung.erkennen(text) == null) return null
        fortschritt.phase(R.string.assistant_required)
        val listenpunkte = UnterlagenErkennung.listenpunkteErkennen(text)
        val anforderungen = if (listenpunkte.isEmpty()) UnterlagenErkennung.anforderungenErkennen(text)
            else listenpunkte.flatMap { it.anforderungen }
        fortschritt.phase(R.string.assistant_scan)
        if (anforderungen.isEmpty()) return Ergebnis(AssistentSuche.dokumenteDurchsuchen(
            dokumente, bekannteTexte, text, fortschritt::dokument, fortschritt::kandidat, indexLesen))
        val texte = bekannteTexte.toMutableMap()
        for ((id, _) in dokumente) {
            AssistentFortschritt.abbruchPruefen()
            if (id !in texte) indexLesen(id)?.let { texte[id] = it }
        }
        val cache = mutableMapOf<UnterlagenAnforderung, List<Pair<String, String>>>()
        val briefe = mutableMapOf<String, Boolean>()
        val arten = mutableMapOf<String, Set<String>>()
        val unklareRenten = mutableSetOf<String>()
        fun trefferFuer(anforderung: UnterlagenAnforderung) = cache.getOrPut(anforderung) {
            AssistentSuche.unterlagenZusammenstellen(dokumente, texte, listOf(anforderung), briefe, arten,
                fortschritt::dokument, fortschritt::kandidat, unklareRenten)
        }
        val gefunden = anforderungen.flatMap(::trefferFuer).distinctBy { it.first }

        fortschritt.phase(R.string.assistant_rank)
        anforderungen.distinct().forEach { trefferFuer(it) }
        fortschritt.phase(R.string.assistant_assemble)
        val zusammenfassung = buildString {
            append(activity.getString(R.string.assistant_requested_label))
            append(": ")
            append(text.trim())
            append("\n\n")
            val gruppen = if (listenpunkte.isEmpty()) listOf(
                UnterlagenErkennung.Listenpunkt("", anforderungen, false, false)
            ) else listenpunkte
            for (punkt in gruppen) {
                AssistentFortschritt.abbruchPruefen()
                if (punkt.original.isNotBlank()) {
                    append(punkt.original)
                    append("\n")
                }
                val eindeutigeAlternative = UnterlagenErkennung.alternativeGruppen(punkt) != null
                val alternativeErfuellt = UnterlagenErkennung.alternativeGruppenErfuellt(punkt) {
                    trefferFuer(it).size
                }
                if (eindeutigeAlternative && !alternativeErfuellt) {
                    append(activity.getString(if (unvollstaendig) R.string.assistant_unverified else R.string.assistant_missing_label))
                    append(": 1\n")
                }
                if (punkt.anforderungen.isEmpty() || punkt.bedingt || punkt.spaeter || (punkt.alternative && !eindeutigeAlternative)) {
                    append(activity.getString(R.string.assistant_uncertain_label))
                    append("\n")
                }
                for (anforderung in punkt.anforderungen) {
                    val treffer = trefferFuer(anforderung)
                    append(anforderung.dokumentenart)
                    append("\n")
                    if (anforderung.mehrerePersonen && DokumentKlassifikation.istRentenArt(anforderung.dokumentenart) &&
                        (treffer.size < 2 || treffer.any { it.first in unklareRenten })
                    ) appendLine(activity.getString(R.string.renten_nachweis_pruefen))
                    append(activity.getString(R.string.assistant_found_label))
                    append(": ")
                    append(treffer.size)
                    anforderung.anzahl?.let {
                        append(" / ")
                        append(it)
                    }
                    append("\n")
                    val fehlend = anforderung.anzahl?.let { (it - treffer.size).coerceAtLeast(0) }
                        ?: if (treffer.isEmpty()) 1 else 0
                    if (fehlend > 0 && !punkt.bedingt && !punkt.spaeter && !punkt.alternative) {
                        append(activity.getString(if (unvollstaendig) R.string.assistant_unverified else R.string.assistant_missing_label))
                        append(": ")
                        append(fehlend)
                        append("\n")
                    }
                    anforderung.jahr?.let {
                        append(activity.getString(R.string.assistant_period_label))
                        append(": ")
                        append(it)
                        append("\n")
                    }
                    if (anforderung.monatVon != null && anforderung.monatBis != null) {
                        append(activity.getString(R.string.assistant_period_label))
                        append(": ")
                        append(formatMonat(anforderung.monatVon))
                        append(" – ")
                        append(formatMonat(anforderung.monatBis))
                        append("\n")
                    }
                    anforderung.namensFilter?.let {
                        append("🔎 ")
                        append(it)
                        append("\n")
                    }
                    treffer.forEach { dokument ->
                        append("• ")
                        append(dokument.second)
    
                        val periode = monat(anforderung.dokumentenart, dokument, texte)
                        if (periode != null) {
                            append("\n  ")
                            append(activity.getString(R.string.assistant_period_label))
                            append(": ")
                            append(periode / 100)
                            append("-")
                            append(periode % 100)
                        } else if (anforderung.dokumentenart == "Kontoauszüge" ||
                            anforderung.dokumentenart == "Gehaltsabrechnungen") {
                            append("\n  ")
                            append(activity.getString(R.string.assistant_uncertain_label))
                        }
                        append("\n")
                    }
                    append("\n")
                }
            }
        }

        return Ergebnis(gefunden, zusammenfassung)
    }

    private fun ergebnisAnzeigen(ergebnis: Ergebnis, fehlend: Int) {
        if (!fenster.erlaubt()) return
        val hinweis = if (fehlend > 0) activity.getString(R.string.assistant_incomplete_index, fehlend) else ""
        if (ergebnis.zusammenfassung == null) {
            dokumenteAnzeigen(ergebnis.treffer, hinweis)
            return
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.ui_text_067)
            .setMessage(listOf(hinweis, ergebnis.zusammenfassung).filter { it.isNotBlank() }.joinToString("\n\n"))
            .setNegativeButton(android.R.string.cancel, null)
        if (ergebnis.treffer.isNotEmpty()) {
            dialog.setPositiveButton(R.string.assistant_select_docs) { _, _ ->
                dokumenteAnzeigen(ergebnis.treffer, hinweis)
            }
        }
        dialog.sicherZeigen()
    }

    private fun AlertDialog.Builder.sicherZeigen() = fenster.zeigen(create())

    private fun formatMonat(monat: Int): String =
        (monat % 100).toString().padStart(2, '0') + "/" + (monat / 100)

    private fun dokumenteAnzeigen(treffer: List<Pair<String, String>>, hinweis: String) {
        if (!fenster.erlaubt()) return
        val unique = treffer.distinctBy { it.first }
        val selection = AssistentAuswahl(unique.map { it.first })
        val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        if (hinweis.isNotBlank()) content.addView(TextView(activity).apply { text = hinweis })
        val count = TextView(activity)
        content.addView(count)
        val liste = android.widget.ListView(activity)
        val maxHoehe = (activity.resources.displayMetrics.heightPixels * 0.46f).toInt()
        val zeilenHoehe = (56 * activity.resources.displayMetrics.density).toInt()
        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_069))
            .setView(content)
            .setPositiveButton(activity.getString(R.string.assistant_add_folder), null)
            .setNeutralButton(activity.getString(R.string.assistant_share_selected), null)
            .setNegativeButton(activity.getString(R.string.ui_text_001), null).create()
        fun refresh() {
            count.text = activity.getString(R.string.assistant_selection_count, selection.anzahl(), unique.size)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = selection.anzahl() > 0
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = selection.anzahl() > 0
        }
        val adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = unique.size
            override fun getItem(position: Int) = unique[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, alter: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val zeile = alter as? LinearLayout ?: LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(android.widget.CheckBox(activity), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(android.widget.Button(activity).apply { setText(R.string.assistant_preview) })
                }
                val doc = getItem(position)
                val check = zeile.getChildAt(0) as android.widget.CheckBox
                check.setOnCheckedChangeListener(null)
                check.text = doc.second
                check.isChecked = selection.ausgewaehlt(doc.first)
                check.setOnCheckedChangeListener { _, checked -> selection.set(doc.first, checked); refresh() }
                zeile.getChildAt(1).setOnClickListener { if (fenster.erlaubt()) dokumentOeffnen(doc.first) }
                return zeile
            }
        }
        content.addView(LinearLayout(activity).apply {
            for ((label, aktion) in listOf(
                R.string.assistant_select_all to selection::alleAuswaehlen,
                R.string.assistant_clear_selection to selection::zuruecksetzen
            )) {
                addView(android.widget.Button(activity).apply {
                    setText(label)
                    setOnClickListener { aktion(); adapter.notifyDataSetChanged(); refresh() }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        })
        liste.adapter = adapter
        content.addView(liste, LinearLayout.LayoutParams(-1, minOf(maxHoehe, zeilenHoehe * unique.size)))
        dialog.setOnShowListener {
            refresh()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ids = selection.ids()
                if (ids.isNotEmpty()) { dialog.dismiss(); dokumenteFuerMappeAuswaehlen(ids) }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val ids = selection.ids()
                if (ids.isNotEmpty()) {
                    AlertDialog.Builder(activity).setMessage(activity.getString(R.string.assistant_confirm_share, ids.size))
                        .setPositiveButton(R.string.assistant_share_selected) { _, _ -> dialog.dismiss(); dokumenteTeilen(ids) }
                        .setNegativeButton(android.R.string.cancel, null).sicherZeigen()
                }
            }
        }
        fenster.zeigen(dialog)
    }

    private fun dokumenteFuerMappeAuswaehlen(ids: List<String>) {
        if (!fenster.erlaubt() || ids.isEmpty()) return
        val verwaltung = UnterlagenMappen(activity)
        val mappen = verwaltung.laden()
        if (mappen.isEmpty()) {
            Toast.makeText(activity, activity.getString(R.string.assistant_no_folders),
                Toast.LENGTH_LONG).show()
        } else {
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.assistant_add_folder))
                .setItems(mappen.map { it.name }.toTypedArray()) { _, position ->
                    val mappe = mappen[position]
                    ids.forEach { id ->
                        if (id !in mappe.dokumentIds) mappe.dokumentIds.add(id)
                    }
                    try {
                        verwaltung.speichern(mappen)
                        Toast.makeText(activity, activity.getString(R.string.assistant_added),
                            Toast.LENGTH_LONG).show()
                    } catch (fehler: Exception) {
                        Toast.makeText(activity, activity.getString(R.string.ui_text_044),
                            Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(activity.getString(R.string.ui_text_001), null)
                .sicherZeigen()
        }

    }
}
