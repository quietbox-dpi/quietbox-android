package org.quietbox.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.quietbox.android.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class CoreTextTest {
    private val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }

    private fun strings(folder: String): Map<String, String> {
        val file = File("src/main/res/$folder/strings.xml")
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).map { nodes.item(it) }.associate {
            it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\", "")
        }
    }

    private fun lookup(folder: String): (Int) -> String {
        val strings = strings(folder)
        return { id -> strings.getValue(names.getValue(id)) }
    }

    private val turkish = lookup("values-tr")

    @Test
    fun translatesBuiltInCategoriesAndProfiles() {
        val categories = listOf(
            "Gaming & Community",
            "Developer, Links & Hosting",
            "eSIM Stores",
            "Radio, Audio & Media",
            "Sports & Tickets",
            "News & Reference",
            CoreText.CUSTOM_CATEGORY,
        )
        for (folder in listOf("values-tr", "values-ru")) {
            val text = lookup(folder)
            for (cat in categories) {
                assertNotEquals("category '$cat' must be translated", cat, CoreText.category(cat)?.let(text) ?: cat)
            }
            val shown = CoreText.shownProfile(CoreText.SCAN_PROFILE, text)
            assertNotEquals(CoreText.SCAN_PROFILE, shown)
            assertEquals(CoreText.SCAN_PROFILE, CoreText.storedProfile(shown, text))
        }
        assertEquals("Oyun", CoreText.storedProfile(CoreText.shownProfile("Oyun", turkish), turkish))
    }

    @Test
    fun translatesEngineErrors() {
        assertEquals("bayraklar boş olamaz", CoreText.error("empty strategy", turkish))
        assertEquals("desteklenmeyen seçenek '--x'", CoreText.error("unsupported option '--x'", turkish))
        assertEquals(
            "Android için akış seçeneklerini kullanın (--split-pos veya --tlsrec)",
            CoreText.error("android requires stream options (--split-pos or --tlsrec)", turkish),
        )
        assertEquals(
            "https://…, tls://… veya bir IP adresi girin",
            CoreText.error("expected https://…, tls://… or an IP address", turkish),
        )
        assertEquals("Geçersiz DoT portu", CoreText.error("invalid DoT port", turkish))
        assertEquals("--split-pos veya --tlsrec gerekli", CoreText.error("needs --split-pos or --tlsrec", turkish))

        val english = lookup("values")
        val russian = lookup("values-ru")
        for ((message, id) in CoreText.errors) {
            assertEquals(message, CoreText.error(message, english))
            assertEquals(russian(id), CoreText.error(message, russian))
        }
    }

    @Test
    fun languagesHaveTheSameStringsAndArguments() {
        fun arguments(folder: String) = strings(folder).mapValues { (_, text) ->
            Regex("%\\d\\$[ds]").findAll(text).map { it.value }.toSortedSet()
        }
        assertEquals(arguments("values"), arguments("values-tr"))
        assertEquals(arguments("values"), arguments("values-ru"))
    }
}
