package com.sealion.retrohub.data.server

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadUdpProtocolTest {

    private val events = mutableListOf<String>()
    private val state = RemoteInputState(
        emitKey = { port, key, action -> events += "K$port:$key:${if (action == 0) "D" else "U"}" },
        emitMotion = { port, source, x, y -> events += "M$port:$source:$x:$y" },
    )

    private fun snapshot(seq: Int, keys: IntArray = intArrayOf(), port: Int = 0, axes: FloatArray = FloatArray(6)) =
        GamepadSnapshot(clientId = 7, token = 0x1234ABCD, seq = seq, playerPort = port, pressedKeys = keys, axes = axes)

    @Test
    fun snapshotRoundTrips() {
        val original = snapshot(
            seq = -5,
            keys = intArrayOf(96, 97, 108),
            port = 2,
            axes = floatArrayOf(0f, 0f, 1f, -1f, 0.5f, -0.25f),
        )
        val bytes = GamepadUdpProtocol.encodeSnapshot(original)
        val decoded = GamepadUdpProtocol.decodeSnapshot(bytes, bytes.size)!!

        assertEquals(7, decoded.clientId)
        assertEquals(0x1234ABCD, decoded.token)
        assertEquals(-5, decoded.seq)
        assertEquals(2, decoded.playerPort)
        assertArrayEquals(intArrayOf(96, 97, 108), decoded.pressedKeys)
        assertArrayEquals(original.axes, decoded.axes, 0.0001f)
    }

    @Test
    fun malformedPacketsAreRejected() {
        val bytes = GamepadUdpProtocol.encodeSnapshot(snapshot(seq = 1, keys = intArrayOf(96)))
        assertNull(GamepadUdpProtocol.decodeSnapshot(bytes, bytes.size - 1)) // truncated
        assertNull(GamepadUdpProtocol.decodeSnapshot(ByteArray(40), 40)) // wrong magic
        assertNull(GamepadUdpProtocol.decodeSnapshot("SEALION_DISCOVER_PROBE".toByteArray(), 22))
        val badPort = bytes.copyOf().also { it[15] = 9 }
        assertNull(GamepadUdpProtocol.decodeSnapshot(badPort, badPort.size))
    }

    @Test
    fun ackRoundTrips() {
        val ack = GamepadUdpProtocol.encodeAck(123456)
        assertEquals(123456, GamepadUdpProtocol.decodeAck(ack, ack.size))
        assertNull(GamepadUdpProtocol.decodeAck(ByteArray(6), 6))
    }

    @Test
    fun lostPacketsAreRepairedByNextSnapshot() {
        // DOWN(96) packet lost entirely; DOWN(97) arrives carrying both keys.
        assertTrue(state.applySnapshot(snapshot(seq = 2, keys = intArrayOf(96, 97))))
        assertEquals(listOf("K0:96:D", "K0:97:D"), events)

        // UP(96) packet lost; a later heartbeat only lists 97.
        events.clear()
        assertTrue(state.applySnapshot(snapshot(seq = 5, keys = intArrayOf(97))))
        assertEquals(listOf("K0:96:U"), events)
    }

    @Test
    fun duplicateAndReorderedSnapshotsAreIgnored() {
        state.applySnapshot(snapshot(seq = 10, keys = intArrayOf(96)))
        events.clear()

        assertFalse(state.applySnapshot(snapshot(seq = 10, keys = intArrayOf(96)))) // burst repeat of same seq
        assertFalse(state.applySnapshot(snapshot(seq = 9))) // late older packet must not release the key
        assertTrue(state.applySnapshot(snapshot(seq = 11, keys = intArrayOf(96)))) // identical state, newer seq
        assertTrue(events.isEmpty())
    }

    @Test
    fun sequenceNumberWrapsAround() {
        state.applySnapshot(snapshot(seq = Int.MAX_VALUE, keys = intArrayOf(96)))
        events.clear()
        assertTrue(state.applySnapshot(snapshot(seq = Int.MIN_VALUE)))
        assertEquals(listOf("K0:96:U"), events)
    }

    @Test
    fun axesEmitOnlyOnChange() {
        val moved = floatArrayOf(0f, 0f, 0.5f, -0.5f, 0f, 0f)
        state.applySnapshot(snapshot(seq = 1, axes = moved))
        state.applySnapshot(snapshot(seq = 2, axes = moved))
        assertEquals(listOf("M0:1:0.5:-0.5"), events)
    }

    @Test
    fun releaseAllFreesHeldKeysAndCentersSticks() {
        state.applyKey(1, 96, isDown = true)
        state.applyMotion(1, 1, 1f, 0f)
        events.clear()

        state.releaseAll()
        assertEquals(listOf("K1:96:U", "M1:1:0.0:0.0"), events)

        events.clear()
        state.releaseAll() // idempotent
        assertTrue(events.isEmpty())
    }

    @Test
    fun webSocketAndUdpShareOneState() {
        state.applyKey(0, 96, isDown = true) // sent over WebSocket before UDP was confirmed
        events.clear()

        state.applySnapshot(snapshot(seq = 1, keys = intArrayOf(96))) // same key via UDP: no duplicate DOWN
        assertTrue(events.isEmpty())

        state.applyKey(0, 96, isDown = true) // duplicate DOWN over WebSocket is swallowed too
        assertTrue(events.isEmpty())
    }

    @Test
    fun changingPlayerPortReleasesKeysOnOldPort() {
        state.applySnapshot(snapshot(seq = 1, keys = intArrayOf(96), port = 0))
        events.clear()
        state.applySnapshot(snapshot(seq = 2, keys = intArrayOf(96), port = 1))
        assertEquals(listOf("K0:96:U", "K1:96:D"), events)
    }
}
