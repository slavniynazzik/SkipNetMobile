package com.skipnet.mobile.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CfDomainsTest {
    @Test
    fun decodesUpstreamSeedDomain() {
        // "virkgj" shifted by its 6 letters decodes to "pclead" (upstream .com -> .co.uk).
        assertEquals(listOf("pclead.co.uk"), CfDomains.parse("virkgj.com"))
    }

    @Test
    fun keepsPlainDomainsAndNormalizesCase() {
        assertEquals(listOf("example.co.uk"), CfDomains.parse("Example.CO.UK"))
    }

    @Test
    fun ignoresCommentsBlankLinesAndGarbage() {
        val text = """
            # upstream list
            virkgj.com

            not a domain
            kws2.example.co.uk
        """.trimIndent()
        assertEquals(listOf("pclead.co.uk", "kws2.example.co.uk"), CfDomains.parse(text))
    }

    @Test
    fun defaultListContainsKnownGoodDomains() {
        val defaults = ProxyConfig.DEFAULT_CF_DOMAINS
        assertTrue(defaults.size >= 20, "expected a broad default list, got ${defaults.size}")
        assertTrue("pclead.co.uk" in defaults)
        assertTrue("offshor.co.uk" in defaults)
    }

    @Test
    fun defaultListHasNoDuplicates() {
        val defaults = ProxyConfig.DEFAULT_CF_DOMAINS
        assertEquals(defaults.size, defaults.distinct().size, "default domains must be unique")
    }
}
