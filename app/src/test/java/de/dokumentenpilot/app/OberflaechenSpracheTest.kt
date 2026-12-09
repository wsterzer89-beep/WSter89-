package de.dokumentenpilot.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class OberflaechenSpracheTest {
    private val source = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val languages = listOf("ar", "en", "es", "fr", "pl", "ru", "tr", "uk")
    private val placeholder = Regex("%\\d+\\$[ds]")

    private fun translations(directory: String, filename: String): Map<String, String> {
        val file = source.resolve("res/$directory/$filename")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index) as Element
            node.getAttribute("name") to node.textContent
        }
    }

    @Test
    fun neueOberflaechentexteSindInJederSpracheUndMitPassendenPlatzhalternVorhanden() {
        for (filename in listOf("localized_interface.xml", "archive_localization.xml")) {
            val german = translations("values", filename)
            for (language in languages) {
                val strings = translations("values-$language", filename)
                for ((key, defaultValue) in german) {
                    val value = strings[key].orEmpty()
                    assertFalse("$language: $key fehlt", value.isBlank())
                    if (filename == "localized_interface.xml") {
                        assertFalse("$language: $key verwendet den deutschen Text", defaultValue == value)
                    }
                    assertEquals("$language: $key", placeholder.findAll(defaultValue).map { it.value }.toList().sorted(),
                        placeholder.findAll(value).map { it.value }.toList().sorted())
                }
            }
        }
    }

    @Test
    fun neueOberflaechentexteVerwendenDasErwarteteSchriftsystem() {
        for (language in listOf("ar", "ru", "tr", "uk")) {
            for ((key, text) in translations("values-$language", "localized_interface.xml")) {
                val hasCyrillic = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.CYRILLIC }
                val hasArabic = text.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC }
                assertEquals("$language: $key", language in listOf("ru", "uk"), hasCyrillic)
                assertEquals("$language: $key", language == "ar", hasArabic)
            }
        }
    }

    @Test
    fun gemeldeteAnsichtenVerwendenLokalisierteTexte() {
        val kotlin = source.resolve("java/de/dokumentenpilot/app")
        val activity = kotlin.resolve("MainActivity.kt").readText()
        val backup = kotlin.resolve("SicherungOberflaeche.kt").readText()
        for (key in listOf("family_home", "family_my_archive", "family_incoming", "family_members",
            "family_add_member", "family_security", "family_no_paired_device", "family_all_documents",
            "family_share_document", "archive_recognize_pdf_text", "backup_restore_title")) {
            assertTrue(key, activity.contains("getString(R.string.$key)"))
        }
        for (key in listOf("backup_restore_title", "backup_status", "backup_restore_archive", "backup_restore_invalid_key")) {
            assertTrue(key, backup.contains("getString(R.string.$key") ||
                backup.contains("setTitle(R.string.$key)"))
        }
    }
}
