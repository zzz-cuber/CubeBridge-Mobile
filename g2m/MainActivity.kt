// G2M Bridge V1.1 by hjleva. Distributed with the author's permission for this integration.
// CubeBridge host changes (z的三次方): credit, entry/exit guard and local name recovery.
package com.example.cubebridge

import android.Manifest
import android.app.AlertDialog
import android.app.Activity
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.ParcelUuid
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.ArrayDeque

class MainActivity : Activity() {
    // Advertisement name follows the real cube pattern; the suffix comes from
    // the same stable virtual MAC carried in manufacturer data. The model prefix
    // switches by cube family: WCU_MY22_ for a 2x2 GAN 251 UI, WCU_MY32_ for a
    // 3x3 Gen4 cube. It is updated as soon as the GAN cube model is known.
    private var ganIs251 = false
    private var ganProto = GanProto.V3
    private var wcuDeviceName: String = "WCU_MY32_"
    private fun wcuDeviceNameFor(gan251: Boolean): String =
        (if (gan251) "WCU_MY22_" else "WCU_MY32_") + wcuMac.takeLast(2).joinToString("") { "%02X".format(it) }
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
    private enum class GanProto { V1, V2, V3 }
    private lateinit var adapter: BluetoothAdapter
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private lateinit var scroll: ScrollView
    private var scanner: BluetoothLeScanner? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var server: BluetoothGattServer? = null
    private var ganGatt: BluetoothGatt? = null
    private var scanCallback: ScanCallback? = null
    private var advertising = false
    private var bridgeActive = false
    private var gyroForwardingEnabled = true
    private lateinit var gyroModeButton: Button
    @Volatile private var lastGanGyroAt = 0L
    @Volatile private var lastGanGyroCount = 0
    @Volatile private var lastGanQuaternion: BridgeProtocol.GanQuaternion? = null
    private var manualGanSelection = false
    private val ganCandidates = linkedMapOf<String, ScanResult>()
    private val uiHandler = Handler(Looper.getMainLooper())
    private var manualScanTimeout: Runnable? = null
    private val loggedDeviceNames = mutableSetOf<String>()
    private var ganMac = ByteArray(6)
    private val wcuMac by lazy {
        val prefs = getSharedPreferences("bridge", MODE_PRIVATE)
        val saved = prefs.getString("mac", null)
        if (saved != null) saved.split(":").map { it.toInt(16).toByte() }.toByteArray()
        else ByteArray(6).also { java.security.SecureRandom().nextBytes(it); it[0] = ((it[0].toInt() and 0xFC) or 0x02).toByte(); prefs.edit().putString("mac", it.joinToString(":") { b -> "%02X".format(b) }).apply() }
    }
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
    private var originalBluetoothName: String? = null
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
    private val wcuLinkDiagnostic = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val snapshot = synchronized(wcuNotificationLock) {
                wcuGattConnections.map { device ->
                    val lastRequest = wcuLastRequestAt[device] ?: 0L
                    val lastNotify = wcuLastNotifyAt[device] ?: 0L
                    val lastActionNotify = wcuLastActionNotifyAt[device] ?: 0L
                    val requestAge = if (lastRequest == 0L) "无" else "${(now - lastRequest) / 1000}s前"
                    val notifyAge = if (lastNotify == 0L) "无" else "${(now - lastNotify) / 1000}s前"
                    val actionNotifyAge = if (lastActionNotify == 0L) "无" else "${(now - lastActionNotify) / 1000}s前"
                    val queued = wcuNotificationQueues[device]?.size ?: 0
                    "${device.address}(MTU=${wcuClientMtu[device] ?: "?"},订阅=${device in wcuClients},状态已同步=${device in wcuStateReadyClients},空闲AB=${wcuIdleGyroCount[device] ?: 0},待发=$queued,重试=${wcuNotificationRetryCount[device] ?: 0},最近写入=$requestAge,最近通知回执=$notifyAge,最近动作回执=$actionNotifyAge)"
                }
            }
            if (snapshot.isNotEmpty()) {
                val ganAge = if (lastGanNotificationAt == 0L) "无" else "${(now - lastGanNotificationAt) / 1000}s前"
                val ganMoveAge = if (lastGanMovePacketAt == 0L) "无" else "${(now - lastGanMovePacketAt) / 1000}s前"
                addLog("链路监测：GAN通知${ganNotificationCount}次/最近$ganAge，陀螺仪${lastGanGyroCount}帧，动作包${ganMovePacketCount}次/最近$ganMoveAge/累计转发${forwardedMoveCount}步；WCU ${snapshot.joinToString("；")}。动作回执专指 A5；Android 回执不能确认 APP 画面是否更新。")
            }
            uiHandler.postDelayed(this, 10_000L)
        }
    }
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
                    if (mtu <= 64 && device in wcuStateReadyClients &&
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
    private lateinit var identityInfo: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!cn.cubebridge.mobile.G2mHost.attach(this)) { finish(); return }
        adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        scanner = adapter.bluetoothLeScanner
        advertiser = adapter.bluetoothLeAdvertiser
        wcuDeviceName = wcuDeviceNameFor(false)
        buildScreen()
        addLog("G2M Bridge V1.1 · 原作者 hjleva 已启动。MoYu BLE 广播名：$wcuDeviceName。")
        addLog("协议桥接已启用：正在等待 GAN 状态初始化和 WCU APP 连接。")
        addLog("自动识别型号：GAN 251 UI（二阶）→ WCU_MY22；GAN Gen4（三阶）→ WCU_MY32。蓝牙扫描器应显示对应 WCU_MYxx_XXXX。")
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 18, 20, 16)
            fitsSystemWindows = true
        }
        val title = TextView(this).apply {
            text = "G2M Bridge V1.1"
            contentDescription = "G2M Bridge V1.1"
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(8, 12, 8, 10)
        }
        status = TextView(this).apply {
            text = "状态：尚未启动"
            textSize = 16f
            setPadding(12, 12, 12, 12)
            setBackgroundColor(0xFFE8EEF7.toInt())
        }
        identityInfo = TextView(this).apply {
            text = "模拟型号：待识别    BLE 名称：$wcuDeviceName"
            textSize = 14f
            setPadding(10, 8, 10, 8)
        }
        val start = Button(this).apply { text = "启动桥接"; setOnClickListener { requestBlePermissions() } }
        val stop = Button(this).apply { text = "停止桥接"; setOnClickListener { stopBridge() } }
        val clear = Button(this).apply { text = "清空日志"; setOnClickListener { logView.text = "" } }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(start, LinearLayout.LayoutParams(0, -2, 1f))
            addView(stop, LinearLayout.LayoutParams(0, -2, 1f))
            addView(clear, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val chooseGan = Button(this).apply {
            text = "选择 GAN 魔方（多个设备时手动选择）"
            setOnClickListener { scanGanForManualSelection() }
        }
        gyroModeButton = Button(this).apply {
            text = "GAN 陀螺仪转体转发：开启（点此关闭）"
            setOnClickListener {
                gyroForwardingEnabled = !gyroForwardingEnabled
                text = if (gyroForwardingEnabled) "GAN 陀螺仪转体转发：开启（点此关闭）" else "GAN 陀螺仪转体转发：关闭（点此开启）"
                addLog(if (gyroForwardingEnabled) "GAN 姿态转发已开启；会把 0xEC 四元数转换成 MoYu AB 姿态通知。" else "GAN 姿态转发已关闭；层转动作桥接不受影响。")
            }
        }
        val logTitle = TextView(this).apply { text = "运行日志"; textSize = 18f; setPadding(2, 12, 2, 6) }
        logView = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
            setPadding(10, 8, 10, 8)
            setBackgroundColor(0xFFF4F4F4.toInt())
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(logView)
        }
        root.addView(title)
        root.addView(TextView(this).apply {
            text = "原作者  hjleva   ·   CubeBridge 集成  z的三次方"
            gravity = Gravity.CENTER
            textSize = 13f
            setTextColor(0xFF405370.toInt())
            setPadding(0, 0, 0, 12)
        })
        root.addView(status)
        root.addView(identityInfo)
        root.addView(buttons)
        root.addView(chooseGan)
        root.addView(gyroModeButton)
        root.addView(logTitle)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun requestBlePermissions() {
        val requested = if (Build.VERSION.SDK_INT >= 31) arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE
        ) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = requested.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startBridge() else requestPermissions(missing.toTypedArray(), 7)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7 && grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startBridge()
        else addLog("没有取得全部蓝牙权限，桥接未启动。请到系统设置允许“附近的设备”。")
    }

    private fun startBridge() {
        if (!adapter.isEnabled) { setStatus("状态：蓝牙未开启"); addLog("请先在手机系统设置中开启蓝牙。"); return }
        bridgeActive = true
        wcuAdvertisingRestartToken++
        try {
            val prefs = getSharedPreferences("bridge", MODE_PRIVATE)
            originalBluetoothName = prefs.getString("originalBluetoothName", null) ?: adapter.name.also { prefs.edit().putString("originalBluetoothName", it).apply() }
            if (adapter.name != wcuDeviceName) {
                if (!adapter.setName(wcuDeviceName)) addLog("系统未接受蓝牙名称修改；WCU APP 可能因此搜不到 $wcuDeviceName。")
                else addLog("手机蓝牙广播名称已临时设为 $wcuDeviceName。")
            }
        } catch (e: Exception) { addLog("设置 $wcuDeviceName 广播名称失败：${e.message}") }
        if (advertiser == null || !adapter.isMultipleAdvertisementSupported) {
            addLog("此手机未报告支持 BLE 外设广播；无法模拟 WCU 外设。")
        } else if (server != null || advertising) {
            addLog("WCU 外设服务/广播已经运行，不重复启动。")
        } else startWcuAdvertisement()
        startGanScan()
        uiHandler.removeCallbacks(wcuLinkDiagnostic)
        uiHandler.postDelayed(wcuLinkDiagnostic, 10_000L)
        uiHandler.removeCallbacks(wcuIdleCompatibilitySignal)
        uiHandler.postDelayed(wcuIdleCompatibilitySignal, 250L)
    }

    private fun startWcuAdvertisement() {
        try {
            server = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).openGattServer(this, gattServerCallback)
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
        } catch (e: Exception) { addLog("启动 WCU 广播失败：${e.message}") }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings) { addLog("WCU BLE 外设广播已启动，名称 $wcuDeviceName。"); setStatus("状态：$wcuDeviceName 广播中，正在扫描 GAN") }
        override fun onStartFailure(errorCode: Int) {
            if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) {
                advertising = true
                addLog("WCU BLE 广播已经在运行；继续使用现有广播。")
                setStatus("状态：$wcuDeviceName 广播中，扫描 GAN")
            } else {
                val reason = when (errorCode) { ADVERTISE_FAILED_DATA_TOO_LARGE -> "广播数据超限"; ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "广播资源已占满"; ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "手机不支持此广播功能"; ADVERTISE_FAILED_INTERNAL_ERROR -> "系统蓝牙内部错误"; else -> "未知原因" }
                addLog("BLE 广播启动失败：$reason（错误码 $errorCode）"); setStatus("状态：广播失败")
            }
        }
    }

    private fun beginWcuAdvertising() {
        try {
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
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (isFinishing || isDestroyed || server == null) return
            if (status == BluetoothGatt.GATT_SUCCESS) { addLog("WCU GATT 服务添加成功。"); beginWcuAdvertising() }
            else { addLog("WCU GATT 服务添加失败，状态码 $status"); setStatus("状态：服务添加失败 ($status)") }
        }
        override fun onConnectionStateChange(device: BluetoothDevice, statusCode: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    wcuAdvertisingRestartToken++
                    synchronized(wcuNotificationLock) { wcuGattConnections.add(device) }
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
                    if (!hasWcuGattClients()) scheduleWcuAdvertisingRecovery()
                }
                else -> addLog("WCU 连接状态更新：${device.address}，state=$newState，status=$statusCode。")
            }
        }
        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            synchronized(wcuNotificationLock) { wcuClientMtu[device] = mtu }
            addLog("WCU 客户端 ${device.address} 协商 MTU=$mtu。")
        }
        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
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
                if (sentOpcode == 0xA5) wcuLastActionNotifyAt[device] = notifiedAt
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
        override fun onCharacteristicWriteRequest(device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            val supported = characteristic.uuid == UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb2")
            val status = when {
                !supported -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                preparedWrite -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                offset != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                else -> BluetoothGatt.GATT_SUCCESS
            }
            // ATT Write Response has no value. Returning the request bytes here is
            // not a valid way to acknowledge a write and can upset CoreBluetooth clients.
            if (responseNeeded) server?.sendResponse(device, requestId, status, 0, null)
            if (status != BluetoothGatt.GATT_SUCCESS) {
                addLog("WCU 写请求拒绝：特征=${characteristic.uuid} prepared=$preparedWrite offset=$offset status=$status")
                return
            }
            val clear = BridgeProtocol.moyuDecrypt(value, wcuMac)
            val opcode = clear.firstOrNull()?.toInt()?.and(0xFF)
            synchronized(wcuNotificationLock) { wcuLastRequestAt[device] = SystemClock.elapsedRealtime() }
            addLog("WCU 写请求：客户端=${device.address}，opcode=${opcode?.let { "0x%02X".format(it) } ?: "空"}，需要响应=$responseNeeded，长度=${value.size}。")
            if (opcode == 0xAA) addLog("检测到 WCU APP 的 0xAA 请求；已完成标准 BLE 写入确认。协议库未公开 0xAA 应用层应答定义，因此没有伪造通知。")
            handleWcuWrite(device, value)
        }
        override fun onDescriptorReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, descriptor: BluetoothGattDescriptor) {
            val value = descriptor.value ?: BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            val status = if (descriptor.uuid != ccc) BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED else if (offset > value.size) BluetoothGatt.GATT_INVALID_OFFSET else BluetoothGatt.GATT_SUCCESS
            val response = if (status == BluetoothGatt.GATT_SUCCESS) value.copyOfRange(offset, value.size) else null
            server?.sendResponse(device, requestId, status, offset, response)
        }
        override fun onDescriptorWriteRequest(device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor, preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray) {
            val status = when {
                preparedWrite -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                offset != 0 -> BluetoothGatt.GATT_INVALID_OFFSET
                descriptor.uuid != ccc -> BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
                else -> BluetoothGatt.GATT_SUCCESS
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                if (responseNeeded) server?.sendResponse(device, requestId, status, 0, null)
                addLog("WCU 描述符写请求拒绝：UUID=${descriptor.uuid} offset=$offset status=$status")
                return
            }
            descriptor.value = value.copyOf()
            if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                synchronized(wcuNotificationLock) {
                    wcuClients.add(device)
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
                return
            }
            // ATT descriptor write acknowledgements also carry no response value.
            if (responseNeeded) server?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
        }
    }

    private fun startGanScan() {
        val bleScanner = scanner
        if (bleScanner == null) { addLog("系统扫描器不可用。"); return }
        if (ganGatt != null) { addLog("GAN 已在连接或已连接；跳过重复扫描，避免重复连接同一魔方。"); return }
        if (scanCallback != null) { addLog("GAN 扫描已经在运行。"); return }
        addLog("开始扫描附近 BLE 设备。请唤醒 GAN 智能魔方，并靠近手机。")
        setStatus("状态：扫描 GAN 中")
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.device.name ?: result.scanRecord?.deviceName.orEmpty()
                val uuids = result.scanRecord?.serviceUuids?.map { it.uuid.toString() }.orEmpty()
                if (name.isNotBlank() && loggedDeviceNames.add(name)) addLog("发现设备：$name，信号 ${result.rssi} dBm")
                val looksGan = name.contains("GAN", true) || name.contains("356", true) || uuids.any { it.startsWith("0000fff", true) } || uuids.any { it.startsWith("8653000a", true) || it.startsWith("6e400001", true) }
                if (looksGan) {
                    if(manualGanSelection) ganCandidates[result.device.address]=result
                    else connectGanDevice(result)
                }
            }
            override fun onScanFailed(errorCode: Int) { scanCallback = null; addLog("扫描失败，错误码 $errorCode"); setStatus("状态：扫描失败") }
        }
        scanCallback = callback
        try { bleScanner.startScan(callback) } catch (e: Exception) { scanCallback = null; addLog("无法开始扫描：${e.message}") }
    }

    private fun scanGanForManualSelection() {
        if(!adapter.isEnabled) { addLog("请先打开手机蓝牙，再选择 GAN 魔方。"); return }
        val required=if(Build.VERSION.SDK_INT>=31) arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if(required.any { checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }) { addLog("请先点“启动桥接”并允许蓝牙权限，再使用手动选择。") ; return }
        val bleScanner=scanner ?: run { addLog("系统扫描器不可用，无法查找 GAN 魔方。"); return }
        scanCallback?.let { scanner?.stopScan(it) }
        scanCallback=null
        selectedGanDevice = null
        selectedGanName = ""
        ganReconnectAttempt = 0
        ganReconnectTask?.let { uiHandler.removeCallbacks(it) }
        ganReconnectTask = null
        ganGatt?.disconnect(); ganGatt?.close(); ganGatt=null
        ganInitialized=false
        ganCandidates.clear()
        manualGanSelection=true
        addLog("已打开 GAN 魔方选择列表；扫描会继续约 8 秒，新发现设备会立即出现在列表中。")
        setStatus("状态：扫描 GAN 设备列表")
        val labels = mutableListOf("正在搜索附近的 GAN 魔方…")
        val listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val dialog = AlertDialog.Builder(this)
            .setTitle("选择要连接的 GAN 魔方")
            .setAdapter(listAdapter) { _, index ->
                val results = ganCandidates.values.toList()
                if (index in results.indices) connectGanDevice(results[index])
            }
            .setNegativeButton("取消扫描") { _, _ -> cancelManualGanScan() }
            .create()
        dialog.setOnCancelListener { cancelManualGanScan() }
        dialog.show()
        val callback=object:ScanCallback() {
            override fun onScanResult(callbackType:Int,result:ScanResult) {
                val name=result.device.name ?: result.scanRecord?.deviceName.orEmpty()
                val uuids=result.scanRecord?.serviceUuids?.map { it.uuid.toString() }.orEmpty()
                val looksGan=name.contains("GAN",true)||name.contains("356",true)||uuids.any { it.startsWith("0000fff",true) }||uuids.any { it.startsWith("8653000a",true) || it.startsWith("6e400001",true) }
                if(looksGan && !ganCandidates.containsKey(result.device.address)) {
                    ganCandidates[result.device.address]=result
                    addLog("GAN 候选设备：${name.ifBlank { "未命名设备" }}，${result.device.address}，${result.rssi} dBm")
                    if (labels.size == 1 && labels[0].startsWith("正在搜索")) labels.clear()
                    labels.add("${name.ifBlank { "GAN 设备" }}\n${result.device.address}  信号 ${result.rssi} dBm")
                    listAdapter.notifyDataSetChanged()
                } else if(looksGan) ganCandidates[result.device.address]=result
            }
            override fun onScanFailed(errorCode:Int) {
                manualGanSelection=false; scanCallback=null
                manualScanTimeout?.let { uiHandler.removeCallbacks(it) }; manualScanTimeout=null
                if (ganCandidates.isEmpty()) {
                    labels.clear(); labels.add("扫描失败（错误码 $errorCode）。请关闭窗口后重试。")
                    listAdapter.notifyDataSetChanged()
                }
                addLog("GAN 手动扫描失败，错误码 $errorCode。")
            }
        }
        scanCallback=callback
        try {
            bleScanner.startScan(callback)
            val timeout=Runnable {
                manualScanTimeout=null
                scanCallback?.let { scanner?.stopScan(it) }
                scanCallback=null
                manualGanSelection=false
                if (ganCandidates.isEmpty()) {
                    labels.clear()
                    labels.add("暂未发现设备。请唤醒 GAN 魔方并靠近手机。")
                    listAdapter.notifyDataSetChanged()
                    addLog("GAN 手动扫描结束：没有发现候选设备。")
                    setStatus("状态：未发现 GAN 设备")
                } else {
                    addLog("GAN 手动扫描结束：发现 ${ganCandidates.size} 个候选设备；可点列表连接。")
                }
            }
            manualScanTimeout=timeout
            uiHandler.postDelayed(timeout,8000)
        } catch(e:Exception) {
            manualGanSelection=false; scanCallback=null
            manualScanTimeout?.let { uiHandler.removeCallbacks(it) }; manualScanTimeout=null
            labels.clear(); labels.add("无法开始扫描。请关闭窗口后重试。")
            listAdapter.notifyDataSetChanged()
            addLog("无法开始 GAN 手动扫描：${e.message}")
        }
    }

    private fun cancelManualGanScan() {
        manualScanTimeout?.let { uiHandler.removeCallbacks(it) }
        manualScanTimeout=null
        scanCallback?.let { scanner?.stopScan(it) }
        scanCallback=null
        manualGanSelection=false
        addLog("已取消 GAN 魔方选择扫描。")
        when {
            ganInitialized -> setStatus("状态：GAN 已就绪，等待 WCU APP")
            ganGatt != null -> setStatus("状态：GAN 已连接，等待状态初始化")
            else -> setStatus("状态：未选择 GAN 魔方")
        }
    }

    private fun connectGanDevice(result:ScanResult) {
        if (isFinishing || isDestroyed) return
        try {
            if (ganGatt != null) {
                addLog("GAN 已有连接正在进行；忽略重复发现的 ${result.device.address}，避免打断首次连接。")
                return
            }
            scanCallback?.let { scanner?.stopScan(it) }
            scanCallback=null
            manualScanTimeout?.let { uiHandler.removeCallbacks(it) }
            manualScanTimeout=null
            manualGanSelection=false
            val name=result.device.name ?: result.scanRecord?.deviceName.orEmpty()
            selectedGanDevice = result.device
            selectedGanName = name.ifBlank { "GAN 魔方" }
            ganReconnectAttempt = 0
            ganReconnectTask?.let { uiHandler.removeCallbacks(it) }
            ganReconnectTask = null
            ganMac=ganMacFrom(result)
            // Identify the cube family before connecting so the virtual WCU
            // device name and A1 model string match the real product.
            val identified251 = BridgeProtocol.isGan251(name)
            if (identified251 != ganIs251) {
                ganIs251 = identified251
                wcuDeviceName = wcuDeviceNameFor(ganIs251)
                identityInfo.text = "模拟型号：${if (ganIs251) "WCU_MY22（威魄V5 AI 二阶）" else "WCU_MY32（威龙V10 AI 三阶）"}    BLE 名称：$wcuDeviceName"
                applyWcuDeviceNameToSystem()
            }
            addLog("尝试连接 GAN 设备 ${name.ifBlank { "未命名设备" }} (${result.device.address})；识别为${if (ganIs251) "二阶 GAN 251 UI → 虚拟型号 WCU_MY22" else "三阶 GAN → 虚拟型号 WCU_MY32"}（协议族将在服务发现后自动识别）")
            setStatus("状态：连接 GAN 中")
            openGanGatt(result.device, selectedGanName)
        } catch(e:Exception) { addLog("连接 GAN 失败：${e.message}"); selectedGanDevice?.let { scheduleGanReconnect(it, selectedGanName) } }
    }

    /** Push the current virtual WCU name into the system Bluetooth name and, if
     *  advertising already runs, restart it so the new name appears. */
    private fun applyWcuDeviceNameToSystem() {
        try {
            val prefs = getSharedPreferences("bridge", MODE_PRIVATE)
            originalBluetoothName = prefs.getString("originalBluetoothName", null) ?: adapter.name.also { prefs.edit().putString("originalBluetoothName", it).apply() }
            if (adapter.name != wcuDeviceName) {
                if (!adapter.setName(wcuDeviceName)) addLog("系统未接受蓝牙名称修改；WCU APP 可能因此搜不到 $wcuDeviceName。")
                else addLog("手机蓝牙广播名称已临时设为 $wcuDeviceName。")
            }
        } catch (e: Exception) { addLog("设置 $wcuDeviceName 广播名称失败：${e.message}") }
        if (advertising) {
            try {
                advertiser?.stopAdvertising(advertiseCallback)
                advertising = false
            } catch (e: Exception) { addLog("切换广播名称时停止旧广播出错：${e.message}") }
            uiHandler.postDelayed({
                if (bridgeActive && !advertising && server != null) {
                    addLog("虚拟型号已切换为 $wcuDeviceName；重新启动可连接广播。")
                    beginWcuAdvertising()
                }
            }, 300L)
        }
    }

    private fun resetGanTrackingForConnection() {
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
        ganGatt = device.connectGatt(this, false, ganCallback, BluetoothDevice.TRANSPORT_LE)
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
            if (newState == BluetoothProfile.STATE_CONNECTED && statusCode == BluetoothGatt.GATT_SUCCESS) {
                if (ganGatt !== gatt) { gatt.disconnect(); gatt.close(); return }
                ganInitialized = false
                ganUnknownLogged = false
                ganReconnectAttempt = 0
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
        @Deprecated("Android 13 callback") override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) { handleGanData(characteristic.value ?: byteArrayOf()) }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) { handleGanData(value) }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, statusCode: Int) {
            addLog("GAN 通知订阅结果：status=$statusCode")
            if (statusCode == BluetoothGatt.GATT_SUCCESS) sendGanStateRequest(gatt)
            else gatt.disconnect()
        }
    }

    private fun sendGanStateRequest(gatt: BluetoothGatt) {
        if (ganProto != GanProto.V3) { addLog("旧协议 GAN 无需状态请求；等待设备主动推送动作。"); return }
        val ch = gatt.getService(ganService)?.getCharacteristic(ganWrite) ?: return
        val plain = ByteArray(20).also { it[0]=0xDD.toByte(); it[1]=0x04; it[3]=0xED.toByte() }
        val encrypted = if (ganIs251) BridgeProtocol.gan251Encrypt(plain, ganMac) else BridgeProtocol.ganEncrypt(plain, ganMac)
        try {
            if (Build.VERSION.SDK_INT >= 33) gatt.writeCharacteristic(ch, encrypted, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
            else { @Suppress("DEPRECATION") ch.value=encrypted; @Suppress("DEPRECATION") ch.writeType=BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; @Suppress("DEPRECATION") gatt.writeCharacteristic(ch) }
            addLog("已请求 GAN 发送当前状态。")
        } catch (e: Exception) { addLog("GAN 状态请求失败：${e.message}") }
    }

    private fun requestGanMoveHistory(serial: Int, gap: Int) {
        if (ganProto != GanProto.V3) return // V1/V2 cubes push history on their own.
        val gatt = ganGatt ?: return
        val ch = gatt.getService(ganService)?.getCharacteristic(ganWrite) ?: run {
            ganHistoryRequestInFlight = false
            addLog("发现 GAN 动作序号缺口，但找不到 fff5 写入特征，无法请求动作历史。")
            return
        }
        var requestSerial = serial and 0xFF
        var count = gap.coerceIn(1, 32)
        if (requestSerial % 2 == 0) requestSerial = (requestSerial - 1) and 0xFF
        if (count % 2 == 1) count++
        count = minOf(count, requestSerial + 1)
        val plain = ByteArray(20).also {
            it[0] = 0xD1.toByte(); it[1] = 0x04; it[2] = requestSerial.toByte(); it[4] = count.toByte()
        }
        val encrypted = if (ganIs251) BridgeProtocol.gan251Encrypt(plain, ganMac) else BridgeProtocol.ganEncrypt(plain, ganMac)
        try {
            val accepted = if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(ch, encrypted, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION") ch.value = encrypted
                @Suppress("DEPRECATION") ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION") gatt.writeCharacteristic(ch)
            }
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
        val requestedGap = minOf(gap, 32)
        ganHistoryRequestInFlight = true
        requestGanMoveHistory((last + requestedGap) and 0xFF, requestedGap)
    }

    private fun addRecoveredGanHistory(history: List<BridgeProtocol.GanMove>) {
        val last = lastGanMoveSerial ?: return
        val pendingDistance = pendingGanMoves.values.minOfOrNull { (it.serial - last) and 0xFF } ?: return
        val current = pendingGanMoves.values.minByOrNull { (it.serial - last) and 0xFF }?.serial ?: return
        history.forEach { move ->
            val serial = move.serial and 0xFF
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
        val bytes = synchronized(wcuNotificationLock) {
            moveSerial = (moveSerial + 1) and 255
            val intervalClamped = interval.coerceAtLeast(1)
            val packet: ByteArray
            if (ganIs251) {
                // Pocket wire code = faceIdx*2 + dir, faceIdx in F0 U1 R2 B3 D4 L5
                // (WCU IntToPocketCubeMove table). GAN face order is U,R,F,D,L,B,
                // so U->1 R->2 F->0 D->4 L->5 B->3. GAN dir 0/1 map 1:1 to X1/X3;
                // a 180 turn (dir 2) is sent as two same-face 90-degree entries.
                val faceIdx = intArrayOf(1, 2, 0, 4, 5, 3)[move.face]
                val code = faceIdx * 2
                if (move.direction == 2) {
                    val half = (intervalClamped / 2).coerceAtLeast(1)
                    wcuMoveHistory.add(0, code to half)
                    wcuMoveHistory.add(0, code to half)
                    while (wcuMoveHistory.size > 6) wcuMoveHistory.removeAt(wcuMoveHistory.lastIndex)
                    BridgeProtocol.applyGanMoveToFacelets(cubeFacelets, move.face, 0)
                    BridgeProtocol.applyGanMoveToFacelets(cubeFacelets, move.face, 0)
                } else {
                    // Slot zero is the newest WCU move; retain older entries behind it.
                    wcuMoveHistory.add(0, code + move.direction to intervalClamped)
                    if (wcuMoveHistory.size > 6) wcuMoveHistory.removeAt(wcuMoveHistory.lastIndex)
                    BridgeProtocol.applyGanMoveToFacelets(cubeFacelets, move.face, move.direction)
                }
                packet = BridgeProtocol.moyuEncrypt(BridgeProtocol.makeWcuMovePocket(moveSerial, wcuMoveHistory), wcuMac)
            } else {
                val faceCode = intArrayOf(4, 10, 0, 6, 8, 2)[move.face]
                if (move.direction == 2) {
                    // GAN reports a 180-degree turn as pow=2; the WCU A5 move table only
                    // carries single turns, so represent it as two consecutive 90-degree
                    // turns of the same face, sharing the elapsed interval.
                    val half = (intervalClamped / 2).coerceAtLeast(1)
                    wcuMoveHistory.add(0, faceCode to half)
                    wcuMoveHistory.add(0, faceCode to half)
                    while (wcuMoveHistory.size > 5) wcuMoveHistory.removeAt(wcuMoveHistory.lastIndex)
                    BridgeProtocol.applyGanMoveToFacelets(cubeFacelets, move.face, 0)
                    BridgeProtocol.applyGanMoveToFacelets(cubeFacelets, move.face, 0)
                } else {
                    // Slot zero is the newest WCU move; retain older entries behind it.
                    wcuMoveHistory.add(0, faceCode + move.direction to intervalClamped)
                    if (wcuMoveHistory.size > 5) wcuMoveHistory.removeAt(wcuMoveHistory.lastIndex)
                    BridgeProtocol.applyGanMoveToFacelets(cubeFacelets, move.face, move.direction)
                }
                packet = BridgeProtocol.moyuEncrypt(BridgeProtocol.makeWcuMove(moveSerial, wcuMoveHistory), wcuMac)
            }
            wcuClients.toList().forEach { device ->
                wcuIdleSignalAt[device] = SystemClock.elapsedRealtime()
                wcuIdleSignalLoggedClients.remove(device)
                when {
                    device in wcuA3PendingClients -> wcuDeferredMoves.getOrPut(device) { ArrayDeque() }.addLast(packet.copyOf())
                    device in wcuStateReadyClients -> sendWcuNotification(device, packet)
                    // Before A3, the current serial is included in the baseline response.
                }
            }
            packet
        }
        forwardedMoveCount++
        if (forwardedMoveCount == 1 || forwardedMoveCount % 25 == 0) {
            addLog("动作已转发：${"URFDLB"[move.face]}${when (move.direction) { 1 -> "'"; 2 -> "2"; else -> "" }}；GAN 序号=${move.serial}；累计 $forwardedMoveCount 步，WCU 客户端 ${wcuClients.size} 个。")
        }
    }

    private fun handleGanData(raw: ByteArray) {
        lastGanNotificationAt = SystemClock.elapsedRealtime()
        ganNotificationCount++
        val clear = when (ganProto) {
            GanProto.V3 -> if (ganIs251) BridgeProtocol.gan251Decrypt(raw, ganMac) else BridgeProtocol.ganDecrypt(raw, ganMac)
            GanProto.V2 -> BridgeProtocol.ganV2Decrypt(raw, ganMac)
            GanProto.V1 -> BridgeProtocol.ganV1Decrypt(raw, ganMac)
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
                setStatus("状态：GAN 已就绪，等待 WCU APP")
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
        if (packet.initialized && !ganInitialized) {
            val earlyMoves = preInitGanMoves.values.toList()
            val stateSerial = packet.stateSerial?.and(0xFF) ?: 0
            val baseline = if (earlyMoves.isEmpty()) stateSerial else (earlyMoves.first().serial - 1) and 0xFF
            ganInitialized = true
            lastGanQuaternion = null
            lastGanGyroAt = 0L
            lastGanMoveSerial = baseline
            lastGanMoveAt = SystemClock.elapsedRealtime()
            setStatus("状态：GAN 已就绪，等待 WCU APP")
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
            val last = lastGanMoveSerial ?: return@forEach
            val distance = (move.serial - last) and 0xFF
            if (distance == 0 || distance > 0x80) return@forEach
            if (!pendingGanMoves.containsKey(move.serial)) pendingGanMoves[move.serial] = move
        }
        drainPendingGanMoves()
        requestPendingGanGap()
    }

    private fun handleWcuWrite(device: BluetoothDevice, encrypted: ByteArray) {
        val clear=BridgeProtocol.moyuDecrypt(encrypted,wcuMac)
        if(clear.isEmpty()) { addLog("收到无法解密的 WCU 请求；请核对虚拟 MAC 盐和协议包。"); return }
        val opcode = clear[0].toInt() and 0xFF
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
            0xA4 -> BridgeProtocol.makeWcuBattery().also { addLog("已回复电量请求。") }
            0xAC -> {
                val enabled = (clear.getOrNull(2)?.toInt()?.and(0xFF) ?: 0) != 0
                synchronized(wcuNotificationLock) {
                    if (enabled) wcuGyroDisabledClients.remove(device) else wcuGyroDisabledClients.add(device)
                }
                BridgeProtocol.makeWcuGyroscopeStatus(enabled).also {
                    addLog("WCU 陀螺仪设置请求 AC：${if (enabled) "启用" else "停用"}；已回复陀螺仪状态。")
                }
            }
            0xA2 -> { addLog("WCU APP 写入 A2 状态同步数据（公开 MY32 资料未定义此写入的应答）；原始=${encrypted.toHex()}；解密=${clear.toHex()}"); return }
            else -> { addLog("未识别 WCU 请求：解密 opcode=0x%02X；原始=${encrypted.toHex()}；解密=${clear.toHex()}".format(clear[0].toInt() and 0xFF)); return }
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

    private fun stopBridge() {
        try {
            bridgeActive = false
            lastGanQuaternion = null
            lastGanGyroAt = 0L
            ganReconnectTask?.let { uiHandler.removeCallbacks(it) }
            ganReconnectTask = null
            selectedGanDevice = null
            wcuAdvertisingRestartToken++
            uiHandler.removeCallbacks(wcuLinkDiagnostic)
            uiHandler.removeCallbacks(wcuIdleCompatibilitySignal)
            manualScanTimeout?.let { uiHandler.removeCallbacks(it) }
            manualScanTimeout = null
            manualGanSelection = false
            ganCandidates.clear()
            runCatching { scanCallback?.let { scanner?.stopScan(it) } }
            scanCallback = null
            runCatching { advertiser?.stopAdvertising(advertiseCallback) }
            advertising = false
            runCatching { ganGatt?.disconnect() }
            runCatching { ganGatt?.close() }
            ganGatt = null
            runCatching { server?.close() }
            server = null
            wcuClients.clear()
            wcuGattConnections.clear()
            wcuStateReadyClients.clear()
            wcuA3PendingClients.clear()
            wcuDeferredMoves.clear()
            wcuFirstSyncStartedClients.clear()
            synchronized(wcuNotificationLock) {
                wcuNotificationQueues.clear()
                wcuNotificationsInFlight.clear()
                wcuNotificationRetryCount.clear()
                wcuLastRequestAt.clear()
                wcuLastNotifyAt.clear()
                wcuLastActionNotifyAt.clear()
                wcuClientMtu.clear()
                wcuIdleSignalAt.clear()
                wcuIdleGyroCount.clear()
                wcuIdleGyroPendingClients.clear()
                wcuIdleSignalLoggedClients.clear()
                wcuGyroDisabledClients.clear()
                wcuA3SettleTasks.values.forEach { uiHandler.removeCallbacks(it) }
                wcuA3SettleTasks.clear()
            }
            val restored = cn.cubebridge.mobile.G2mHost.restoreName(this)
            originalBluetoothName = null
            addLog(if (restored) "已停止扫描、连接和广播，已核对蓝牙名称。" else "已停止桥接，正在核对原蓝牙名。请保持蓝牙开启。")
            setStatus("状态：已停止")
        } catch (e: Exception) {
            addLog("停止时出现问题：${e.message}")
        }
    }
    private fun setStatus(s: String) { runOnUiThread { status.text = s } }
    private fun addLog(s: String) { runOnUiThread { val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()); logView.append("[$time] $s\n"); scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } } }
    private fun ByteArray.toHex() = joinToString(" ") { "%02X".format(it) }
    override fun onDestroy() {
        if (cn.cubebridge.mobile.G2mHost.owns(this)) {
            stopBridge()
            uiHandler.removeCallbacksAndMessages(null)
            cn.cubebridge.mobile.G2mHost.detach(this)
        }
        super.onDestroy()
    }
}




