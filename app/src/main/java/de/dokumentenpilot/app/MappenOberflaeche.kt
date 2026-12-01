package de.dokumentenpilot.app

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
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
    private val importieren: (String, String?, () -> Unit, () -> Unit) -> Unit,
    private val ocrStatus: (String) -> TextView,
    private val dokumentExtras: (String) -> List<Pair<Int, () -> Unit>>,
    private val texteLaden: (List<String>, () -> Unit) -> Unit,
    private val darstellung: MutableMap<String, MappenDarstellung>
) {
    private val verwaltung = UnterlagenMappen(activity)
    private fun archivDokumente() = MappenImportRegeln.nachweise(dokumente, kategorieVon)

    private fun AlertDialog.Builder.sicherZeigen() = fenster.zeigen(create())
    private fun AlertDialog.sicherZeigen() = fenster.zeigen(this)
    private fun Toast.sicherZeigen() = show()

    fun anzeigen(mappeId: String? = null) {
        val mappen = verwaltung.laden()
        val mappe = mappen.firstOrNull { it.id == mappeId }
        if (mappe != null) {
            mappeOeffnen(mappe)
            return
        }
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

    internal class MappenDarstellung {
        val eingeklappt = mutableSetOf<String>()
        var weitereOffen = false
        var position = 0
        var offset = 0
    }

    private val nacht = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES
    private val textfarbe = if (nacht) 0xFFE5F4FF.toInt() else 0xFF0B2645.toInt()
    private val akzent = if (nacht) 0xFF6DE7D6.toInt() else 0xFF097B70.toInt()
    private val flaeche = if (nacht) 0xFF192F43.toInt() else 0xFFF0F6FA.toInt()
    private fun dp(wert: Int) = (wert * activity.resources.displayMetrics.density).toInt()

    private fun spalte() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private fun zeile() = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun text(wert: CharSequence, groesse: Float = 16f, fett: Boolean = false) = TextView(activity).apply {
        text = wert
        textSize = groesse
        setTextColor(textfarbe)
        if (fett) setTypeface(null, Typeface.BOLD)
    }
    private fun aktion(label: Int, klick: () -> Unit) = Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
        setText(label)
        setTextColor(akzent)
        isAllCaps = false
        minHeight = dp(48)
        setOnClickListener { if (zugriffErlaubt()) klick() }
    }
    private fun mehr(
        aktionen: List<Pair<Int, () -> Unit>>, extras: () -> List<Pair<Int, () -> Unit>> = { emptyList() }
    ) = Button(activity, null, android.R.attr.borderlessButtonStyle).apply {
        text = "⋮"
        textSize = 23f
        contentDescription = activity.getString(R.string.checklist_more_actions)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        minWidth = 0
        minimumWidth = 0
        setPadding(0, 0, 0, 0)
        setOnClickListener {
            if (!zugriffErlaubt()) return@setOnClickListener
            val alleAktionen = aktionen + extras()
            PopupMenu(activity, this).apply {
                alleAktionen.forEachIndexed { index, (label, _) -> menu.add(0, index, index, label) }
                setOnMenuItemClickListener { item ->
                    if (zugriffErlaubt()) alleAktionen[item.itemId].second()
                    true
                }
            }.show()
        }
    }

    private fun mappeOeffnen(mappe: UnterlagenMappe) {
        if (!zugriffErlaubt()) return
        val checkliste = MappenCheckliste(mappe, dokumente)
        val zustand = darstellung.getOrPut(mappe.id) { MappenDarstellung() }
        val inhalt = spalte()
        val kopf = spalte().apply { setPadding(dp(16), dp(4), dp(16), dp(4)) }
        val fortschritt = activity.getString(R.string.checklist_progress, checkliste.erfuellt,
            checkliste.punkte.size, checkliste.prozent)
        kopf.addView(text(fortschritt, 14f, true))
        kopf.addView(ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = checkliste.prozent
            progressTintList = ColorStateList.valueOf(akzent)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, dp(12)))

        val liste = ListView(activity).apply {
            divider = null
            setPadding(dp(12), 0, dp(12), 0)
            clipToPadding = false
        }
        val dialog = AlertDialog.Builder(activity).setTitle(mappe.name).setView(inhalt)
            .setNegativeButton(R.string.ui_text_002) { _, _ -> anzeigen() }.create()
        fun wechseln(block: () -> Unit) {
            dialog.dismiss()
            block()
        }
        val werkzeuge = zeile()
        werkzeuge.addView(aktion(R.string.checklist_auto_assemble) {
            wechseln {
                mitTexten(mappe, archivDokumente().map { it.first }) { passendeDokumenteSuchen(mappe) }
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        werkzeuge.addView(mehr(buildList {
            add(R.string.import_add to { wechseln { importieren(mappe.id, null, { dokumenteHinzufuegen(mappe) }, { mappeOeffnen(mappe) }) } })
            add(R.string.ui_text_057 to { wechseln { mappeTeilen(mappe) } })
            add(R.string.ui_text_050 to { wechseln { mappenAktionen(mappe) } })
            if (familienfreigabeVorhanden(mappe.id)) {
                add(R.string.checklist_shared_with to { wechseln { geteiltMit(mappe.id) { mappeOeffnen(mappe) } } })
            } else familienfreigabe?.let { freigeben ->
                add(R.string.checklist_share_family to { wechseln { freigeben(mappe.id) } })
            }
        }))
        kopf.addView(werkzeuge)
        liste.addHeaderView(kopf, null, false)
        val ende = spalte()
        ende.addView(aktion(R.string.checklist_add_item) { wechseln { punktBearbeiten(mappe, null) } })
        liste.addFooterView(ende, null, false)
        inhalt.addView(liste, LinearLayout.LayoutParams(-1, 0, 1f))

        val zeilen = mutableListOf<() -> View>()
        val adapter = object : BaseAdapter() {
            override fun getCount() = zeilen.size
            override fun getItem(position: Int) = zeilen[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun areAllItemsEnabled() = false
            override fun isEnabled(position: Int) = false
            override fun getView(position: Int, convertView: View?, parent: ViewGroup) = zeilen[position]()
        }
        fun dokumentZeile(dokument: Pair<String, String>, aktionen: List<Pair<Int, () -> Unit>>): View {
            val (id, titel) = dokument
            return zeile().apply {
                val titelbereich = zeile().apply {
                    minimumHeight = dp(48)
                    setPadding(dp(8), dp(4), dp(4), dp(4))
                    addView(ImageView(activity).apply {
                        setImageResource(R.drawable.ic_checklist_document)
                        imageTintList = ColorStateList.valueOf(akzent)
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) })
                    addView(spalte().apply {
                        addView(text(titel, 15f, true))
                        addView(ocrStatus(id))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    val klick = android.util.TypedValue()
                    if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, klick, true))
                        setBackgroundResource(klick.resourceId)
                    setOnClickListener { if (zugriffErlaubt()) dokumentOeffnen(id) }
                }
                addView(titelbereich, LinearLayout.LayoutParams(0, -2, 1f))
                addView(mehr(aktionen) { dokumentExtras(id) }.apply {
                    contentDescription = activity.getString(R.string.document_actions_for, titel)
                })
            }
        }
        fun nachweisHinzufuegen(punkt: UnterlagenAnforderung) {
            wechseln { importieren(mappe.id, punkt.schluessel, { nachweisAnzeigen(mappe, punkt) }, { mappeOeffnen(mappe) }) }
        }
        fun neuZeichnen() {
            zeilen.clear()
            for (eintrag in checkliste.punkte) {
                val punkt = eintrag.anforderung
                val faltbar = eintrag.dokumente.size > 1
                val offen = !faltbar || punkt.schluessel !in zustand.eingeklappt
                zeilen.add {
                    val status = when {
                        eintrag.erfuellt -> R.string.checklist_complete
                        eintrag.dokumente.isNotEmpty() -> R.string.checklist_partial
                        !punkt.pflicht -> R.string.checklist_optional
                        else -> R.string.checklist_missing
                    }
                    val statusfarbe = when (status) {
                        R.string.checklist_complete -> DokumentListenStatus.Ocr.VERFUEGBAR.farbe(nacht)
                        R.string.checklist_partial, R.string.checklist_missing -> DokumentListenStatus.Ocr.TEILWEISE.farbe(nacht)
                        else -> DokumentListenStatus.Ocr.AUSSTEHEND.farbe(nacht)
                    }
                    val symbol = when (status) {
                        R.string.checklist_complete -> "✓"
                        R.string.checklist_partial -> "◐"
                        R.string.checklist_missing -> "!"
                        else -> "○"
                    }
                    spalte().apply {
                        setPadding(dp(8), dp(4), dp(2), dp(4))
                        background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(flaeche) }
                        addView(zeile().apply {
                            addView(spalte().apply {
                                minimumHeight = dp(48)
                                gravity = Gravity.CENTER_VERTICAL
                                addView(text(punkt.anzeigeTitel, 16f, true))
                                val label = activity.getString(status)
                                val art = if (!punkt.pflicht && status != R.string.checklist_optional)
                                    " · " + activity.getString(R.string.checklist_optional) else ""
                                addView(text("$symbol $label$art", 13f).apply { setTextColor(statusfarbe) })
                                if (eintrag.benoetigt > 1 || faltbar)
                                    addView(text(activity.getString(R.string.checklist_document_count,
                                        eintrag.dokumente.size, eintrag.benoetigt), 13f))
                                punkt.beschreibung?.takeIf { offen }?.let { addView(text(it, 13f)) }
                            }, LinearLayout.LayoutParams(0, -2, 1f))
                            if (faltbar) addView(faltknopf(offen) {
                                if (offen) zustand.eingeklappt.add(punkt.schluessel)
                                else zustand.eingeklappt.remove(punkt.schluessel)
                                neuZeichnen()
                            })
                            addView(mehr(listOf(
                                R.string.import_add to { nachweisHinzufuegen(punkt) },
                                R.string.checklist_edit_item to { wechseln { punktBearbeiten(mappe, punkt) } },
                                R.string.checklist_remove_item to { wechseln { punktEntfernen(mappe, punkt) } }
                            )))
                        })
                        if (!eintrag.erfuellt) addView(aktion(R.string.import_add) { nachweisHinzufuegen(punkt) })
                    }
                }
                if (offen) eintrag.dokumente.forEach { dokument ->
                    zeilen.add {
                        dokumentZeile(dokument, listOf(
                            R.string.ui_text_012 to { dokumentOeffnen(dokument.first) },
                            R.string.checklist_replace to { wechseln { nachweisAnzeigen(mappe, punkt, dokument.first) } },
                            R.string.checklist_remove to { wechseln {
                                mappeAendern(mappe.id) { it.nachweisEntfernen(punkt.schluessel, dokument.first) }
                            } }
                        ))
                    }
                }
                zeilen.add { View(activity).apply { layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(6)) } }
            }
            if (checkliste.weitere.isNotEmpty()) {
                zeilen.add {
                    zeile().apply {
                        addView(text(activity.getString(R.string.checklist_other, checkliste.weitere.size), 16f, true)
                            .apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(faltknopf(zustand.weitereOffen) {
                            zustand.weitereOffen = !zustand.weitereOffen
                            neuZeichnen()
                        })
                    }
                }
                if (zustand.weitereOffen) checkliste.weitere.forEach { dokument ->
                    zeilen.add { dokumentZeile(dokument, listOf(
                        R.string.ui_text_012 to { dokumentOeffnen(dokument.first) },
                        R.string.ui_text_052 to { wechseln { dokumentAusMappeEntfernen(mappe, dokument.first) } }
                    )) }
                }
            }
            adapter.notifyDataSetChanged()
        }

        liste.adapter = adapter
        neuZeichnen()
        dialog.setOnDismissListener {
            zustand.position = liste.firstVisiblePosition
            zustand.offset = liste.getChildAt(0)?.top ?: 0
        }
        dialog.sicherZeigen()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
            (activity.resources.displayMetrics.heightPixels * 0.88f).toInt())
        liste.setSelectionFromTop(zustand.position.coerceAtMost(liste.count - 1), zustand.offset)
    }

    private fun faltknopf(offen: Boolean, toggle: () -> Unit) = aktion(
        if (offen) R.string.checklist_collapse else R.string.checklist_expand, toggle
    ).apply {
        contentDescription = text
        text = if (offen) "⌃" else "⌄"
        textSize = 21f
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        minWidth = 0
        minimumWidth = 0
        setPadding(0, 0, 0, 0)
    }

    private fun punktEntfernen(mappe: UnterlagenMappe, punkt: UnterlagenAnforderung) {
        AlertDialog.Builder(activity).setTitle(R.string.checklist_remove_item)
            .setMessage(R.string.checklist_keep_original)
            .setPositiveButton(R.string.checklist_remove_item) { _, _ ->
                mappeAendern(mappe.id) { it.punktEntfernen(punkt) }
            }.setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }.sicherZeigen()
    }

    private fun mappeAendern(id: String, aktion: (UnterlagenMappe) -> Unit) {
        if (!zugriffErlaubt()) return
        runCatching { verwaltung.aendern(id, aktion) }
            .onSuccess { if (it != null) mappeOeffnen(it) else anzeigen() }
            .onFailure { Toast.makeText(activity, R.string.assistant_work_failed, Toast.LENGTH_SHORT).sicherZeigen() }
    }

    private fun punktBearbeiten(mappe: UnterlagenMappe, punkt: UnterlagenAnforderung?) {
        if (!zugriffErlaubt()) return
        val inhalt = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val rand = (16 * resources.displayMetrics.density).toInt()
            setPadding(rand, rand, rand, rand)
        }
        fun feld(hinweis: Int, wert: String, max: Int, typ: Int, einzeilig: Boolean = true) =
            android.widget.EditText(activity).apply {
                setHint(hinweis)
                inputType = typ
                if (einzeilig) setSingleLine()
                filters = arrayOf(android.text.InputFilter.LengthFilter(max))
                setText(wert)
                inhalt.addView(this)
            }
        val titel = feld(R.string.checklist_name, punkt?.anzeigeTitel.orEmpty(), 100, android.text.InputType.TYPE_CLASS_TEXT)
        val beschreibung = feld(R.string.checklist_description, punkt?.beschreibung.orEmpty(), 1000,
            android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE, false)
        val anzahl = feld(R.string.checklist_count, (punkt?.anzahl ?: 1).toString(), 3, android.text.InputType.TYPE_CLASS_NUMBER)
        val liste = mappe.checklistenpunkte()
        val position = feld(R.string.checklist_position,
            ((liste.indexOf(punkt).takeIf { it >= 0 } ?: liste.size) + 1).toString(), 6, android.text.InputType.TYPE_CLASS_NUMBER)
        val pflicht = android.widget.CheckBox(activity).apply {
            setText(R.string.checklist_required)
            isChecked = punkt?.pflicht ?: true
            inhalt.addView(this)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (punkt == null) R.string.checklist_add_item else R.string.checklist_edit_item)
            .setView(android.widget.ScrollView(activity).apply { addView(inhalt) })
            .setPositiveButton(R.string.ui_text_005, null)
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }.sicherZeigen()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!zugriffErlaubt()) return@setOnClickListener
            val name = titel.text.toString().trim()
            val menge = anzahl.text.toString().toIntOrNull()
            val ordnung = position.text.toString().toIntOrNull()
            if (name.isBlank()) { titel.error = activity.getString(R.string.checklist_name); return@setOnClickListener }
            if (menge == null || menge < 1) { anzahl.error = activity.getString(R.string.checklist_count); return@setOnClickListener }
            if (ordnung == null || ordnung !in 1..(liste.size + if (punkt == null) 1 else 0)) {
                position.error = activity.getString(R.string.checklist_position)
                return@setOnClickListener
            }
            val neu = (punkt ?: UnterlagenAnforderung(name, menge, false, id = java.util.UUID.randomUUID().toString()))
                .copy(dokumentenart = if (punkt?.id != null) name else punkt?.dokumentenart ?: name,
                    titel = name, beschreibung = beschreibung.text.toString().trim().ifBlank { null },
                    anzahl = menge, pflicht = pflicht.isChecked)
            dialog.dismiss()
            mappeAendern(mappe.id) { aktuell ->
                if (punkt == null || aktuell.checklistenpunkte().any { it.schluessel == punkt.schluessel })
                    aktuell.punktSpeichern(neu, ordnung - 1)
            }
        }
    }

    private fun nachweisAnzeigen(mappe: UnterlagenMappe, anforderung: UnterlagenAnforderung, ersetzen: String? = null) {
        if (!zugriffErlaubt()) return
        val dokumente = archivDokumente()
        mitTexten(mappe, dokumente.map { it.first }) {
            nachweisKandidatenAnzeigen(mappe, anforderung, ersetzen, dokumente)
        }
    }

    private fun mitTexten(mappe: UnterlagenMappe, ids: List<String>, aktion: () -> Unit) {
        val anzeige = AssistentArbeitsanzeige(activity)
        anzeige.phase(R.string.ocr_loading)
        val dialog = AlertDialog.Builder(activity).setTitle(mappe.name).setView(anzeige.layout)
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }
            .setOnCancelListener { mappeOeffnen(mappe) }.sicherZeigen()
        texteLaden(ids) {
            if (dialog.isShowing && zugriffErlaubt()) {
                dialog.dismiss()
                aktion()
            }
        }
    }

    private fun nachweisKandidatenAnzeigen(
        mappe: UnterlagenMappe, anforderung: UnterlagenAnforderung, ersetzen: String?,
        dokumente: List<Pair<String, String>>
    ) {
        if (!zugriffErlaubt()) return
        val texte = ocrTexte.toMap()
        val art = anforderung.schluessel
        val bestaetigt = mappe.manuelleNachweise[art].orEmpty().toSet()
        val ausgeschlossen = mappe.ausgeschlosseneNachweise[art].orEmpty().toSet()
        val inMappe = mappe.dokumentIds.toSet()
        val anzeige = AssistentArbeitsanzeige(activity)
        anzeige.phase(R.string.assistant_existing)
        val dialog = AlertDialog.Builder(activity).setTitle(anforderung.anzeigeTitel).setView(anzeige.layout)
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }.sicherZeigen()
        val arbeit = Thread {
            val ergebnis = runCatching {
                ChecklistenZuordnung.kandidaten(dokumente, texte, anforderung, inMappe, ausgeschlossen, bestaetigt)
            }
            activity.runOnUiThread {
                if (!dialog.isShowing || !zugriffErlaubt() || activity.isDestroyed) return@runOnUiThread
                dialog.dismiss()
                ergebnis.onSuccess { nachweisAuswahl(mappe, anforderung, it, bestaetigt, ersetzen) }
                    .onFailure { Toast.makeText(activity, R.string.assistant_work_failed, Toast.LENGTH_SHORT).sicherZeigen() }
            }
        }
        dialog.setOnDismissListener { arbeit.interrupt() }
        arbeit.start()
    }

    private fun nachweisAuswahl(
        mappe: UnterlagenMappe, anforderung: UnterlagenAnforderung,
        kandidaten: List<ChecklistenZuordnung.Kandidat>, bisher: Set<String>, ersetzen: String?
    ) {
        val markiert = if (ersetzen == null) bisher.toMutableSet() else mutableSetOf()
        val abgelehnt = mutableSetOf<String>()
        val inhalt = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        val suche = android.widget.EditText(activity).apply {
            setHint(R.string.checklist_filter)
            setSingleLine()
        }
        val liste = android.widget.ListView(activity).apply {
            choiceMode = if (ersetzen == null) android.widget.ListView.CHOICE_MODE_MULTIPLE else android.widget.ListView.CHOICE_MODE_SINGLE
        }
        inhalt.addView(suche)
        inhalt.addView(liste, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        val dialog = AlertDialog.Builder(activity).setTitle(anforderung.anzeigeTitel).setView(inhalt)
            .setPositiveButton(R.string.ui_text_005) { _, _ ->
                if (zugriffErlaubt()) {
                    val ids = kandidaten.filter { it.id in markiert }.map { it.id }
                    runCatching {
                        verwaltung.aendern(mappe.id) { aktuell ->
                            val art = anforderung.schluessel
                            if (ersetzen != null) {
                                ids.singleOrNull()?.let { aktuell.nachweisHinzufuegen(art, it, ersetzen) }
                            } else if (aktuell.checklistenpunkte().any { it.schluessel == art }) {
                                ((bisher - markiert) + (abgelehnt - markiert)).forEach { aktuell.nachweisEntfernen(art, it) }
                                val beibehalten = aktuell.manuelleNachweise[art].orEmpty().filterNot { it in bisher }
                                aktuell.nachweiseZuordnen(art, beibehalten + ids)
                                aktuell.dokumentIds.addAll(ids.filterNot { it in aktuell.dokumentIds })
                            }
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
        val auswahl = if (ersetzen == null) kandidaten else kandidaten.filterNot { it.id in bisher }
        var sichtbar = auswahl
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
            if (ersetzen != null) markiert.clear()
            if (liste.isItemChecked(position)) markiert.add(id) else markiert.remove(id)
        }
        liste.setOnItemLongClickListener { _, _, position, _ ->
            if (!zugriffErlaubt()) return@setOnItemLongClickListener true
            val kandidat = sichtbar[position]
            val aktionen = buildList {
                add(activity.getString(R.string.ui_text_012))
                if (ersetzen == null && (kandidat.vorschlag || kandidat.id in markiert)) add(activity.getString(R.string.checklist_reject))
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
        aktualisieren(auswahl)
        suche.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s.toString()
                arbeit?.interrupt()
                arbeit = Thread {
                    val woerter = ChecklistenZuordnung.suchwoerter(query)
                    val treffer = auswahl.filter {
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

    private fun dokumentAusMappeEntfernen(mappe: UnterlagenMappe, id: String) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.ui_text_052)
            .setMessage(R.string.checklist_original_in_archive)
            .setPositiveButton(R.string.ui_text_008) { _, _ ->
                mappeAendern(mappe.id) { aktuell ->
                    aktuell.dokumentIds.removeAll { it == id }
                    aktuell.manuelleNachweise.values.forEach { it.removeAll { nachweis -> nachweis == id } }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> mappeOeffnen(mappe) }
            .sicherZeigen()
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
            .setNegativeButton(R.string.assistant_stop_work) { _, _ -> mappeOeffnen(mappe) }
            .setOnCancelListener { mappeOeffnen(mappe) }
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
                val anforderungen = mappe.checklistenpunkte()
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
                    val ids = kandidaten.map { it.first }.toSet()
                    if (AutomatischeUnterlagen.eindeutigeZuordnungen(mappe, treffer, ids).isNotEmpty()) {
                        val automatisch = mutableSetOf<String>()
                        runCatching {
                            verwaltung.aendern(mappe.id) { aktuell ->
                                val auswahl = AutomatischeUnterlagen.eindeutigeZuordnungen(aktuell, treffer, ids)
                                AutomatischeUnterlagen.uebernehmen(aktuell, auswahl, ids)
                                automatisch.addAll(auswahl.map { it.id })
                            }
                        }.onSuccess { aktuell ->
                            dialog.dismiss()
                            if (aktuell == null) {
                                anzeigen()
                            } else {
                                if (automatisch.isNotEmpty()) Toast.makeText(activity,
                                    activity.getString(R.string.checklist_auto_linked, automatisch.size),
                                    Toast.LENGTH_SHORT).sicherZeigen()
                                val weitere = treffer.filterNot { it.id in automatisch }
                                if (weitere.isEmpty()) mappeOeffnen(aktuell)
                                else suchErgebnisAnzeigen(aktuell, weitere, fehlend.size)
                            }
                        }.onFailure {
                            anzeige.fertig(R.string.assistant_work_failed)
                            weiter.setText(R.string.assistant_retry)
                            weiter.setOnClickListener { dialog.dismiss(); passendeDokumenteSuchen(mappe) }
                        }
                    } else {
                        weiter.setOnClickListener { dialog.dismiss(); suchErgebnisAnzeigen(mappe, treffer, fehlend.size) }
                    }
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

        val punkte = mappe.checklistenpunkte().associateBy { it.schluessel }
        val moeglichkeiten = treffer.flatMap { vorschlag ->
            vorschlag.arten.filter { it in punkte && vorschlag.id !in mappe.manuelleNachweise[it].orEmpty() }
                .map { art -> vorschlag.copy(arten = setOf(art)) }
        }
        if (moeglichkeiten.isEmpty()) {
            mappeOeffnen(mappe)
            return
        }
        val markiert = BooleanArray(moeglichkeiten.size)

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.ui_text_053))
            .setMultiChoiceItems(
                moeglichkeiten.map { vorschlag ->
                    val details = punkte.getValue(vorschlag.arten.single()).anzeigeTitel
                    val ort = if (vorschlag.inMappe) " · " + activity.getString(R.string.checklist_in_folder) else ""
                    "${vorschlag.titel}\n$details$ort"
                }.toTypedArray(),
                markiert
            ) { _, position, ausgewaehlt ->
                markiert[position] = ausgewaehlt
            }
            .setPositiveButton(activity.getString(R.string.ui_text_054)) { _, _ ->
                if (!zugriffErlaubt()) return@setPositiveButton
                val auswahl = moeglichkeiten.filterIndexed { index, _ -> markiert[index] }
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
