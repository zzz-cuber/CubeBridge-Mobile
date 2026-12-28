// SPDX-License-Identifier: GPL-3.0-only
// G2M Bridge V1.1 by hjleva, integrated with permission.
// Reverse-direction Android transport and lifecycle adaptation by z的三次方.
// The G2M dispatcher is mirrored here: serialize GATT writes, retain each
// numbered movement until acknowledged and coalesce only orientation samples.
@file:Suppress("DEPRECATION")
package com.example.cubebridge

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.ParcelUuid
import android.os.SystemClock
import java.util.ArrayDeque
import java.util.UUID

/** MY22 peripheral -> bridge -> GAN 251 client, confined to the host's BLE handler. */
@SuppressLint("MissingPermission")
internal class G2mRadio(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val handler: Handler,
    private val virtualMac: ByteArray,
    private val alias: String,
    private val solo: Boolean,
    private val sync: PocketSync,
    private val event: (String, String) -> Unit
) {
    private val wcuService = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb0")
    private val wcuNotify = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb1")
    private val wcuWrite = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb2")
    private val ganService = UUID.fromString("00000010-0000-fff7-fff6-fff5fff4fff0")
    private fun uuid16(id: String) = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")
    private val ganNotify = uuid16("fff6")
    private val ganWrite = uuid16("fff5")
    private val ccc = uuid16("2902")
    private val info = mapOf(
        uuid16("2a24") to "GAN251Ui", uuid16("2a26") to "1.0",
        uuid16("2a27") to "1.1", uuid16("2a29") to "GANCUBE"
    )
    private val bridge = G2mReverse()
    private var active = false
    private var gyro = true
    private var cube: BluetoothDevice? = null
    private lateinit var cubeMac: ByteArray
    private var input: Input? = null
    private var tries = 0
    private var lastMoveAt = -1L
    private var output: Output? = null

    private fun now() = SystemClock.elapsedRealtime()
    private fun log(text: String) = event("LOG", text)
    private fun fail(text: String) {
        if (!active) return
        stop()
        event("ERROR", text)
    }
    private fun safely(task: () -> Unit) {
        if (!active) return
        try { task() }
        catch (_: SecurityException) { fail("请允许附近设备权限，再重新搜索。") }
        catch (e: Exception) { fail("二阶蓝牙服务异常（${e.javaClass.simpleName}），请重新搜索。") }
    }
    private fun later(ms: Long, task: () -> Unit) {
        handler.postDelayed({ safely(task) }, ms)
    }

    fun start(result: ScanResult, advertised: ByteArray? = null) {
        if (cube != null) return
        active = true
        safely {
            cube = result.device
            val data = result.scanRecord?.manufacturerSpecificData
            val packetId = data?.let {
                (0 until it.size()).mapNotNull { i -> it.valueAt(i) }.firstOrNull { b -> b.size >= 6 }
            }?.takeLast(6)?.toByteArray()?.reversedArray()
            cubeMac = advertised?.takeIf { it.size == 6 }?.copyOf() ?: packetId
                ?: result.device.address.split(":").map { it.toInt(16).toByte() }.toByteArray()
            if (cubeMac.size != 6 || (!solo && virtualMac.size != 6))
                fail("未取得完整的二阶蓝牙标识，请重新搜索。")
            else connect()
        }
    }
    private fun connect() {
        val device = cube ?: return
        val link = Input()
        input = link
        link.gatt = device.connectGatt(context, false, link, BluetoothDevice.TRANSPORT_LE,
            BluetoothDevice.PHY_LE_1M_MASK, handler)
        if (link.gatt == null) link.lost("无法打开实体连接") else link.monitor()
    }
    fun setGyro(enabled: Boolean) {
        gyro = enabled
        if (!enabled) output?.pose = null
        safely { input?.takeIf { it.listening }?.send(bridge.setGyro(enabled)) }
    }
    fun writeSolved() = input?.writeSolved() == true

    fun publishState(ack: Boolean) {
        val host = output ?: return
        if (input?.synced != true || !bridge.ready) return
        if (ack) host.enqueue(bridge.resetAck())
        host.enqueue(bridge.snapshot())
    }

    fun refresh() = safely { input?.takeIf { it.listening }?.askState() }
    fun stop() {
        active = false
        val oldInput = input
        val oldOutput = output
        input = null
        output = null
        oldInput?.close()
        oldOutput?.close()
    }

    /** One selected MY22, one pending ATT write. A replacement owns fresh callbacks. */
    private inner class Input : BluetoothGattCallback() {
        var gatt: BluetoothGatt? = null
        private var rx: BluetoothGattCharacteristic? = null
        private var tx: BluetoothGattCharacteristic? = null
        private var cccd: BluetoothGattDescriptor? = null
        private val commands = ArrayDeque<ByteArray>()
        private var writing = false
        private var opInFlight = -1
        private var writeAt = 0L
        private var deadline = now() + 15_000
        private var lastRead = 0L
        private var nextPower = 0L
        private var retries = 0
        private var waiting = false
        private var recovering = false
        var listening = false
        var synced = false

        private fun live(g: BluetoothGatt) = input === this && gatt === g
        fun close() {
            val old = gatt
            gatt = null
            runCatching { old?.disconnect() }
            runCatching { old?.close() }
        }
        fun lost(reason: String) {
            if (input !== this) return
            input = null
            close()
            output?.pose = null
            if (tries >= 4) return fail("$reason，重连未成功。请唤醒魔方后重新搜索。")
            val wait = 1000L shl tries++
            event("RECONNECT", "$reason，${wait / 1000} 秒后重连。")
            later(wait) { if (input == null) connect() }
        }
        fun monitor() {
            if (input !== this) return
            val t = now()
            when {
                (!synced || recovering) && t >= deadline -> return lost(if (listening) "未读到二阶图案" else "连接超时")
                writing && t - writeAt >= 8000 -> return lost("魔方指令无回调")
                listening && !writing && !bridge.ready && t - lastRead >= 1500 -> askState()
                synced && !writing && !sync.busy && t >= nextPower && t - lastMoveAt > 1500 -> {
                    nextPower = t + 120_000
                    send(bridge.powerRequest())
                }
            }
            later(500) { monitor() }
        }
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, state: Int) {
            if (!live(g)) return
            safely {
                if (status != 0 || state == BluetoothProfile.STATE_DISCONNECTED) lost("实体断开（$status）")
                else if (state == BluetoothProfile.STATE_CONNECTED && !g.discoverServices()) lost("未能发现实体服务")
            }
        }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (!live(g)) return
            safely {
                if (status != 0) return@safely lost("实体服务读取失败")
                val svc = g.getService(wcuService)
                val notify = svc?.getCharacteristic(wcuNotify)
                val desc = notify?.getDescriptor(ccc)
                val write = svc?.getCharacteristic(wcuWrite)
                if (notify == null || desc == null || write == null)
                    return@safely fail("未找到魔域二阶服务，请核对型号后重新搜索。")
                rx = notify
                tx = write
                cccd = desc
                val enable = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                val accepted = g.setCharacteristicNotification(notify, true) && if (Build.VERSION.SDK_INT >= 33)
                    g.writeDescriptor(desc, enable) == 0 else desc.setValue(enable) && g.writeDescriptor(desc)
                if (!accepted) lost("实体通知未启用")
            }
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (!live(g) || d !== cccd || listening) return
            safely {
                if (status != 0) return@safely lost("实体通知订阅失败")
                listening = true
                lastRead = now()
                deadline = lastRead + 12_000
                nextPower = lastRead + 120_000
                bridge.start(gyro).forEach { send(it) }
            }
        }
        fun refreshPicture() {
            if (!synced || recovering || writing || waiting || !listening || commands.isNotEmpty()) return
            sync.refresh {
                send(ByteArray(20).also { it[0] = 0xa3.toByte() })
                writing && opInFlight == 0xa3
            }
        }
        fun requestPower() {
            if (!sync.busy && !recovering && !writing && now() + 90_000 >= nextPower) {
                nextPower = now() + 120_000
                send(bridge.powerRequest())
            }
        }
        fun writeSolved(): Boolean {
            if (!synced || !bridge.ready || recovering || !listening || writing ||
                waiting || commands.isNotEmpty() || tx == null || gatt == null) return false
            send(G2mReverse.wcuSolved())
            return writing && opInFlight == 0xa2
        }
        fun askState() {
            lastRead = now()
            send(bridge.requestState())
        }
        fun send(frame: ByteArray) {
            if (input !== this) return
            // Repeated switch taps can replace a queued command, never an active write.
            commands.removeIf { it[0] == frame[0] }
            commands.addLast(frame)
            drain()
        }
        private fun drain() {
            if (writing || commands.isEmpty() || input !== this || waiting) return
            val g = gatt ?: return
            val ch = tx ?: return
            val type = if (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            val packet = BridgeProtocol.moyuEncrypt(commands.first, cubeMac)
            val ok = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(ch, packet, type) == 0
                else { ch.writeType = type; ch.setValue(packet) && g.writeCharacteristic(ch) }
            if (!ok) {
                if (commands.first.op() == 0xa2) {
                    commands.removeFirst()
                    return // A confirmed physical write must never be retried later.
                }
                if (++retries > 3) return lost("系统暂未受理魔方指令")
                waiting = true
                later(150L * retries) { waiting = false; drain() }
                return
            }
            opInFlight = commands.removeFirst().op()
            retries = 0
            writing = true
            writeAt = now()
        }
        override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (!live(g) || ch !== tx || !writing) return
            safely {
                writing = false
                val op = opInFlight
                opInFlight = -1
                if (op == 0xa2) sync.written(status == 0) {
                    lastRead = now()
                    // Keep reset readback separate from normal recovery. It must
                    // be submitted now, ahead of a newly queued gyro preference.
                    commands.addFirst(ByteArray(20).also { it[0] = 0xa3.toByte() })
                    drain()
                    writing && opInFlight == 0xa3
                }
                else if (op == 0xa3 && status != 0 && sync.reading) sync.finish(false)
                if (status != 0) log("魔方指令未确认（$status）")
                drain()
            }
        }
        @Deprecated("Android 13 callback")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            ch.value?.let { onCharacteristicChanged(g, ch, it) }
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, bytes: ByteArray) {
            if (!live(g) || ch !== rx || !listening || bytes.size != 20) return
            safely {
                val moves = bridge.turns
                val poses = bridge.poses
                val battery = bridge.battery
                val raw = BridgeProtocol.moyuDecrypt(bytes, cubeMac)
                if (sync.reading && raw.op() == 0xa3) {
                    val solved = bridge.readBack(raw)
                    if (solved != null) event("SNAPSHOT",bridge.facelets)
                    sync.finish(solved == true)
                    return@safely
                }
                if (raw.op() == 0xa3 && sync.takeRefresh()) {
                    when (bridge.refreshPicture(raw)) {
                        true -> { event("REFRESH_CHANGED",bridge.facelets); publishState(false) }
                        false -> event("STATE_MATCH","")
                        null -> Unit
                    }
                    return@safely
                }
                val frames = bridge.fromWcu(raw)
                if (bridge.battery != battery && bridge.battery >= 0) event("BATTERY", bridge.battery.toString())
                if (bridge.poses != poses) event("POSE", "")
                if ((bridge.needsState || (synced && !bridge.ready)) && !recovering) {
                    event("GAP","")
                    recovering = true
                    deadline = now() + 12_000
                    askState()
                    log("转动记录不完整，正在重读二阶图案。")
                }
                if (!bridge.ready) return@safely
                val first = !synced
                if (first || recovering || frames.any { it.op() == 0xed }) {
                    synced = true
                    recovering = false
                    event("READY", bridge.facelets)
                }
                if (first) {
                    later(30_000) { if (input === this) tries = 0 }
                    if (!solo && output == null) {
                        val host = Output()
                        output = host
                        host.open()
                    }
                }
                repeat(bridge.turns - moves) {
                    lastMoveAt = now()
                    event("MOVE", bridge.facelets)
                }
                frames.forEach { output?.enqueue(it) }
            }
        }
    }

    private fun ByteArray.op() = this[0].toInt() and 255
    private class Frame(val packet: ByteArray, val op: Int, val epoch: Int)

    /** GAN 251 server. A peer session is independent of the selected WCU connection. */
    private inner class Output : BluetoothGattServerCallback() {
        private var server: BluetoothGattServer? = null
        private var advertiser: BluetoothLeAdvertiser? = null
        private var advertising: AdvertiseCallback? = null
        private val notify = BluetoothGattCharacteristic(ganNotify,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ)
        private var registering: UUID? = null
        private var peer: BluetoothDevice? = null
        private var subscribed = false
        private var epoch = 0
        private val early = ArrayDeque<ByteArray>()
        private val fifo = ArrayDeque<Frame>()
        private var flight: Frame? = null
        private var waiting = false
        private var retries = 0
        var pose: ByteArray? = null

        // Android server callbacks arrive on binder threads. Never let a callback
        // belonging to a closed server advance its replacement's queue.
        private fun post(delay: Long = 0, task: () -> Unit) {
            later(delay) { if (output === this) task() }
        }
        fun open() {
            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            advertiser = adapter.bluetoothLeAdvertiser ?: return fail("手机当前无法开启蓝牙广播。")
            server = manager.openGattServer(context, this) ?: return fail("无法开启魔方星球蓝牙服务。")
            val svc = BluetoothGattService(ganService, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            notify.addDescriptor(BluetoothGattDescriptor(ccc,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
            svc.addCharacteristic(notify)
            svc.addCharacteristic(BluetoothGattCharacteristic(ganWrite,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE))
            register(svc)
        }
        private fun register(service: BluetoothGattService) {
            registering = service.uuid
            if (server?.addService(service) != true) return fail("注册魔方星球蓝牙服务失败。")
            post(6000) { if (registering == service.uuid) fail("注册魔方星球蓝牙服务超时。") }
        }
        override fun onServiceAdded(status: Int, service: BluetoothGattService) = post {
            if (registering != service.uuid) return@post
            if (status != 0) return@post fail("二阶蓝牙服务注册失败（$status）。")
            registering = null
            if (service.uuid == ganService) {
                val device = BluetoothGattService(uuid16("180a"), BluetoothGattService.SERVICE_TYPE_PRIMARY)
                info.keys.forEach { device.addCharacteristic(BluetoothGattCharacteristic(it,
                    BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ)) }
                register(device)
            } else advertise()
        }
        private fun advertise() {
            if (peer != null || advertising != null || registering != null) return
            if (adapter.name != alias) return fail("手机蓝牙名称与本次广播名不符，请重新连接。")
            val settings = AdvertiseSettings.Builder().setConnectable(true).setTimeout(0)
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build()
            // Manufacturer id + GAN prefix + reversed identifier. With the
            // 13-byte name this exactly fits legacy 31-byte advertising.
            val primary = AdvertiseData.Builder().setIncludeDeviceName(true)
                .addManufacturerData(0x0101, ByteArray(3) + virtualMac.reversedArray()).build()
            val scan = AdvertiseData.Builder().addServiceUuid(ParcelUuid(ganService)).build()
            val radio = advertiser ?: return
            val callback = object : AdvertiseCallback() {
                override fun onStartSuccess(inEffect: AdvertiseSettings) {
                    handler.post {
                        if (active && output === this@Output && advertising === this) event("ADV", alias)
                        else runCatching { radio.stopAdvertising(this) }
                    }
                }
                override fun onStartFailure(code: Int) = post {
                    if (advertising === this) fail("启动魔方星球广播失败（$code）。")
                }
            }
            advertising = callback
            radio.startAdvertising(settings, primary, scan, callback)
        }
        private fun stopAdvertise() {
            val callback = advertising ?: return
            advertising = null
            runCatching { advertiser?.stopAdvertising(callback) }
        }
        fun close() {
            stopAdvertise()
            peer?.let { runCatching { server?.cancelConnection(it) } }
            runCatching { server?.clearServices() }
            runCatching { server?.close() }
            server = null
        }
        private fun drop(reason: String) {
            log(reason)
            event("DOWN", "")
            output = null
            close()
            later(550) {
                if (output == null) {
                    val host = Output()
                    output = host
                    host.open()
                }
            }
        }
        private fun claim(d: BluetoothDevice): Boolean {
            if (d == cube || registering != null) return false
            if (peer != null) return peer == d
            peer = d
            stopAdvertise()
            event("PEER", "")
            val ticket = ++epoch
            post(15_000) {
                if (ticket == epoch && !subscribed) drop("未收到魔方星球订阅，正在恢复广播。")
            }
            return true
        }
        override fun onConnectionStateChange(d: BluetoothDevice, status: Int, state: Int) = post {
            if (d == cube) return@post
            if (state == BluetoothProfile.STATE_CONNECTED && status == 0) claim(d)
            else if (peer == d && (state == BluetoothProfile.STATE_DISCONNECTED || status != 0)) {
                if (flight != null) return@post drop("平板在通知期间断开，正在恢复广播。")
                clearPending()
                peer = null
                event("DOWN", "")
                post(500) { advertise() }
            }
        }
        private fun clearPending() {
            epoch++
            subscribed = false
            waiting = false
            retries = 0
            early.clear()
            fifo.clear()
            pose = null
        }
        private fun reply(d: BluetoothDevice, req: Int, status: Int, offset: Int = 0, value: ByteArray? = null) {
            if (server?.sendResponse(d, req, status, offset, value) != true && peer == d)
                drop("魔方星球通信中断，正在恢复广播。")
        }
        private fun read(d: BluetoothDevice, req: Int, off: Int, bytes: ByteArray?) {
            when {
                bytes == null || !claim(d) -> reply(d, req, BluetoothGatt.GATT_READ_NOT_PERMITTED)
                off !in 0..bytes.size -> reply(d, req, BluetoothGatt.GATT_INVALID_OFFSET)
                else -> reply(d, req, BluetoothGatt.GATT_SUCCESS, off, bytes.copyOfRange(off, bytes.size))
            }
        }
        override fun onCharacteristicReadRequest(d: BluetoothDevice, req: Int, off: Int, c: BluetoothGattCharacteristic) = post {
            val value = if (c.uuid == ganNotify && input?.synced == true && bridge.ready)
                BridgeProtocol.gan251Encrypt(bridge.snapshot(), virtualMac) else info[c.uuid]?.toByteArray(Charsets.US_ASCII)
            read(d, req, off, value)
        }
        private fun valid(desc: BluetoothGattDescriptor) = desc.uuid == ccc && desc.characteristic.uuid == ganNotify
        override fun onDescriptorReadRequest(d: BluetoothDevice, req: Int, off: Int, desc: BluetoothGattDescriptor) = post {
            read(d, req, off, if (valid(desc)) byteArrayOf(if (subscribed) 1 else 0, 0) else null)
        }
        override fun onExecuteWrite(d: BluetoothDevice, req: Int, execute: Boolean) = post {
            reply(d, req, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED)
        }
        override fun onDescriptorWriteRequest(d: BluetoothDevice, req: Int, desc: BluetoothGattDescriptor,
                prepared: Boolean, response: Boolean, off: Int, value: ByteArray) {
            val bytes = value.copyOf()
            post {
                val status = when {
                    prepared -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                    off != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                    bytes.size != 2 -> BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                    !valid(desc) || bytes[1].toInt() != 0 || bytes[0].toInt() !in 0..1 || !claim(d) ->
                        BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                    else -> BluetoothGatt.GATT_SUCCESS
                }
                if (response) reply(d, req, status)
                if (status != 0 || output !== this || (bytes[0].toInt() == 1) == subscribed) return@post
                if (subscribed) {
                    clearPending()
                    event("UNSUB", "")
                    val ticket = epoch
                    post(2000) { if (ticket == epoch && !subscribed) drop("魔方星球取消订阅，正在恢复广播。") }
                } else {
                    epoch++
                    subscribed = true
                    event("SUB", "")
                    if (input?.synced == true) bridge.initial().forEach { enqueue(it) }
                    while (early.isNotEmpty() && output === this) respond(early.removeFirst())
                }
            }
        }
        override fun onCharacteristicWriteRequest(d: BluetoothDevice, req: Int, c: BluetoothGattCharacteristic,
                prepared: Boolean, response: Boolean, off: Int, value: ByteArray) {
            val bytes = value.copyOf()
            post {
                val status = when {
                    prepared -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                    off != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                    bytes.size != 20 -> BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                    c.uuid != ganWrite || !claim(d) -> BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                    else -> BluetoothGatt.GATT_SUCCESS
                }
                if (response) reply(d, req, status)
                if (status != 0 || output !== this) return@post
                if (subscribed) respond(bytes) else if (early.size < 12 &&
                    !bridge.isReset(BridgeProtocol.gan251Decrypt(bytes, virtualMac))) early.addLast(bytes)
            }
        }
        private fun respond(bytes: ByteArray) {
            val raw = BridgeProtocol.gan251Decrypt(bytes, virtualMac)
            if (bridge.isReset(raw)) {
                if (input?.synced == true && bridge.ready && subscribed && !sync.active)
                    event("SYNC_REQUEST", sync.epoch.toString())
                return
            }
            val kind = when {
                raw.op() == 0xd2 -> "SYNC_REJECTED"
                raw.op() == 0xdd && raw[1].toInt() == 4 && raw[2].toInt() == 0 -> when (raw[3].toInt() and 255) {
                    0xed -> "STATE_QUERY"
                    0xef -> "POWER_QUERY"
                    else -> "UNKNOWN"
                }
                raw.op() == 0xdf && raw[1].toInt() == 3 -> "INFO_QUERY"
                raw.op() == 0xd1 && raw[1].toInt() == 4 -> "HISTORY_QUERY"
                else -> "UNKNOWN"
            }
            event(kind, "")
            if (input?.synced == true) {
                bridge.fromGan(raw).forEach { enqueue(it) }
                if (kind == "POWER_QUERY") input?.requestPower()
                if (kind == "STATE_QUERY") input?.refreshPicture()
            }
        }

        // G2M FIFO. Deliver all ordered actions and responses; the newest EC
        // orientation uses only spare slots and can never block a waiting turn.
        fun enqueue(raw: ByteArray) {
            if (!subscribed || output !== this) return
            if (raw.op() == 0xec) {
                if (!gyro) return
                pose = raw
            } else {
                if (fifo.size >= 192) return drop("魔方星球通知积压，正在重新同步。")
                fifo.addLast(Frame(BridgeProtocol.gan251Encrypt(raw, virtualMac), raw.op(), epoch))
            }
            pump()
        }
        private fun pump() {
            val d = peer ?: return
            val host = server ?: return
            if (!subscribed || waiting || flight != null) return
            val frame = fifo.pollFirst() ?: pose?.let {
                pose = null
                Frame(BridgeProtocol.gan251Encrypt(it, virtualMac), 0xec, epoch)
            } ?: return
            val ok = try {
                if (Build.VERSION.SDK_INT >= 33)
                    host.notifyCharacteristicChanged(d, notify, false, frame.packet) == 0
                else notify.setValue(frame.packet) && host.notifyCharacteristicChanged(d, notify, false)
            } catch (denied: SecurityException) {
                throw denied
            } catch (_: RuntimeException) {
                false
            }
            if (!ok) return retry(frame)
            flight = frame
            post(6000) { if (flight === frame) drop("魔方星球通知超时，正在恢复广播。") }
        }
        private fun retry(frame: Frame) {
            if (frame.op == 0xec) return pump()
            if (++retries > 3) return drop("通知连续未确认，正在恢复广播。")
            fifo.addFirst(frame)
            waiting = true
            post(150L * retries) { if (epoch == frame.epoch) { waiting = false; pump() } }
        }
        override fun onNotificationSent(d: BluetoothDevice, status: Int) = post {
            if (d != peer) return@post
            val frame = flight ?: return@post
            flight = null
            if (epoch == frame.epoch) {
                if (status != 0) return@post retry(frame)
                retries = 0
                when (frame.op) {
                    0x01 -> event("TX", "")
                    0xec -> event("GYRO_TX", "")
                }
            }
            pump()
        }
    }
}

