// SPDX-License-Identifier: GPL-3.0-only
package com.example.cubebridge

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/** Pure JVM tests with the original G2M protocol as the other endpoint. */
object ReverseTests {
    private val g = BridgeProtocol
    private val solved = g.solvedFacelets()
    private val mask = intArrayOf(8, 72, 2, 66, 32, 96)
    private val axis = intArrayOf(2, 2, 0, 0, 1, 1)
    private val wcuMac = byteArrayOf(1, 3, 5, 7, 9, 11)
    private val ganMac = byteArrayOf(-8, -7, -6, -5, -4, -3)
    private fun command(vararg ints: Int) = ByteArray(20) { ints.getOrNull(it)?.toByte() ?: 0 }
    private fun ByteArray.u(i: Int) = this[i].toInt() and 255
    private fun ByteArray.word(i: Int) = u(i) or (u(i + 1) shl 8)
    private fun ByteArray.checkRecord(op: Int) {
        check(size == 20 && u(0) == op && u(1) in 1..16)
        var crc = 65535
        for (i in 0..17) {
            var byte = u(i) xor (crc ushr 8)
            byte = byte xor (byte ushr 4)
            crc = ((crc shl 8) xor (byte shl 12) xor (byte shl 5) xor byte) and 65535
        }
        check(word(18) == crc)
        check(contentEquals(g.gan251Decrypt(g.gan251Encrypt(this, ganMac), ganMac)))
    }

    private fun CharArray.corners() = buildString {
        for (face in 0..5) for (position in intArrayOf(0, 2, 6, 8)) {
            append(this@corners[face * 9 + position])
        }
    }

    private fun handshake() {
        val r = G2mReverse()
        val init = r.start()
        check(init.map { it.u(0) } == listOf(0xa1, 0xa3, 0xa4, 0xac))
        check(init.last().contentEquals(command(0xac, 0, 1)))
        val state = command(0xdd, 4, 0, 0xed)
        val power = command(0xdd, 4, 0, 0xef)
        check(!r.ready && r.fromGan(state).isEmpty() && r.fromGan(power).isEmpty())
        check(r.initial().size == 1)
        val info = r.fromGan(command(0xdf, 3))
        check(info.map { it.u(0) } == listOf(0xfc, 0xfd, 0xfe, 0xfa))
        check(info.first().copyOfRange(3, 11).decodeToString() == "GAN251Ui")
        info.forEach { it.checkRecord(it.u(0)) }
        check(r.fromWcu(command(0xa3)).isEmpty() && !r.ready && r.needsState)
        check(r.requestState().contentEquals(command(0xa3)) && !r.needsState)
        val ed = r.fromWcu(g.makeWcuFaceletStatePocket(solved, 40)).single()
        ed.checkRecord(0xed)
        check(r.ready && ed.word(2) == 0 && r.facelets == "UUUURRRRFFFFDDDDLLLLBBBB")
        check(ed.u(4) == 5 && ed.u(5) == 0x39 && ed.u(6) == 0x70)
        check(G2mReverse.decodeGanState(ed)?.contentEquals(solved) == true)
        check(G2mReverse.decodeGanState(byteArrayOf()) == null)
        check(G2mReverse.decodeGanState(command(0xed, 14)) == null)
        check(G2mReverse.decodeGanState(ed.copyOf(8)) == null)
        check(G2mReverse.decodeGanState(ed.copyOf().apply { this[0] = 1 }) == null)
        check(G2mReverse.decodeGanState(ed.copyOf().apply { this[1] = 0 }) == null)
        check(G2mReverse.decodeGanState(ed.copyOf().apply { this[1] = 19 }) == null)
        check(G2mReverse.decodeGanState(ed.copyOf().apply { this[6] = 0x76 }) == null)
        // Independent ED vector for R. Corner order [4,1,2,0,7,5,6,3],
        // twists [2,0,0,1,1,0,0,2], with the last corner inferred.
        val right = command(0xed, 7, 1, 0, 0x85, 0x0f, 0x74, 0x0a, 0)
        val rightPicture = solved.copyOf()
        g.applyGanMoveToFacelets(rightPicture, 1, 0)
        check(G2mReverse.decodeGanState(right)?.corners() == rightPicture.corners())
        check(r.fromGan(state).single().contentEquals(ed))
        check(r.fromWcu(command(0xa4, 101)).isEmpty() && r.battery == -1)
        val ef = r.fromWcu(g.makeWcuBattery(49)).single()
        ef.checkRecord(0xef)
        check(r.battery == 49 && ef.u(3) == 49 && r.fromGan(power).single().contentEquals(ef))
        check(r.initial().map { it.u(0) } == listOf(0xfc, 0xed, 0xef))
        val reset = command(0xd2, 13, 5, 0x39, 0x77, 0, 0, 1, 0x23, 0x45, 0x67, 0x89, 0xab)
        check(r.isReset(reset) && r.fromGan(reset).isEmpty())
        reset[9] = 0
        check(!r.isReset(reset) && r.fromGan(reset).isEmpty())
        r.resetAck().checkRecord(0xd2)
        for (size in 0..64) if (size != 20) {
            check(r.fromGan(state.copyOf(size)).isEmpty() && r.fromWcu(ef.copyOf(size)).isEmpty())
        }
    }

    private fun motion() {
        val r = G2mReverse()
        r.start()
        r.fromWcu(g.makeWcuFaceletStatePocket(solved, 0))
        val before = r.snapshot()
        val rand = Random(251)
        repeat(200) {
            val values = DoubleArray(4) { rand.nextDouble(-1.0, 1.0) }
            val norm = sqrt(values.sumOf { it * it })
            val sample = BridgeProtocol.GanQuaternion(values[0], values[1], values[2], values[3])
            val frame = r.fromWcu(g.makeWcuGyroscope(sample)).single()
            frame.checkRecord(0xec)
            check(frame.u(1) == 10 && frame.word(10) == 0)
            val q = checkNotNull(g.parseGanGen4(frame).quaternion)
            val actual = doubleArrayOf(q.x, q.y, q.z, q.w)
            for (i in actual.indices) check(abs(actual[i] - values[i] / norm) < 0.00005)
        }
        check(r.fromWcu(command(0xab)).isEmpty() && r.poses == 200)
        check(r.setGyro(false).contentEquals(command(0xac)))
        check(r.fromWcu(g.makeWcuNeutralGyroscope()).isEmpty() && r.poses == 201)
        r.setGyro(true)
        check(r.fromWcu(g.makeWcuNeutralGyroscope()).single().u(2) == 127)
        check(r.turns == 0 && r.snapshot().contentEquals(before))
    }

    private fun highRate() {
        val r = G2mReverse()
        val physical = solved.copyOf()
        r.start()
        r.fromWcu(g.makeWcuFaceletStatePocket(physical, 253))
        val random = Random(22)
        val actions = IntArray(600) { random.nextInt(6) }
        val history = mutableListOf<Pair<Int, Int>>()
        for (i in actions.indices) {
            val code = actions[i]
            g.applyGanMoveToFacelets(physical, axis[code], code and 1)
            history.add(0, code to 50)
            if (history.size > 6) history.removeAt(6)
            val raw = g.makeWcuMovePocket((254 + i) and 255, history)
            val sealed = g.moyuEncrypt(raw, wcuMac)
            val packet = r.fromWcu(g.moyuDecrypt(sealed, wcuMac)).single()
            packet.checkRecord(1)
            check(packet.word(6) == i + 1 && packet.u(8) == mask[code])
            check(packet.word(2) == (i + 1) * 50 && packet.word(4) == 0)
            val move = g.parseGanGen4(packet).moves.single()
            check(move.direction == (code and 1) && move.face == axis[code])
            check(r.turns == i + 1 && r.facelets == physical.corners())
            check(G2mReverse.decodeGanState(r.snapshot())?.corners() == physical.corners())
            check(r.fromWcu(raw).isEmpty())
            if (i % 23 == 0) {
                val afterMove = r.snapshot()
                r.requestState()
                val afterRead = r.fromWcu(g.makeWcuFaceletStatePocket(physical, i + 254)).single()
                check(afterMove.contentEquals(afterRead))
            }
        }
        val result = r.fromGan(command(0xd1, 4, 600 and 255, 0, 32))
        check(result.size == 2)
        var end = 600
        for (frame in result) {
            frame.checkRecord(0xd1)
            check(frame.u(2) == (end and 255))
            repeat((frame.u(1) - 1) * 2) { i ->
                val nibble = (frame.u(3 + i / 2) ushr (if (i % 2 == 0) 4 else 0)) and 15
                check(nibble == intArrayOf(6, 7, 2, 3, 10, 11)[actions[--end]])
            }
        }
        check(end == 568)
        check(r.fromGan(command(0xd1, 4, 200, 0, 16)).single().u(0) == 0xed)
        check(r.snapshot().word(2) == 600)
    }

    private fun gapsAndReconnect() {
        val r = G2mReverse()
        r.start()
        fun state(serial: Int) = g.makeWcuFaceletStatePocket(solved, serial)
        fun moves(serial: Int, vararg codes: Int) =
            g.makeWcuMovePocket(serial, codes.map { it to 50 })
        // First A5 crossed the initial A3 read. Replay only the missing suffix.
        check(r.fromWcu(moves(1, 1, 0)).isEmpty() && !r.ready)
        check(r.fromWcu(state(255)).map { it.u(0) } == listOf(0xed, 1, 1))
        check(r.turns == 2 && r.facelets == solved.corners())
        val recovered = r.fromWcu(moves(7, 5, 4, 3, 2, 1, 0))
        check(recovered.map { it.u(8) } == mask.toList() && r.turns == 8)
        check(r.fromWcu(moves(6, 4)).isEmpty() && r.turns == 8)
        check(r.fromWcu(moves(9, 7, 2)).isEmpty() && r.turns == 8 && r.needsState && !r.ready)
        r.requestState()
        r.fromWcu(state(9))
        check(r.ready && !r.needsState)
        check(r.fromWcu(moves(23, 5)).isEmpty() && r.needsState)
        r.requestState()
        check(r.fromWcu(state(10)).isEmpty() && r.needsState)
        r.requestState()
        check(r.fromWcu(state(23)).single().word(2) == 8 && r.ready)
        val actual = solved.copyOf()
        repeat(3) { n ->
            val code = n * 2
            g.applyGanMoveToFacelets(actual, axis[code], 0)
            r.fromWcu(moves(24 + n, code))
            val latest = r.snapshot()
            r.requestState()
            check(r.fromWcu(g.makeWcuFaceletStatePocket(actual, 24 + n)).single().contentEquals(latest))
            val baseline = r.reset()
            check(r.facelets == solved.corners())
            r.start(false)
            check(!r.ready && !r.gyro)
            val restored = r.fromWcu(g.makeWcuFaceletStatePocket(actual, 24 + n)).single()
            check(restored.contentEquals(baseline) && r.facelets == solved.corners())
        }
        check(r.turns == 11)
    }

    @JvmStatic fun main(args: Array<String>) {
        handshake()
        motion()
        highRate()
        gapsAndReconnect()
        println("G2M reverse OK: MY22 to GAN 251, 600 turns at simulated 20 TPS, 200 poses, ED/D1/EF, gaps, calibration and reconnect")
    }
}
