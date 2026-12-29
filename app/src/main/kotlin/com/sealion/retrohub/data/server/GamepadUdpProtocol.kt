package com.sealion.retrohub.data.server

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import kotlin.math.abs

/**
 * One full controller state sent phone -> car over UDP.
 *
 * Every datagram carries the complete state (all held keys + all axes), so a lost or
 * reordered packet is repaired by the next one instead of stalling the stream the way a
 * TCP/WebSocket retransmission does.
 */
internal class GamepadSnapshot(
    val clientId: Int,
    val token: Int,
    val seq: Int,
    val playerPort: Int,
    val pressedKeys: IntArray,
    /** [leftX/dpadX..] laid out as source * 2 (+1 for Y); see [GamepadUdpProtocol.AXIS_COUNT]. */
    val axes: FloatArray,
)

internal object GamepadUdpProtocol {
    const val MAX_KEYS = 32
    const val MOTION_SOURCES = 3
    const val AXIS_COUNT = MOTION_SOURCES * 2

    private const val MAGIC_0: Byte = 'S'.code.toByte()
    private const val MAGIC_SNAPSHOT: Byte = 'G'.code.toByte()
    private const val MAGIC_ACK: Byte = 'A'.code.toByte()
    private const val VERSION: Byte = 1
    private const val AXIS_SCALE = 32767f

    fun encodeSnapshot(snapshot: GamepadSnapshot): ByteArray {
        val keyCount = minOf(snapshot.pressedKeys.size, MAX_KEYS)
        val buf = ByteBuffer.allocate(17 + keyCount * 2 + AXIS_COUNT * 2)
        buf.put(MAGIC_0).put(MAGIC_SNAPSHOT).put(VERSION)
        buf.putInt(snapshot.clientId).putInt(snapshot.token).putInt(snapshot.seq)
        buf.put(snapshot.playerPort.toByte())
        buf.put(keyCount.toByte())
        for (i in 0 until keyCount) {
            buf.putShort(snapshot.pressedKeys[i].toShort())
        }
        for (i in 0 until AXIS_COUNT) {
            val value = snapshot.axes.getOrElse(i) { 0f }.coerceIn(-1f, 1f)
            buf.putShort(Math.round(value * AXIS_SCALE).toShort())
        }
        return buf.array()
    }

    fun decodeSnapshot(data: ByteArray, length: Int): GamepadSnapshot? {
        if (length < 17 || length > data.size) return null
        val buf = ByteBuffer.wrap(data, 0, length)
        return try {
            if (buf.get() != MAGIC_0 || buf.get() != MAGIC_SNAPSHOT || buf.get() != VERSION) return null
            val clientId = buf.int
            val token = buf.int
            val seq = buf.int
            val playerPort = buf.get().toInt()
            val keyCount = buf.get().toInt()
            if (playerPort !in 0..3 || keyCount !in 0..MAX_KEYS) return null
            val keys = IntArray(keyCount) { buf.short.toInt() and 0xFFFF }
            val axes = FloatArray(AXIS_COUNT) { (buf.short / AXIS_SCALE).coerceIn(-1f, 1f) }
            GamepadSnapshot(clientId, token, seq, playerPort, keys, axes)
        } catch (_: BufferUnderflowException) {
            null
        }
    }

    fun encodeAck(seq: Int): ByteArray =
        ByteBuffer.allocate(6).put(MAGIC_0).put(MAGIC_ACK).putInt(seq).array()

    fun decodeAck(data: ByteArray, length: Int): Int? {
        if (length != 6 || data[0] != MAGIC_0 || data[1] != MAGIC_ACK) return null
        return ByteBuffer.wrap(data, 2, 4).int
    }
}

/**
 * Car-side input state of one remote controller. Turns WebSocket key/motion messages and UDP
 * snapshots into de-duplicated key/motion events, and can release everything that is still
 * held when the phone disappears (so a dropped link never leaves a button stuck down).
 */
internal class RemoteInputState(
    private val emitKey: (port: Int, keyCode: Int, action: Int) -> Unit,
    private val emitMotion: (port: Int, source: Int, x: Float, y: Float) -> Unit,
) {
    private var port = 0
    private val pressed = LinkedHashSet<Int>()
    private val axes = FloatArray(GamepadUdpProtocol.AXIS_COUNT)
    private var lastSeq: Int? = null

    @Synchronized
    fun applyKey(playerPort: Int, keyCode: Int, isDown: Boolean) {
        switchPort(playerPort)
        if (isDown) {
            if (pressed.add(keyCode)) emitKey(port, keyCode, ACTION_DOWN)
        } else {
            pressed.remove(keyCode)
            // Forward even when we never saw the DOWN: an extra UP is harmless, a missing one is not.
            emitKey(port, keyCode, ACTION_UP)
        }
    }

    @Synchronized
    fun applyMotion(playerPort: Int, source: Int, x: Float, y: Float) {
        if (source !in 0 until GamepadUdpProtocol.MOTION_SOURCES) return
        switchPort(playerPort)
        setAxes(source, x, y)
    }

    /** @return false when the snapshot is older than one already applied (reordered datagram). */
    @Synchronized
    fun applySnapshot(snapshot: GamepadSnapshot): Boolean {
        val previous = lastSeq
        // Wrap-safe "is newer" comparison.
        if (previous != null && snapshot.seq - previous <= 0) return false
        lastSeq = snapshot.seq
        switchPort(snapshot.playerPort)

        val incoming = snapshot.pressedKeys.toSet()
        val released = pressed.filter { it !in incoming }
        released.forEach {
            pressed.remove(it)
            emitKey(port, it, ACTION_UP)
        }
        snapshot.pressedKeys.forEach {
            if (pressed.add(it)) emitKey(port, it, ACTION_DOWN)
        }
        for (source in 0 until GamepadUdpProtocol.MOTION_SOURCES) {
            setAxes(source, snapshot.axes[source * 2], snapshot.axes[source * 2 + 1])
        }
        return true
    }

    @Synchronized
    fun releaseAll() {
        pressed.toList().forEach { emitKey(port, it, ACTION_UP) }
        pressed.clear()
        for (source in 0 until GamepadUdpProtocol.MOTION_SOURCES) {
            setAxes(source, 0f, 0f)
        }
    }

    private fun switchPort(newPort: Int) {
        val clamped = newPort.coerceIn(0, 3)
        if (clamped == port) return
        releaseAll()
        port = clamped
    }

    private fun setAxes(source: Int, x: Float, y: Float) {
        val ix = source * 2
        if (abs(axes[ix] - x) < AXIS_EPSILON && abs(axes[ix + 1] - y) < AXIS_EPSILON) return
        axes[ix] = x
        axes[ix + 1] = y
        emitMotion(port, source, x, y)
    }

    private companion object {
        const val ACTION_DOWN = 0 // KeyEvent.ACTION_DOWN
        const val ACTION_UP = 1 // KeyEvent.ACTION_UP
        const val AXIS_EPSILON = 0.0005f
    }
}
