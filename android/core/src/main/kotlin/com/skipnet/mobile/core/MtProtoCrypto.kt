package com.skipnet.mobile.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal object MtProtoConstants {
    const val HANDSHAKE_LEN = 64
    const val SKIP_LEN = 8
    const val PREKEY_LEN = 32
    const val KEY_LEN = 32
    const val IV_LEN = 16
    const val PROTO_TAG_POS = 56
    const val DC_IDX_POS = 60

    val PROTO_TAG_ABRIDGED = byteArrayOf(0xEF.toByte(), 0xEF.toByte(), 0xEF.toByte(), 0xEF.toByte())
    val PROTO_TAG_INTERMEDIATE = byteArrayOf(0xEE.toByte(), 0xEE.toByte(), 0xEE.toByte(), 0xEE.toByte())
    val PROTO_TAG_SECURE = byteArrayOf(0xDD.toByte(), 0xDD.toByte(), 0xDD.toByte(), 0xDD.toByte())

    const val PROTO_ABRIDGED_INT = 0xEFEFEFEF.toInt()
    const val PROTO_INTERMEDIATE_INT = 0xEEEEEEEE.toInt()
    const val PROTO_PADDED_INTERMEDIATE_INT = 0xDDDDDDDD.toInt()

    val RESERVED_STARTS = listOf(
        "HEAD".toByteArray(Charsets.US_ASCII),
        "POST".toByteArray(Charsets.US_ASCII),
        "GET ".toByteArray(Charsets.US_ASCII),
        byteArrayOf(0xEE.toByte(), 0xEE.toByte(), 0xEE.toByte(), 0xEE.toByte()),
        byteArrayOf(0xDD.toByte(), 0xDD.toByte(), 0xDD.toByte(), 0xDD.toByte()),
        byteArrayOf(0x16, 0x03, 0x01, 0x02),
        "OPTI".toByteArray(Charsets.US_ASCII),
    )
    val RESERVED_CONTINUE = byteArrayOf(0, 0, 0, 0)

    val ZERO_64 = ByteArray(HANDSHAKE_LEN)
}

internal class AesCtr(key: ByteArray, iv: ByteArray) {
    private val cipher: Cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    }

    fun process(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        return cipher.update(data) ?: ByteArray(0)
    }

    fun skip(bytes: Int) {
        if (bytes > 0) cipher.update(ByteArray(bytes))
    }
}

internal data class ParsedHandshake(
    val dc: Int,
    val isMedia: Boolean,
    val isTestDc: Boolean,
    val protoTag: ByteArray,
    val protoInt: Int,
    val clientDecPrekeyIv: ByteArray,
)

internal class CryptoCtx(
    val clientDecrypt: AesCtr,
    val clientEncrypt: AesCtr,
    val relayEncrypt: AesCtr,
    val relayDecrypt: AesCtr,
)

internal object MtProtoCrypto {
    private val random = SecureRandom()

    // MessageDigest is not thread-safe and handshakes are processed on
    // multiple worker threads, so every call gets its own instance.
    private fun sha256(vararg parts: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in parts) digest.update(part)
        return digest.digest()
    }

    fun parseHandshake(handshake: ByteArray, secret: ByteArray): ParsedHandshake? {
        if (handshake.size != MtProtoConstants.HANDSHAKE_LEN) return null
        val prekeyIv = handshake.copyOfRange(
            MtProtoConstants.SKIP_LEN,
            MtProtoConstants.SKIP_LEN + MtProtoConstants.PREKEY_LEN + MtProtoConstants.IV_LEN,
        )
        val prekey = prekeyIv.copyOfRange(0, MtProtoConstants.PREKEY_LEN)
        val iv = prekeyIv.copyOfRange(MtProtoConstants.PREKEY_LEN, prekeyIv.size)
        val key = sha256(prekey, secret)
        val decrypted = AesCtr(key, iv).process(handshake)
        if (decrypted.size < MtProtoConstants.HANDSHAKE_LEN) return null

        val protoTag = decrypted.copyOfRange(
            MtProtoConstants.PROTO_TAG_POS,
            MtProtoConstants.PROTO_TAG_POS + 4,
        )
        val protoInt = when {
            protoTag.contentEquals(MtProtoConstants.PROTO_TAG_ABRIDGED) -> MtProtoConstants.PROTO_ABRIDGED_INT
            protoTag.contentEquals(MtProtoConstants.PROTO_TAG_INTERMEDIATE) -> MtProtoConstants.PROTO_INTERMEDIATE_INT
            protoTag.contentEquals(MtProtoConstants.PROTO_TAG_SECURE) -> MtProtoConstants.PROTO_PADDED_INTERMEDIATE_INT
            else -> return null
        }

        val dcIdx = ByteBuffer.wrap(decrypted, MtProtoConstants.DC_IDX_POS, 2)
            .order(ByteOrder.LITTLE_ENDIAN)
            .short
            .toInt()
        var dc = kotlin.math.abs(dcIdx)
        var isTest = false
        if (dc >= 10_000) {
            isTest = true
            dc -= 10_000
        }
        if (dc !in 1..5 && dc != 203) return null

        return ParsedHandshake(
            dc = dc,
            isMedia = dcIdx < 0,
            isTestDc = isTest,
            protoTag = protoTag,
            protoInt = protoInt,
            clientDecPrekeyIv = prekeyIv,
        )
    }

    /**
     * Tries several secrets and returns the parsed handshake together with the
     * secret that matched. Lets the proxy keep working while Telegram still has
     * an older `tg://proxy` link stored.
     */
    fun parseHandshake(handshake: ByteArray, secrets: List<ByteArray>): Pair<ParsedHandshake, ByteArray>? {
        for (secret in secrets) {
            val parsed = parseHandshake(handshake, secret)
            if (parsed != null) return parsed to secret
        }
        return null
    }

    fun generateRelayInit(protoTag: ByteArray, dcIdx: Int): ByteArray {
        while (true) {
            val rnd = ByteArray(MtProtoConstants.HANDSHAKE_LEN)
            random.nextBytes(rnd)
            if (rnd[0] == 0xEF.toByte()) continue
            if (MtProtoConstants.RESERVED_STARTS.any { rnd.copyOfRange(0, 4).contentEquals(it) }) continue
            if (rnd.copyOfRange(4, 8).contentEquals(MtProtoConstants.RESERVED_CONTINUE)) continue

            val key = rnd.copyOfRange(8, 40)
            val iv = rnd.copyOfRange(40, 56)
            val keystream = AesCtr(key, iv).process(ByteArray(64))

            val tailPlain = ByteArray(8)
            random.nextBytes(tailPlain)
            protoTag.copyInto(tailPlain, 0)
            ByteBuffer.wrap(tailPlain, 4, 2)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort(dcIdx.toShort())

            val result = rnd.copyOf()
            for (i in 0 until 8) {
                result[MtProtoConstants.PROTO_TAG_POS + i] =
                    (tailPlain[i].toInt() xor keystream[MtProtoConstants.PROTO_TAG_POS + i].toInt()).toByte()
            }
            return result
        }
    }

    fun buildContext(handshake: ParsedHandshake, secret: ByteArray, relayInit: ByteArray): CryptoCtx {
        val prekeyIv = handshake.clientDecPrekeyIv
        val decKey = sha256(prekeyIv.copyOfRange(0, 32), secret)
        val decIv = prekeyIv.copyOfRange(32, 48)
        val clientDecrypt = AesCtr(decKey, decIv).apply { skip(64) }

        val reversed = prekeyIv.reversedArray()
        val encKey = sha256(reversed.copyOfRange(0, 32), secret)
        val encIv = reversed.copyOfRange(32, 48)
        val clientEncrypt = AesCtr(encKey, encIv)

        val relayEncKey = relayInit.copyOfRange(8, 40)
        val relayEncIv = relayInit.copyOfRange(40, 56)
        val relayEncrypt = AesCtr(relayEncKey, relayEncIv).apply { skip(64) }

        val relayRev = relayInit.copyOfRange(8, 56).reversedArray()
        val relayDecKey = relayRev.copyOfRange(0, 32)
        val relayDecIv = relayRev.copyOfRange(32, 48)
        val relayDecrypt = AesCtr(relayDecKey, relayDecIv)

        return CryptoCtx(clientDecrypt, clientEncrypt, relayEncrypt, relayDecrypt)
    }
}
