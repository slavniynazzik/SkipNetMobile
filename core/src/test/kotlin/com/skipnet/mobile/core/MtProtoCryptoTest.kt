package com.skipnet.mobile.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MtProtoCryptoTest {
    private val secret = "00112233445566778899aabbccddeeff".hex()
    private val handshake = (
        "506ffc2e49ba44ac146f9b6e190a69e2f0b0729c2217132bc6f6a34f55f6924e" +
            "ed501c09b6b693bb6380b68ade6ba1dead2ad66b215fc356828e2a84f55dd222"
        ).hex()
    private val relayInit = (
        "56cd82a57bd382e3f2c500b36edb6e1e216774f9e4847125e646cd8a5dd14dfc" +
            "388d011bbe2d60ba4def03441d4585efa617a4f0627aca8e4c58f7cacfea2ee2"
        ).hex()

    @Test
    fun parsesReferenceHandshake() {
        val parsed = assertNotNull(MtProtoCrypto.parseHandshake(handshake, secret))
        assertEquals(2, parsed.dc)
        assertFalse(parsed.isMedia)
        assertFalse(parsed.isTestDc)
        assertContentEquals("eeeeeeee".hex(), parsed.protoTag)
        assertEquals(MtProtoConstants.PROTO_INTERMEDIATE_INT, parsed.protoInt)
    }

    @Test
    fun rejectsWrongSecret() {
        val wrong = "ffeeddccbbaa99887766554433221100".hex()
        assertNull(MtProtoCrypto.parseHandshake(handshake, wrong))
    }

    @Test
    fun matchesReferenceCryptoContext() {
        val parsed = assertNotNull(MtProtoCrypto.parseHandshake(handshake, secret))
        val ctx = MtProtoCrypto.buildContext(parsed, secret, relayInit)

        assertContentEquals(
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f".hex(),
            ctx.clientDecrypt.process(
                "231443a6690c79814af0540fa7d421bb186e64a9eb5c20c9c32ce46a4b8ddcaf".hex()
            ),
        )
        assertContentEquals(
            "bf64fc1a1987e1f30275aa9d66950d577ac8c1f63a04870d758e8c6f698b35e3".hex(),
            ctx.clientEncrypt.process(
                "202122232425262728292a2b2c2d2e2f303132333435363738393a3b3c3d3e3f".hex()
            ),
        )
        assertContentEquals(
            "21fb64ea5c3467dd1a9e231eb722b64b38f35dd13dc3b8115d7075e5d8bbd8e4".hex(),
            ctx.relayEncrypt.process(
                "404142434445464748494a4b4c4d4e4f505152535455565758595a5b5c5d5e5f".hex()
            ),
        )
        assertContentEquals(
            "606162636465666768696a6b6c6d6e6f707172737475767778797a7b7c7d7e7f".hex(),
            ctx.relayDecrypt.process(
                "10d81262d633481a2f41e2a5e9644e070cdaeb6b5e550cd0eecc4cf9f46bdb0a".hex()
            ),
        )
    }

    @Test
    fun relayInitLooksLikeObfuscatedInit() {
        val init = MtProtoCrypto.generateRelayInit(MtProtoConstants.PROTO_TAG_INTERMEDIATE, 2)
        assertEquals(64, init.size)
        assertFalse(init[0].toInt() == 0xEF)

        val decrypted = AesCtr(init.copyOfRange(8, 40), init.copyOfRange(40, 56)).process(init)
        assertContentEquals(MtProtoConstants.PROTO_TAG_INTERMEDIATE, decrypted.copyOfRange(56, 60))
        val dc = java.nio.ByteBuffer.wrap(decrypted, 60, 2)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .short
            .toInt()
        assertEquals(2, dc)
    }
}

private fun String.hex(): ByteArray =
    chunked(2).map { it.toInt(16).toByte() }.toByteArray()
