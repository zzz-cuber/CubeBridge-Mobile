// SPDX-License-Identifier: GPL-3.0-only
// GATT profiles from CubeBridge3/main/{gan,qiyi,moyu}_gatt.c.
package cn.cubebridge.mobile;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertisingSet;
import android.bluetooth.le.AdvertisingSetCallback;
import android.bluetooth.le.AdvertisingSetParameters;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static cn.cubebridge.mobile.RelayOutbox.Kind;
import static android.bluetooth.BluetoothGatt.*;
import static android.bluetooth.BluetoothGattCharacteristic.*;

/** Three-layer output only. All callbacks are serialized on the supplied radio looper. */
final class Virtual implements OutputPort {
    private final Context context;
    private final Listener listener;
    private final Handler dispatch;
    private final long seed;
    private Session active;
    private static final java.util.concurrent.atomic.AtomicLong windows=new java.util.concurrent.atomic.AtomicLong();

    @Override public void setBroadcastIdentity(long window,byte[] address){
        setBroadcastIdentity(window,address,false);
    }
    @Override public void setBroadcastIdentity(long window,byte[] address,boolean remember){
        Session s=active;
        if(s==null || !BroadcastLease.valid(address))return;
        s.run(()->s.updateIdentity(window,address.clone(),remember));
    }

    @Override public void my22Compatibility(boolean enabled) { /* Not used for 3x3. */ }

    Virtual(Context context,Listener listener) {
        this(context,listener,3);
    }
    Virtual(Context context,Listener listener,int order){
        this(context,listener,order,new Handler(Looper.getMainLooper()));
    }
    Virtual(Context context,Listener listener,int order,Handler handler){
        this.dispatch=handler;
        if (order!=3) throw new IllegalArgumentException("Virtual requires a 3x3 cube");
        this.context = context.getApplicationContext();
        this.listener = listener;
        SharedPreferences prefs = this.context.getSharedPreferences("peripheral", Context.MODE_PRIVATE);
        if (prefs.contains("local")) seed = prefs.getLong("local", 0);
        else {
            seed = new SecureRandom().nextLong();
            prefs.edit().putLong("local", seed).apply();
        }
    }

    // This is only an application protocol identifier in manufacturer data.
    // The Android controller owns the real radio address and the system name.
    byte[] identity(String app, String profile) {
        if ("gan".equals(app)) {
            byte[] bytes = new byte[6];
            for (int i=0;i<6;i++) bytes[i]=(byte)(seed >>> (8*i));
            bytes[0] |= (byte)0xc0;
            if (GanBridge.I3.equals(profile)) bytes[5]^=0x20;
            if ("G4".equals(profile)) bytes[5]^=0x40; // separate virtual id for i4
            return bytes;
        }
        byte hi=(byte)(seed>>>56), lo=(byte)(seed>>>48);
        if ("qiyi".equals(app)) return new byte[]{(byte)0xcc,(byte)0xa3,0,0,hi,lo};
        if ("moyu".equals(app)) {
            return new byte[]{(byte)0xcf,0x30,0x16,1,hi,
                    (byte)(lo ^ ("A".equals(profile) ? 3 : 11))};
        }
        throw new IllegalArgumentException("brand");
    }

    public String suggestedName(String app, String profile) {
        if ("gan".equals(app)) {
            if (GanBridge.I3.equals(profile)) return GanTwo.I3_NAME;
            if (!"G4".equals(profile)) return OutputCodec.GAN_NAME;
            byte[] id=identity(app,profile);
            return String.format(Locale.US,"GANi4_%02X%02X",id[4]&255,id[5]&255);
        }
        byte[] id = identity(app,profile);
        return ("qiyi".equals(app) ? "QY-QYSC-S-" : "WCU_MY32_") +
                String.format(Locale.US,"%02X%02X",id[4]&255,id[5]&255);
    }

    public void start(String app, String profile, Cube initial, int battery) {
        stop();
        if (initial==null || initial.order!=3) { error("尚未取得实体状态"); return; }
        listener.onPhase("STARTING", "正在准备蓝牙服务");
        try {
            active = new Session(app, profile, initial, battery);
            active.open();
        } catch (SecurityException e) { error("请允许附近设备、蓝牙连接及广播权限"); }
        catch (RuntimeException e) { error("无法建立蓝牙服务，请检查蓝牙开关和外设模式支持"); }
    }

    public void stop() {
        Session old=active;
        active=null;
        if (old!=null) old.release();
    }

    @Override public void stopWithResult(java.util.function.Consumer<String> done){
        Session old=active;
        active=null;
        if(old==null){done.accept("NO_LINK");return;}
        old.retire(done);
    }

    // Older in-process callers cannot inject orientation into a live link.
    public void pose(Attitude ignored){}

    public void move(int face,int turn,long timeMs) {
        Session s=active;
        if (s==null || face<0 || face>5 || turn<0 || turn>2) return;
        s.run(() -> {
            long received=now();
            // Seal the baseline before the first subscribed move changes it.
            if(s.subscribed && !s.closing && !s.hold && (!s.out.ready() || s.handshake.hasStartup())){
                if(s.gan)s.startGan();
                else {
                    listener.onEvent(s.qiyi?"QY_EARLY_TURN":"MY32_EARLY_TURN");
                    s.startPassive();
                }
            }
            List<byte[]> frames=s.out.move(face,turn,timeMs);
            if (s.streaming()) {
                s.quietAfter=received+350;
                s.settled=false;
                for (int i=0;i<frames.size();i++) {
                    s.enqueue(frames.get(i),Kind.TURN,received,face*2+(turn==2?1:0));
                    // Preserve a possible solved marker between the two parts
                    // of a half turn. Never hide the end of a solve in history.
                    if (s.fast && (i+1<frames.size() || s.out.solved())) s.queue.barrier();
                }
                s.out.movePublished(now());
                if (s.gan && !s.boardMode) s.settle();
            }
        });
    }

    // A physical baseline is being re-read. Do not serve a stale state or
    // forward a reset while the physical side is being checked.
    public void pauseForState() {
        Session s=active;
        if (s==null) return;
        if(s.qiyi && s.subscribed && !s.hold && !s.closing)listener.onEvent("QY_RESYNC");
        s.hold=true;
        s.settleAt=0;
        // The outstanding operation must complete before the new baseline.
        if(s.queue.pending()>0)listener.onEvent("TURN_QUEUE_RESET");
        s.discardQueue();
        s.handshake.pause();
        ++s.baselineRevision;
        s.deferState=s.deferPower=false;
        s.mtuBlocked=s.retrying=null;
        s.retryWait=false;
        s.out.forgetHistory();
    }

    public void state(Cube value,int level) {
        Session s=active;
        if (s==null || value==null) return;
        s.run(() -> {
            s.queue.barrier();
            if(s.handshake.hasStartup())s.startGan();
            boolean changed=s.out.state(value,level);
            if (s.hold) {
                s.hold=false;
                if (s.subscribed && !s.closing) {
                    if (s.handshake.warming) s.startGan();
                    else {
                        if (!s.out.ready()) s.startPassive();
                        else s.enqueue(s.out.snapshot(),Kind.BASE,-1);
                        s.drainEarly();
                    }
                }
                return;
            }
            if (!s.streaming()) return;
            boolean verified=s.resetReadback && value.solved();
            boolean confirmed=s.waitReset && verified;
            if(verified)s.out.forgetHistory();
            s.resetReadback=false;
            if (confirmed) {
                s.waitReset=false;
                listener.onEvent("RESET_OK");
            }
            if (!changed && !verified && !s.waitReset && s.moving()) {
                s.deferState=true;
                s.deferExtras();
                return;
            }
            s.deferState=false;
            if (s.qiyi) s.deferPower=false;
            if(confirmed && s.gan4) s.emit(((GanFour)s.out).resetAck());
            s.emit(s.out.refreshed(now(),confirmed));
            // MY32 updates the display from A3 (including the live serial).
            // A2 alone is insufficient after a reset initiated on the tablet.
            if(confirmed && (s.wcu() || s.qiyi))s.emit(s.out.snapshot());
        });
    }

    // Called after verified readback or explicit session-only calibration, immediately
    // before its confirmed state. An unrelated solved snapshot is not an ACK.
    public void confirmReset() {
        Session s=active;
        if (s!=null && s.streaming()) s.resetReadback=true;
    }

    public void cancelReset() {
        Session s=active;
        if (s==null || !s.waitReset) return;
        s.run(() -> {
            s.waitReset=s.resetReadback=false;
            listener.onEvent("RESET_CANCEL");
            if (s.streaming()) s.emit(s.out.refreshed(now(),false));
        });
    }

    public void battery(int level) {
        Session s=active;
        if (s!=null) s.run(() -> {
            // QiYi already gets the current level on each move and read.
            // Do not inject a synthetic position in a timed solve for a
            // battery poll alone, including while a move is in flight.
            if(s.handshake.hasStartup())s.startGan();
            if (!s.out.setBattery(level) || !s.streaming() || s.qiyiTiming) return;
            s.queue.barrier();
            if (!s.boardMode && s.moving()) {
                s.deferPower=true;
                s.deferExtras();
            } else {
                s.deferPower=false;
                s.emit(s.qiyi ? s.out.refreshed(now(),false) : s.out.power());
            }
        });
    }

    private void error(String info) {
        stop();
        listener.onEvent("SERVER_ERROR");
        listener.onPhase("ERROR",info);
    }

    private static long now() { return SystemClock.elapsedRealtime(); }
    private static UUID shortId(int v) {
        return UUID.fromString(String.format(Locale.US,"0000%04x-0000-1000-8000-00805f9b34fb",v));
    }
    private static UUID auxId(int v) {
        return UUID.fromString(String.format(Locale.US,"02f00000-0000-0000-0000-00000000%04x",v));
    }
    private static final UUID CCCD=shortId(0x2902), DESC=shortId(0x2901);
    private static final int R=PROPERTY_READ, N=PROPERTY_NOTIFY, W=PROPERTY_WRITE | PROPERTY_WRITE_NO_RESPONSE;
    private static final byte[] EMPTY=new byte[0];
    private static final byte[] ENABLE={1,0}, DISABLE={0,0};

    private static BluetoothGattService service(UUID id) {
        return new BluetoothGattService(id,BluetoothGattService.SERVICE_TYPE_PRIMARY);
    }
    private static BluetoothGattCharacteristic characteristic(BluetoothGattService svc,UUID id,int props) {
        int perms=((props&R)!=0 ? PERMISSION_READ : 0) | ((props&W)!=0 ? PERMISSION_WRITE : 0);
        BluetoothGattCharacteristic c=new BluetoothGattCharacteristic(id,props,perms);
        if ((props&N)!=0) c.addDescriptor(new BluetoothGattDescriptor(CCCD,
                BluetoothGattDescriptor.PERMISSION_READ|BluetoothGattDescriptor.PERMISSION_WRITE));
        svc.addCharacteristic(c);
        return c;
    }

    private final class Session extends BluetoothGattServerCallback {
        final boolean qiyi, qiyiTiming, gan, gan4, compact;
        LiveFrames out;
        final ThreeHandshake handshake;
        AdvertisingSetCallback setCallback;
        AdvertisingSet currentSet;
        byte[] updating;
        long window;
        boolean bound,saveUpdate;
        final BroadcastLease lease;
        byte[] emitted;
        // A retained set is disabled while a peer owns the link. Re-enabling
        // the same set can preserve the address, but Android may still rotate it.
        static final int ON=0, DISABLING=1, PARKED=2, ENABLING=3;
        int setState,operation;
        boolean waitingToResume;
        final byte[] id;
        final String suggested;
        final boolean carry,boardMode;
        // The radio looper owns all per-connection indices. No address is logged.
        final PacketTrace.Port log;
        private int requestLine,flightLine;
        private final java.util.IdentityHashMap<byte[],Integer> pendingWrites;
        private static final int NO_CAUSE=0;
        private int sentSerial=-1;
        private GanBridge.Notification checkedFlight;
        final InputProfile layout;
        final ArrayDeque<BluetoothGattService> services=new ArrayDeque<>();
        final Map<UUID,byte[]> readValues=new HashMap<>(), descriptions=new HashMap<>();
        final Map<BluetoothDevice,Integer> mtus=new HashMap<>();
        final ArrayDeque<byte[]> beforeSubscribe=new ArrayDeque<>();
        final RelayOutbox queue;
        final boolean fast=listener.fastMode();
        RelayOutbox.Send flight;
        long sentTurnAt=-1,quietAfter;
        boolean deferState,deferPower,extraTimer,settled;
        BluetoothGattServer server;
        BluetoothAdapter adapter;
        BluetoothLeAdvertiser radio;
        BluetoothDevice peer, prospective;
        BluetoothGattCharacteristic notifyChar;
        AdvertiseCallback advert;
        boolean subscribed, auxSubscribed, waitReset, resetReadback, closing, namedBroadcast;
        boolean paced, hold, retryWait;
        long sendAfter,submittedAt;
        boolean watching,slowReported;
        int baselineRevision,inFlightRevision;
        long settleAt;
        boolean settleTimer;
        int advRetries;
        // Named GAN advertisements carry both the full local name and the
        // matching public identifier in one packet. Some scanners filter on
        // the service before requesting the scan response, others do not.
        boolean preferService=listener.serviceFirst(), serviceFirst, sizeRetry;
        int announced=listener.previousLayouts();
        boolean canResume(){
            return gan && namedBroadcast && (lease.reusable() || !bound);
        }
        int epoch, mtu=23;
        long lastQuery=-1000, lastPower=-1000, lastCurrent=-1000;
        byte[] staged, inFlight, mtuBlocked, retrying;
        int retries, callbackErrors, flightEpoch;
        boolean advStarted;

        Session(String app,String profile,Cube initial,int battery) {
            gan="gan".equals(app);
            gan4=gan && "G4".equals(profile);
            carry=gan && !gan4 && !GanBridge.I3.equals(profile);
            boardMode=carry && listener.carryBoard();
            PacketTrace recording=gan?listener.packetTrace():null;
            log=recording==null?null:recording.open(now(),gan4?"i4":carry?"iCarry":"i3",boardMode,fast);
            pendingWrites=log==null?null:new java.util.IdentityHashMap<>();
            qiyi="qiyi".equals(app);
            qiyiTiming=qiyi && !listener.qiyiHistory();
            compact=!(gan || qiyi || "A".equals(profile));
            handshake=new ThreeHandshake(gan,wcu(),listener);
            queue=new RelayOutbox(wcu(),fast);
            suggested=suggestedName(app,profile);
            id=identity(app,profile);
            emitted=id;
            lease=new BroadcastLease(gan?listener.savedBroadcast():null);
            out=Frames.output(app,profile,id,initial,battery,qiyi && !qiyiTiming);
            if(boardMode)((GanTwo)out).carryClock(listener.carryOriginMs());
            InputProfile[] options=InputProfile.profiles(app);
            layout=gan?InputProfile.ganOutput(gan4):options[options.length-1];
            configure();
        }

        // Ignore callbacks belonging to a stopped profile. All Android callbacks
        // are marshalled onto the same looper as physical turns and snapshots.
        void run(Runnable task) {
            if (active!=this) return;
            try { task.run(); }
            catch (SecurityException e) { error("蓝牙授权已变更，请检查附近设备权限"); }
            catch (RuntimeException e) { error("蓝牙服务异常，请停止后重新开启转接"); }
        }
        void post(Runnable task) { dispatch.post(() -> run(task)); }
        void later(long delay,Runnable task) { dispatch.postDelayed(() -> run(task),delay); }
        void laterEpoch(long delay,Runnable task) {
            int generation=epoch;
            later(delay,() -> { if (epoch==generation) task.run(); });
        }
        boolean streaming() { return subscribed && peer!=null && out.ready() && !closing && !hold; }
        boolean wcu() { return !gan && !qiyi; }

        void addText(BluetoothGattService svc,int uuid,String value) {
            characteristic(svc,shortId(uuid),R);
            readValues.put(shortId(uuid),value.getBytes(StandardCharsets.US_ASCII));
        }
        void describe(BluetoothGattCharacteristic c,String text) {
            c.addDescriptor(new BluetoothGattDescriptor(DESC,BluetoothGattDescriptor.PERMISSION_READ));
            descriptions.put(c.getUuid(),text.getBytes(StandardCharsets.US_ASCII));
        }
        void configure() {
            BluetoothGattService mainService=service(layout.service);
            services.add(mainService);
            if (gan) {
                notifyChar=characteristic(mainService,layout.notify,R|N);
                characteristic(mainService,layout.write,W);
                readValues.put(layout.notify,new byte[20]);
                BluetoothGattService dis=service(shortId(0x180a));
                addText(dis,0x2a24,gan4?"GANi4":suggested);
                addText(dis,0x2a26,"1.0");
                addText(dis,0x2a27,"1.1");
                addText(dis,0x2a29,"GANCUBE");
                services.add(dis);
            } else if (qiyi) {
                characteristic(mainService,shortId(0xfff4),R);
                characteristic(mainService,shortId(0xfff5),R|W);
                notifyChar=characteristic(mainService,layout.notify,R|W|N);
                characteristic(mainService,shortId(0xfff7),R);
                for (int u=0xfff4;u<=0xfff7;u++) readValues.put(shortId(u),new byte[u==0xfff6 ? 16 : 2]);
            } else if (compact) {
                notifyChar=characteristic(mainService,layout.notify,R|N);
                characteristic(mainService,layout.write,W);
            } else {
                describe(characteristic(mainService,layout.write,W),"Characteristic 1");
                notifyChar=characteristic(mainService,layout.notify,N);
                describe(notifyChar,"Characteristic 2");
                // MY32's second discovery service. No firmware update transport.
                BluetoothGattService aux=service(auxId(0xfe00));
                characteristic(aux,auxId(0xff03),R);
                describe(characteristic(aux,auxId(0xff02),R|N),"OTA Response");
                characteristic(aux,auxId(0xff00),R);
                characteristic(aux,auxId(0xff01),W);
                for (int u:new int[]{0xff03,0xff02,0xff00}) readValues.put(auxId(u),EMPTY);
                services.add(aux);
            }
        }

        void open() {
            BluetoothManager manager=context.getSystemService(BluetoothManager.class);
            adapter=manager==null ? null : manager.getAdapter();
            if (adapter==null || !adapter.isEnabled()) { error("请先开启手机蓝牙"); return; }
            radio=adapter.getBluetoothLeAdvertiser();
            if (radio==null) { error("本机没有可用的低功耗蓝牙广播功能"); return; }
            server=manager.openGattServer(context,this);
            if (server==null) { error("系统无法打开蓝牙外设服务"); return; }
            addNext();
        }

        void addNext() {
            BluetoothGattService s=services.peek();
            if (s==null) { advertise(true); return; }
            if (!server.addService(s)) { error("系统未受理蓝牙服务注册"); return; }
            later(7000,() -> { if (services.peek()==s) error("蓝牙服务注册超时"); });
        }
        @Override public void onServiceAdded(int status,BluetoothGattService service) {
            post(() -> {
                if (services.isEmpty()) return;
                if(log!=null)log.event(now(),"SERVICE_ADDED","status="+status+" pending="+services.size());
                if (status!=GATT_SUCCESS || service==null || !services.peek().getUuid().equals(service.getUuid())) {
                    error("蓝牙服务注册失败");
                    return;
                }
                services.remove();
                addNext();
            });
        }

        void advertise(boolean allowName) {
            sizeRetry=false;
            advertise(allowName,gan && allowName && preferService);
        }
        void advertise(boolean allowName, boolean split) {
            if (peer!=null || advert!=null || !services.isEmpty()) return;
            // Legacy Android advertisements use the system name or no name.
            // Only include a name the owner intentionally set to this profile.
            final boolean named=allowName && suggested.equals(adapter.getName());
            AdvertiseSettings settings=new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                .setConnectable(true).setTimeout(0).build();
            AdvertiseData.Builder data=new AdvertiseData.Builder().setIncludeDeviceName(named && !split);
            AdvertiseData.Builder response=new AdvertiseData.Builder();
            String target=gan?"gan":qiyi?"qiyi":"moyu";
            int company=BroadcastMatch.company(target);
            if(gan){
                bound=false;
                byte[] initial=lease.start(named,id);
                if(!Arrays.equals(initial,emitted))out=GanBridge.withIdentity(out,initial);
                emitted=initial;
            }
            byte[] payload=BroadcastMatch.manufacturer(target,emitted);
            if (gan && named && split) {
                // 21 bytes including flags, then at most 27 (name and manufacturer).
                data.addServiceUuid(new ParcelUuid(layout.service));
                response.setIncludeDeviceName(true).addManufacturerData(company,payload);
            } else if (qiyi) {
                if(named && split) response.setIncludeDeviceName(true);
                data.addServiceUuid(new ParcelUuid(layout.service));
                // Keep the name and service data inside the advertising limit.
                // Keep either half of a legacy scan response within 31 bytes.
                if(split && named && suggested.length()>19)data.addManufacturerData(company,payload);
                else response.addManufacturerData(company,payload);
            } else {
                data.addManufacturerData(company,payload);
                if (gan || compact || !named) response.addServiceUuid(new ParcelUuid(layout.service));
                if (!gan) response.setIncludeTxPowerLevel(true);
            }
            if(log!=null)log.event(now(),"ADV_REQUEST","layout="+(!named?"UNNAMED":split?"SERVICE_FIRST":"NAME_FIRST")+
                    " identity="+(bound?"CUSTOM":"DEFAULT")+" svc="+layout.service);
            final AdvertiseCallback pending=new AdvertiseCallback() {
                @Override public void onStartSuccess(AdvertiseSettings actual) {
                    dispatch.post(() -> {
                        // An asynchronous success may race stop() or a profile switch.
                        if (active!=Session.this || advert!=this) {
                            try { radio.stopAdvertising(this); } catch (RuntimeException ignored) {}
                            return;
                        }
                        advStarted=true;
                        if(log!=null)log.event(now(),"ADV_OK","named="+(named?1:0)+" split="+(split?1:0));
                        advRetries=0;
                        namedBroadcast=named;
                        if (gan) {
                            serviceFirst=named && split;
                            if(named){
                                preferService=serviceFirst;
                                announced|=serviceFirst?2:1;
                                listener.onEvent(serviceFirst?"GAN_SERVICE_FIRST":"GAN_NAME_FIRST");
                            }
                        }
                        if (named && split) listener.onEvent("ADV_NAME_RESPONSE");
                        listener.onEvent(named?"ADV_OK":"ADV_NO_NAME");
                        if(lease.restored())listener.onEvent("GAN_REUSE");
                        if (prospective==null) advertisingPhase();
                    });
                }
                @Override public void onStartFailure(int code) {
                    post(() -> {
                        if (advert!=this) return;
                        advert=null;
                        if (code==ADVERTISE_FAILED_DATA_TOO_LARGE && named) {
                            if (gan && !sizeRetry) {
                                sizeRetry=true;
                                listener.onEvent("GAN_SIZE_RETRY");
                                advertise(true,!split);
                            }else if (!split && qiyi) advertise(true,true);
                            else advertise(false);
                            return;
                        }
                        if(code==ADVERTISE_FAILED_TOO_MANY_ADVERTISERS ||
                           code==ADVERTISE_FAILED_ALREADY_STARTED || code==ADVERTISE_FAILED_INTERNAL_ERROR){
                            if(retryAdvertisement(allowName,split))return;
                        }
                        if(log!=null)log.event(now(),"ADV_FAIL","status="+code);
                        listener.onEvent("ADV_ERROR");
                        error("无法开启蓝牙广播，系统返回 "+code+"。请关闭其他蓝牙广播后重试");
                    });
                }
            };
            advStarted=false;
            advert=pending;
            AdvertiseData packet=data.build(),scan=response.build();
            // API 26 legacy-format sets keep the same advertiser running during
            // a user-confirmed manufacturer-data update. No address-setting API.
            laterEpoch(4500,()->{
                if(advert!=pending || advStarted || prospective!=null || peer!=null)return;
                listener.onEvent("ADV_TIMEOUT");
                stopAdvert();
                if(!retryAdvertisement(allowName,split))error("广播启动超时，请重新开启广播。");
            });
            if(gan && named && trySet(settings,packet,scan,pending))return;
            radio.startAdvertising(settings,packet,scan,pending);
        }
        boolean retryAdvertisement(boolean allowName,boolean split){
            if(advRetries>=2 || closing || prospective!=null || peer!=null)return false;
            listener.onEvent("ADV_RETRY");
            listener.onPhase("STARTING","正在重试广播，实体仍连接");
            laterEpoch(++advRetries*450,()->advertise(allowName,split));
            return true;
        }

        boolean trySet(AdvertiseSettings settings,AdvertiseData data,AdvertiseData scan,AdvertiseCallback start){
            AdvertisingSetCallback cb=new AdvertisingSetCallback(){
                @Override public void onAdvertisingSetStarted(AdvertisingSet set,int power,int status){
                    dispatch.post(()->{
                        if(active!=Session.this || setCallback!=this || advert!=start){
                            if(set!=null)try{radio.stopAdvertisingSet(this);}catch(RuntimeException ignored){}
                            return;
                        }
                        run(()->{
                            if(status==0 && set!=null){
                                currentSet=set;
                                start.onStartSuccess(settings);
                            } else {
                                setCallback=null;
                                if(status==AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED)
                                    radio.startAdvertising(settings,data,scan,start);
                                else start.onStartFailure(status);
                            }
                        });
                    });
                }
                @Override public void onAdvertisingEnabled(AdvertisingSet set,boolean enabled,int status){
                    post(()->{
                        if(setCallback!=this || currentSet!=set || setState!=(enabled?ENABLING:DISABLING))return;
                        if(status!=0){restartInstead();return;}
                        ++operation;
                        setState=enabled?ON:PARKED;
                        if(enabled){
                            waitingToResume=false;
                            advStarted=true;
                            listener.onEvent(!bound && !lease.reusable()?"GAN_DIRECT_RESUME":lease.selectedRecord()?"GAN_RESUME":"GAN_CONTINUE");
                            if(peer==null && prospective==null)advertisingPhase();
                        }else if(waitingToResume)toggle(true);
                    });
                }
                @Override public void onAdvertisingDataSet(AdvertisingSet set,int status){
                    finishUpdate(set,status,false);
                }
                @Override public void onScanResponseDataSet(AdvertisingSet set,int status){
                    finishUpdate(set,status,true);
                }
                private void finishUpdate(AdvertisingSet set,int status,boolean response){
                    post(()->{
                        if(setCallback!=this || currentSet!=set || updating==null || serviceFirst!=response)return;
                        if(status!=0){addressFailure();return;}
                        out=GanBridge.withIdentity(out,updating);
                        emitted=updating;
                        if(lease.selectedRecord() && !Arrays.equals(lease.selected(),updating))
                            listener.onSavedBroadcast(null);
                        lease.approved(updating,saveUpdate);
                        updating=null;
                        bound=true;
                        listener.onEvent("GAN_ADDRESS_SET");
                        advertisingPhase();
                    });
                }
            };
            try{
                AdvertisingSetParameters params=new AdvertisingSetParameters.Builder()
                    .setLegacyMode(true).setScannable(true).setConnectable(true)
                    .setInterval(AdvertisingSetParameters.INTERVAL_LOW)
                    .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_MEDIUM).build();
                setCallback=cb;
                radio.startAdvertisingSet(params,data,scan,null,null,cb);
                return true;
            }catch(UnsupportedOperationException|IllegalArgumentException unavailable){
                setCallback=null;
                return false;
            }
        }

        void addressWindow(boolean open){
            if(!open && window==0)return;
            window=open?windows.incrementAndGet():0;
            listener.onAddressWindow(window);
        }
        void addressFailure(){
            listener.onEvent("GAN_ADDRESS_FAILED");
            error("本次广播核对未完成。请重新开启广播，按默认方式连接。");
        }
        void updateIdentity(long n,byte[] address,boolean remember){
            if(!gan || n==0 || n!=window || peer!=null || prospective!=null || closing ||
               !advStarted || currentSet==null || !namedBroadcast || updating!=null ||
               ((bound || lease.restored()) && !(remember && lease.selectedRecord())))return;
            addressWindow(false);
            saveUpdate=remember;
            updating=address;
            listener.onPhase("STARTING","正在更新本次广播，请稍候再连接");
            AdvertiseData next=new AdvertiseData.Builder().setIncludeDeviceName(true)
                .addManufacturerData(BroadcastMatch.COMPANY,GanBridge.manufacturer(address)).build();
            try{
                if(serviceFirst)currentSet.setScanResponseData(next);
                else currentSet.setAdvertisingData(next);
            }catch(RuntimeException unsupported){addressFailure();return;}
            laterEpoch(4000,()->{if(updating==address)addressFailure();});
        }

        void advertisingPhase() {
            addressWindow(currentSet!=null && (!bound || lease.selectedRecord()) && updating==null && peer==null && prospective==null);
            listener.onPhase("ADVERTISING",lease.selectedRecord() || lease.restored() ? "已载入上次核对。请在魔方星球连接 "+suggested :
                    bound ? "本次广播已更新。可在安卓平板复查，再连接 "+suggested :
                    gan && namedBroadcast ? "请在安卓或 iPad 的魔方星球里选择 "+suggested :
                    namedBroadcast ? "广播已开启，请在平板中选择 "+suggested :
                    "已广播协议字段。先在另一台设备搜索，搜不到时再试建议名。");
        }

        // Keep both direct and remembered sets across short reconnects. All
        // transitions are fenced by set identity, operation and session.
        void toggle(boolean enable){
            final int op=++operation;
            setState=enable?ENABLING:DISABLING;
            advStarted=false;
            try{
                currentSet.enableAdvertising(enable,0,0);
                later(2400,()->{if(operation==op)restartInstead();});
            }catch(RuntimeException unsupported){restartInstead();}
        }
        void restartInstead(){
            boolean resume=waitingToResume;
            listener.onEvent("GAN_SET_FALLBACK");
            stopAdvert();
            if(resume && peer==null && prospective==null)laterEpoch(200,()->advertise(true));
        }
        void afterDisconnect(){
            // Never evict a live client. If a fresh unverified session received
            // *only* unrecognised writes before it ended, try the other discovery
            // layout once. Do not alter a remembered or one-time manual choice.
            if(gan && !bound && namedBroadcast && !lease.reusable() && announced!=3 && lease.failed()){
                preferService=!serviceFirst;
                stopAdvert();
                listener.onEvent("GAN_NEXT_LAYOUT");
            }
            if(gan && lease.forgetOnDrop()){
                if(lease.selectedRecord())listener.onSavedBroadcast(null);
                lease.forget();
                listener.onEvent("GAN_REUSE_STALE");
                stopAdvert();
            }
            lease.resetEvidence();
            resetLink(true);
            listener.onEvent("PEER_DOWN");
            listener.onPhase("STARTING","平板已断开，正在恢复广播");
            laterEpoch(200,()->{
                if(peer!=null || prospective!=null)return;
                if(currentSet!=null && canResume() && suggested.equals(adapter.getName())){
                    waitingToResume=true;
                    if(setState==PARKED)toggle(true);
                    else if(setState!=DISABLING)restartInstead();
                }else{
                    if(advert!=null)stopAdvert();
                    advertise(true);
                }
            });
        }
        void recordExchange(){
            if(!lease.takeSuccess())return;
            byte[] accepted=lease.commit();
            if(accepted!=null)listener.onSavedBroadcast(accepted);
            listener.onEvent("GAN_REUSE_OK");
        }
        void stopAdvert() {
            ++operation;setState=ON;waitingToResume=false;
            AdvertiseCallback previous=advert;
            advert=null;
            addressWindow(false);
            AdvertisingSetCallback cb=setCallback;
            currentSet=null;setCallback=null;updating=null;advStarted=false;
            if(cb!=null)radio.stopAdvertisingSet(cb);
            else if (previous!=null) radio.stopAdvertising(previous);
        }
        // Keep only our GATT server and its confirmed owner until the stack reports
        // DISCONNECTED. Observing a system-wide connection alone never grants ownership.
        private BluetoothDevice retiring;
        private java.util.function.Consumer<String> retired;
        private boolean stopError,requestError;
        private int stopAttempts;
        private final Runnable retryCancel=()->{if(retiring!=null)cancelOwner();};
        private final Runnable limitCancel=()->finishRetirement(requestError?"REQUEST_ERROR":"TIMEOUT");

        void retire(java.util.function.Consumer<String> done){
            retired=done;
            boolean observed=prospective!=null;
            retiring=peer;
            if(log!=null)log.event(now(),"RETIRE","owner="+(retiring!=null?1:0));
            try{stopAdvert();}catch(RuntimeException failure){stopError=true;}
            resetLink(true);mtus.clear();
            if(server==null || retiring==null){
                finishRetirement(observed?"NO_ACCESS":"NO_LINK");
                return;
            }
            // Every new callback except this owner's disconnect is now inert.
            dispatch.postDelayed(retryCancel,600);
            dispatch.postDelayed(limitCancel,1800);
            cancelOwner();
        }
        private void cancelOwner(){
            if(retiring==null || retired==null || server==null)return;
            ++stopAttempts;
            if(log!=null)log.event(now(),"CANCEL","n="+stopAttempts);
            try{server.cancelConnection(retiring);requestError=false;}
            catch(RuntimeException error){requestError=true;}
        }
        // Android's profile state may include another app on the same device.
        // Query only the owner, once. An empty result cannot replace a callback.
        private String ownerProfile(BluetoothDevice owner){
            if(owner==null)return "";
            try{
                BluetoothManager m=context.getSystemService(BluetoothManager.class);
                if(m!=null){
                    int s=m.getConnectionState(owner,BluetoothProfile.GATT_SERVER);
                    if(s==BluetoothProfile.STATE_CONNECTED)return "_PROFILE_LINK";
                    if(s==BluetoothProfile.STATE_DISCONNECTED)return "_PROFILE_CLEAR";
                    if(s==BluetoothProfile.STATE_CONNECTING || s==BluetoothProfile.STATE_DISCONNECTING)
                        return "_PROFILE_BUSY";
                }
            }catch(RuntimeException unavailable){ /* permission or Bluetooth changed */ }
            return "_PROFILE_NA";
        }
        private void finishRetirement(String result){
            java.util.function.Consumer<String> done=retired;
            if(done==null)return;
            BluetoothDevice owner=retiring;
            retired=null;retiring=null;
            dispatch.removeCallbacks(retryCancel);
            dispatch.removeCallbacks(limitCancel);
            String profile=ownerProfile(owner);
            closeServer();
            String resultCode=result+"_"+stopAttempts+(stopError?"_CLEANUP_ERROR":"")+profile;
            if(log!=null)log.event(now(),"RELEASE",resultCode);
            done.accept(resultCode);
        }
        private void closeServer(){
            BluetoothGattServer old=server;server=null;
            if(old==null)return;
            try{old.clearServices();}catch(RuntimeException ex){stopError=true;}
            try{old.close();}catch(RuntimeException ex){stopError=true;}
        }
        void release() {
            try { stopAdvert(); } catch (RuntimeException ignored) {}
            try { if (server!=null && peer!=null) server.cancelConnection(peer); } catch (RuntimeException ignored) {}
            closeServer();
            resetLink(true);
            mtus.clear();
        }

        void resetLink(boolean disconnect) {
            ++epoch;
            subscribed=waitReset=resetReadback=false;
            paced=retryWait=false;
            handshake.reset();
            callbackErrors=0;
            sendAfter=0;
            settleAt=0;settleTimer=false;
            sentTurnAt=-1;
            quietAfter=0;
            deferState=deferPower=extraTimer=settled=false;
            lastQuery=lastPower=lastCurrent=-1000;
            staged=retrying=mtuBlocked=null;
            discardQueue();
            beforeSubscribe.clear();
            if(log!=null){
                pendingWrites.clear();requestLine=0;
                if(disconnect)flightLine=0;
            }
            if(boardMode && !disconnect)((GanTwo)out).pauseCarryNotifications();
            else out.newSession();
            if (disconnect) {
                peer=prospective=null;
                mtu=23;
                inFlight=null;flight=null;
                auxSubscribed=closing=false;
            }
        }

        // Android can report links outside the chosen service. Only select an
        // owner after an actual read or write to a characteristic we registered.
        boolean claim(BluetoothDevice d) {
            if (closing || updating!=null || !services.isEmpty()) return false;
            if (peer!=null) return peer.equals(d);
            if (advert==null || setState==PARKED || setState==DISABLING) return false;
            peer=d;
            if(log!=null){
                if(!d.equals(prospective)){
                    if(log.link!=0)log.down(now(),"other_owner");
                    log.connected(now(),"via=ATT");
                }
                log.event(now(),"OWNER","via=service");
            }
            Integer initialMtu=mtus.get(d);
            mtu=initialMtu==null ? 23 : initialMtu;
            if(currentSet!=null && canResume() && setState==ON){
                addressWindow(false);
                toggle(false);
            }else stopAdvert();
            if (!d.equals(prospective)) listener.onEvent("PEER_UP");
            prospective=null;
            listener.onPhase("CONNECTED","平板已访问服务，等待订阅通知");
            return true;
        }

        void disconnect(String detail) {
            if (peer==null || closing) return;
            closing=true;
            discardQueue();
            subscribed=false;
            if (wcu()) listener.onEvent("LOCAL_CLOSE");
            listener.onPhase("CONNECTED",detail);
            server.cancelConnection(peer);
            laterEpoch(4000,() -> {
                if (!closing) return;
                listener.onEvent("CLOSE_TIMEOUT");
                error("平板断开超时，请重启转接");
            });
        }

        @Override public void onConnectionStateChange(BluetoothDevice device,int status,int newState) {
            dispatch.post(()->{
                // Inspect retirement on the same looper as stop, even if this event
                // was posted just before stop. Do not restart the old advertisement.
                if(retired!=null){
                    if(newState==BluetoothProfile.STATE_DISCONNECTED && device!=null && device.equals(retiring)){
                        if(log!=null)log.down(now(),"status="+status+" owner=1");
                        finishRetirement("ACK_"+(status&65535));
                    }
                    return;
                }
                run(() -> connectionChanged(device,status,newState));
            });
        }
        void connectionChanged(BluetoothDevice device,int status,int newState){
                // A failed pre-ATT callback may be unrelated to the user's tap.
                // Record only anonymous status codes, never its name or address.
                if(log!=null && status!=GATT_SUCCESS && peer==null && prospective==null && advert!=null)
                    log.event(now(),"UNCLAIMED_STATUS","status="+status+" state="+newState);
                if (newState==BluetoothProfile.STATE_CONNECTED && status==GATT_SUCCESS &&
                        advert!=null && peer==null && prospective==null && setState!=PARKED && setState!=DISABLING) {
                    // Log the link even if the client times out before its first
                    // ATT request. Do not reserve this service for that link yet.
                    if(updating!=null){server.cancelConnection(device);return;}
                    addressWindow(false);
                    prospective=device;
                    if(log!=null)log.connected(now(),"via=callback status="+status);
                    listener.onEvent("PEER_UP");
                    listener.onPhase("CONNECTED","蓝牙链路已建立，等待平板访问服务");
                } else if (newState==BluetoothProfile.STATE_DISCONNECTED) {
                    mtus.remove(device);
                    if(log!=null && (device.equals(peer)||device.equals(prospective)))
                        log.down(now(),"status="+status+" owner="+(device.equals(peer)?1:0));
                    if (device.equals(prospective)) {
                        prospective=null;
                        if (wcu()) listener.onEvent("PEER_STATUS_"+(status&65535));
                        listener.onEvent("PEER_DOWN");
                        // Pre-ATT probes never earn a saved record. When the
                        // user chose one use only, keep the old expiry rule.
                        if(bound && !lease.reusable()){
                            stopAdvert();
                            resetLink(true);
                            listener.onPhase("STARTING","连接已结束，正在恢复默认广播");
                            laterEpoch(200,() -> advertise(true));
                        }else if (advert!=null && advStarted) advertisingPhase();
                        return;
                    }
                    if (!device.equals(peer)) return;
                    if (wcu()) listener.onEvent("PEER_STATUS_"+(status&65535));
                    afterDisconnect();
                }
        }
        @Override public void onMtuChanged(BluetoothDevice device,int value) {
            post(() -> {
                if (value<23 || value>517) return;
                mtus.put(device,value);
                if(log!=null && (device.equals(prospective)||device.equals(peer)))
                    log.event(now(),"MTU","value="+value);
                if (device.equals(peer)) {
                    mtu=value;
                    if(subscribed)listener.onEvent("MTU_"+mtu);
                    listener.onEvent(qiyi && mtu<99 ? "MTU_SMALL" : "MTU_OK");
                    pump();
                } else if (device.equals(prospective))
                    listener.onEvent(qiyi && value<99 ? "MTU_SMALL" : "MTU_OK");
            });
        }
        void respond(BluetoothDevice device,int request,int status,int offset,byte[] data) {
            int line=0;
            if(log!=null && device.equals(peer))
                line=log.put(now(),"ATT_REPLY",requestLine,"request="+request+" status="+status+" off="+offset,data);
            boolean ok=server.sendResponse(device,request,status,offset,data);
            if(line!=0)log.put(now(),ok?"ATT_ACCEPT":"ATT_REJECT",line,"",null);
            if (!ok && device.equals(peer)) {
                listener.onEvent("RESPONSE_FAIL");
                disconnect("蓝牙应答失败，等待重新连接");
            }
        }
        void read(BluetoothDevice d,int req,int off,byte[] value,UUID characteristic,UUID descriptor) {
            boolean allowed=value!=null && claim(d);
            requestLine=log==null || !d.equals(peer)?0:log.put(now(),descriptor==null?"READ":"DESC_READ",0,
                "request="+req+" off="+off+" uuid="+characteristic+(descriptor==null?"":" desc="+descriptor),null);
            if (!allowed) { respond(d,req,GATT_READ_NOT_PERMITTED,0,null); return; }
            if (off<0 || off>value.length) { respond(d,req,GATT_INVALID_OFFSET,0,null); return; }
            respond(d,req,GATT_SUCCESS,off,Arrays.copyOfRange(value,off,Math.min(value.length,off+mtu-1)));
        }
        @Override public void onCharacteristicReadRequest(BluetoothDevice d,int req,int off,BluetoothGattCharacteristic c) {
            post(() -> {
                UUID u=c.getUuid();
                boolean mainRead=(gan || compact) && u.equals(layout.notify);
                // ATT reads and subscribed notifications have different semantics.
                // The reference board returns 20 zero bytes on a direct value read.
                byte[] data=mainRead && !boardMode ? (hold ? null : out.snapshot()) : readValues.get(u);
                if(gan && data!=null && off==0 && (d.equals(peer) || claim(d)))
                    listener.onEvent(mainRead?"GAN_VALUE_READ":"GAN_DIS_READ");
                if (data!=null && d.equals(peer)) queue.barrier();
                read(d,req,off,data,u,null);
            });
        }
        @Override public void onDescriptorReadRequest(BluetoothDevice d,int req,int off,BluetoothGattDescriptor desc) {
            post(() -> {
                UUID c=desc.getCharacteristic().getUuid();
                byte[] value=null;
                if (desc.getUuid().equals(DESC)) value=descriptions.get(c);
                if (desc.getUuid().equals(CCCD)) value=(layout.notify.equals(c)?subscribed:auxSubscribed) ? ENABLE : DISABLE;
                read(d,req,off,value,c,desc.getUuid());
            });
        }
        @Override public void onDescriptorWriteRequest(BluetoothDevice d,int req,BluetoothGattDescriptor desc,
                boolean prepare,boolean response,int off,byte[] data) {
            final long arrival=log==null?0:now();
            final byte[] value=data==null ? EMPTY : data.clone();
            post(() -> {
                boolean enable=Arrays.equals(value,ENABLE);
                int status=GATT_SUCCESS;
                if (!desc.getUuid().equals(CCCD) ||
                    (gan && (desc.getCharacteristic()==null ||
                            !layout.notify.equals(desc.getCharacteristic().getUuid()))) || !claim(d))
                    status=GATT_WRITE_NOT_PERMITTED;
                else if (prepare) status=GATT_REQUEST_NOT_SUPPORTED;
                else if (off!=0) status=GATT_INVALID_OFFSET;
                else if (!enable && !Arrays.equals(value,DISABLE)) status=GATT_INVALID_ATTRIBUTE_LENGTH;
                requestLine=0;
                if(log!=null && d.equals(peer) && desc.getUuid().equals(CCCD) &&
                        desc.getCharacteristic()!=null && desc.getCharacteristic().getUuid().equals(layout.notify)){
                    requestLine=log.put(arrival,"CCCD",0,"request="+req+" uuid="+layout.notify+" desc="+CCCD+
                            " off="+off+" prep="+(prepare?1:0)+" rsp="+(response?1:0)+" status="+status,value);
                }
                if (response) respond(d,req,status,0,null);
                if (status!=GATT_SUCCESS || closing) return;
                if (!desc.getCharacteristic().getUuid().equals(layout.notify)) { auxSubscribed=enable; return; }
                if (subscribed==enable) return;
                if (enable) subscribe();
                else {
                    if(log!=null)log.unsubscribe(now());
                    resetLink(false);
                    listener.onEvent("UNSUBSCRIBE");
                    listener.onPhase("CONNECTED","平板已取消订阅");
                }
            });
        }

        @Override public void onCharacteristicWriteRequest(BluetoothDevice d,int req,
                BluetoothGattCharacteristic c,boolean prepare,boolean response,int off,byte[] data) {
            final long arrival=log==null?0:now();
            final byte[] bytes=data==null ? EMPTY : data.clone();
            post(() -> {
                boolean stub=qiyi && c.getUuid().equals(shortId(0xfff5));
                int status=GATT_SUCCESS;
                if ((!stub && !layout.write.equals(c.getUuid())) || !claim(d)) status=GATT_WRITE_NOT_PERMITTED;
                else if (stub) {
                    if (prepare) status=GATT_REQUEST_NOT_SUPPORTED;
                } else if (prepare) {
                    int length=staged==null ? 0 : staged.length;
                    if (off!=length) status=GATT_INVALID_OFFSET;
                    else if (bytes.length==0 || length+bytes.length>(qiyi?96:20)) status=GATT_INVALID_ATTRIBUTE_LENGTH;
                    else {
                        byte[] combined=new byte[length+bytes.length];
                        if (length>0) System.arraycopy(staged,0,combined,0,length);
                        System.arraycopy(bytes,0,combined,length,bytes.length);
                        staged=combined;
                    }
                    if (status!=GATT_SUCCESS) staged=null;
                } else if (off!=0) status=GATT_INVALID_OFFSET;
                else if (!out.validLength(bytes.length)) status=GATT_INVALID_ATTRIBUTE_LENGTH;
                else if (staged!=null) status=GATT_REQUEST_NOT_SUPPORTED;
                requestLine=0;
                if(log!=null && d.equals(peer) && layout.write.equals(c.getUuid()))
                    requestLine=log.put(arrival,"WRITE",0,"request="+req+" uuid="+layout.write+
                            " off="+off+" prep="+(prepare?1:0)+" rsp="+(response?1:0)+" status="+status,bytes);
                if(gan && status==GATT_INVALID_ATTRIBUTE_LENGTH && d.equals(peer)){
                    lease.unknown();listener.onEvent("GAN_BAD_LENGTH");
                }
                if (response) respond(d,req,status,prepare?off:0,prepare && status==GATT_SUCCESS?bytes:null);
                if (!prepare && !stub && status==GATT_SUCCESS && !closing) receive(bytes);
            });
        }

        @Override public void onExecuteWrite(BluetoothDevice d,int req,boolean execute) {
            post(() -> {
                if (!d.equals(peer) || closing) { respond(d,req,GATT_WRITE_NOT_PERMITTED,0,null); return; }
                byte[] bytes=staged;
                staged=null;
                int status=execute && (bytes==null || !out.validLength(bytes.length)) ?
                        GATT_INVALID_ATTRIBUTE_LENGTH : GATT_SUCCESS;
                if(gan && status==GATT_INVALID_ATTRIBUTE_LENGTH){
                    lease.unknown();listener.onEvent("GAN_BAD_LENGTH");
                }
                if(log!=null)requestLine=log.put(now(),"EXECUTE",0,"request="+req+" execute="+(execute?1:0)+
                        " status="+status,execute?bytes:null);
                respond(d,req,status,0,null);
                if (execute && status==GATT_SUCCESS && !closing) receive(bytes);
            });
        }

        void subscribe() {
            subscribed=true;
            lease.resetEvidence();
            handshake.subscribe();
            if(log!=null)log.subscribed(now(),mtu);
            sentSerial=-1;
            listener.onEvent("MTU_"+mtu);
            listener.onEvent("SUBSCRIBE");
            listener.onEvent(qiyi && mtu<99 ? "MTU_SMALL" : "MTU_OK");
            listener.onPhase("SUBSCRIBED","平板已订阅，MTU "+mtu);
            if (gan) {
                if(boardMode){startGan();return;}
                // Wake on a query or a turn. The timer only serves passive clients.
                if (!beforeSubscribe.isEmpty()) openGan();
                laterEpoch(ThreeHandshake.GAN_GRACE_MS,this::startGan);
                // Preserve one bounded recovery for a passive client that missed
                // startup. The normal iCarry path has no recurring idle snapshots.
                laterEpoch(1090,() -> repeatGanState(3));
                return;
            }
            if (hold) return;
            drainEarly();
            if (!closing) laterEpoch(qiyi?800:750,() -> {
                if (subscribed && !out.ready() && !closing && !hold) startPassive();
            });
        }

        // The first valid query must be answered before unsolicited startup
        // traffic. Reuse identical replies instead of sending each one twice.
        void openGan() {
            if (!handshake.warming || !subscribed || closing || hold) return;
            handshake.beginGan(out,now());
            drainEarly();
        }

        // Reply to each command as it arrives. Leave unsolicited packets
        // unqueued until the very short grace expires or the first mutation.
        // This also deduplicates a burst AFTER the CCCD write, even on a busy
        // GATT channel where the first response is still in flight.
        void startGan() {
            if(boardMode && handshake.warming && subscribed && !closing && !hold){
                // CubeBridge3 serves earlier queued queries and then the three
                // initial frames. Later writes get their own replies. No dedup.
                handshake.beginGan(out,now());
                List<byte[]> initial=handshake.remaining();
                drainEarly();
                if(!closing)emit(initial);
                return;
            }
            openGan();
            if(!subscribed || closing || hold)return;
            List<byte[]> remaining=handshake.remaining();
            if(!closing && remaining!=null)emit(remaining);
        }

        void startPassive() {
            boolean info=wcu() && ((MoyuBridge)out).needsInfo();
            List<byte[]> frames=out.initial(now());
            handshake.startupFrames(frames,info);
            emit(frames);
        }

        void repeatGanState(int tries) {
            if (!streaming() || handshake.queried || settled || waitReset) return;
            if (!handshake.baseline || queue.pending()>2 || queue.size()>3 || retryWait) {
                if (tries>0) laterEpoch(200,() -> repeatGanState(tries-1));
                return;
            }
            // A client that missed the initial snapshot cannot consume a
            // continuous burst. Never replay turns. Queue one current state.
            listener.onEvent("GAN_BASELINE");
            queue.barrier();
            emit(out.snapshot());
        }

        void drainEarly() {
            while (!beforeSubscribe.isEmpty() && !closing) process(beforeSubscribe.remove(),true);
        }

        // Only redundant snapshots and unsolicited battery changes can wait.
        // Requests from the peer, a changed state, and reset readbacks remain FIFO.
        boolean moving() {
            return ((fast || qiyi) && now()<quietAfter) || queue.pending()!=0 || sentTurnAt>=0;
        }
        void deferExtras() {
            if(extraTimer)return;
            extraTimer=true;
            laterEpoch(Math.max(100,quietAfter-now()),()->{
                extraTimer=false;
                if(!deferPower && !deferState)return;
                if(!streaming() || waitReset) {
                    deferPower=deferState=false;
                    return;
                }
                if(moving() || !queue.isEmpty() || inFlight!=null) {
                    deferExtras();
                    return;
                }
                boolean state=deferState, power=deferPower;
                deferPower=deferState=false;
                // Generate only now, from the latest position and level.
                if(state || (qiyi && power)){
                    settled=true;
                    emit(out.refreshed(now(),false));
                }
                if(power && !qiyi)emit(out.power());
            });
        }

        void settle() {
            // A single trailing state can repair a missing last notification.
            // Leave a deliberate pause between turns in an iCarry practice drill.
            // Rearming uses the latest move time. No periodic idle traffic.
            settleAt=now()+(carry?2500:500);
            if(!settleTimer)armSettle();
        }
        void armSettle(){
            settleTimer=true;
            laterEpoch(Math.max(1,settleAt-now()),()->{
                settleTimer=false;
                if(settleAt==0)return;
                if(now()<settleAt){armSettle();return;}
                // An in-flight turn invokes pump() when its callback arrives.
                if(queue.isEmpty() && inFlight==null)finishBurst();
            });
        }
        boolean finishBurst(){
            settleAt=0;
            if(!streaming() || waitReset || (fast && (settled || deferState)))return false;
            settled=true;
            listener.onEvent("GAN_SETTLE");
            emit(out.snapshot());
            return true;
        }

        void receive(byte[] frame) {
            listener.onEvent("RX");
            if (hold) {
                // A client can poll repeatedly before we finish re-reading.
                // Retain just one of each request, never execute a queued reset.
                for (byte[] old : beforeSubscribe) if (Arrays.equals(old,frame)) return;
                if (beforeSubscribe.size()>=16) { listener.onEvent("HOLD_FULL"); return; }
            }
            if(log!=null && beforeSubscribe.size()<16)pendingWrites.put(frame,requestLine);
            if (subscribed && handshake.warming && !hold) {
                beforeSubscribe.add(frame);
                openGan();
            } else if (subscribed && !hold) process(frame,false);
            else if (beforeSubscribe.size()<16) beforeSubscribe.add(frame);
            else { listener.onEvent("QUEUE_FULL"); disconnect("订阅前指令过多，请重新连接"); }
        }

        void process(byte[] frame,boolean early) {
            queue.barrier(); // A command can also be ACK-only, with no reply in the FIFO.
            OutputCodec.Reply reply=out.command(frame,now());
            // A requested state is distinct from a proactive startup even
            // with byte recording disabled. -1 is a query without a journal.
            int cause=gan && reply.stateQuery ? -1 : NO_CAUSE;
            if(log!=null){
                Integer from=pendingWrites.remove(frame);
                cause=from==null?0:from;
                String event=reply.ignored?"UNKNOWN":reply.stateQuery?"ASK_STATE":reply.info?"ASK_INFO":
                        reply.history?"ASK_HISTORY":reply.query?"ASK_POWER":reply.reset?"ASK_RESET":
                        reply.close?"ASK_CLOSE":"CONTROL";
                log.put(now(),event,cause,"early="+(early?1:0)+" responses="+reply.data.size(),null);
            }
            if (reply.localOnly!=null) { listener.onEvent(reply.localOnly);return; }
            if (reply.ignored) { listener.onEvent("RX_INVALID");handshake.unknown();lease.unknown();return; }
            if (reply.passive) {
                if(gan)lease.heard(false);
                listener.onEvent(gan?"GAN_CONTROL":"QY_ACK");
                if (qiyi && reply.turnAck) listener.onEvent("QY_TURN_ACK");
                return;
            }
            if (qiyi)listener.onEvent(reply.hello?"QY_HELLO":reply.query?"QY_STATE_QUERY":reply.reset?"QY_SYNC_REQUEST":"QY_REQUEST");
            if (reply.sensor>=0) {
                // Keep the model response for independent protocol tests.
                // WCU Android 2.0.15 dispatches AC notifications to an
                // unimplemented handler. ATT write confirmation is enough.
                if(wcu())reply.data.clear();
            }
            handshake.reply(reply);
            if(gan && !reply.close && !reply.reset){
                lease.heard(reply.query || reply.stateQuery || reply.history || reply.info);
                recordExchange();
            }
            if (reply.close) {
                listener.onEvent("PEER_REQUEST_CLOSE");
                disconnect("平板请求断开");
                return;
            }
            if(qiyi && reply.query){
                // A correction screen can repeat CURRENT while turns are in flight.
                // Keep the first response, then refresh once from the latest state.
                if(!early && !waitReset && streaming() && moving() && now()-lastCurrent<150){
                    deferState=true;
                    deferExtras();
                    listener.onEvent("QY_QUERY_COALESCED");
                    return;
                }
                lastCurrent=now();
            }
            if((fast || qiyi) && reply.query){
                if(reply.stateQuery || qiyi)deferState=false;
                if(!reply.stateQuery)deferPower=false;
            }
            for(byte[] data:reply.data)enqueue(data,handshake.kind(data,reply),-1,-1,cause);
            if (closing) return;
            if (reply.reset) {
                if (early || !out.ready()) { listener.onEvent("RX_INVALID"); return; }
                if (!waitReset) {
                    waitReset=true;
                    listener.onEvent("RESET_REQUEST");
                    listener.onReset();
                }
            } else if (reply.query && !waitReset) {
                if(reply.stateQuery || qiyi){
                    if(now()-lastQuery>=750){
                        lastQuery=now();
                        listener.onEvent("QUERY");
                        listener.onQuery();
                    }
                }else if(now()-lastPower>=750){
                    lastPower=now();
                    listener.onEvent("POWER_QUERY");
                    listener.onPower();
                }
            }
        }

        void emit(List<byte[]> frames) {
            for (byte[] f:frames) emit(f);
        }
        void discardQueue() {
            boolean queued=queue.pending()!=0;
            queue.clear();
            if(queued)listener.onTraffic(0,0,-1,-1);
        }
        void emit(byte[] frame){enqueue(frame,handshake.kind(frame,null),-1);}
        void enqueue(byte[] frame,Kind kind,long queuedAt) {
            enqueue(frame,kind,queuedAt,-1);
        }
        void enqueue(byte[] frame,Kind kind,long queuedAt,int action) {
            enqueue(frame,kind,queuedAt,action,NO_CAUSE);
        }
        void enqueue(byte[] frame,Kind kind,long queuedAt,int action,int cause) {
            if (!subscribed || closing) return;
            if (wcu() && queue.size()==48) listener.onEvent("QUEUE_HIGH");
            if (kind==Kind.TURN && queue.pending()==3)listener.onEvent(qiyi?"QY_BACKLOG":gan?"GAN_BACKLOG":"MY32_BACKLOG");
            if ((wcu() && queue.size()>=128) || !queue.add(frame,kind,queuedAt,action,cause)) {
                listener.onEvent("QUEUE_FULL");
                disconnect("平板接收速度不足，重新连接后同步当前状态");
                return;
            }
            if(kind==Kind.TURN)listener.onTraffic(queue.pending(),0,-1,-1);
            pump();
        }
        // Only one outstanding notification. Android's onNotificationSent is
        // the point at which the next characteristic value may be submitted.
        @SuppressWarnings("deprecation")
        void pump() {
            if (!subscribed || closing || peer==null || inFlight!=null || retryWait || hold) return;
            if(queue.isEmpty()){
                if(settleAt!=0 && now()>=settleAt && finishBurst())return;
                return;
            }
            long delay=sendAfter-now();
            if (gan && delay>0) {
                if (!paced) {
                    paced=true;
                    laterEpoch(delay,() -> { paced=false; pump(); });
                }
                return;
            }
            RelayOutbox.Send submission=queue.peek(callbackErrors==0);
            RelayOutbox.Item head=submission.head;
            int size=submission.turns;
            final byte[] f=submission.last.data;
            if (mtu<f.length+3) {
                // QiYi has no application-level fragments. Never truncate a 48-
                // or 96-byte packet to the ATT default payload of 20 bytes.
                if (mtuBlocked!=head.data) {
                    mtuBlocked=head.data;
                    listener.onEvent("MTU_SMALL");
                    // Slow scanners sometimes subscribe before negotiation finishes.
                    // Wait for a full-size window without truncating any value.
                    laterEpoch(qiyi?4000:1500,() -> {
                        if (mtuBlocked==head.data && mtu<f.length+3)
                            disconnect("平板协商的 MTU 不足，本帧至少需要 "+(f.length+3));
                    });
                }
                return;
            }
            mtuBlocked=null;
            GanBridge.Notification checked=null;
            if(gan){
                // Check what we are actually about to give Android, not the
                // original packet type. A failed submission must not advance
                // the serial. A stale callback must never certify a new link.
                if(f.length==20 && notifyChar.getUuid().equals(layout.notify) &&
                        layout.generation==(gan4?4:2))
                    checked=gan4 ? ((GanFour)out).inspectOutput(f.clone())
                                 : ((GanTwo)out).inspectOutput(f.clone());
                int action=submission.last.action;
                if(checked==null || (size==1)!=(action>=0) ||
                        !checked.matches(action,sentSerial,gan4) ||
                        (head.kind==Kind.BASE && checked.channel!=GanBridge.Channel.STATE) ||
                        (head.kind==Kind.INFO && checked.channel!=GanBridge.Channel.INFO)){
                    listener.onEvent("GAN_FRAME_REJECTED");
                    disconnect("面转与当前 GAN 型号或步号不符，已停止发送。请重新连接。");
                    return;
                }
            }
            final long submit=now();
            boolean ok;
            int line=0,platform=-1;
            if(log!=null && checked!=null)
                line=log.put(submit,"NOTIFY",submission.last.cause,"kind="+checked.channel+
                    " serial="+checked.serial+" value="+checked.value+" uuid="+layout.notify+
                    " mtu="+mtu+" queued="+queue.size(),f);
            try{
                if (Build.VERSION.SDK_INT>=33) {
                    platform=server.notifyCharacteristicChanged(peer,notifyChar,false,f);
                    ok=platform==android.bluetooth.BluetoothStatusCodes.SUCCESS;
                    if (!ok) listener.onEvent("REJECT_STATUS_"+(platform&65535));
                } else {
                    boolean set=notifyChar.setValue(f);
                    ok=set && server.notifyCharacteristicChanged(peer,notifyChar,false);
                    if(!set)platform=-2;
                }
            }catch(RuntimeException failure){
                if(line!=0)log.put(now(),"NOTIFY_ERROR",line,"",null);
                throw failure;
            }
            if(line!=0){
                log.put(now(),ok?"ACCEPT":platform==-2?"VALUE_REJECT":"REJECT",line,"apiStatus="+platform,null);
                if(ok)flightLine=line;
            }
            if (!ok) {
                if (retrying!=head.data) { retrying=head.data; retries=0; }
                listener.onEvent("TX_REJECT");
                if (++retries>(wcu()?11:5)) { txFailure(); return; }
                // Enqueuing more turns or a new MTU must not advance this retry.
                // Retry only a frame the platform did not accept.
                retryWait=true;
                int backoff=wcu()?Math.min(240,40 << Math.min(3,retries-1)):40;
                laterEpoch(backoff,() -> {
                    if (retrying!=head.data) return;
                    retryWait=false;
                    pump();
                });
                return;
            }
            retrying=null;
            // Android stays one notification in flight, even in board mode.
            if (gan && !boardMode) sendAfter=now()+(size>0 && fast ? 8 : 20);
            queue.commit(submission);
            checkedFlight=checked;
            if(checked!=null && checked.serial>=0)sentSerial=checked.serial;
            flight=submission;
            inFlight=f;
            submittedAt=submit;
            flightEpoch=epoch;
            inFlightRevision=baselineRevision;
            sentTurnAt=size>0 ? submit : -1;
            if(size>0){
                listener.onTraffic(queue.pending(),size,submit-head.at,-1);
            }
            slowReported=false;
            if(!watching){
                watching=true;
                later(2500,this::watchReply);
            }
        }

        // One timer per active session. In a long solve this used to retain
        // several seconds' worth of completed sends and payloads on the looper.
        // A later submit can only move the deadline forward. Re-read the live
        // slot each time (including a new subscription on the same server).
        void watchReply(){
            if(flight==null || closing){watching=false;return;}
            long elapsed=now()-submittedAt;
            if(wcu() && elapsed>=2500 && !slowReported){
                slowReported=true;
                listener.onEvent("TX_SLOW");
            }
            long limit=wcu() && slowReported?6000:2500;
            if(elapsed<limit){
                later(limit-elapsed,this::watchReply);
                return;
            }
            watching=false;
            // Do not free the outstanding operation while its callback could
            // still acknowledge a later turn. Close only the destination link.
            if(flightEpoch!=epoch)listener.onEvent("PREVIOUS_TX_TIMEOUT");
            listener.onEvent("TX_TIMEOUT");
            txFailure();
        }

        void txFailure() {
            listener.onEvent("TX_ERROR");
            disconnect("通知发送失败，请在平板上重新连接");
        }
        @Override public void onNotificationSent(BluetoothDevice d,int status) {
            final long callback=now();
            post(() -> {
                if (!d.equals(peer) || inFlight==null || closing) return;
                Kind completed=flight.last.kind;
                boolean answer=gan && flight.last.cause!=0 && completed==Kind.BASE;
                GanBridge.Notification checked=checkedFlight;
                if(log!=null && flightLine!=0 && checked!=null){
                    boolean stale=flightEpoch!=epoch;
                    log.put(callback,stale?"CALLBACK_STALE":status==GATT_SUCCESS?"CALLBACK_OK":"CALLBACK_ERROR",
                        flightLine,"kind="+checked.channel+" status="+status+" elapsed="+Math.max(0,callback-submittedAt)+
                        " stateReply="+(answer?1:0),null);
                    flightLine=0;
                }
                checkedFlight=null;
                flight=null;
                long submitted=sentTurnAt;
                sentTurnAt=-1;
                boolean turn=submitted>=0;
                inFlight=null;
                if (flightEpoch!=epoch) { pump(); return; }
                if (turn) listener.onTraffic(queue.pending(),0,-1,Math.max(0,callback-submitted));
                if (status!=GATT_SUCCESS) {
                    if(qiyi && turn)listener.onEvent("QY_TURN_UNCERTAIN");
                    listener.onEvent("TX_CALLBACK_"+(status&65535));
                    // Congestion (GATT_CONNECTION_CONGESTED) is transient. A
                    // failed callback does not say which peer consumed the turn.
                    if ((!wcu() && !(status==143 && turn)) || ++callbackErrors>=3) { txFailure(); return; }
                    // Delivery of the failed frame is uncertain. Never replay a turn.
                    // Correct the state AFTER all already queued turns, in FIFO order.
                    if (streaming()) {
                        listener.onEvent("TX_CORRECTION");
                        enqueue(out.snapshot(),Kind.BASE,-1);
                    } else pump();
                    return;
                }
                callbackErrors=0;
                if(checked!=null)listener.onGanFrame(checked);
                if(answer && checked!=null && checked.channel==GanBridge.Channel.STATE)
                    listener.onEvent("GAN_STATE_REPLY_OK");
                if(inFlightRevision==baselineRevision){
                    // An explicit query, manual sync or correction can already have
                    // covered this burst. Never let an older in-flight state cancel
                    // the repair for a newer turn waiting behind it.
                    if(carry && checked!=null && checked.channel==GanBridge.Channel.STATE &&
                            queue.pending()==0)settleAt=0;
                    handshake.delivered(completed);
                    if(gan && completed==Kind.BASE){lease.delivered();recordExchange();}
                }
                listener.onEvent("TX");
                if (turn) listener.onEvent("MOVE_TX");
                pump();
            });
        }
    }
}
