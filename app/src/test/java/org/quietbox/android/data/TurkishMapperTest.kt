package org.quietbox.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TurkishMapperTest {
    @Test
    fun translatesBuiltInCategoriesAndProfiles() {
        val categories = listOf(
            "Gaming & Community",
            "Developer, Links & Hosting",
            "eSIM Stores",
            "Radio, Audio & Media",
            "Sports & Tickets",
            "News & Reference",
            TurkishMapper.CUSTOM_CATEGORY,
        )
        for (cat in categories) {
            assertNotEquals("category '$cat' must be translated", cat, TurkishMapper.category(cat))
        }
        assertEquals("Otomatik", TurkishMapper.shownProfile(TurkishMapper.SCAN_PROFILE))
        assertEquals(TurkishMapper.SCAN_PROFILE, TurkishMapper.storedProfile("Otomatik"))
        assertEquals("Oyun", TurkishMapper.storedProfile(TurkishMapper.shownProfile("Oyun")))
    }

    @Test
    fun translatesEngineErrors() {
        assertEquals("bayraklar boş olamaz", TurkishMapper.error("empty strategy"))
        assertEquals("desteklenmeyen seçenek '--x'", TurkishMapper.error("unsupported option '--x'"))
        assertEquals(
            "Android için akış seçeneklerini kullanın (--split-pos veya --tlsrec)",
            TurkishMapper.error("android requires stream options (--split-pos or --tlsrec)"),
        )
        assertEquals(
            "https://…, tls://… veya bir IP adresi girin",
            TurkishMapper.error("expected https://…, tls://… or an IP address"),
        )
        assertEquals("Geçersiz DoT portu", TurkishMapper.error("invalid DoT port"))
        assertEquals("--split-pos veya --tlsrec gerekli", TurkishMapper.error("needs --split-pos or --tlsrec"))
    }
}
