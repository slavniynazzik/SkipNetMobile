package com.skipnet.mobile.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket

class WsHandshakeException(
    val statusCode: Int,
    message: String,
) : IOException(message)

/**
 * Minimal RFC 6455 client used by the proxy. It intentionally works directly
 * on sockets so we can control SNI / Host independently (domain fronting) and
 * connect to a specific Telegram DC IP.
 */
internal class RawWebSocket private constructor(
    private val socket: Socket,
    private val input: BufferedInputStream,
    private val output: BufferedOutputStream,
) : Closeable {
    @Volatile private var closed = false
    private val fragment = ByteArrayOutputStream()
    private val random = SecureRandom()

    fun isClosed(): Boolean = closed || socket.isClosed

    @Synchronized
    fun send(data: ByteArray, opcode: Int = OP_BINARY) {
        if (closed) throw IOException("WebSocket is closed")
        output.write(buildFrame(opcode, data))
        output.flush()
    }

    @Synchronized
    fun sendBatch(parts: List<ByteArray>) {
        if (closed) throw IOException("WebSocket is closed")
        for (part in parts) output.write(buildFrame(OP_BINARY, part))
        output.flush()
    }

    fun recv(): ByteArray? {
        while (!closed) {
            val (opcode, payload, fin) = readFrame()
            when (opcode) {
                OP_CLOSE -> {
                    closed = true
                    synchronized(this) {
                        try {
                            output.write(
                                buildFrame(
                                    OP_CLOSE,
                                    payload.copyOfRange(0, minOf(2, payload.size)),
                                ),
                            )
                            output.flush()
                        } catch (_: Exception) {
                        }
                    }
                    return null
                }
                OP_PING -> {
                    try {
                        send(payload, OP_PONG)
                    } catch (_: Exception) {
                    }
                    continue
                }
                OP_PONG -> continue
                OP_CONT, OP_TEXT, OP_BINARY -> {
                    if (fin && fragment.size() == 0) return payload
                    fragment.write(payload)
                    if (fragment.size() > MAX_MESSAGE_LEN) {
                        throw IOException("WebSocket message too large")
                    }
                    if (!fin) continue
                    val message = fragment.toByteArray()
                    fragment.reset()
                    return message
                }
                else -> continue
            }
        }
        return null
    }

    override fun close() {
        synchronized(this) {
            if (!closed) {
                closed = true
                try {
                    output.write(buildFrame(OP_CLOSE, ByteArray(0)))
                    output.flush()
                } catch (_: Exception) {
                }
            }
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    private fun buildFrame(opcode: Int, data: ByteArray): ByteArray {
        val maskKey = ByteArray(4).also(random::nextBytes)
        val length = data.size
        val out = ByteArrayOutputStream(length + 14)
        out.write(0x80 or opcode)
        val maskBit = 0x80
        when {
            length < 126 -> out.write(maskBit or length)
            length < 65536 -> {
                out.write(maskBit or 126)
                out.write((length ushr 8) and 0xFF)
                out.write(length and 0xFF)
            }
            else -> {
                out.write(maskBit or 127)
                for (shift in 56 downTo 0 step 8) out.write(((length.toLong() ushr shift) and 0xFF).toInt())
            }
        }
        out.write(maskKey)
        val masked = ByteArray(length)
        for (i in data.indices) masked[i] = (data[i].toInt() xor maskKey[i and 3].toInt()).toByte()
        out.write(masked)
        return out.toByteArray()
    }

    private fun readFrame(): Triple<Int, ByteArray, Boolean> {
        val header = readExact(2)
        val fin = (header[0].toInt() and 0x80) != 0
        val opcode = header[0].toInt() and 0x0F
        var length = (header[1].toInt() and 0x7F).toLong()
        if (length == 126L) {
            val ext = readExact(2)
            length = (((ext[0].toInt() and 0xFF) shl 8) or (ext[1].toInt() and 0xFF)).toLong()
        } else if (length == 127L) {
            val ext = readExact(8)
            length = 0
            for (b in ext) length = (length shl 8) or (b.toLong() and 0xFF)
        }
        if (length < 0 || length > MAX_MESSAGE_LEN) throw IOException("WebSocket frame too large: $length")
        val masked = (header[1].toInt() and 0x80) != 0
        val maskKey = if (masked) readExact(4) else null
        val payload = readExact(length.toInt())
        if (maskKey != null) {
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i and 3].toInt()).toByte()
        }
        return Triple(opcode, payload, fin)
    }

    private fun readExact(count: Int): ByteArray {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(out, offset, count - offset)
            if (read < 0) throw EOFException("WebSocket closed while reading")
            offset += read
        }
        return out
    }

    companion object {
        const val OP_CONT = 0x0
        const val OP_TEXT = 0x1
        const val OP_BINARY = 0x2
        const val OP_CLOSE = 0x8
        const val OP_PING = 0x9
        const val OP_PONG = 0xA
        private const val MAX_MESSAGE_LEN = 16 * 1024 * 1024
        private const val MAX_HEADER_BYTES = 64 * 1024
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        private const val DOH_TIMEOUT_MS = 2_500

        private val tlsContext: SSLContext by lazy {
            SSLContext.getInstance("TLS").apply { init(null, null, null) }
        }

        fun connect(
            host: String,
            domain: String,
            path: String = "/apiws",
            sni: String? = null,
            secure: Boolean = true,
            timeoutMs: Int = 10_000,
        ): RawWebSocket {
            val port = if (secure) 443 else 80
            var raw: Socket? = null
            try {
                val plain = connectAddress(host, port, timeoutMs)
                raw = plain

                val socket: Socket = if (secure) {
                    val ssl = tlsContext.socketFactory
                        .createSocket(plain, sni ?: domain, port, true) as SSLSocket
                    val params = ssl.sslParameters
                    val serverName = sni ?: domain
                    val fronting = sni != null && sni != domain
                    if (!isIpLiteral(serverName)) {
                        params.serverNames = listOf(SNIHostName(serverName))
                    }
                    // Always authenticate the TLS peer. Without fronting the
                    // JSSE check verifies the certificate against the SNI name.
                    // With fronting the SNI differs from the Host header, so we
                    // verify manually below against the expected names instead
                    // of accepting any CA-signed certificate.
                    params.endpointIdentificationAlgorithm = if (fronting) null else "HTTPS"
                    ssl.sslParameters = params
                    ssl.soTimeout = timeoutMs
                    ssl.startHandshake()
                    if (fronting) verifyHostname(ssl, domain, serverName)
                    ssl
                } else {
                    plain
                }

                val keyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val wsKey = java.util.Base64.getEncoder().encodeToString(keyBytes)
                val request = buildString {
                    append("GET ").append(path).append(" HTTP/1.1\r\n")
                    append("Host: ").append(domain).append("\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Key: ").append(wsKey).append("\r\n")
                    append("Sec-WebSocket-Version: 13\r\n")
                    append("Sec-WebSocket-Protocol: binary\r\n")
                    append("\r\n")
                }
                val out = BufferedOutputStream(socket.getOutputStream())
                out.write(request.toByteArray(Charsets.US_ASCII))
                out.flush()
                val input = BufferedInputStream(socket.getInputStream())

                val statusLine = readLine(input)
                    ?: throw WsHandshakeException(0, "empty HTTP response")
                val parts = statusLine.split(' ', limit = 3)
                val status = parts.getOrNull(1)?.toIntOrNull() ?: 0
                val headers = HashMap<String, String>()
                var headerBytes = 0
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    headerBytes += line.length
                    if (headerBytes > MAX_HEADER_BYTES) {
                        throw WsHandshakeException(status, "HTTP headers too large")
                    }
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] =
                            line.substring(colon + 1).trim()
                    }
                }
                if (status != 101) {
                    throw WsHandshakeException(status, statusLine)
                }
                val expectedAccept = java.util.Base64.getEncoder()
                    .encodeToString(sha1((wsKey + WS_GUID).toByteArray(Charsets.US_ASCII)))
                val actualAccept = headers["sec-websocket-accept"]
                if (actualAccept == null || actualAccept != expectedAccept) {
                    throw WsHandshakeException(status, "invalid Sec-WebSocket-Accept")
                }
                socket.soTimeout = 0
                return RawWebSocket(socket, input, out)
            } catch (t: Throwable) {
                try {
                    raw?.close()
                } catch (_: Exception) {
                }
                throw t
            }
        }

        /**
         * Connects to [host]:[port]. IP literals are used directly; hostnames are
         * resolved via DoH first so carrier DNS blocking does not break the CF
         * fallback, then via the system resolver as a last resort.
         */
        private fun connectAddress(host: String, port: Int, timeoutMs: Int): Socket {
            val addresses: List<java.net.InetAddress> = if (isIpLiteral(host)) {
                listOf(java.net.InetAddress.getByName(host))
            } else {
                // DoH is a nicety, not a requirement: cap it so a blocked DoH
                // endpoint cannot stall the whole connection attempt.
                val dohTimeout = minOf(timeoutMs, DOH_TIMEOUT_MS)
                val doh = DohResolver.resolve(host, dohTimeout)
                if (doh.isNotEmpty()) {
                    doh
                } else {
                    java.net.InetAddress.getAllByName(host).toList()
                }
            }
            var lastError: Throwable? = null
            for (address in addresses) {
                val candidate = Socket()
                try {
                    candidate.tcpNoDelay = true
                    candidate.connect(InetSocketAddress(address, port), timeoutMs)
                    candidate.soTimeout = timeoutMs
                    return candidate
                } catch (t: Throwable) {
                    lastError = t
                    try {
                        candidate.close()
                    } catch (_: Exception) {
                    }
                }
            }
            throw (lastError ?: IOException("no address for $host"))
        }

        private fun sha1(data: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-1").digest(data)

        private fun readLine(input: BufferedInputStream): String? {
            val buf = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8")
                if (b == '\n'.code) break
                if (b != '\r'.code) buf.write(b)
                if (buf.size() > 16 * 1024) throw IOException("HTTP header line too long")
            }
            return buf.toString("UTF-8")
        }

        private fun isIpLiteral(value: String): Boolean {
            if (value.contains(':')) return true
            val parts = value.split('.')
            return parts.size == 4 && parts.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
        }

        /**
         * Verifies the peer certificate against at least one of [names].
         *
         * Used for domain fronting where the TLS SNI and the HTTP Host differ:
         * both names are legitimate identities for this connection, so a
         * certificate for either one authenticates the peer. This prevents the
         * previous "accept any CA-signed certificate" behaviour.
         */
        private fun verifyHostname(ssl: SSLSocket, vararg names: String) {
            val cert = ssl.session.peerCertificates.firstOrNull() as? X509Certificate
                ?: throw SSLPeerUnverifiedException("no peer certificate")
            val candidates = names.filter { it.isNotBlank() && !isIpLiteral(it) }
            val matched = candidates.any { name -> matchesHostname(cert, name) }
            if (!matched) {
                throw SSLPeerUnverifiedException(
                    "certificate does not match ${candidates.joinToString(" / ")}",
                )
            }
        }

        private fun matchesHostname(cert: X509Certificate, host: String): Boolean {
            val lowerHost = host.lowercase().trimEnd('.')
            val sanNames = cert.subjectAlternativeNames
                ?.mapNotNull { entry ->
                    // type 2 = dNSName
                    if (entry.size >= 2 && entry[0] == 2) (entry[1] as? String)?.lowercase() else null
                }
                .orEmpty()
            if (sanNames.isNotEmpty()) {
                return sanNames.any { matchName(it.trimEnd('.'), lowerHost) }
            }
            // Legacy fallback: parse the Common Name from the subject.
            val cn = Regex("(?:^|,)CN=([^,]+)")
                .find(cert.subjectX500Principal.name)
                ?.groupValues?.get(1)
                ?.trim()
                ?.lowercase()
            return cn != null && matchName(cn, lowerHost)
        }

        private fun matchName(pattern: String, host: String): Boolean {
            if (!pattern.startsWith("*.")) return pattern == host
            val suffix = pattern.substring(1) // ".example.com"
            if (!host.endsWith(suffix)) return false
            val prefix = host.substring(0, host.length - suffix.length)
            return prefix.isNotEmpty() && !prefix.contains('.')
        }
    }
}
