package com.skipnet.mobile.core

import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Full loopback test through [ProxyEngine] against a real Telegram DC.
 *
 * A fake client performs the obfuscated MTProto handshake, sends a req_pq_multi
 * request, and verifies the resPQ answer. This exercises handshake parsing,
 * AES-CTR re-encryption, the message splitter, the WebSocket transport and the
 * bridge threads end to end.
 *
 * The test aborts (skips) instead of failing when the DC is unreachable, so it
 * remains useful for offline builds.
 */
class ProxyEngineIntegrationTest {
    private val secretHex = "00112233445566778899aabbccddeeff"
    private val secret = secretHex.hex()

    @Test
    fun relaysReqPqIntermediateToTelegramDc2() {
        roundTrip(
            protoTag = MtProtoConstants.PROTO_TAG_INTERMEDIATE,
            abridged = false,
        )
    }

    @Test
    fun relaysReqPqAbridgedToTelegramDc2() {
        roundTrip(
            protoTag = MtProtoConstants.PROTO_TAG_ABRIDGED,
            abridged = true,
        )
    }

    @Test
    fun relaysReqPqMediaToTelegramDc2() {
        roundTrip(
            protoTag = MtProtoConstants.PROTO_TAG_INTERMEDIATE,
            abridged = false,
            media = true,
        )
    }

    @Test
    fun relaysReqPqOverTcpFallback() {
        roundTrip(
            protoTag = MtProtoConstants.PROTO_TAG_INTERMEDIATE,
            abridged = false,
            tcpOnly = true,
        )
    }

    @Test
    fun relaysReqPqOverCloudflareFallback() {
        roundTrip(
            protoTag = MtProtoConstants.PROTO_TAG_INTERMEDIATE,
            abridged = false,
            cfOnly = true,
        )
    }

    private fun roundTrip(
        protoTag: ByteArray,
        abridged: Boolean,
        media: Boolean = false,
        tcpOnly: Boolean = false,
        cfOnly: Boolean = false,
    ) {
        if (tcpOnly) {
            val dcIp = ProxyConfig.DC_DEFAULT_IPS[2]
            if (dcIp == null || !tcpReachable(dcIp, 443)) {
                assumeTrue(false, "no direct TCP route to DC2 for the fallback test")
                return
            }
        }
        if (cfOnly && !tcpReachable("kws2.$CF_TEST_DOMAIN", 443)) {
            assumeTrue(false, "Cloudflare fallback domain is not reachable")
            return
        }
        val port = freePort()
        val config = ProxyConfig(
            port = port,
            secretHex = secretHex,
            dcRedirects = if (tcpOnly || cfOnly) emptyMap() else mapOf(2 to "149.154.167.220"),
            fallbackCf = cfOnly,
            fallbackTcp = !cfOnly,
            cfDomains = if (cfOnly) listOf(CF_TEST_DOMAIN) else ProxyConfig.DEFAULT_CF_DOMAINS,
            connectTimeoutMs = 10_000,
        )
        val status = AtomicReference(EngineStatus())
        val logs = mutableListOf<String>()
        val engine = ProxyEngine(
            config,
            ProxyLog { level, message ->
                synchronized(logs) { logs.add("$level $message") }
            },
            object : ProxyEngine.Listener {
                override fun onState(next: EngineStatus) {
                    status.set(next)
                }
            },
        )
        assertTrue(engine.start(), "engine did not start: ${logs.joinToString("\n")}")
        assertEquals(EngineState.RUNNING, status.get().state)
        try {
            val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val client = buildClient(secret, protoTag, if (media) -2 else 2)
            val message = intermediateMessage(reqPqMulti(nonce))
            val packet = if (abridged) abridgedFrame(message) else intermediateFrame(message)

            val reply = try {
                sendAndReceive(port, client, packet, abridged)
            } catch (t: SocketTimeoutException) {
                assumeTrue(false, "Telegram did not answer in time: ${t.message}")
                return
            }

            val buffer = ByteBuffer.wrap(assertNotNull(reply, "empty response from Telegram"))
                .order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(0L, buffer.long, "auth_key_id must be zero for unencrypted messages")
            buffer.long // msg_id
            val msgLen = buffer.int
            assertEquals(reply.size - 20, msgLen, "msg_len does not match payload")
            val tlId = buffer.int
            assertEquals(0x05162463, tlId, "expected resPQ, got TL 0x%08X".format(tlId))
            val echoed = ByteArray(16).also { buffer.get(it) }
            assertContentEquals(nonce, echoed)
        } finally {
            engine.stop()
            println("engine log:\n" + logs.joinToString("\n"))
        }
    }

    private fun sendAndReceive(
        port: Int,
        client: Client,
        packet: ByteArray,
        abridged: Boolean,
    ): ByteArray? {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress("127.0.0.1", port), 10_000)
            socket.soTimeout = 20_000
            val output = BufferedOutputStream(socket.getOutputStream())
            val input = BufferedInputStream(socket.getInputStream())

            output.write(client.handshake)
            output.flush()
            output.write(client.encrypt(packet))
            output.flush()

            return readFrame(input, client, abridged)
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readFrame(input: BufferedInputStream, client: Client, abridged: Boolean): ByteArray {
        val chunk = ByteArray(8192)
        val plain = ByteArrayOutputStream()
        while (true) {
            val read = input.read(chunk)
            if (read < 0) error("Telegram closed the connection after ${plain.size()} plaintext bytes")
            if (read == 0) continue
            plain.write(client.decrypt(chunk.copyOf(read)))
            val bytes = plain.toByteArray()
            val header = frameHeader(bytes, abridged) ?: continue
            if (bytes.size >= header.prefix + header.length) {
                return bytes.copyOfRange(header.prefix, header.prefix + header.length)
            }
        }
    }

    private data class Header(val prefix: Int, val length: Int)

    private fun frameHeader(bytes: ByteArray, abridged: Boolean): Header? {
        if (bytes.isEmpty()) return null
        return if (abridged) {
            val first = bytes[0].toInt() and 0xFF
            if (first == 0x7F || first == 0xFF) {
                if (bytes.size < 4) return null
                val length = ((bytes[1].toInt() and 0xFF) or
                    ((bytes[2].toInt() and 0xFF) shl 8) or
                    ((bytes[3].toInt() and 0xFF) shl 16)) * 4
                if (length <= 0) error("invalid abridged length")
                Header(4, length)
            } else {
                val length = (first and 0x7F) * 4
                if (length <= 0) error("invalid abridged length")
                Header(1, length)
            }
        } else {
            if (bytes.size < 4) return null
            val length = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.LITTLE_ENDIAN).int
            assertTrue(length in 4..1_000_000, "unexpected packet length $length")
            Header(4, length)
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun tcpReachable(host: String, port: Int): Boolean = try {
        Socket().use {
            it.connect(InetSocketAddress(host, port), 5_000)
        }
        true
    } catch (_: Exception) {
        false
    }

    private fun reqPqMulti(nonce: ByteArray): ByteArray =
        ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0xbe7e8ef1.toInt())
            .put(nonce)
            .array()

    private fun intermediateMessage(body: ByteArray): ByteArray =
        ByteBuffer.allocate(20 + body.size).order(ByteOrder.LITTLE_ENDIAN)
            .putLong(0)
            .putLong((System.currentTimeMillis() / 1000L) shl 32)
            .putInt(body.size)
            .put(body)
            .array()

    private fun intermediateFrame(message: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + message.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(message.size)
            .put(message)
            .array()

    private fun abridgedFrame(message: ByteArray): ByteArray {
        require(message.size % 4 == 0) { "abridged message must be padded to 4 bytes" }
        val words = message.size / 4
        return if (words < 0x7F) {
            byteArrayOf(words.toByte()) + message
        } else {
            byteArrayOf(0x7F, (words and 0xFF).toByte(), ((words ushr 8) and 0xFF).toByte(), ((words ushr 16) and 0xFF).toByte()) + message
        }
    }

    private class Client(
        val handshake: ByteArray,
        private val encryptCipher: Cipher,
        private val decryptCipher: Cipher,
    ) {
        fun encrypt(data: ByteArray): ByteArray = encryptCipher.update(data)
        fun decrypt(data: ByteArray): ByteArray = decryptCipher.update(data)
    }

    private fun buildClient(secret: ByteArray, protoTag: ByteArray, dc: Int): Client {
        val random = SecureRandom()
        val init = ByteArray(64)
        while (true) {
            random.nextBytes(init)
            if (init[0] == 0xEF.toByte()) continue
            if (MtProtoConstants.RESERVED_STARTS.any { init.copyOfRange(0, 4).contentEquals(it) }) continue
            if (init.copyOfRange(4, 8).contentEquals(MtProtoConstants.RESERVED_CONTINUE)) continue
            break
        }
        val prekey = init.copyOfRange(8, 40)
        val iv = init.copyOfRange(40, 56)
        val key = sha256(prekey + secret)
        val ciphertext = cipher(key, iv).update(init)
        val tail = ByteArray(8)
        protoTag.copyInto(tail, 0)
        ByteBuffer.wrap(tail, 4, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(dc.toShort())
        val originalTail = init.copyOfRange(56, 64)
        for (i in 0 until 8) {
            val streamByte = ciphertext[56 + i].toInt() xor originalTail[i].toInt()
            init[56 + i] = (tail[i].toInt() xor streamByte).toByte()
        }

        val reversed = init.copyOfRange(8, 56).reversedArray()
        val decKey = sha256(reversed.copyOfRange(0, 32) + secret)
        val enc = cipher(key, iv).apply { update(ByteArray(64)) }
        val dec = cipher(decKey, reversed.copyOfRange(32, 48))
        return Client(init, enc, dec)
    }

    private fun cipher(key: ByteArray, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun assertContentEquals(expected: ByteArray, actual: ByteArray) {
        if (!expected.contentEquals(actual)) {
            error("nonce mismatch: expected ${expected.toHex()}, got ${actual.toHex()}")
        }
    }
}

private const val CF_TEST_DOMAIN = "pclead.co.uk"

private fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
