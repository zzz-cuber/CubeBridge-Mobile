// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方. Reverse adapter based on G2M Bridge V1.1
// by hjleva. GAN 251 UI packet reference: gan2x2ui (see THIRD_PARTY_NOTICES.md).
package com.example.cubebridge

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * One MY22 -> GAN 251 UI bridge. The BLE owner serializes calls and uses
 * BridgeProtocol for the two independent links. All frames here are plaintext.
 */
class G2mReverse {
    var ready = false
        private set
    var needsState = false
        private set
    var gyro = true
        private set
    var battery = -1
        private set
    var turns = 0
        private set
    var poses = 0
        private set
    var lastMove = ""
        private set

    // Stickers are kept in G2M order. Only the four corners of each face are
    // used by the UI and the GAN 251 state event.
    private var stickers = BridgeProtocol.solvedFacelets()
    private var scratch = stickers.copyOf()
    val facelets: String get() = buildString(24) {
        for (face in 0..5) for (position in QUAD) append(stickers[9 * face + position])
    }
    private var physical = -1
    private var deferred: ByteArray? = null
    private var waiting = false
    private var clock = 0L
    private var ganSerial = 0
    private val history = IntArray(128)
    private var historySize = 0
    private var calibration: IntArray? = null

    /** Call again for the same device after reconnect. Keep the virtual timeline. */
    fun start(gyro: Boolean = true): List<ByteArray> {
        ready = false
        physical = -1
        deferred = null
        historySize = 0
        return listOf(command(0xa1), requestState(), powerRequest(), setGyro(gyro))
    }

    fun setGyro(enabled: Boolean): ByteArray {
        gyro = enabled
        return command(0xac, 0, if (enabled) 1 else 0)
    }

    fun powerRequest() = command(0xa4)

    fun requestState(): ByteArray {
        waiting = true
        needsState = false
        return command(0xa3)
    }

    fun fromWcu(raw: ByteArray): List<ByteArray> {
        if (raw.size != 20) return emptyList()
        return when (raw.octet(0)) {
            0xa3 -> state(raw)
            0xa4 -> {
                val value = raw.octet(1)
                if (value > 100) return emptyList()
                battery = value
                listOf(power())
            }
            0xa5 -> moves(raw)
            0xab -> {
                val sample = attitude(raw) ?: return emptyList()
                poses++
                if (ready && gyro) listOf(sample) else emptyList()
            }
            else -> emptyList()
        }
    }

    internal fun refreshPicture(raw: ByteArray): Boolean? {
        if (raw.size != 20 || raw.octet(10) != physical || waiting || deferred != null ||
            calibration != null || !ready) return null
        val check = G2mReverse()
        if (check.fromWcu(raw).isEmpty() || !check.ready) return null
        if (check.facelets == facelets) return false
        stickers = check.stickers
        historySize = 0
        return true
    }

    // A physical reset may restart the MY22 serial. Admit that discontinuity
    // only inside a confirmed readback, never for unsolicited A3 packets.
    internal fun readBack(raw: ByteArray): Boolean? {
        if (raw.size != 20 || raw.octet(0) != 0xa3 || !ready || deferred != null) return null
        val check = G2mReverse()
        if (check.fromWcu(raw).isEmpty() || !check.ready) return null
        calibration = null
        historySize = 0
        stickers = check.stickers
        physical = check.physical
        waiting = false
        needsState = false
        return stickers.contentEquals(BridgeProtocol.solvedFacelets())
    }

    private fun state(raw: ByteArray): List<ByteArray> {
        val serial = raw.octet(10)
        if (ready && (!waiting || ((serial - physical) and 255) >= 128)) return emptyList()
        val next = BridgeProtocol.solvedFacelets()
        var bit = 8
        for (face in WCU_COLORS) for (position in QUAD) {
            val color = WCU_COLORS.getOrNull(raw.bits(bit, 3)) ?: return invalidState()
            next[FACES.indexOf(face) * 9 + position] = color
            bit += 3
        }
        val corners = decodeCorners(next) ?: return invalidState()
        val tail = deferred
        val lag = if (tail == null) 0 else (tail.octet(13) - serial) and 255
        // A late snapshot can be repaired only by the six moves actually present.
        if (lag in 7..127) return invalidState()
        calibration?.let { basis ->
            for (slot in 0..7) {
                val source = corners[slot]
                val origin = basis[source and 7]
                val twist = ((source ushr 3) + 3 - (origin ushr 3)) % 3
                corners[slot] = (origin and 7) or (twist shl 3)
                for (k in 0..2) next[CORNERS[slot][(k + twist) % 3]] =
                    FACES[CORNERS[origin and 7][k] / 9]
            }
        }
        if (!ready || serial != physical || CORNERS.any { slot -> slot.any { next[it] != stickers[it] } }) {
            historySize = 0
        }
        stickers = next
        physical = serial
        ready = true
        waiting = false
        needsState = false
        deferred = null
        val frame = encodeState(corners)
        if (tail == null || lag !in 1..6) return listOf(frame)
        val recovered = moves(tail)
        return if (ready) listOf(frame) + recovered else emptyList()
    }

    private fun invalidState(): List<ByteArray> {
        if (!ready) needsState = true
        return emptyList()
    }

    private fun waitForState(raw: ByteArray): List<ByteArray> {
        val previous = deferred
        if (previous == null || ((raw.octet(13) - previous.octet(13)) and 255) < 128) {
            deferred = raw.copyOf()
        }
        ready = false
        if (!waiting) needsState = true
        return emptyList()
    }

    private fun moves(raw: ByteArray): List<ByteArray> {
        if (!ready) return waitForState(raw)
        val delta = (raw.octet(13) - physical) and 255
        if (delta == 0 || delta >= 128) return emptyList()
        if (delta > 6) return waitForState(raw)
        // Validate the entire suffix before advancing either counter. A malformed
        // newest slot must never leave older steps half applied.
        for (i in 0 until delta) if (raw.bits(112 + 3 * i, 3) !in CODES.indices) {
            return waitForState(raw)
        }
        val out = ArrayList<ByteArray>(delta)
        for (i in delta - 1 downTo 0) {
            val code = raw.bits(112 + 3 * i, 3)
            val face = CODES[code]
            val direction = code and 1
            val permutation = PERMUTATIONS[code]
            for (slot in permutation.indices) scratch[slot] = stickers[permutation[slot]]
            val old = stickers
            stickers = scratch
            scratch = old

            physical = (physical + 1) and 255
            ganSerial = (ganSerial + 1) and 65535
            clock += raw.bits(8 + i * 16, 16).coerceAtLeast(1)
            history[ganSerial and 127] = (HISTORY_FACE[face] shl 1) or direction
            historySize = (historySize + 1).coerceAtMost(history.size)
            lastMove = NAMES[code]
            turns++
            val move = command(1, 7)
            for (j in 0..3) move[2 + j] = (clock ushr (8 * j)).toByte()
            move[6] = ganSerial.toByte()
            move[7] = (ganSerial ushr 8).toByte()
            move[8] = ((direction shl 6) or FACE_MASK[face]).toByte()
            out.add(move.seal())
        }
        return out
    }

    /** Inverse of BridgeProtocol.makeWcuGyroscope. The two axis transforms
     * in that routine compose to wire order w,x,y,z. No velocity is invented. */
    private fun attitude(raw: ByteArray): ByteArray? {
        val q = DoubleArray(4) { i ->
            val p = 1 + 4 * i
            val value = raw.octet(p) or (raw.octet(p + 1) shl 8) or
                (raw.octet(p + 2) shl 16) or (raw.octet(p + 3) shl 24)
            value / 1073741824.0
        }
        val norm = sqrt(q.sumOf { it * it })
        if (norm !in 0.85..1.15) return null
        val out = command(0xec, 10)
        for (i in q.indices) {
            val magnitude = (abs(q[i]) * 32767.0 / norm).roundToInt().coerceAtMost(32767)
            val word = if (q[i] < 0 && magnitude != 0) magnitude or 0x8000 else magnitude
            out[2 + i * 2] = (word ushr 8).toByte()
            out[3 + i * 2] = word.toByte()
        }
        return out.seal()
    }

    private fun decodeCorners(colors: CharArray): IntArray? {
        val corners = IntArray(8)
        var used = 0
        var total = 0
        for ((slot, indices) in CORNERS.withIndex()) {
            val twist = indices.indexOfFirst { colors[it] == 'U' || colors[it] == 'D' }
            if (twist < 0) return null
            val piece = CORNERS.indexOfFirst { source ->
                (0..2).all { colors[indices[(twist + it) % 3]] == FACES[source[it] / 9] }
            }
            if (piece < 0 || (used and (1 shl piece)) != 0) return null
            used = used or (1 shl piece)
            total += twist
            corners[slot] = piece or (twist shl 3)
        }
        if (total % 3 != 0) return null
        return corners
    }

    private fun encodeState(corners: IntArray): ByteArray {
        val out = command(0xed, 14, ganSerial, ganSerial ushr 8)
        for (slot in 0..7) {
            if (slot < 7) out.put(32 + 3 * slot, 3, corners[slot] and 7)
            out.put(53 + 2 * slot, 2, corners[slot] ushr 3)
        }
        // Fixed Gen4 frame layout; the reserved edge fields stay at identity.
        for (i in 0..10) out.put(69 + 4 * i, 4, i)
        return out.seal()
    }

    fun snapshot(): ByteArray = encodeState(checkNotNull(decodeCorners(stickers)))

    /** Only after user confirmation. Relabel the current corners for the session.
     * This local helper is separate from a verified physical readback. */
    fun reset(): ByteArray {
        check(ready)
        val current = checkNotNull(decodeCorners(stickers))
        val basis = calibration ?: IntArray(8) { it }
        val remap = IntArray(8)
        for (slot in 0..7) {
            val entry = current[slot]
            remap[entry and 7] = slot or (entry and 24)
        }
        calibration = IntArray(8) { piece ->
            val first = basis[piece]
            val second = remap[first and 7]
            (second and 7) or ((((first ushr 3) + (second ushr 3)) % 3) shl 3)
        }
        historySize = 0
        stickers = BridgeProtocol.solvedFacelets()
        return snapshot()
    }

    fun isReset(raw: ByteArray) = raw.contentEquals(RESET)
    fun resetAck() = record(0xd2, 1)

    private fun name() = record(0xfc, 0, *"GAN251Ui".map { it.code }.toIntArray())
    private fun power() = record(0xef, 0, battery)
    fun initial(): List<ByteArray> = buildList {
        add(name())
        if (ready) add(snapshot())
        if (battery >= 0) add(power())
    }

    fun fromGan(raw: ByteArray): List<ByteArray> {
        if (raw.size != 20) return emptyList()
        val op = raw.octet(0)
        val len = raw.octet(1)
        return when {
            op == 0xdf && len == 3 -> listOf(name(), record(0xfd, 0, 2),
                record(0xfe, 0, 16), record(0xfa, 0, 0xea, 7, 12, 24))
            op == 0xdd && len == 4 && raw.octet(2) == 0 -> when (raw.octet(3)) {
                0xef -> if (battery >= 0) listOf(power()) else emptyList()
                0xed -> if (ready) listOf(snapshot()) else emptyList()
                else -> emptyList()
            }
            op == 0xd1 && len == 4 && ready -> history(raw.octet(2), raw.octet(4))
            else -> emptyList()
        }
    }

    private fun history(last: Int, count: Int): List<ByteArray> {
        // The 251 uses D1, low-byte serial + packed newest-first pairs.
        // Never synthesize missing turns, including after a reset or re-anchor.
        val age = (ganSerial - last) and 255
        if (count !in 2..32 || count % 2 != 0 || age + count > historySize) {
            return listOf(snapshot())
        }
        return buildList {
            var offset = 0
            while (offset < count) {
                val take = minOf(count - offset, 30)
                val frame = command(0xd1, 1 + take / 2, last - offset)
                for (i in 0 until take) {
                    frame.put(24 + i * 4, 4, history[(last - offset - i) and 127])
                }
                add(frame.seal())
                offset += take
            }
        }
    }

    companion object {
        /** Read a plaintext GAN 251 ED record for G2M's forward baseline.
         * Transport framing belongs to the caller. Only the seven explicitly
         * reported corners are required. The last piece and twist are implied.
         */
        @JvmStatic fun decodeGanState(raw: ByteArray): CharArray? {
            if (raw.size < 9 || raw.octet(0) != 0xed || raw.octet(1) !in 7..(raw.size - 2)) return null
            val out = BridgeProtocol.solvedFacelets()
            var remaining = 255
            var total = 0
            for (slot in 0..7) {
                val piece = if (slot < 7) raw.bits(32 + 3 * slot, 3) else remaining.countTrailingZeroBits()
                val twist = if (slot < 7) raw.bits(53 + 2 * slot, 2) else (3 - total % 3) % 3
                if ((remaining and (1 shl piece)) == 0 || twist > 2) return null
                remaining = remaining xor (1 shl piece)
                total += twist
                for (k in 0..2) out[CORNERS[slot][(k + twist) % 3]] = FACES[CORNERS[piece][k] / 9]
            }
            return out
        }

        private const val FACES = "URFDLB"
        private const val WCU_COLORS = "FBUDLR"
        private val QUAD = intArrayOf(0, 2, 6, 8)
        private val CORNERS = arrayOf(
            intArrayOf(8, 9, 20), intArrayOf(6, 18, 38),
            intArrayOf(0, 36, 47), intArrayOf(2, 45, 11),
            intArrayOf(29, 26, 15), intArrayOf(27, 44, 24),
            intArrayOf(33, 53, 42), intArrayOf(35, 17, 51)
        )
        private val CODES = intArrayOf(2, 2, 0, 0, 1, 1)
        private val NAMES = arrayOf("F", "F'", "U", "U'", "R", "R'")
        private val FACE_MASK = intArrayOf(2, 32, 8)
        private val HISTORY_FACE = intArrayOf(1, 5, 3)
        // Ask G2M for the six permutations once, outside the high-rate path.
        private val PERMUTATIONS = Array(CODES.size) { code ->
            val layout = CharArray(54) { it.toChar() }
            BridgeProtocol.applyGanMoveToFacelets(layout, CODES[code], code and 1)
            IntArray(layout.size) { layout[it].code }
        }
        // The two solved requests have different wire layouts. Keep the GAN
        // request private and return copies so no mutation changes recognition.
        internal fun ganSolved() = RESET.copyOf()
        internal fun wcuSolved() = BridgeProtocol.makeWcuFaceletStatePocket(
            BridgeProtocol.solvedFacelets(), 0).also { it[0] = 0xa2.toByte() }

        private val RESET = command(0xd2, 13, 5, 0x39, 0x77, 0, 0, 1, 0x23, 0x45, 0x67, 0x89, 0xab)

        private fun command(vararg bytes: Int) = ByteArray(20) { if (it < bytes.size) bytes[it].toByte() else 0 }
        private fun record(op: Int, vararg payload: Int) = command(op, payload.size, *payload).seal()
        private fun ByteArray.octet(i: Int) = this[i].toInt() and 255
        private fun ByteArray.bits(bit: Int, count: Int): Int {
            var value = 0
            for (i in bit until bit + count) {
                value = (value shl 1) or ((octet(i / 8) ushr (7 - i % 8)) and 1)
            }
            return value
        }
        // Only used on zero-filled fields.
        private fun ByteArray.put(bit: Int, count: Int, value: Int) {
            for (i in 0 until count) {
                val index = (bit + i) / 8
                val one = (value ushr (count - 1 - i)) and 1
                this[index] = (octet(index) or (one shl (7 - (bit + i) % 8))).toByte()
            }
        }
        private fun ByteArray.seal(): ByteArray {
            var crc = 0xffff
            for (i in 0 until 18) {
                crc = crc xor (octet(i) shl 8)
                repeat(8) {
                    crc = ((crc shl 1) and 65535) xor (if ((crc and 0x8000) != 0) 0x1021 else 0)
                }
            }
            this[18] = crc.toByte()
            this[19] = (crc ushr 8).toByte()
            return this
        }
    }
}
