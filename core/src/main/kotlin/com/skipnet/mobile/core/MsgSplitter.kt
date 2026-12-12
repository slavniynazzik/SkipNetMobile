package com.skipnet.mobile.core

/**
 * Splits a TCP byte stream into individual MTProto transport packets so each
 * can be sent as a separate WebSocket binary message. Mirrors the upstream
 * MsgSplitter behaviour for abridged / intermediate / padded-intermediate.
 *
 * Buffers are byte arrays (not boxed lists) because this runs on every chunk
 * of proxied traffic, including media downloads.
 */
internal class MsgSplitter(private val protoInt: Int) {
    private val cipherBuf = ByteQueue()
    private val plainBuf = ByteQueue()
    private var disabled = false

    fun split(cipher: ByteArray, plain: ByteArray): List<ByteArray> {
        if (cipher.isEmpty()) return emptyList()
        if (disabled) return listOf(cipher)

        cipherBuf.append(cipher)
        plainBuf.append(plain)

        val parts = ArrayList<ByteArray>(2)
        var offset = 0
        val total = cipherBuf.size
        while (offset < total) {
            val packetLen = nextPacketLen(offset, total - offset) ?: break
            if (packetLen <= 0) {
                parts.add(cipherBuf.copyRange(offset, total - offset))
                offset = total
                disabled = true
                break
            }
            parts.add(cipherBuf.copyRange(offset, packetLen))
            offset += packetLen
        }
        if (offset > 0) {
            cipherBuf.consume(offset)
            plainBuf.consume(offset)
        }
        return parts
    }

    fun flush(): List<ByteArray> {
        if (cipherBuf.size == 0) return emptyList()
        val tail = cipherBuf.copyRange(0, cipherBuf.size)
        cipherBuf.clear()
        plainBuf.clear()
        return listOf(tail)
    }

    private fun nextPacketLen(offset: Int, available: Int): Int? {
        if (available <= 0) return null
        return when (protoInt) {
            MtProtoConstants.PROTO_ABRIDGED_INT -> nextAbridgedLen(offset, available)
            MtProtoConstants.PROTO_INTERMEDIATE_INT,
            MtProtoConstants.PROTO_PADDED_INTERMEDIATE_INT -> nextIntermediateLen(offset, available)
            else -> 0
        }
    }

    private fun nextAbridgedLen(offset: Int, available: Int): Int? {
        val first = plainBuf.byteAt(offset)
        val payloadLen: Int
        val headerLen: Int
        if (first == 0x7F || first == 0xFF) {
            if (available < 4) return null
            payloadLen = (plainBuf.byteAt(offset + 1) or
                (plainBuf.byteAt(offset + 2) shl 8) or
                (plainBuf.byteAt(offset + 3) shl 16)) * 4
            headerLen = 4
        } else {
            payloadLen = (first and 0x7F) * 4
            headerLen = 1
        }
        if (payloadLen <= 0) return 0
        val packetLen = headerLen + payloadLen
        if (packetLen > MAX_PACKET_LEN) return 0
        if (available < packetLen) return null
        return packetLen
    }

    private fun nextIntermediateLen(offset: Int, available: Int): Int? {
        if (available < 4) return null
        val payloadLen = (plainBuf.byteAt(offset) or
            (plainBuf.byteAt(offset + 1) shl 8) or
            (plainBuf.byteAt(offset + 2) shl 16) or
            (plainBuf.byteAt(offset + 3) shl 24)) and 0x7FFFFFFF
        if (payloadLen <= 0) return 0
        val packetLen = 4 + payloadLen
        if (packetLen > MAX_PACKET_LEN) return 0
        if (available < packetLen) return null
        return packetLen
    }

    /**
     * Rejects absurd packet lengths instead of buffering until they arrive.
     * Matches the 16 MiB WebSocket frame cap; larger ads are treated as an
     * unsupported transport and passed through unchanged.
     */
    private companion object {
        const val MAX_PACKET_LEN = 16 * 1024 * 1024
    }

    /** Growable FIFO of bytes with amortized O(1) append/consume. */
    private class ByteQueue {        private var buffer = ByteArray(16 * 1024)
        private var head = 0
        private var tail = 0

        val size: Int get() = tail - head

        fun append(data: ByteArray) {
            ensureCapacity(size + data.size)
            data.copyInto(buffer, tail)
            tail += data.size
        }

        fun byteAt(offset: Int): Int = buffer[head + offset].toInt() and 0xFF

        fun copyRange(offset: Int, length: Int): ByteArray =
            buffer.copyOfRange(head + offset, head + offset + length)

        fun consume(count: Int) {
            head += count
            if (head == tail) {
                head = 0
                tail = 0
            } else if (head > buffer.size / 2) {
                compact()
            }
        }

        fun clear() {
            head = 0
            tail = 0
        }

        private fun compact() {
            buffer.copyInto(buffer, 0, head, tail)
            tail -= head
            head = 0
        }

        private fun ensureCapacity(required: Int) {
            if (tail + (required - size) <= buffer.size) return
            var next = buffer.size
            while (next < required) next = next shl 1
            val grown = ByteArray(next)
            buffer.copyInto(grown, 0, head, tail)
            tail -= head
            head = 0
            buffer = grown
        }
    }
}
