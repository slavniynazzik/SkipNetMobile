package com.skipnet.mobile.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProxyConfigTest {
    private val secret = "00112233445566778899aabbccddeeff"

    @Test
    fun telegramLinkContainsDoubleDSecret() {
        val config = ProxyConfig(secretHex = secret)
        assertEquals(
            "tg://proxy?server=127.0.0.1&port=1443&secret=dd$secret",
            config.telegramLink(),
        )
    }

    @Test
    fun maskedLinkDoesNotLeakSecret() {
        val masked = ProxyConfig(secretHex = secret).telegramLinkMasked()
        assertTrue(masked.contains("secret=dd0011"))
        assertFalse(masked.contains(secret))
        assertFalse(masked.contains(secret.substring(4)))
    }

    @Test
    fun invalidSecretIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            ProxyConfig(secretHex = "not-hex")
        }
    }

    @Test
    fun invalidPortIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            ProxyConfig(port = 0, secretHex = secret)
        }
    }
}
