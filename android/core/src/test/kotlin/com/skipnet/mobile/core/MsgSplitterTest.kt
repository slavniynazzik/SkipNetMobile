package com.skipnet.mobile.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MsgSplitterTest {
    @Test
    fun waitsForCompleteIntermediatePacket() {
        val splitter = MsgSplitter(MtProtoConstants.PROTO_INTERMEDIATE_INT)
        val packet = intermediate(ByteArray(12) { it.toByte() })

        assertTrue(splitter.split(packet.copyOfRange(0, 7), packet.copyOfRange(0, 7)).isEmpty())
        val parts = splitter.split(packet.copyOfRange(7, packet.size), packet.copyOfRange(7, packet.size))
        assertEquals(1, parts.size)
        assertContentEquals(packet, parts.single())
    }

    @Test
    fun splitsSeveralIntermediatePacketsInOneChunk() {
        val splitter = MsgSplitter(MtProtoConstants.PROTO_INTERMEDIATE_INT)
        val first = intermediate(ByteArray(8) { 1 })
        val second = intermediate(ByteArray(4) { 2 })
        val parts = splitter.split(first + second, first + second)
        assertEquals(2, parts.size)
        assertContentEquals(first, parts[0])
        assertContentEquals(second, parts[1])
    }

    @Test
    fun keepsTrailingPartialPacketBuffered() {
        val splitter = MsgSplitter(MtProtoConstants.PROTO_INTERMEDIATE_INT)
        val first = intermediate(ByteArray(4) { 3 })
        val second = intermediate(ByteArray(16) { 4 })
        val joined = first + second

        val firstBatch = splitter.split(joined.copyOfRange(0, first.size + 3), joined.copyOfRange(0, first.size + 3))
        assertEquals(1, firstBatch.size)
        assertContentEquals(first, firstBatch.single())

        val secondBatch = splitter.split(
            joined.copyOfRange(first.size + 3, joined.size),
            joined.copyOfRange(first.size + 3, joined.size),
        )
        assertEquals(1, secondBatch.size)
        assertContentEquals(second, secondBatch.single())
    }

    @Test
    fun supportsAbridgedShortAndLongLengths() {
        val splitter = MsgSplitter(MtProtoConstants.PROTO_ABRIDGED_INT)
        val short = abridged(ByteArray(64) { 5 })
        val long = abridged(ByteArray(512) { 6 })

        val parts = splitter.split(short + long, short + long)
        assertEquals(2, parts.size)
        assertContentEquals(short, parts[0])
        assertContentEquals(long, parts[1])
    }

    @Test
    fun disablesSplittingWhenLengthLooksInvalid() {
        val splitter = MsgSplitter(MtProtoConstants.PROTO_INTERMEDIATE_INT)
        val zeroLength = ByteArray(4) // intermediate length 0
        val payload = ByteArray(10) { 7 }

        val parts = splitter.split(zeroLength + payload, zeroLength + payload)
        assertEquals(1, parts.size)
        assertContentEquals(zeroLength + payload, parts.single())

        val passthrough = ByteArray(5) { 8 }
        assertContentEquals(passthrough, splitter.split(passthrough, passthrough).single())
    }

    private fun intermediate(payload: ByteArray): ByteArray =
        ByteBuffer.allocate(4 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(payload.size)
            .put(payload)
            .array()

    private fun abridged(payload: ByteArray): ByteArray {
        require(payload.size % 4 == 0)
        val words = payload.size / 4
        val header = if (words < 0x7F) {
            byteArrayOf(words.toByte())
        } else {
            byteArrayOf(
                0x7F,
                (words and 0xFF).toByte(),
                ((words ushr 8) and 0xFF).toByte(),
                ((words ushr 16) and 0xFF).toByte(),
            )
        }
        return header + payload
    }
}
