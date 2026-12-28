// G2M Bridge V1.1 by hjleva · authorized CubeBridge Mobile integration.
// z的三次方: extracted the 251 path into a service-owned, single-selection session.
// G2M owns the gesture history, WCU state handshake, notification FIFO and gyro.
package com.example.cubebridge

import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.os.ParcelUuid
import java.util.UUID
import java.util.ArrayDeque

internal class G2mForward(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val uiHandler: Handler,
    private val wcuMac: ByteArray,
    private val wcuDeviceName: String,
    private val solo: Boolean,
    private val sync: PocketSync,
    private val event: (String,String) -> Unit
) {
    private enum class GanProto { V1,V2,V3 }
    private val ganIs251 = true
    private var ganProto = GanProto.V3
    private val wcuService = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb0")
    private val ganService = UUID.fromString("00000010-0000-fff7-fff6-fff5fff4fff0")
    private val ganNotify = UUID.fromString("0000fff6-0000-1000-8000-00805f9b34fb")
    private val ganWrite = UUID.fromString("0000fff5-0000-1000-8000-00805f9b34fb")
    // GAN V2 (GAN iCarry 2 class) service and characteristics.
    private val v2Service = UUID.fromString("8653000a-43e6-47b7-9cb0-5fc21d4ae340")
    private val v2Notify = UUID.fromString("8653000b-43e6-47b7-9cb0-5fc21d4ae340")
    private val v2Write = UUID.fromString("8653000c-43e6-47b7-9cb0-5fc21d4ae340")
    // GAN V1 (GAN 356i class, Nordic UART) service and characteristics.
    private val v1Service = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dc4179")
    private val v1Notify = UUID.fromString("28be4cb6-cd67-11e9-a32f-2a2ae2dbcce4")
    private val v1Write = UUID.fromString("28be4a4a-cd67-11e9-a32f-2a2ae2dbcce4")
    private val ccc = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private var advertiser: BluetoothLeAdvertiser? = null
    private var server: BluetoothGattServer? = null
    private var ganGatt: BluetoothGatt? = null
    private var advertising = false
    @Volatile private var bridgeActive = false
    private var gyroForwardingEnabled = true
    private var ganMac = ByteArray(6)
    @Volatile private var lastGanGyroAt = 0L
    @Volatile private var lastGanGyroCount = 0
    @Volatile private var lastGanQuaternion: BridgeProtocol.GanQuaternion? = null
    private var moveSerial = 0
    private var cubeFacelets = BridgeProtocol.solvedFacelets()
    private var lastGanMoveSerial: Int? = null
    private val pendingGanMoves = mutableMapOf<Int, BridgeProtocol.GanMove>()
    private val preInitGanMoves = linkedMapOf<Int, BridgeProtocol.GanMove>()
    private var preInitGanMovesLogged = false
    private var selectedGanDevice: BluetoothDevice? = null
    private var selectedGanName = ""
    private var ganReconnectAttempt = 0
    private var ganReconnectTask: Runnable? = null
    @Volatile private var ganHistoryRequestInFlight = false
    private var livePower = -1
    private var ganWriteOp = -1
    private var ganWriteToken = 0L
    private var powerAt = -60_000L
    private val powerWaiters = linkedSetOf<BluetoothDevice>()
    private var historyEnd = -1
    private var ganHistoryRequestToken = 0
    private var forwardedMoveCount = 0
    private var wcuNotifySuccessLogged = false
    private val wcuMoveHistory = mutableListOf<Pair<Int, Int>>()
    @Volatile private var lastGanMoveAt = 0L
    @Volatile private var lastGanNotificationAt = 0L
    @Volatile private var ganNotificationCount = 0
    @Volatile private var lastGanMovePacketAt = 0L
    @Volatile private var ganMovePacketCount = 0
    @Volatile private var ganInitialized = false
    private var ganUnknownLogged = false
    private val wcuClients = linkedSetOf<BluetoothDevice>()
    private val wcuStateReadyClients = linkedSetOf<BluetoothDevice>()
    private val wcuA3PendingClients = linkedSetOf<BluetoothDevice>()
    private val wcuDeferredMoves = mutableMapOf<BluetoothDevice, ArrayDeque<ByteArray>>()
    private val wcuFirstSyncStartedClients = linkedSetOf<BluetoothDevice>()
    private val wcuGattConnections = linkedSetOf<BluetoothDevice>()
    private val wcuLastRequestAt = mutableMapOf<BluetoothDevice, Long>()
    private val wcuLastNotifyAt = mutableMapOf<BluetoothDevice, Long>()
    private val wcuLastActionNotifyAt = mutableMapOf<BluetoothDevice, Long>()
    @Volatile private var wcuAdvertisingRestartToken = 0
    private val wcuNotificationLock = Any()
    private val wcuNotificationQueues = mutableMapOf<BluetoothDevice, ArrayDeque<ByteArray>>()
    private val wcuNotificationsInFlight = mutableSetOf<BluetoothDevice>()
    private val wcuClientMtu = mutableMapOf<BluetoothDevice, Int>()
    private val wcuIdleSignalAt = mutableMapOf<BluetoothDevice, Long>()
    private val wcuIdleGyroCount = mutableMapOf<BluetoothDevice, Int>()
    private val wcuIdleGyroPendingClients = mutableSetOf<BluetoothDevice>()
    private val wcuIdleSignalLoggedClients = mutableSetOf<BluetoothDevice>()
    private val wcuA3SettleTasks = mutableMapOf<BluetoothDevice, Runnable>()
    private val wcuGyroDisabledClients = mutableSetOf<BluetoothDevice>()
    private val wcuIdleCompatibilitySignal = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            synchronized(wcuNotificationLock) {
                wcuClients.toList().forEach { device ->
                    val mtu = wcuClientMtu[device] ?: return@forEach
                    val idleFor = if (lastGanMoveAt == 0L) Long.MAX_VALUE else now - lastGanMoveAt
                    val lastRefresh = wcuIdleSignalAt[device] ?: now
                    val queue = wcuNotificationQueues[device]
                    if (gyroForwardingEnabled && mtu <= 64 && device in wcuStateReadyClients &&
                        device !in wcuGyroDisabledClients && idleFor >= 500L &&
                        now - lastRefresh >= 500L && device !in wcuNotificationsInFlight &&
                        queue.isNullOrEmpty()) {
                        // Repeat the last real orientation when available. This keeps the WCU
                        // session alive without resetting a whole-cube rotation to identity.
                        val latestQuaternion = lastGanQuaternion
                        val packet = if (gyroForwardingEnabled && latestQuaternion != null)
                            BridgeProtocol.makeWcuGyroscope(latestQuaternion)
                        else BridgeProtocol.makeWcuNeutralGyroscope()
                        wcuNotificationQueues.getOrPut(device) { ArrayDeque() }.addLast(
                            BridgeProtocol.moyuEncrypt(packet, wcuMac)
                        )
                        wcuIdleGyroPendingClients.add(device)
                        wcuIdleSignalAt[device] = now
                        if (wcuIdleSignalLoggedClients.add(device)) {
                            addLog("低 MTU 客户端 MTU=$mtu：空闲时每 0.5 秒发送中性 AB 陀螺仪状态；不伪造转动。")
                        }
                        dispatchNextWcuNotificationLocked(device)
                    }
                }
            }
            if (bridgeActive) uiHandler.postDelayed(this, 250L)
        }
    }
    private val wcuNotificationRetryCount = mutableMapOf<BluetoothDevice, Int>()
    private val maxWcuNotificationRetries = 3
    private var ganNotifyChar: BluetoothGattCharacteristic? = null

    fun setGyro(enabled: Boolean) {
        gyroForwardingEnabled = enabled
        if (!enabled) synchronized(wcuNotificationLock) {
            for (device in wcuNotificationQueues.keys) dropGyro(device)
        }
    }

    // Called under wcuNotificationLock. Preserve the packet already accepted
    // by Android and every face turn, including any held for A3 settlement.
    private fun dropGyro(device: BluetoothDevice) {
        val queue = wcuNotificationQueues[device] ?: return
        val held = if (device in wcuNotificationsInFlight) queue.peekFirst() else null
        val items = queue.iterator()
        while (items.hasNext()) {
            val item = items.next()
            if (item !== held && BridgeProtocol.moyuDecrypt(item,wcuMac).firstOrNull()==0xab.toByte())
                items.remove()
        }
    }

    fun start(result: ScanResult, advertised: ByteArray?, name: String) {
        require(BridgeProtocol.isGan251(name))
        check(!bridgeActive)
        bridgeActive = true
        ganMac = advertised?.copyOf() ?: ganMacFrom(result)
        selectedGanDevice = result.device
        selectedGanName = name
        if (!solo) {
            advertiser = adapter.bluetoothLeAdvertiser ?: error("手机不支持外设广播")
            uiHandler.postDelayed(wcuIdleCompatibilitySignal, 250L)
        }
        openGanGatt(result.device, name)
    }

    // Deliver Bluetooth binder callbacks on the same worker as history/retry timers.
    private fun dispatch(block: () -> Unit) {
        if (bridgeActive) uiHandler.post {
            if (bridgeActive) try { block() }
            catch (_: RuntimeException) { event("ERROR", "蓝牙回调中断，请检查权限后重新搜索。") }
        }
    }
    private fun startWcuAdvertisement() {
        try {
            server = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).openGattServer(context, gattServerCallback)
            val service = BluetoothGattService(wcuService, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            val notifyChar = BluetoothGattCharacteristic(UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb1"), BluetoothGattCharacteristic.PROPERTY_NOTIFY, BluetoothGattCharacteristic.PERMISSION_READ)
            notifyChar.addDescriptor(BluetoothGattDescriptor(ccc, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE))
            val writeChar = BluetoothGattCharacteristic(UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb2"), BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE, BluetoothGattCharacteristic.PERMISSION_WRITE)
            service.addCharacteristic(notifyChar); service.addCharacteristic(writeChar)
            val accepted = server?.addService(service) == true
            if (!accepted) {
                addLog("Android 没有接受添加 WCU GATT 服务的请求。")
                setStatus("状态：WCU 服务添加失败")
            } else addLog("正在等待 Android 确认 WCU 服务已添加，然后再开始广播。")
        } catch (e: Exception) { event("ERROR", "无法启动 WCU 广播，请核对附近设备权限。") }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) = dispatch { addLog("WCU BLE 外设广播已启动，名称 $wcuDeviceName。"); event("ADV","") }
        override fun onStartFailure(errorCode: Int) = dispatch {
            if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                advertising = true
                addLog("WCU BLE 广播已经在运行；继续使用现有广播。")
                event("ADV","")
            } else {
                val reason = when (errorCode) { ADVERTISE_FAILED_DATA_TOO_LARGE -> "广播数据超限"; ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "广播资源已占满"; ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "手机不支持此广播功能"; ADVERTISE_FAILED_INTERNAL_ERROR -> "系统蓝牙内部错误"; else -> "未知原因" }
                addLog("BLE 广播启动失败：$reason（错误码 $errorCode）"); setStatus("状态：广播失败")
            }
        }
    }

    private fun beginWcuAdvertising() {
        try {
            if (adapter.name!=wcuDeviceName) { event("ERROR","手机蓝牙名称已变化，请重新连接。"); return }
            val settings = AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).setConnectable(true).setTimeout(0).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM).build()
            val data = AdvertiseData.Builder().setIncludeDeviceName(false).addServiceUuid(ParcelUuid(wcuService)).build()
            // Observed V10 manufacturer data: company id 0x0000, prefix 00 00 30
            // (3x3 CubeProtocol5), then the six-byte MAC in reverse order. The WCU
            // APP matches packetData[4] against its ProtocolFlag table, so a 2x2
            // must carry flag 0x20 (PocketCubeProtocol v6) instead of 0x30.
            val manufacturerPayload = byteArrayOf(0x00, 0x00, if (ganIs251) 0x20 else 0x30) + wcuMac.reversedArray()
            val scanResponse = AdvertiseData.Builder().setIncludeDeviceName(true).addManufacturerData(0x0000, manufacturerPayload).build()
            advertiser?.startAdvertising(settings, data, scanResponse, advertiseCallback)
            advertising = true
            addLog("已提交 WCU 服务广播请求：$wcuService")
        } catch (e: Exception) { addLog("启动广播时出错：${e.message}"); setStatus("状态：广播启动异常") }
    }

    private fun scheduleWcuAdvertisingRecovery() {
        val token = ++wcuAdvertisingRestartToken
        uiHandler.postDelayed({
            if (token != wcuAdvertisingRestartToken || server == null || hasWcuGattClients()) return@postDelayed
            try {
                if (advertising) advertiser?.stopAdvertising(advertiseCallback)
                advertising = false
            } catch (e: Exception) {
                addLog("WCU 断开后停止旧广播时出错：${e.message}")
            }
            uiHandler.postDelayed({
                if (token == wcuAdvertisingRestartToken && server != null && !hasWcuGattClients() && !advertising) {
                    addLog("没有 WCU GATT 客户端；正在重新启动可连接广播，允许 WCU APP 再次连接。")
                    beginWcuAdvertising()
                }
            }, 500L)
        }, 500L)
    }

    private fun hasWcuGattClients(): Boolean = synchronized(wcuNotificationLock) { wcuGattConnections.isNotEmpty() }

    private val gattServerCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) = dispatch {
            if (!bridgeActive || server == null) return@dispatch
            if (status == BluetoothGatt.GATT_SUCCESS) { addLog("WCU GATT 服务添加成功。"); beginWcuAdvertising() }
            else { addLog("WCU GATT 服务添加失败，状态码 $status"); setStatus("状态：服务添加失败 ($status)") }
        }
        override fun onConnectionStateChange(device: BluetoothDevice, statusCode: Int, newState: Int) = dispatch {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    wcuAdvertisingRestartToken++
                    synchronized(wcuNotificationLock) { wcuGattConnections.add(device) }
                    event("PEER","")
                    wcuNotifySuccessLogged=false
                    wcuStateReadyClients.remove(device)
                    wcuA3PendingClients.remove(device)
                    wcuDeferredMoves.remove(device)
                    addLog("WCU 客户端已连接：${device.address}；等待订阅和协议请求。")
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val wasSubscribed = wcuClients.remove(device)
                    val disconnectedMtu = wcuClientMtu[device]
                    val idleGyroCount = wcuIdleGyroCount[device] ?: 0
                    synchronized(wcuNotificationLock) { wcuGattConnections.remove(device) }
                    wcuStateReadyClients.remove(device)
                    wcuA3PendingClients.remove(device)
                    wcuDeferredMoves.remove(device)
                    synchronized(wcuNotificationLock) {
                        wcuNotificationQueues.remove(device)
                        wcuNotificationsInFlight.remove(device)
                        wcuNotificationRetryCount.remove(device)
                        wcuLastRequestAt.remove(device)
                        wcuLastNotifyAt.remove(device)
                        wcuLastActionNotifyAt.remove(device)
                        wcuClientMtu.remove(device)
                        wcuIdleSignalAt.remove(device)
                        wcuIdleGyroCount.remove(device)
                        wcuIdleGyroPendingClients.remove(device)
                        wcuIdleSignalLoggedClients.remove(device)
                        wcuGyroDisabledClients.remove(device)
                        wcuA3SettleTasks.remove(device)?.let { uiHandler.removeCallbacks(it) }
                    }
                    val reason = if (statusCode == BluetoothGatt.GATT_SUCCESS) "正常断开回调（Android 未提供发起方，无法判断是否手动）" else "GATT/链路错误"
                    addLog("WCU 客户端已断开：${device.address}，状态码 $statusCode（$reason；MTU=${disconnectedMtu ?: "未知"}；此前已订阅=$wasSubscribed；空闲 AB 成功=$idleGyroCount；剩余订阅数 ${wcuClients.size}）。")
                    powerWaiters.remove(device)
                    if (!hasWcuGattClients()) { event("DOWN",statusCode.toString()); scheduleWcuAdvertisingRecovery() }
                    else if (wasSubscribed && wcuClients.isEmpty()) event("UNSUB","")
                }
                else -> addLog("WCU 连接状态更新：${device.address}，state=$newState，status=$statusCode。")
            }
        }
        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) = dispatch {
            synchronized(wcuNotificationLock) { wcuClientMtu[device] = mtu }
            addLog("WCU 客户端 ${device.address} 协商 MTU=$mtu。")
        }
        override fun onNotificationSent(device: BluetoothDevice, status: Int) = dispatch {
            synchronized(wcuNotificationLock) {
                wcuNotificationsInFlight.remove(device)
                val queue = wcuNotificationQueues[device]
                val sentOpcode = queue?.peekFirst()?.let { BridgeProtocol.moyuDecrypt(it, wcuMac).firstOrNull()?.toInt()?.and(0xFF) }
                val wasIdleGyroSignal = sentOpcode == 0xAB && wcuIdleGyroPendingClients.remove(device)
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    if (wasIdleGyroSignal) wcuIdleGyroPendingClients.add(device)
                    retryWcuNotificationLocked(device, "发送回执状态码 $status")
                    return@synchronized
                }
                wcuNotificationRetryCount.remove(device)
                val notifiedAt = SystemClock.elapsedRealtime()
                wcuLastNotifyAt[device] = notifiedAt
                if (sentOpcode == 0xAB) wcuIdleSignalAt[device] = notifiedAt
                if (wasIdleGyroSignal) wcuIdleGyroCount[device] = (wcuIdleGyroCount[device] ?: 0) + 1
                if (sentOpcode == 0xA5) { wcuLastActionNotifyAt[device] = notifiedAt; event("TX","") }
                if (sentOpcode == 0xAB && !wasIdleGyroSignal) event("GYRO_TX","")
                queue?.pollFirst()
                if (queue?.isEmpty() == true) wcuNotificationQueues.remove(device)
                if (status == BluetoothGatt.GATT_SUCCESS && sentOpcode == 0xA3 && device in wcuA3PendingClients) {
                    wcuA3SettleTasks.remove(device)?.let { uiHandler.removeCallbacks(it) }
                    val settle = Runnable {
                        synchronized(wcuNotificationLock) {
                            wcuA3SettleTasks.remove(device)
                            if (device in wcuGattConnections && device in wcuClients && wcuA3PendingClients.remove(device)) {
                                wcuStateReadyClients.add(device)
                                val deferred = wcuDeferredMoves.remove(device)
                                if (deferred != null && deferred.isNotEmpty()) {
                                    val targetQueue = wcuNotificationQueues.getOrPut(device) { ArrayDeque() }
                                    val count = deferred.size
                                    while (deferred.isNotEmpty()) targetQueue.addLast(deferred.removeFirst())
                                    addLog("A3 已确认并等待 250 毫秒完成状态同步；按序补发期间缓存的 $count 条动作通知。")
                                }
                                dispatchNextWcuNotificationLocked(device)
                            }
                        }
                    }
                    wcuA3SettleTasks[device] = settle
                    addLog("Android 已确认 A3 状态发送；等待 250 毫秒让 WCU APP 完成基线更新，再放行动作。")
                    uiHandler.postDelayed(settle, 250L)
                }
                if (sentOpcode == 0xA1 || sentOpcode == 0xA3 || sentOpcode == 0xA4) {
                    if (!wasIdleGyroSignal) {
                        wcuNotifySuccessLogged = true
                        addLog("Android 已确认 WCU 初始化通知 0x%02X 发送完成。".format(sentOpcode))
                    }
                } else if (!wasIdleGyroSignal && !wcuNotifySuccessLogged) {
                    wcuNotifySuccessLogged = true
                    addLog("Android 已确认 WCU 通知发送成功；后续动作通知不逐条刷新日志。")
                }
                dispatchNextWcuNotificationLocked(device)
            }
        }
        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) = dispatch {
            val supported = characteristic.uuid == UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb2")
            val status = when {
                !supported -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                preparedWrite -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                offset != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                value.size != 20 -> BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH
                else -> BluetoothGatt.GATT_SUCCESS
            }
            // ATT Write Response has no value. Returning the request bytes here is
            // not a valid way to acknowledge a write and can upset CoreBluetooth clients.
            if (responseNeeded) server?.sendResponse(device, requestId, status, 0, null)
            if (status != BluetoothGatt.GATT_SUCCESS) {
                addLog("WCU 写请求拒绝：特征=${characteristic.uuid} prepared=$preparedWrite offset=$offset status=$status")
                return@dispatch
            }
            val clear = if(value.size==20) BridgeProtocol.moyuDecrypt(value, wcuMac) else byteArrayOf()
            val opcode = clear.firstOrNull()?.toInt()?.and(0xFF)
            synchronized(wcuNotificationLock) { wcuLastRequestAt[device] = SystemClock.elapsedRealtime() }
            addLog("WCU 写请求：客户端=${device.address}，opcode=${opcode?.let { "0x%02X".format(it) } ?: "空"}，需要响应=$responseNeeded，长度=${value.size}。")
            if (opcode == 0xAA) addLog("检测到 WCU APP 的 0xAA 请求；已完成标准 BLE 写入确认。协议库未公开 0xAA 应用层应答定义，因此没有伪造通知。")
            handleWcuWrite(device, value)
        }
        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) = dispatch {
            val value = descriptor.value ?: BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            val status = if (descriptor.uuid != ccc) BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED else if (offset > value.size) BluetoothGatt.GATT_INVALID_OFFSET else BluetoothGatt.GATT_SUCCESS
            val response = if (status == BluetoothGatt.GATT_SUCCESS) value.copyOfRange(offset, value.size) else null
            server?.sendResponse(device, requestId, status, offset, response)
        }
        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) = dispatch {
            val status = when {
                preparedWrite -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                offset != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                descriptor.uuid != ccc -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                else -> BluetoothGatt.GATT_SUCCESS
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                if (responseNeeded) server?.sendResponse(device, requestId, status, 0, null)
                addLog("WCU 描述符写请求拒绝：UUID=${descriptor.uuid} offset=$offset status=$status")
                return@dispatch
            }
            powerWaiters.remove(device)
            descriptor.value = value.copyOf()
            if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                synchronized(wcuNotificationLock) {
                    wcuClients.add(device)
                    event("SUB","")
                    wcuStateReadyClients.remove(device)
                    wcuA3PendingClients.remove(device)
                    wcuDeferredMoves.remove(device)
                    wcuNotificationRetryCount.remove(device)
                    wcuLastActionNotifyAt.remove(device)
                    wcuNotificationQueues.remove(device)
                    wcuNotificationsInFlight.remove(device)
                    wcuIdleSignalAt[device] = SystemClock.elapsedRealtime()
                    wcuIdleGyroCount[device] = 0
                    wcuIdleGyroPendingClients.remove(device)
                    wcuIdleSignalLoggedClients.remove(device)
                    wcuGyroDisabledClients.remove(device)
                    wcuA3SettleTasks.remove(device)?.let { uiHandler.removeCallbacks(it) }
                }
                addLog("WCU 客户端 ${device.address} 已订阅动作通知")
            } else if (value.contentEquals(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)) {
                synchronized(wcuNotificationLock) {
                    wcuClients.remove(device)
                    if (wcuClients.isEmpty()) event("UNSUB","")
                    wcuStateReadyClients.remove(device)
                    wcuA3PendingClients.remove(device)
                    wcuDeferredMoves.remove(device)
                    wcuIdleGyroPendingClients.remove(device)
                    wcuIdleSignalLoggedClients.remove(device)
                    wcuGyroDisabledClients.remove(device)
                    wcuA3SettleTasks.remove(device)?.let { uiHandler.removeCallbacks(it) }
                }
                addLog("WCU 客户端 ${device.address} 已取消动作通知订阅")
                uiHandler.postDelayed({
                    val stillConnectedButUnsubscribed = synchronized(wcuNotificationLock) {
                        device in wcuGattConnections && device !in wcuClients
                    }
                    if (stillConnectedButUnsubscribed) {
                        addLog("WCU 已取消通知但 GATT 连接仍占用；释放这条空闲连接，便于 APP 重新连接。")
                        server?.cancelConnection(device)
                    }
                }, 2_000L)
            } else {
                if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED, 0, null)
                addLog("WCU CCCD 值不受支持：${value.toHex()}")
                return@dispatch
            }
            // ATT descriptor write acknowledgements also carry no response value.
            if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
        }
    }

    private fun resetGanTrackingForConnection() {
        ganWriteOp = -1
        powerAt = -60_000L
        powerWaiters.clear()
        livePower = -1
        wcuMoveHistory.clear()
        ganInitialized = false
        lastGanMoveSerial = null
        lastGanMoveAt = 0L
        pendingGanMoves.clear()
        preInitGanMoves.clear()
        preInitGanMovesLogged = false
        ganHistoryRequestInFlight = false
        ganHistoryRequestToken++
    }

    private fun openGanGatt(device: BluetoothDevice, name: String) {
        resetGanTrackingForConnection()
        setStatus("状态：正在连接 GAN $name")
        ganGatt = device.connectGatt(context, false, ganCallback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, uiHandler)
        val opening = ganGatt
        uiHandler.postDelayed({
            if (bridgeActive && opening != null && ganGatt === opening && !ganInitialized) {
                ganGatt = null
                runCatching { opening.disconnect() }
                runCatching { opening.close() }
                scheduleGanReconnect(device, name)
            }
        }, 10000L)
        if (ganGatt == null) {
            addLog("Android 未创建 GAN GATT 连接对象。")
            scheduleGanReconnect(device, name)
        }
    }

    private fun scheduleGanReconnect(device: BluetoothDevice, name: String) {
        if (!bridgeActive || selectedGanDevice?.address != device.address) return
        if (ganReconnectAttempt >= 3) {
            addLog("GAN 自动重连已尝试 3 次仍未成功；请唤醒魔方并点一次“启动桥接”重试。")
            setStatus("状态：GAN 连接失败，可重试")
            return
        }
        event("RECONNECT","")
        ganReconnectAttempt++
        val attempt = ganReconnectAttempt
        ganReconnectTask?.let { uiHandler.removeCallbacks(it) }
        val task = Runnable {
            ganReconnectTask = null
            if (bridgeActive && ganGatt == null && selectedGanDevice?.address == device.address) {
                addLog("GAN 连接中断；自动重连第 $attempt/3 次：$name。")
                try { openGanGatt(device, name) }
                catch (e: Exception) { addLog("GAN 自动重连失败：${e.message}"); ganGatt = null; scheduleGanReconnect(device, name) }
            }
        }
        ganReconnectTask = task
        uiHandler.postDelayed(task, attempt * 1_000L)
    }

    private val ganCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, statusCode: Int, newState: Int) {
            if (!bridgeActive || ganGatt !== gatt) { runCatching { gatt.close() }; return }
            if (newState == BluetoothProfile.STATE_CONNECTED && statusCode == BluetoothGatt.GATT_SUCCESS) {
                if (ganGatt !== gatt) { gatt.disconnect(); gatt.close(); return }
                ganInitialized = false
                ganUnknownLogged = false
                ganReconnectTask?.let { uiHandler.removeCallbacks(it) }
                ganReconnectTask = null
                addLog("GAN BLE 已连接；开始发现服务。")
                setStatus("状态：GAN 已连接，查找服务中")
                if (!gatt.discoverServices()) {
                    addLog("GAN 服务发现未能提交；关闭本次连接后自动重试。")
                    gatt.disconnect()
                }
            } else {
                addLog("GAN 连接状态改变：status=$statusCode, state=$newState")
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val wasCurrent = ganGatt === gatt
                    gatt.close()
                    if (wasCurrent) {
                        ganGatt = null
                        lastGanQuaternion = null
                        setStatus("状态：GAN 未连接，准备自动重试")
                        selectedGanDevice?.let { if (it.address == gatt.device.address) scheduleGanReconnect(it, selectedGanName) }
                    }
                }
            }
        }
        @Suppress("DEPRECATION") override fun onServicesDiscovered(gatt: BluetoothGatt, statusCode: Int) {
            if (gatt !== ganGatt) { gatt.disconnect(); gatt.close(); return }
            if (statusCode != BluetoothGatt.GATT_SUCCESS) { addLog("GAN 服务发现失败，状态码 $statusCode；自动重连。 "); gatt.disconnect(); return }
            addLog("GAN 服务发现完成：${gatt.services.size} 个服务")
            gatt.services.forEach { service -> addLog("服务 ${service.uuid}"); service.characteristics.forEach { addLog("  特征 ${it.uuid} 属性=${it.properties}") } }
            // Match the service the real cube exposes to pick the protocol family:
            // 00000010-fff6/fff5 = V3 (Gen4/251), 8653000A = V2, 6e400001 = V1.
            val svc = gatt.services.firstOrNull { it.uuid == ganService || it.uuid == v2Service || it.uuid == v1Service }
            if (svc == null) { addLog("未找到已知 GAN 服务（fff6/8653000A/6e400001）；断开后自动重试。"); gatt.disconnect(); return }
            ganProto = when (svc.uuid) { ganService -> GanProto.V3; v2Service -> GanProto.V2; else -> GanProto.V1 }
            val ntfUuid = when (ganProto) { GanProto.V3 -> ganNotify; GanProto.V2 -> v2Notify; else -> v1Notify }
            val wrtUuid = when (ganProto) { GanProto.V3 -> ganWrite; GanProto.V2 -> v2Write; else -> v1Write }
            val protoLabel = when (ganProto) { GanProto.V3 -> if (ganIs251) "V3-2（251 UI 二阶）" else "V3（Gen4 三阶）"; GanProto.V2 -> "V2（iCarry 2 类）"; else -> "V1（356i 类）" }
            addLog("已自动识别 GAN 协议：$protoLabel（服务 $svc.uuid）")
            val ch = svc.getCharacteristic(ntfUuid)
            if (ch != null) {
                ganNotifyChar = ch
                val enabled = gatt.setCharacteristicNotification(ch, true)
                val descriptor = ch.getDescriptor(ccc)
                if (descriptor != null) {
                    if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    else { descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; gatt.writeDescriptor(descriptor) }
                    addLog("已请求开启 GAN 通知（$ntfUuid），本地设置=$enabled")
                } else addLog("找到 GAN 通知特征 $ntfUuid，但没有 CCCD 通知描述符。")
            } else { addLog("未找到预期 GAN 通知特征 $ntfUuid；断开后自动重试。"); gatt.disconnect(); return }
            val cmd = svc.getCharacteristic(wrtUuid)
            if (cmd == null) addLog("未找到 $wrtUuid 写入特征，GAN 状态请求暂不能发送。")
            setStatus("状态：GAN 已连接，等待状态初始化")
        }
        @Deprecated("Android 13 callback") override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) { if (ganGatt === gatt && characteristic === ganNotifyChar) handleGanData(characteristic.value ?: byteArrayOf()) }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) { if (ganGatt === gatt && characteristic === ganNotifyChar) handleGanData(value) }
        override fun onCharacteristicWrite(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
            if (!bridgeActive || ganGatt !== gatt || ch.uuid != ganWrite) return
            val op = ganWriteOp
            ganWriteOp = -1
            if (op == 0xd2) sync.written(status == BluetoothGatt.GATT_SUCCESS) { sendGanStateRequest(gatt) }
            else if (op == 0xdd && status != 0 && sync.reading) sync.finish(false)
            if (ganWriteOp == -1 && pendingGanMoves.isNotEmpty()) requestPendingGanGap()
        }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, statusCode: Int) {
            if (ganGatt !== gatt) return
            addLog("GAN 通知订阅结果：status=$statusCode")
            if (statusCode == BluetoothGatt.GATT_SUCCESS) sendGanStateRequest(gatt)
            else gatt.disconnect()
        }
    }

    private fun writeGan(gatt: BluetoothGatt, plain: ByteArray): Boolean {
        if (!bridgeActive || ganGatt !== gatt || ganProto != GanProto.V3 || ganWriteOp != -1) return false
        val ch = gatt.getService(ganService)?.getCharacteristic(ganWrite) ?: return false
        val data = if (ganIs251) BridgeProtocol.gan251Encrypt(plain, ganMac) else BridgeProtocol.ganEncrypt(plain, ganMac)
        val ok = try {
            if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(ch, data, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION") ch.value = data
                @Suppress("DEPRECATION") ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION") gatt.writeCharacteristic(ch)
            }
        } catch (_: Exception) { false }
        if (ok) {
            ganWriteOp = plain[0].toInt() and 255
            val write = ++ganWriteToken
            uiHandler.postDelayed({
                if (bridgeActive && ganGatt === gatt && ganWriteOp != -1 && ganWriteToken == write) {
                    // Fence late callbacks on the old link. Do not retry a reset.
                    ganGatt = null
                    runCatching { gatt.disconnect() }
                    runCatching { gatt.close() }
                    selectedGanDevice?.let { scheduleGanReconnect(it, selectedGanName) }
                }
            }, 8000)
        }
        return ok
    }

    private fun query(op: Int) = ByteArray(20).also {
        it[0] = 0xdd.toByte(); it[1] = 4; it[3] = op.toByte()
    }
    private fun sendGanStateRequest(gatt: BluetoothGatt) = writeGan(gatt, query(0xed))

    fun writeSolved(): Boolean {
        val gatt = ganGatt ?: return false
        if (!ganInitialized || ganHistoryRequestInFlight || pendingGanMoves.isNotEmpty()) return false
        return writeGan(gatt, G2mReverse.ganSolved())
    }

    fun publishState() {
        if (!ganInitialized || ganGatt == null) return
        val state = BridgeProtocol.makeWcuFaceletStatePocket(cubeFacelets, moveSerial)
        val encoded = BridgeProtocol.moyuEncrypt(state, wcuMac)
        for (client in wcuClients.toList()) sendWcuNotification(client, encoded)
    }

    private fun requestGanMoveHistory(serial: Int, gap: Int) {
        val gatt = ganGatt ?: run { ganHistoryRequestInFlight = false; return }
        var requestSerial = serial and 0xFF
        var count = gap.coerceIn(1, 32)
        if (requestSerial % 2 == 0) requestSerial = (requestSerial - 1) and 0xFF
        if (count % 2 == 1) count++
        count = minOf(count, requestSerial + 1)
        historyEnd = requestSerial
        val plain = ByteArray(20).also {
            it[0] = 0xD1.toByte(); it[1] = 0x04; it[2] = requestSerial.toByte(); it[4] = count.toByte()
        }
        try {
            val accepted = writeGan(gatt, plain)
            if (!accepted) {
                ganHistoryRequestInFlight = false
                addLog("GAN 漏步历史请求未能提交到 Android 蓝牙队列。")
                return
            }
            val token = ++ganHistoryRequestToken
            addLog("已向 GAN 请求补发动作历史：当前序号=${serial and 0xFF}，预计缺失 $gap 步。")
            uiHandler.postDelayed({
                if (ganHistoryRequestInFlight && ganHistoryRequestToken == token) {
                    ganHistoryRequestInFlight = false
                    addLog("等待 GAN 动作历史响应超时；收到后续动作时会再次尝试补齐。")
                    requestPendingGanGap()
                }
            }, 1_000L)
        } catch (e: Exception) {
            ganHistoryRequestInFlight = false
            addLog("GAN 漏步历史请求失败：${e.message}")
        }
    }

    private fun requestPendingGanGap() {
        if (ganProto != GanProto.V3) return
        if (ganHistoryRequestInFlight) return
        val last = lastGanMoveSerial ?: return
        val candidate = pendingGanMoves.values.minByOrNull { (it.serial - last) and 0xFF } ?: return
        val gap = (candidate.serial - last) and 0xFF
        if (gap <= 1) return
        event("GAP", "")
        val requestedGap = minOf(gap, 32)
        ganHistoryRequestInFlight = true
        requestGanMoveHistory((last + requestedGap) and 0xFF, requestedGap)
    }

    private fun addRecoveredGanHistory(history: List<BridgeProtocol.GanMove>) {
        val last = lastGanMoveSerial ?: return
        val pendingDistance = pendingGanMoves.values.minOfOrNull { (it.serial - last) and 0xFF } ?: return
        history.forEach { move ->
            val serial = move.serial and 0xFF
            if (move.face !in 0..2 || move.direction !in 0..2) return@forEach
            val distance = (serial - last) and 0xFF
            if (distance in 1 until pendingDistance && serial !in pendingGanMoves) {
                pendingGanMoves[serial] = move.copy(serial = serial)
            }
        }
        drainPendingGanMoves()
        val currentLast = lastGanMoveSerial ?: last
        val recoveredCount = (currentLast - last) and 0xFF
        addLog("GAN 动作历史响应已处理：收到 ${history.size} 条历史记录，本次连续转发 $recoveredCount 步。")
        requestPendingGanGap()
    }

    private fun drainPendingGanMoves() {
        val last = lastGanMoveSerial ?: return
        val ordered = mutableListOf<BridgeProtocol.GanMove>()
        var expected = (last + 1) and 0xFF
        while (true) {
            val move = pendingGanMoves.remove(expected) ?: break
            ordered.add(move)
            expected = (expected + 1) and 0xFF
        }
        if (ordered.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        val totalInterval = (now - lastGanMoveAt).coerceIn(1L, 65_535L)
        val eachInterval = if (ordered.size > 1) (totalInterval / ordered.size).coerceAtLeast(1L).toInt() else totalInterval.toInt()
        ordered.forEach { forwardGanMove(it, eachInterval) }
        lastGanMoveSerial = ordered.last().serial
        lastGanMoveAt = now
    }

    private fun forwardGanMove(move: BridgeProtocol.GanMove, interval: Int) {
        if (move.face !in 0..2 || move.direction !in 0..2) return
        if (move.direction==2) {
            val half=(interval/2).coerceAtLeast(1)
            forwardGanMove(move.copy(direction=0),half)
            forwardGanMove(move.copy(direction=0),half)
            return
        }
        synchronized(wcuNotificationLock) {
            moveSerial = (moveSerial + 1) and 255
            val intervalClamped = interval.coerceAtLeast(1)
            val code = G2mPocket.code(move.face) + move.direction
            wcuMoveHistory.add(0, code to intervalClamped)
            if (wcuMoveHistory.size > 6) wcuMoveHistory.removeAt(wcuMoveHistory.lastIndex)
            BridgeProtocol.applyGanMoveToFacelets(cubeFacelets,move.face,move.direction)
            val packet = BridgeProtocol.moyuEncrypt(BridgeProtocol.makeWcuMovePocket(moveSerial,wcuMoveHistory),wcuMac)
            wcuClients.toList().forEach { device ->
                wcuIdleSignalAt[device] = SystemClock.elapsedRealtime()
                wcuIdleSignalLoggedClients.remove(device)
                when {
                    device in wcuA3PendingClients -> wcuDeferredMoves.getOrPut(device) { ArrayDeque() }.addLast(packet.copyOf())
                    device in wcuStateReadyClients -> sendWcuNotification(device, packet)
                    // Before A3, the current serial is included in the baseline response.
                }
            }
        }
        event("MOVE", diagram())
        forwardedMoveCount++
        if (forwardedMoveCount == 1 || forwardedMoveCount % 25 == 0) {
            addLog("动作已转发：${"URFDLB"[move.face]}${when (move.direction) { 1 -> "'"; 2 -> "2"; else -> "" }}；GAN 序号=${move.serial}；累计 $forwardedMoveCount 步，WCU 客户端 ${wcuClients.size} 个。")
        }
    }

    private fun diagram(picture: CharArray = cubeFacelets) = buildString {
        for (side in 0 until 6) for (corner in intArrayOf(0,2,6,8))
            append(picture[9*side + corner])
    }

    private fun handleGanData(raw: ByteArray) {
        if (!bridgeActive || raw.size < 16) return
        lastGanNotificationAt = SystemClock.elapsedRealtime()
        ganNotificationCount++
        val clear = when (ganProto) {
            GanProto.V3 -> if (ganIs251) BridgeProtocol.gan251Decrypt(raw, ganMac) else BridgeProtocol.ganDecrypt(raw, ganMac)
            GanProto.V2 -> BridgeProtocol.ganV2Decrypt(raw, ganMac)
            GanProto.V1 -> BridgeProtocol.ganV1Decrypt(raw, ganMac)
        }
        if (clear.size<16) return
        if (clear[0]==0xef.toByte() && clear[1]>=2 && clear[2].toInt()==0 && clear[3].toInt() in 0..100) {
            livePower=clear[3].toInt()
            powerAt = SystemClock.elapsedRealtime()
            event("BATTERY",livePower.toString())
            val battery = BridgeProtocol.moyuEncrypt(BridgeProtocol.makeWcuBattery(livePower), wcuMac)
            for (peer in powerWaiters.toList()) if (peer in wcuClients) sendWcuNotification(peer, battery)
            powerWaiters.clear()
            return
        }
        if ((clear[0].toInt() and 255)==0xd1 && ganHistoryRequestInFlight) {
            val recovered=G2mPocket.history(clear,historyEnd)
            if(recovered.isNotEmpty()){
                ganHistoryRequestInFlight=false
                ganHistoryRequestToken++
                addRecoveredGanHistory(recovered)
            }
            return
        }
        val packet = when (ganProto) {
            GanProto.V3 -> BridgeProtocol.parseGanGen4(clear)
            GanProto.V2 -> BridgeProtocol.parseGanV2(clear)
            GanProto.V1 -> BridgeProtocol.parseGanV1(clear)
        }
        // V1/V2 cubes have no 0xED-style face-state reply; they push actions on
        // their own. Treat the first arriving action as the readiness signal and
        // start forwarding immediately, so a cube that never sends an info/state
        // message still works on first connect.
        if (ganProto != GanProto.V3 && !ganInitialized) {
            if (packet.moves.isNotEmpty()) {
                ganInitialized = true
                val baseline = (packet.moves.first().serial - 1) and 0xFF
                lastGanMoveSerial = baseline
                lastGanMoveAt = SystemClock.elapsedRealtime()
                ganReconnectAttempt = 0
                event("READY",diagram())
                if(!solo && server == null) startWcuAdvertisement()
                addLog("GAN ${if (ganProto == GanProto.V1) "V1 老款" else "V2"} 首个动作到达，动作序号基线=$baseline；开始转发。")
            } else {
                if (packet.message.isNotBlank() && !ganUnknownLogged) { ganUnknownLogged = true; addLog("${packet.message}；等待首个动作到达后开始同步。") }
                return
            }
        }
        packet.quaternion?.let { q ->
            lastGanQuaternion = q
            lastGanGyroAt = SystemClock.elapsedRealtime()
            lastGanGyroCount++
            event("POSE","")
            if (gyroForwardingEnabled) {
                val bytes = BridgeProtocol.makeWcuGyroscope(q)
                val clients = synchronized(wcuNotificationLock) {
                    wcuClients.filter { it in wcuStateReadyClients && it !in wcuGyroDisabledClients }
                }
                clients.forEach { sendWcuGyroscopeNotification(it, BridgeProtocol.moyuEncrypt(bytes, wcuMac)) }
                if (lastGanGyroCount == 1 || lastGanGyroCount % 50 == 0) {
                    addLog("GAN 陀螺仪姿态已解析并转发：${lastGanGyroCount} 帧；WCU 客户端 ${clients.size} 个。")
                }
            }
        }
        if (sync.reading && packet.initialized && ganInitialized) {
            val picture = G2mReverse.decodeGanState(clear)
            if (picture == null || clear.size != 20 || packet.stateSerial == null) {
                sync.finish(false)
                return
            }
            cubeFacelets = picture
            lastGanMoveSerial = packet.stateSerial and 255
            lastGanMoveAt = SystemClock.elapsedRealtime()
            // The virtual counter is continuous. Never replay pre-reset turns.
            wcuMoveHistory.clear()
            event("SNAPSHOT", diagram())
            sync.finish(picture.contentEquals(BridgeProtocol.solvedFacelets()))
            return
        }
        if (packet.initialized && ganInitialized && sync.takeRefresh()) {
            if (clear.size != 20 || packet.stateSerial?.and(255) != lastGanMoveSerial ||
                pendingGanMoves.isNotEmpty() || ganHistoryRequestInFlight) return
            val picture = G2mReverse.decodeGanState(clear) ?: return
            if (diagram(picture) != diagram()) {
                cubeFacelets = picture
                wcuMoveHistory.clear()
                event("REFRESH_CHANGED",diagram())
                publishState()
            } else event("STATE_MATCH","")
            return
        }
        if (packet.initialized && !ganInitialized) {
            val stateSerial = packet.stateSerial?.and(0xFF) ?: 0
            val picture = G2mReverse.decodeGanState(clear)
            // A valid initial ED already includes every move up to its serial.
            // Avoid replaying that prefix. Keep G2M's baseline for counter-only ED.
            val earlyMoves = preInitGanMoves.values.filter { picture==null || ((it.serial-stateSerial) and 255) in 1..127 }
            preInitGanMoves.clear()
            if (picture != null) {
                cubeFacelets=picture
                for(device in wcuStateReadyClients.toList()) {
                    sendWcuNotification(device,BridgeProtocol.moyuEncrypt(BridgeProtocol.makeWcuFaceletStatePocket(cubeFacelets,moveSerial),wcuMac))
                }
            } else event("LOG","未读到完整初始图案，请从复原状态开始。")
            val baseline = if (picture != null || earlyMoves.isEmpty()) stateSerial else (earlyMoves.first().serial - 1) and 0xFF
            ganInitialized = true
            lastGanQuaternion = null
            lastGanGyroAt = 0L
            lastGanMoveSerial = baseline
            lastGanMoveAt = SystemClock.elapsedRealtime()
            ganReconnectAttempt = 0
            event("READY",diagram())
            if(!solo && server == null) startWcuAdvertisement()
            addLog("GAN ${if (ganIs251) "251 UI 二阶" else "Gen4 三阶"} 状态初始化完成，8 位动作序号基线=$baseline；首步间隔从此处计时。")
            if (earlyMoves.isNotEmpty()) {
                preInitGanMoves.clear()
                earlyMoves.forEach { pendingGanMoves[it.serial] = it }
                addLog("GAN 状态初始化前已缓存 ${earlyMoves.size} 个真实动作；现在按序补发，避免连接首步丢失。")
                drainPendingGanMoves()
                requestPendingGanGap()
            }
        }
        if (packet.historyMoves.isNotEmpty()) {
            ganHistoryRequestInFlight = false
            ganHistoryRequestToken++
            addRecoveredGanHistory(packet.historyMoves)
            return
        }
        if (packet.moves.isEmpty()) { if(packet.message.isNotBlank() && !ganUnknownLogged) { ganUnknownLogged=true; addLog("${packet.message}；仅提示一次，后续未知通知不再刷屏。") }; return }
        lastGanMovePacketAt = SystemClock.elapsedRealtime()
        ganMovePacketCount++
        if (!ganInitialized) {
            packet.moves.forEach { move ->
                if (preInitGanMoves.size < 32) preInitGanMoves.putIfAbsent(move.serial, move)
            }
            if (!preInitGanMovesLogged) {
                preInitGanMovesLogged = true
                addLog("GAN 状态基线尚未到达；先缓存真实动作（最多 32 个），初始化后按序补发。")
            }
            return
        }
        packet.moves.forEach { move ->
            if (move.face !in 0..2 || move.direction !in 0..2) return@forEach
            val last = lastGanMoveSerial ?: return@forEach
            val distance = (move.serial - last) and 0xFF
            if (distance == 0 || distance > 0x80) return@forEach
            if (!pendingGanMoves.containsKey(move.serial)) pendingGanMoves[move.serial] = move
        }
        drainPendingGanMoves()
        requestPendingGanGap()
    }

    private fun handleWcuWrite(device: BluetoothDevice, encrypted: ByteArray) {
        if(encrypted.size != 20)return
        val clear=BridgeProtocol.moyuDecrypt(encrypted,wcuMac)
        if(clear.isEmpty()) { addLog("收到无法解密的 WCU 请求；请核对虚拟 MAC 盐和协议包。"); return }
        val opcode = clear[0].toInt() and 0xFF
        when (opcode) {
            0xa1 -> event("INFO_QUERY","")
            0xa3 -> {
                event("STATE_QUERY","")
                if (device in wcuClients && ganInitialized && !ganHistoryRequestInFlight &&
                    pendingGanMoves.isEmpty()) sync.refresh { ganGatt?.let { sendGanStateRequest(it) } == true }
            }
            0xa4 -> event("POWER_QUERY","")
            0xac -> {
                if (device !in wcuClients || clear[1].toInt() !in 0..1 || clear[2].toInt() !in 0..1) return
                val enabled = clear[2].toInt() == 1
                synchronized(wcuNotificationLock) {
                    if (enabled) wcuGyroDisabledClients.remove(device)
                    else {
                        wcuGyroDisabledClients.add(device)
                        dropGyro(device)
                    }
                }
                event(if (enabled) "TARGET_POSE_ON" else "TARGET_POSE_OFF","")
                // The ATT write was acknowledged. WCU 2.0.15 has no working
                // AC response handler. The next real AB reflects the switch.
                return
            }
            0xa2 -> {
                if (device in wcuClients && wcuClients.size == 1 && ganInitialized &&
                    clear.contentEquals(G2mReverse.wcuSolved())) {
                    if (!sync.active) event("SYNC_REQUEST",sync.epoch.toString())
                } else event("SYNC_REJECTED","")
                return
            }
            0xa8 -> {
                // An incomplete history cannot be reconstructed safely.
                event("HISTORY_QUERY","")
                if (device in wcuClients) publishState()
                return
            }
            0xad, 0xae -> {
                event(if (opcode == 0xad) "RENAME_IGNORED" else "SOLVING_IGNORED","")
                return
            }
            else -> { event("UNKNOWN",""); return }
        }
        val response=when(opcode) {
            0xA1 -> BridgeProtocol.makeWcuInfo(if (ganIs251) "WCU_MY22" else "WCU_MY32").also { addLog("已回复 WCU 设备信息请求（型号 ${if (ganIs251) "WCU_MY22" else "WCU_MY32"}）。") }
            0xA3 -> synchronized(wcuNotificationLock) {
                wcuStateReadyClients.remove(device)
                wcuA3PendingClients.add(device)
                wcuDeferredMoves.remove(device)
                // Always answer A3 with the current real facelet state and the
                // current move serial. The WCU APP asks for A3 more than once
                // during the first connection; a "solved state + rewound baseline"
                // reply followed by a catch-up replay is fragile because a second
                // A3 would erase that baseline, so moves made before the first
                // connection never reach the APP (first-move loss until restart).
                // Answering the live state every time keeps the APP baseline
                // current no matter how many A3s arrive.
                val firstSync = device !in wcuFirstSyncStartedClients
                if (firstSync) wcuFirstSyncStartedClients.add(device)
                if (ganIs251) BridgeProtocol.makeWcuFaceletStatePocket(cubeFacelets, moveSerial).also { addLog(if (firstSync) "首次 WCU 状态同步（2x2）：以当前真实状态为基线（序号=$moveSerial）；A3 确认后按序放行动作。" else "已回复 WCU 当前状态（2x2，动作基线=$moveSerial）；等待 Android 发送确认后再放行动作。") }
                else BridgeProtocol.makeWcuFaceletState(cubeFacelets, moveSerial).also { addLog(if (firstSync) "首次 WCU 状态同步：以当前真实状态为基线（序号=$moveSerial）；A3 确认后按序放行动作。" else "已回复 WCU 当前状态（动作基线=$moveSerial）；等待 Android 发送确认后再放行动作。") }
            }
            0xA4 -> {
                val gatt = ganGatt
                val now = SystemClock.elapsedRealtime()
                if (gatt != null && ganInitialized && !sync.busy && !ganHistoryRequestInFlight &&
                    now - powerAt >= 30_000 && writeGan(gatt, query(0xef))) powerAt = now
                if (livePower < 0) {
                    if (device in wcuClients) powerWaiters.add(device)
                    return
                }
                BridgeProtocol.makeWcuBattery(livePower)
            }
            else -> return
        }
        sendWcuNotification(device,BridgeProtocol.moyuEncrypt(response,wcuMac))
        if (opcode == 0xA4) addLog("电量请求已按需回复；空闲时不主动发送未请求的状态通知（兼容 iPad WCU）。")
    }

    private fun sendWcuNotification(device: BluetoothDevice, value: ByteArray) {
        synchronized(wcuNotificationLock) {
            val queue = wcuNotificationQueues.getOrPut(device) { ArrayDeque() }
            queue.addLast(value.copyOf())
            dispatchNextWcuNotificationLocked(device)
        }
    }

    /** Keep only the newest pending AB frame so high-rate gyro data cannot queue ahead of moves. */
    private fun sendWcuGyroscopeNotification(device: BluetoothDevice, value: ByteArray) {
        synchronized(wcuNotificationLock) {
            if (device !in wcuGattConnections || device !in wcuClients || device in wcuGyroDisabledClients) return
            val queue = wcuNotificationQueues.getOrPut(device) { ArrayDeque() }
            val tail = queue.peekLast()
            val tailOpcode = tail?.let { BridgeProtocol.moyuDecrypt(it, wcuMac).firstOrNull()?.toInt()?.and(0xFF) }
            val headIsInFlight = device in wcuNotificationsInFlight && queue.peekFirst() === tail
            if (tailOpcode == 0xAB && !headIsInFlight) queue.removeLast()
            queue.addLast(value.copyOf())
            dispatchNextWcuNotificationLocked(device)
        }
    }

    /** Android requires serial GATT notifications; the next packet is sent only
     * after onNotificationSent acknowledges the previous packet. */
    private fun dispatchNextWcuNotificationLocked(device: BluetoothDevice) {
        if (device in wcuNotificationsInFlight) return
        val queue = wcuNotificationQueues[device] ?: return
        val value = queue.peekFirst() ?: run { wcuNotificationQueues.remove(device); return }
        val ch = server?.getService(wcuService)?.getCharacteristic(UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb1")) ?: run {
            retryWcuNotificationLocked(device, "通知特征不可用")
            return
        }
        wcuNotificationsInFlight.add(device)
        try {
            val accepted = if (Build.VERSION.SDK_INT >= 33) {
                val result = server?.notifyCharacteristicChanged(device, ch, false, value)
                if (result != BluetoothStatusCodes.SUCCESS) {
                    addLog("Android 未能提交 WCU 通知，状态码 $result。")
                    false
                } else true
            } else {
                @Suppress("DEPRECATION") ch.value = value
                @Suppress("DEPRECATION") (server?.notifyCharacteristicChanged(device, ch, false) ?: false)
            }
            if (!accepted) {
                wcuNotificationsInFlight.remove(device)
                retryWcuNotificationLocked(device, "Android 蓝牙队列暂不接受")
            }
        } catch (e: Exception) {
            wcuNotificationsInFlight.remove(device)
            retryWcuNotificationLocked(device, "发送异常：${e.message}")
        }
    }

    /** Keep the exact FIFO head (including its move serial) until Android confirms
     * delivery. Dropping one A5 packet can leave WCU's cube state permanently behind. */
    private fun retryWcuNotificationLocked(device: BluetoothDevice, reason: String) {
        val attempt = (wcuNotificationRetryCount[device] ?: 0) + 1
        val opcode = wcuNotificationQueues[device]?.peekFirst()?.let {
            BridgeProtocol.moyuDecrypt(it, wcuMac).firstOrNull()?.toInt()?.and(0xFF)
        }
        if (attempt > maxWcuNotificationRetries) {
            wcuNotificationRetryCount.remove(device)
            addLog("WCU 通知 opcode=${opcode?.let { "0x%02X".format(it) } ?: "未知"} 连续 $maxWcuNotificationRetries 次未发送成功（$reason）；停止发送后主动断开，让 APP 重新连接并同步，避免继续错序。")
            uiHandler.post { server?.cancelConnection(device) }
            return
        }
        wcuNotificationRetryCount[device] = attempt
        addLog("WCU 通知 opcode=${opcode?.let { "0x%02X".format(it) } ?: "未知"} 未确认（$reason）；保留队首原包并在 ${attempt * 150} 毫秒后重试（$attempt/$maxWcuNotificationRetries），不跳过动作序号。")
        uiHandler.postDelayed({
            synchronized(wcuNotificationLock) {
                if (device in wcuGattConnections && device in wcuClients && device !in wcuNotificationsInFlight) {
                    dispatchNextWcuNotificationLocked(device)
                }
            }
        }, attempt * 150L)
    }
    private fun ganMacFrom(result: ScanResult): ByteArray {
        val data=result.scanRecord?.manufacturerSpecificData
        if(data!=null && data.size()>0) { val b=data.valueAt(0); if(b.size>=6) return b.takeLast(6).toByteArray().reversedArray() }
        return try { result.device.address.split(":").map { it.toInt(16).toByte() }.toByteArray() } catch(_:Exception) { ByteArray(6) }
    }


    fun stop() {
        bridgeActive = false
        uiHandler.removeCallbacksAndMessages(null)
        selectedGanDevice = null
        wcuAdvertisingRestartToken++
        runCatching { advertiser?.stopAdvertising(advertiseCallback) }
        runCatching { ganGatt?.disconnect() }
        runCatching { ganGatt?.close() }
        ganGatt = null
        runCatching { server?.close() }
        server = null
    }

    private fun setStatus(s: String) {
        if (s.contains("失败") || s.contains("异常")) event("ERROR", s.removePrefix("状态："))
    }

    // Never pass raw packets, client addresses or device names into the HTML panel.
    private fun addLog(s: String) {
        when {
            s.startsWith("GAN BLE 已连接") -> event("LOG", "GAN 已连接，正在读取状态。")
            s.startsWith("已向 GAN 请求补发") -> event("LOG","正在请求补发动作历史。")
            s.startsWith("首次 WCU 状态同步") -> event("LOG","WCU 已请求二阶图案。")
            s.startsWith("Android 已确认 A3") -> event("LOG","已发送图案，正在同步动作序号。")
            s.startsWith("WCU 陀螺仪设置请求") -> event("LOG",s)
            s.startsWith("WCU 通知 opcode") -> event("LOG","通知回调异常，正在处理队列。")
        }
    }
    private fun ByteArray.toHex() = joinToString(" ") { "%02X".format(it) }
}
