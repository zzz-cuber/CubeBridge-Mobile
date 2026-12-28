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
    private val sync = PocketSync(handler) { kind, value ->
        if (!closed) listener.onEvent(kind, value)
    }
    private val callback: (String,String)->Unit = { type, detail ->
        if (!closed) {
            sync.observe(type)
            listener.onEvent(type,detail)
        }
    }
    private val forward = if (ganInput)
        G2mForward(context,adapter,handler,mac,alias,solo,sync,callback) else null
    private val reverse = if (!ganInput)
        G2mRadio(context,adapter,handler,mac,alias,solo,sync,callback) else null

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
    // RelayService holds the user's confirmation. Check the radio epoch again
    // here: a turn, re-connect or new subscription may be ahead of the UI.
    fun stamp(): Long = sync.epoch
    fun quietDelay(): Long = sync.quietDelay()
    fun writeReset(ticket: Long, expected: Long, fromApp: Boolean) = submit {
        sync.begin(ticket, expected, fromApp,
            { forward?.writeSolved() ?: reverse!!.writeSolved() },
            { ack -> publish(ack) })
    }
    private fun publish(ack: Boolean) {
        forward?.publishState()
        reverse?.publishState(ack)
    }
    fun dismissReset(expected: Long) = submit {
        if (sync.epoch == expected && !sync.active) {
            sync.dismiss()
            publish(false)
        }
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

/** A solved-state write is never queued for a retry. Only a new state read
 * following its own successful write callback can confirm it. Lives on the
 * selected physical cube's worker. Never copy arbitrary bytes across brands. */
internal class PocketSync(private val handler: Handler, private val report: (String, String) -> Unit) {
    @Volatile var epoch = 0L
        private set
    private var lastTurn = -2000L
    private var nextRefresh = 0L
    @Volatile private var refreshUntil = -1L
    private var resetRequestedUntil = 0L
    val busy get() = active || now() < resetRequestedUntil
    fun quietDelay() = (refreshUntil - now() + 1).coerceAtLeast(0L)
    private fun now() = android.os.SystemClock.elapsedRealtime()

    // Reply to the tablet immediately from the live diagram. Re-check an
    // idle, settled cube at most once per 6 s. Never fetch across a turn,
    // session change or reset. A missed optional response is not a failure.
    fun refresh(read: () -> Boolean) {
        val t = now()
        if (!subscribed || busy || t < nextRefresh || t - lastTurn < 1500) return
        if (read()) {
            nextRefresh = t + 6000
            refreshUntil = t + 1200
            report("STATE_READ", "")
        }
    }
    fun takeRefresh(): Boolean {
        val ok = subscribed && !active && now() <= refreshUntil
        refreshUntil = -1
        return ok
    }
    private var token = 0L
    private var answer = false
    private var subscribed = false
    private var publish: ((Boolean) -> Unit)? = null
    val active get() = publish != null
    var reading = false
        private set

    fun observe(kind: String) {
        when (kind) {
            "SYNC_REQUEST" -> { resetRequestedUntil = now() + 18_000; return }
            "MOVE", "GAP" -> lastTurn = android.os.SystemClock.elapsedRealtime()
            "SUB" -> subscribed = true
            "DOWN", "UNSUB" -> subscribed = false
            "READY" -> nextRefresh = now() + 4000
            "RECONNECT", "ERROR", "REFRESH_CHANGED" -> Unit
            else -> return
        }
        epoch++
        refreshUntil = -1
        resetRequestedUntil = 0
        if (active) finish(false, false)
    }

    fun begin(id: Long, expected: Long, fromApp: Boolean, write: () -> Boolean,
              onDone: (Boolean) -> Unit) {
        if (active || now() <= refreshUntil || epoch != expected || (fromApp && !subscribed) ||
            android.os.SystemClock.elapsedRealtime() - lastTurn < 2000) {
            report("SYNC_FAILED", id.toString())
            return
        }
        epoch++
        resetRequestedUntil = 0
        token = id
        answer = fromApp
        publish = onDone
        if (!runCatching { write() }.getOrDefault(false)) {
            finish(false)
            return
        }
        handler.postDelayed({ if (active && token == id) finish(false) }, 6000)
    }

    fun dismiss() { resetRequestedUntil = 0 }

    fun written(ok: Boolean, read: () -> Boolean) {
        if (!active || reading) return
        if (!ok || !runCatching { read() }.getOrDefault(false)) finish(false)
        else reading = true
    }

    fun finish(ok: Boolean, refresh: Boolean = true) {
        val notify = publish ?: return
        val verified = ok && reading
        nextRefresh = now() + 4000
        publish = null
        reading = false
        if (refresh) runCatching { notify(verified && answer) }
        report(if (verified) "SYNC_OK" else "SYNC_FAILED", token.toString())
    }
}
