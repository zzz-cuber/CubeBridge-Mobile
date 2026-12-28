// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.SparseArray;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Android BLE central. Public calls, scan notifications, GATT callbacks and
 * listener calls are serialized on the main looper. Only an explicitly picked
 * scan result can become the reconnect target. No bonding or adapter changes.
 */
@SuppressLint("MissingPermission") // The host requests runtime permissions before starting.
@SuppressWarnings("deprecation") // Android 8-12 require the pre-33 GATT API.
final class Physical {
    interface Listener {
        void onFound(String address, Nearby model, int rssi, boolean connectable);
        void onPhase(String phase, String info);
        void onState(Cube state, int battery);
        void onMove(int face, int turn, long timeMs);
        void onBattery(int level);
        void onEvent(String code);
        default void onPose(Attitude pose) {}
        default void onHistory(int additional) {}
        default boolean checkBeforeResync(){return false;}
        default void onHardware(String model,int flag) {}
        default void onIdentity(String protocol,boolean advertised) {}
    }

    private static final class Candidate {
        final BluetoothDevice device;
        ScanResult result;
        String name;
        Nearby model;
        boolean connectable;
        byte[] advertised;
        long reported;
        Candidate(BluetoothDevice d) { device = d; }
    }

    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String,Candidate> choices = new HashMap<>();
    private String brand;
    private int order;
    private boolean ganToWcu;
    private BluetoothLeScanner scanner;
    private Search search;
    private Candidate chosen;
    private Session current;
    private int retries;

    Physical(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    private static long now() { return SystemClock.elapsedRealtime(); }

    private BluetoothAdapter adapter() {
        BluetoothManager manager = (BluetoothManager)context.getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    void scan() {
        stop();
        try {
            BluetoothAdapter adapter = adapter();
            if (adapter == null || !adapter.isEnabled() || (scanner = adapter.getBluetoothLeScanner()) == null) {
                error("请开启手机蓝牙后重新搜索");
                return;
            }
            Search next = search = new Search();
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            scanner.startScan(null,settings,next);
            handler.postDelayed(next,18000);
            listener.onPhase("SCAN","转动魔方唤醒。列表显示附近支持的二阶、三阶魔方，请按尾号选择。");
        } catch (SecurityException denied) {
            permission();
        } catch (RuntimeException unavailable) {
            error("蓝牙暂时无法搜索，请稍后重试");
        }
    }

    private final class Search extends ScanCallback implements Runnable {
        // A controller may deliver the scan response (name) separately from
        // the advertisement (manufacturer data). Hold only plausible cube IDs.
        private final Map<String,byte[]> earlyIds = new HashMap<>();
        @Override public void run() {
            if (search != this) return;
            endScan();
            listener.onPhase("SCAN",choices.isEmpty()
                    ? "未找到支持的魔方。请唤醒魔方，断开其他 App 的连接，再重新搜索。"
                    : "搜索结束。请按尾号选择，或唤醒另一只后重新搜索。");
        }

        @Override public void onScanFailed(int code) {
            if (search != this) return;
            error("蓝牙搜索失败，请等待约 30 秒再试");
        }

        @Override public void onBatchScanResults(List<ScanResult> results) {
            if (results != null) for (ScanResult result : results) onScanResult(0,result);
        }

        @Override public void onScanResult(int type, ScanResult result) {
            if (search != this || result == null) return;
            try {
                inspect(result);
            } catch (SecurityException denied) {
                permission();
            } catch (RuntimeException unavailable) {
                error("无法读取蓝牙搜索结果，请重新搜索");
            }
        }

        private void inspect(ScanResult result) {
            ScanRecord record = result.getScanRecord();
            BluetoothDevice device = result.getDevice();
            if (record == null || device == null) return;
            String address = device.getAddress();
            Candidate known = choices.get(address);
            String name = record.getDeviceName();
            if (name == null) name = known == null ? device.getName() : known.name;
            SparseArray<byte[]> fields=record.getManufacturerSpecificData();
            byte[] qy=id(fields,"qiyi");
            boolean qiyiId=qy!=null && qy[0]==(byte)0xcc && (qy[1]==(byte)0xa2 ||
                    qy[1]==(byte)0xa3 || qy[1]==(byte)0xa6);
            Nearby model=known!=null && record.getDeviceName()==null ? known.model :
                    Nearby.identify(name,ganService(record,fields),qiyiId);
            if(model==null){
                if(known==null && earlyIds.size()<96 && fields!=null){
                    for(String family:new String[]{"moyu","gan","qiyi"}){
                        byte[] found=id(fields,family);
                        if(found!=null && (!"moyu".equals(family) || (found[0]==(byte)0xcf &&
                                found[1]==0x30 && found[2]==0x16)))earlyIds.put(family+address,found);
                    }
                }
                return;
            }
            if(known==null){
                known=new Candidate(device);
                choices.put(address,known);
            }
            if(!model.keepsAdvertisementOf(known.model)){
                known.advertised=earlyIds.remove(model.brand+address);
                known.connectable=false;
            }
            byte[] advertised=id(fields,model.brand);
            if(advertised!=null)known.advertised=advertised;
            known.result=result;
            boolean available=known.connectable || result.isConnectable();
            if(model.name.equals(known.name) && available==known.connectable && now()-known.reported<1200)return;
            known.model=model;
            known.name=model.name;
            known.connectable=available;
            known.reported=now();
            listener.onFound(address,model,result.getRssi(),available);
        }

        private byte[] id(SparseArray<byte[]> fields,String brand) {
            if (fields!=null) for(int i=0;i<fields.size();i++){
                byte[] data=InputProfile.advertised(brand,fields.keyAt(i),fields.valueAt(i));
                if(data!=null)return data;
            }
            return null;
        }

        private boolean ganService(ScanRecord record,SparseArray<byte[]> fields) {
            List<ParcelUuid> services = record.getServiceUuids();
            if (services != null) for (InputProfile profile : InputProfile.profiles("gan"))
                if (services.contains(new ParcelUuid(profile.service)) &&
                        (profile.generation!=2 || id(fields,"gan")!=null)) return true;
            return false;
        }
    }

    private void endScan() {
        Search old = search;
        search = null;
        if (old != null) {
            handler.removeCallbacks(old);
            try { scanner.stopScan(old); } catch (RuntimeException ignored) {}
        }
        scanner = null;
    }

    /** Stop the shared discovery scan before handing one exact advertiser to G2M. */
    static final class Pick {
        final ScanResult result;
        final String name;
        final byte[] advertised;
        Pick(Candidate item) {
            result=item.result;name=item.name;
            advertised=item.advertised==null?null:item.advertised.clone();
        }
    }
    Pick takeTwo(String address,String expected) {
        Candidate target=choices.get(address);
        if(target==null || target.result==null || !target.connectable || !target.model.matches(expected,2))return null;
        endScan();
        choices.clear();
        return new Pick(target);
    }

    void connect(String address,String brand,int order) {
        connect(address,brand,order,false);
    }

    void connect(String address,String brand,int order,boolean wcuTarget) {
        Candidate target = choices.get(address);
        if (order!=3 || target==null || !target.connectable || !target.model.matches(brand,order)) {
            if (chosen == null) error("魔方信息已变化，请重新搜索并从列表选择");
            return;
        }
        this.brand=brand;
        this.order=order;
        ganToWcu=wcuTarget && order==3 && "gan".equals(brand);
        endScan();
        choices.clear();
        chosen = target;
        retries = 0;
        open(target);
    }

    private void open(Candidate target) {
        if (target != chosen || current != null) return;
        try {
            BluetoothAdapter adapter = adapter();
            if (adapter == null || !adapter.isEnabled()) {
                error("蓝牙已关闭，请开启后重新搜索");
                return;
            }
            Session next = current = new Session();
            listener.onPhase("CONNECT","正在连接选定的实体魔方");
            if (current != next) return;
            next.gatt = target.device.connectGatt(context,false,next,BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK,handler);
            if (next.gatt == null) next.fail("OPEN_FAILED");
            else handler.postDelayed(next,200);
        } catch (SecurityException denied) {
            permission();
        } catch (RuntimeException unavailable) {
            error("蓝牙连接无法启动，请重新搜索");
        }
    }

    void stop() {
        chosen = null;
        endScan();
        choices.clear();
        handler.removeCallbacksAndMessages(null);
        if (current != null) current.close();
    }

    private void permission() { error("缺少蓝牙权限，请允许访问附近设备后重试"); }

    private void error(String message) {
        stop();
        listener.onPhase("ERROR",message);
    }

    void query() { query(false); }

    void query(boolean background) {
        Session s = current;
        if (s != null && s.running() && !s.recovering && !s.codec.verifying() && !s.codec.missing()
                && !s.codec.waitingForTurn() && s.active==null && s.queue.isEmpty()
                && now()-s.lastQuery >= 450 && (!background || now()-s.lastMove>=850)) {
            s.guarded(()->{ if(background) s.poll(true); else s.requestState(); });
        }
    }

    // The target already got the cached level. Coalesce a separate, optional
    // read on the scheduled idle tick, outside the turn and reset paths.
    boolean requestPower() {
        Session s=current;
        if(s==null || !s.running() || s.recovering || s.codec.verifying() ||
                s.resetPacket!=null || s.nextPower<=now() || now()<s.powerCoolDown)return false;
        s.nextPower=now();
        return true;
    }

    // Optional MY3 stream, never a reset. Auto only before the first turn.
    boolean gyro(boolean enable) {return gyro(enable,false);}
    boolean gyro(boolean enable,boolean startup) {
        Session s=current;
        if(!"moyu".equals(brand) || order!=3 || s==null || !s.running() || s.recovering ||
           s.codec.verifying() || s.codec.missing() || s.codec.waitingForTurn() || s.resetPacket!=null ||
           s.active!=null || !s.queue.isEmpty())return false;
        if(startup ? (!enable || s.turned || s.probed || now()-s.runningSince>1600) : !stable())return false;
        byte[] request=s.codec.requestGyro(enable);
        if(request==null)return false;
        s.probed=true;s.sensorLate=false;
        s.gyroRequest=request;
        s.guarded(()->{s.enqueue(request);s.pump();});
        return current==s && s.gyroRequest!=null;
    }
    boolean stable() {
        Session s=current;
        return s!=null && s.running() && !s.recovering && !s.codec.verifying() && !s.codec.missing()
                && !s.codec.waitingForTurn() && now()-s.lastMove>=ResetGate.QUIET;
    }

    boolean reset() {
        Session s = current;
        if (s == null || !s.running() || s.recovering || s.codec.verifying() || s.codec.missing() || s.codec.waitingForTurn()
                || s.active != null || !s.queue.isEmpty() || now()-s.lastMove<ResetGate.QUIET) return false;
        s.guarded(() -> {
            // Never retry a state-changing write. Only the following read may repeat.
            s.resetPacket = s.codec.reset();
            if (s.resetPacket != null) {
                s.enqueue(s.resetPacket);
                s.pump();
            }
        });
        return current == s && s.resetPacket != null;
    }

    /** A distinct callback object fences every GATT attempt and every timer. */
    private final class Session extends BluetoothGattCallback implements Runnable {
        private static final int CONNECTING=0, MTU=1, DISCOVER=2, SUBSCRIBE=3, INITIAL=4, RUN=5;
        private BluetoothGatt gatt;
        private BluetoothGattCharacteristic notify, write;
        private BluetoothGattDescriptor cccd;
        private int writeType, mtu=23;
        private InputCodec codec;
        private int stage = CONNECTING;
        private long deadline = now()+14000;
        private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
        private byte[] active, resetPacket, optional;
        private long writeDeadline, lastMove, lastQuery, nextPower, powerCoolDown, verifyDeadline, nextRead;
        private long nextHistory;
        private int historyAnchor=-1, attempts;
        private boolean verifying;
        private boolean recovering, endCheck, quietRead, rechecking;
        private long runningSince, lastFrame=-1, resyncUntil;
        private int reads;

        private boolean live(BluetoothGatt g) { return current == this && gatt == g; }
        private boolean running() { return current == this && stage == RUN; }

        void guarded(Runnable action) {
            if (current != this) return;
            try { action.run(); }
            catch (SecurityException denied) { if (current == this) permission(); }
            catch (RuntimeException failed) { fail("GATT_ERROR"); }
        }

        void close() {
            if (current != this) return;
            current = null;
            handler.removeCallbacks(this);
            clearOrder();
            queue.clear();
            if (gatt != null) {
                priority(false);
                try { gatt.disconnect(); } catch (RuntimeException ignored) {}
                try { gatt.close(); } catch (RuntimeException ignored) {}
                gatt = null;
            }
            if (resetPacket != null) listener.onEvent("RESET_FAILED");
        }

        void fail(String event) {
            fail(event,"连接中断或状态缺失，正在重连。可转动魔方唤醒");
        }

        void fail(String event,String message) {
            if (current != this) return;
            Candidate target = chosen;
            if (ganToWcu && running()) {
                long t=now();
                if (t-runningSince>=30000) retries=0;
                listener.onEvent("SILENT_SEC_"+Math.min(9999,(t-lastFrame)/1000));
            }
            close();
            listener.onEvent(event);
            if (target == null || target != chosen) return;
            int delay = Math.min(15000,1000 << Math.min(4,retries++));
            handler.postDelayed(() -> open(target),delay);
            listener.onPhase("RECONNECT",message);
        }

        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state) {
            if (!live(g)) return;
            if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
                listener.onEvent("GATT_STATUS_"+status);
                fail("LINK_LOST");
            } else if (state == BluetoothProfile.STATE_CONNECTED && stage == CONNECTING) {
                guarded(() -> {
                    // MY uses 20-byte payloads; keep the default ATT MTU.
                    stage = MTU;
                    deadline = now()+3000;
                    if ("moyu".equals(brand) || !g.requestMtu(247)) discover();
                });
            }
        }

        @Override public void onMtuChanged(BluetoothGatt g,int value,int status) {
            if (!live(g)) return;
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = value;
            if (stage == MTU) guarded(this::discover);
        }

        private void discover() {
            if ("qiyi".equals(brand) && mtu<99) {
                fail("MTU_TOO_SMALL");
                return;
            }
            stage = DISCOVER;
            deadline = now()+9000;
            if (!gatt.discoverServices()) fail("DISCOVERY_FAILED");
        }

        @Override public void onServicesDiscovered(BluetoothGatt g,int status) {
            if (!live(g) || stage != DISCOVER) return;
            if (status != BluetoothGatt.GATT_SUCCESS) fail("DISCOVERY_FAILED");
            else guarded(this::subscribe);
        }

        private void subscribe() {
            for (InputProfile p : InputProfile.profiles(brand,order)) {
                BluetoothGattService service = gatt.getService(p.service);
                if (service == null) continue;
                notify = service.getCharacteristic(p.notify);
                write = service.getCharacteristic(p.write);
                if (notify == null || write == null) continue;
                cccd = notify.getDescriptor(InputProfile.CCCD);
                if (cccd == null) continue;
                if ((write.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
                    writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;
                else if ((write.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                    writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
                else continue;
                byte[] enable;
                if ((notify.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0)
                    enable = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                else if ((notify.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0)
                    enable = BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
                else continue;

                byte[] address = chosen.advertised;
                if (address == null) address = InputProfile.fallback(brand,chosen.name,chosen.device.getAddress());
                if (address == null) { error("无法识别魔方，请重新搜索"); return; }
                codec = new InputCodec(brand,p.generation,address,
                        chosen.name.regionMatches(true,0,"AiCube",0,6),order,true);
                listener.onIdentity("gan".equals(brand)?"GAN Gen"+p.generation:
                        "qiyi".equals(brand)?(chosen.name.regionMatches(true,0,"XMD",0,3)?"奇艺 XMD":"奇艺 QYSC"):"魔域 MY3",chosen.advertised!=null);
                stage = SUBSCRIBE;
                deadline = now()+7000;
                if (!gatt.setCharacteristicNotification(notify,true)) {
                    fail("SUBSCRIBE_FAILED");
                    return;
                }
                boolean ok = Build.VERSION.SDK_INT >= 33 ? gatt.writeDescriptor(cccd,enable)==0
                        : cccd.setValue(enable) && gatt.writeDescriptor(cccd);
                if (!ok) fail("SUBSCRIBE_FAILED");
                return;
            }
            error("这只魔方未提供所选品牌支持的蓝牙服务");
        }

        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor descriptor,int status) {
            if (!live(g) || stage != SUBSCRIBE || descriptor != cccd) return;
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("SUBSCRIBE_FAILED"); return; }
            guarded(() -> {
                stage = INITIAL;
                deadline = now()+12000;
                listener.onPhase("SYNC","已订阅，正在读取魔方状态");
                if (current != this) return;
                listener.onEvent("INPUT_SUBSCRIBED");
                initialize();
            });
        }

        private void initialize() {
            lastQuery = now();
            for (byte[] packet : codec.begin()) enqueue(packet);
            pump();
        }

        private byte[] gyroRequest;
        private boolean turned,probed,boost,sensorLate;
        private int recentTurns;
        private long burstStart,nextBoost;
        private void priority(boolean active){
            if(boost==active || gatt==null)return;
            try {
                boolean ok=gatt.requestConnectionPriority(active?BluetoothGatt.CONNECTION_PRIORITY_HIGH:
                        BluetoothGatt.CONNECTION_PRIORITY_BALANCED);
                if(ok)boost=active;
                if(active)listener.onEvent(ok?"PRIORITY_REQUESTED":"PRIORITY_DECLINED");
                else boost=false;
            } catch(RuntimeException unsupported){
                boost=false;
                if(active)listener.onEvent("PRIORITY_DECLINED");
            }
        }
        private void observeTurn(long t){
            turned=true;
            if(recentTurns==0 || t-burstStart>=500){burstStart=t;recentTurns=0;}
            // Ask for lower central latency only for sustained movement.
            // No GATT writes or reconnections on devices declining the hint.
            if(++recentTurns>=5 && !boost && t>=nextBoost){
                nextBoost=t+5000;
                priority(true);
            }
        }
        private void requestState() {
            lastQuery = now();
            quietRead=false;
            enqueue(codec.stateRequest());
            pump();
        }
        private void poll(boolean state){
            if(state || "qiyi".equals(brand)){
                lastQuery=now();
                endCheck=false;
                quietRead=true;
                // Verify one conflicting advisory read again at rest. Never
                // accept a conflicting snapshot as the current position.
                optional=codec.stateRequest(!rechecking && listener.checkBeforeResync());
            }else optional=codec.batteryRequest();
            enqueue(optional);
            pump();
        }
        private void declined(){
            optional=active=null;
            listener.onEvent("POLL_DECLINED");
            pump();
        }

        private void enqueue(byte[] data) {
            if (queue.size()>=40 || data.length+3>mtu) throw new IllegalStateException();
            queue.addLast(data);
        }

        // Both write types have a local completion callback. Never overlap ATT writes.
        private void pump() {
            if (current != this || active != null || queue.isEmpty()) return;
            active = queue.removeFirst();
            writeDeadline = now()+3500;
            boolean ok;
            if (Build.VERSION.SDK_INT >= 33) ok = gatt.writeCharacteristic(write,active,writeType)==0;
            else {
                write.setWriteType(writeType);
                ok = write.setValue(active) && gatt.writeCharacteristic(write);
            }
            if (!ok) {
                if(active==optional)declined();
                else if(active==gyroRequest) {active=gyroRequest=null;listener.onEvent("SENSOR_DECLINED");pump();}
                else fail("WRITE_FAILED");
            }
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status) {
            if (!live(g) || c != write || active == null) return;
            if(active==optional){
                if(status!=BluetoothGatt.GATT_SUCCESS){guarded(this::declined);return;}
                optional=null;
            }
            if (active==gyroRequest) {
                active=gyroRequest=null;
                if(status!=BluetoothGatt.GATT_SUCCESS)listener.onEvent("SENSOR_DECLINED");
                else listener.onEvent("SENSOR_REQUEST_SENT");
                guarded(this::pump);return;
            }
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("WRITE_FAILED"); return; }
            if (active == resetPacket) {
                verifying = true;
                nextRead = now()+200;
                verifyDeadline = now()+3500;
            }
            active = null;
            guarded(this::pump);
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c) {
            if (live(g) && c == notify && stage >= INITIAL) receive(c.getValue());
        }

        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] data) {
            if (live(g) && c == notify && stage >= INITIAL) receive(data);
        }

        private long aheadDeadline;
        private boolean awaitingOrder;
        private final Runnable reorderTimeout=()->{
            awaitingOrder=false;
            if(running() && !recovering && codec.reordering())resync("REORDER_TIMEOUT");
        };
        private void updateOrder(){
            if(codec.reordering()){
                if(!awaitingOrder){
                    awaitingOrder=true;
                    listener.onEvent("REORDER_WAIT");
                    handler.postDelayed(reorderTimeout,InputWindow.WAIT_MS);
                }
            }else if(awaitingOrder){
                clearOrder();
                listener.onEvent("REORDER_OK");
            }
        }
        private void clearOrder(){
            if(awaitingOrder)handler.removeCallbacks(reorderTimeout);
            awaitingOrder=false;
        }
        // A hole in the move stream is not proof that the radio disconnected.
        // Keep both subscriptions; only an absolute state can resume this stream.
        private void resync(String cause) {
            clearOrder();
            if (!running() || resetPacket!=null || codec.verifying()) {
                fail(cause);
                return;
            }
            if (!recovering) {
                recovering=true;
                resyncUntil=now()+5000;
                reads=0;
                listener.onEvent(cause);
                listener.onEvent("RESYNC_START");
            }
            aheadDeadline=0;
            historyAnchor=-1;
            attempts=0;
            if("qiyi".equals(brand) && !codec.ready() && codec.anchor()==-1 && reads==0){
                fail(cause);return;
            }
            rechecking=false;
            codec.reanchor();
            // Keep outstanding QiYi acknowledgements; other protocols have
            // only redundant reads here. Never overlap ATT operations.
            if(!"qiyi".equals(brand))queue.clear();
            guarded(this::readBaseline);
        }

        private void readBaseline() {
            if (active!=null || reads>=3 || (reads!=0 && now()-lastQuery<(reads==1?400:1000))) return;
            reads++;
            requestState();
        }
        private void receive(byte[] data) {
            InputCodec.Batch batch;
            try { batch = codec.feed(data); }
            catch (InputCodec.DeviceDisconnect ended) { fail("DEVICE_DISCONNECT"); return; }
            catch (RuntimeException invalid) { resync("INPUT_DESYNC"); return; }
            if(batch.diagnostic!=null)listener.onEvent(batch.diagnostic);
            if(batch.suspect)endCheck=true;
            if(!batch.accepted)return;
            lastFrame=now();
            if (!codec.waitingForTurn()) aheadDeadline=0;
            else if (aheadDeadline==0) aheadDeadline=now()+300;
            if (batch.unsupportedSlice) {
                fail("INPUT_SLICE","检测到独立中层转动，已暂停转译，正在重连读取实体状态");
                return;
            }
            if (batch.mismatch) { resync("STATE_MISMATCH"); return; }
            updateOrder();
            if (batch.recheck) {
                rechecking=endCheck=true;
                listener.onEvent("SNAPSHOT_RECHECK");
                // A Gen4 packet may also contain a valid turn or pose.
            }
            guarded(() -> {
                if(batch.hardware!=null || batch.gyroFlag!=-1)listener.onHardware(batch.hardware,batch.gyroFlag);
                for (byte[] reply : batch.writes) enqueue(reply);
                pump();
                if (current != this) return;
                if (batch.resetConfirmed) {
                    resetPacket = null;
                    verifying = false;
                    listener.onEvent("RESET_OK");
                }
                if (batch.state != null && current == this) {
                    boolean silent=quietRead && running() && !batch.resetConfirmed && !recovering;
                    rechecking=endCheck=quietRead=false;
                    if (stage == INITIAL) {
                        stage = RUN;
                        lastMove = now(); // observe a quiet interval even after reconnect
                        runningSince=now();
                        retries = 0;
                        nextPower = now()+120000;
                        listener.onPhase("RUN","实体魔方已同步");
                    } else if (recovering) {
                        recovering=false;
                        lastMove=now();
                        listener.onEvent("RESYNC_OK");
                    }
                    if (silent)listener.onEvent("QUIET_MATCH");
                    else if (running()) listener.onState(batch.state,codec.battery());
                }
                if (running() && batch.battery >= 0) listener.onBattery(batch.battery);
                if(running() && batch.moves.size()>1) listener.onHistory(batch.moves.size()-1);
                for (InputCodec.Move move : batch.moves) {
                    if (!running()) return;
                    lastMove = now();
                    observeTurn(lastMove);
                    endCheck=true;
                    listener.onMove(move.face,move.turn,move.timeMs);
                }
                // A modern GAN notification may hold both movement and pose.
                // Deliver every move first; only the newest valid pose is useful.
                if(batch.pose!=null && current==this && !recovering && !codec.verifying() &&
                        !codec.missing())listener.onPose(batch.pose);
                if (!codec.missing()) historyAnchor = -1;
                else if (running() && historyAnchor != codec.anchor()) recover();
            });
        }

        private void recover() {
            if(codec.reordering() || active!=null || !queue.isEmpty())return;
            if (historyAnchor != codec.anchor()) {
                historyAnchor = codec.anchor();
                attempts = 0;
                listener.onEvent("INPUT_HISTORY");
            }
            if (attempts++ >= 4) {
                resync("HISTORY_TIMEOUT");
                return;
            }
            nextHistory = now()+180;
            enqueue(codec.historyRequest());
            pump();
        }

        private void tick() {
            long time = now();
            if(boost && time-lastMove>=2500)priority(false);
            if (aheadDeadline>0 && time>=aheadDeadline) {
                aheadDeadline=0;
                Cube state=codec.takeLeading();
                if(state!=null){
                    rechecking=endCheck=quietRead=false;
                    lastMove=time;
                    listener.onEvent("STATE_AHEAD");
                    listener.onEvent("RESYNC_START");
                    if(!running())return;
                    listener.onEvent("RESYNC_OK");
                    listener.onState(state,codec.battery());
                }
            } else if (active != null && time >= writeDeadline) {
                // A background probe with a lost callback must not tear down
                // an otherwise healthy notification stream or overlap writes.
                if((active!=optional && active!=gyroRequest) || codec.missing() ||
                    recovering || !queue.isEmpty())fail("WRITE_TIMEOUT");
                else if(active==gyroRequest && !sensorLate){
                    sensorLate=true;
                    listener.onEvent("SENSOR_LATE");
                }
            } else if (recovering) {
                if (time>=resyncUntil) fail("RESYNC_TIMEOUT");
                else readBaseline();
            } else if (stage != RUN && time >= deadline) {
                if (stage == MTU) discover();
                else fail(stage == INITIAL ? "SYNC_TIMEOUT" : "CONNECT_TIMEOUT");
            } else if (stage == INITIAL && time-lastQuery >= 2000 && active == null) {
                if ("qiyi".equals(brand)) initialize();
                else requestState();
            } else if (stage == RUN) {
                if (verifying) {
                    if (time >= verifyDeadline) fail("VERIFY_TIMEOUT");
                    else if (time >= nextRead && active == null) {
                        nextRead = time+600;
                        requestState();
                    }
                } else if (resetPacket == null && active == null) {
                    if (codec.missing()) {
                        if (time >= nextHistory) recover();
                    } else if (time>=nextPower && !codec.waitingForTurn() &&
                            time-lastMove>=1500 && queue.isEmpty()) {
                        nextPower = time+120000;
                        powerCoolDown=time+15000;
                        listener.onEvent("POWER_READ");
                        poll(false);
                    } else if(endCheck && !codec.waitingForTurn() && time-lastMove>=1600 &&
                            time-lastQuery>=1600 && queue.isEmpty()){
                        listener.onEvent("TAIL_CHECK");
                        poll(true);
                    }
                }
            }
        }

        @Override public void run() {
            guarded(this::tick);
            if (current == this) handler.postDelayed(this,running() &&
                    (codec.missing() || aheadDeadline!=0) ? 50 : 200);
        }
    }
}
