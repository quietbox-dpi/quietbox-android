package org.quietbox.android.ui.screens.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.quietbox_android.UiBenchResult
import uniffi.quietbox_android.UiConfig
import uniffi.quietbox_android.UiDnsProtocol

class DnsGroupingTest {
    @Test
    fun groupsProvidersAndRanksPoisonedLast() {
        val presets = listOf(
            "https://1.1.1.1/dns-query",
            "tls://1.1.1.1",
            "1.1.1.1",
            "https://9.9.9.9/dns-query",
            "tls://9.9.9.9",
            "9.9.9.9",
            "https://8.8.8.8/dns-query",
            "tls://8.8.8.8",
            "8.8.8.8",
        )
        val custom = "https://1.1.1.1/other"
        val config = UiConfig(
            enabled = false,
            dnsServer = "tls://9.9.9.9",
            dnsCustom = listOf(custom),
            healthSite = "",
            udpTtl = 5u,
            accent = "#9BD48A",
            active = "",
            categories = emptyList(),
            profiles = emptyList(),
        )

        val initial = buildProviderRows(config, presets, emptyList(), null)
        assertEquals(listOf("Cloudflare", "Quad9", "Google", custom), initial.map { it.name })
        assertEquals("tls://9.9.9.9", initial[1].shownSpec)
        assertTrue(initial[1].selected)
        assertTrue(initial[3].custom)
        assertFalse(initial[0].custom)

        val bench = listOf(
            UiBenchResult("8.8.8.8", "Google", UiDnsProtocol.PLAIN, 2L, poisoned = true),
            UiBenchResult("tls://8.8.8.8", "Google", UiDnsProtocol.DO_T, 9L, poisoned = false),
            UiBenchResult("tls://9.9.9.9", "Quad9", UiDnsProtocol.DO_T, 20L, poisoned = false),
        )
        val ranked = buildProviderRows(config, presets, bench, bestSpec = "tls://8.8.8.8")
        assertEquals("Google", ranked[0].name)
        assertEquals("tls://8.8.8.8", ranked[0].shownSpec)
        assertTrue(ranked[0].best)
        assertEquals("DoT 9 ms · Düz DNS: müdahale var", ranked[0].detail)
        assertEquals("Quad9", ranked[1].name)
    }
}
