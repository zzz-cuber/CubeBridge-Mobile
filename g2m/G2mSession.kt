// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方. G2M Bridge V1.1 original author: hjleva.
package com.example.cubebridge

import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Handler
import android.os.Looper

/** One instance per explicit selection. No Activity references, no second scanner.
 * Each direction uses its own G2M links and the same one-owner worker boundary.
 * Closing this handler never cancels another session's work on the same Looper.
 */
class G2mSession(context: Context, adapter: BluetoothAdapter, worker: Looper,
                 mac: ByteArray, alias: String, solo: Boolean, ganInput: Boolean,
                 private val listener: Listener) {
    fun interface Listener { fun onEvent(type: String, value: String) }
    private val handler = Handler(worker)
    @Volatile private var closed = false
    private val callback: (String,String)->Unit = { type, detail ->
        if (!closed) listener.onEvent(type,detail)
    }
    private val forward = if (ganInput)
        G2mForward(context,adapter,handler,mac,alias,solo,callback) else null
    private val reverse = if (!ganInput)
        G2mRadio(context,adapter,handler,mac,alias,solo,callback) else null

    private fun submit(action: ()->Unit) {
        if (!closed) handler.post {
            if (!closed) try { action() }
            catch (_: RuntimeException) { callback("ERROR","无法启动二阶连接，请检查蓝牙权限后重新搜索。") }
        }
    }
    fun start(result: ScanResult, advertised: ByteArray?, name: String, gyro: Boolean) = submit {
        if (forward != null) {
            forward.setGyro(gyro)
            forward.start(result, advertised, name)
        } else {
            check(name.startsWith("WCU_MY22",true))
            reverse!!.setGyro(gyro)
            reverse.start(result, advertised)
        }
    }
    fun gyro(enabled: Boolean) = submit {
        forward?.setGyro(enabled)
        reverse?.setGyro(enabled)
    }
    fun stop() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        handler.post {
            try {
                forward?.stop()
                reverse?.stop()
            } finally { handler.removeCallbacksAndMessages(null) }
        }
    }
}

/** Shared G2M wire mapping and a radio-free check of both actual routes. */
object G2mPocket {
    fun code(face: Int) = intArrayOf(1,2,0)[face] * 2

    fun history(raw: ByteArray, expected: Int): List<BridgeProtocol.GanMove> {
        if (raw.size != 20 || (raw[0].toInt() and 255)!=0xd1 ||
            (raw[2].toInt() and 255)!=expected) return emptyList()
        val length=raw[1].toInt() and 255
        if (length !in 2..16) return emptyList()
        val moves=mutableListOf<BridgeProtocol.GanMove>()
        for (i in 0 until 2*(length-1)) {
            val n=(raw[3+i/2].toInt() ushr (if(i%2==0) 4 else 0)) and 15
            val face=when(n shr 1) { 1->0; 5->1; 3->2; else->continue }
            moves.add(BridgeProtocol.GanMove(face,n and 1,(expected-i) and 255))
        }
        return moves
    }

    fun verify() {
        val p=BridgeProtocol
        val state=p.solvedFacelets()
        val mirror=G2mReverse()
        mirror.start()
        val initial=mirror.fromWcu(p.makeWcuFaceletStatePocket(state,0)).single()
        check(G2mReverse.decodeGanState(initial)?.contentEquals(state)==true)
        for (i in 0..5) {
            val face=i/2
            val turn=i%2
            val a5=p.makeWcuMovePocket(i+1,listOf((code(face)+turn) to 50))
            val move=p.parseGanGen4(mirror.fromWcu(a5).single()).moves.single()
            check(move.face==face && move.direction==turn && move.serial==i+1)
            p.applyGanMoveToFacelets(state,face,turn)
            val snapshot=G2mReverse.decodeGanState(mirror.snapshot()) ?: error("ED")
            check(p.makeWcuFaceletStatePocket(snapshot,i+1).contentEquals(p.makeWcuFaceletStatePocket(state,i+1)))
        }
        check(p.parseGanGen4(mirror.fromWcu(p.makeWcuNeutralGyroscope()).single()).quaternion!=null)
        check(mirror.turns==6)
    }
}
