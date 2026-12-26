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

import static android.bluetooth.BluetoothGatt.*;
import static android.bluetooth.BluetoothGattCharacteristic.*;

/** Three-layer output only. All callbacks are serialized on the supplied radio looper. */
final class Virtual implements OutputPort {
    private final Context context;
    private final Listener listener;
    private final Handler dispatch;
    private final long seed;
    private Session active;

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
    private byte[] identity(String app, String profile) {
        if ("gan".equals(app)) {
            byte[] bytes = new byte[6];
            for (int i=0;i<6;i++) bytes[i]=(byte)(seed >>> (8*i));
            bytes[0] |= (byte)0xc0;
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

    // Orientation must never sit in the turn queue. Drop it if a turn, initialization,
    // resync or a command response is pending. At most ten idle samples per second.
    public void pose(Attitude value) {
        Session s=active;
        // A vendor BLE exception here belongs to the output session, never the
        // physical callback that happened to deliver the sample.
        if(s==null)return;
        s.run(()->{
            if(s.fast || value==null || !s.streaming() || s.warming || s.waitReset ||
               s.sensorPaused || s.retryWait || s.paced || s.inFlight!=null || !s.queue.isEmpty() ||
               now()<s.sensorAfter || now()<s.sendAfter || s.callbackErrors!=0)return;
            byte[] f=s.out.pose(value,now());
            if(f==null || f.length+3>s.mtu)return;
            s.sensorAfter=now()+100;
            s.sensor=f;
            s.emit(f);
        });
    }
    public void move(int face,int turn,long timeMs) {
        Session s=active;
        if (s==null || face<0 || face>5 || turn<0 || turn>2) return;
        s.run(() -> {
            long received=now();
            s.sensorAfter=received+130;
            // Seal the baseline before the first subscribed move changes it.
            if(s.gan && s.warming) s.startGan();
            List<byte[]> frames=s.out.move(face,turn,timeMs);
            if (s.streaming()) {
                s.quietAfter=received+350;
                s.settled=false;
                for (int i=0;i<frames.size();i++) {
                    s.enqueue(frames.get(i),received);
                    // Preserve a possible solved marker between the two parts
                    // of a half turn. Never hide the end of a solve in history.
                    if (s.fast && (i+1<frames.size() || s.out.solved())) ++s.group;
                }
                s.out.movePublished(now());
                if (s.gan) s.settle();
            }
        });
    }

    // A physical baseline is being re-read. Do not serve a stale state or
    // forward a reset while the physical side is being checked.
    public void pauseForState() {
        Session s=active;
        if (s==null || !s.wcu()) return;
        s.hold=true;
        // The outstanding operation must complete before the new baseline.
        s.discardQueue();
        s.deferState=s.deferPower=false;
        s.mtuBlocked=s.retrying=null;
        s.retryWait=false;
        s.out.forgetHistory();
    }

    public void state(Cube value,int level) {
        Session s=active;
        if (s==null || value==null) return;
        s.run(() -> {
            ++s.group;
            boolean changed=s.out.state(value,level);
            if (s.hold) {
                s.hold=false;
                if (s.subscribed && !s.closing) {
                    if (!s.out.ready()) s.emit(s.out.initial(now()));
                    else s.emit(s.out.snapshot());
                    s.drainEarly();
                }
                return;
            }
            if (!s.streaming()) return;
            boolean confirmed=s.waitReset && s.resetReadback && value.solved();
            s.resetReadback=false;
            if (confirmed) {
                s.waitReset=false;
                listener.onEvent("RESET_OK");
            }
            if (!changed && !confirmed && !s.waitReset && s.moving()) {
                s.deferState=true;
                s.deferExtras();
                return;
            }
            s.deferState=false;
            if (s.qiyi) s.deferPower=false;
            if(confirmed && s.gan4) s.emit(((GanFour)s.out).resetAck());
            s.emit(s.out.refreshed(now(),confirmed));
        });
    }

    // Called after verified readback or explicit session-only calibration, immediately
    // before its confirmed state. An unrelated solved snapshot is not an ACK.
    public void confirmReset() {
        Session s=active;
        if (s!=null && s.waitReset) s.resetReadback=true;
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
            if (!s.out.setBattery(level) || !s.streaming()) return;
            ++s.group;
            if (s.moving()) {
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

    // A negative queuedAt marks a response or status. Only consecutive
    // turns in the same group may be represented by the newest packet.
    private static final class Queued {
        final byte[] bytes;
        final int group;
        final long queuedAt;
        Queued(byte[] bytes,int group,long queuedAt) {
            this.bytes=bytes;
            this.group=group;
            this.queuedAt=queuedAt;
        }
    }

    private final class Session extends BluetoothGattServerCallback {
        final boolean qiyi, gan, gan4, compact;
        final LiveFrames out;
        byte[] initialState;
        boolean stateSent;
        List<byte[]> bootstrap;
        final byte[] id;
        final String suggested;
        final InputProfile layout;
        final ArrayDeque<BluetoothGattService> services=new ArrayDeque<>();
        final Map<UUID,byte[]> readValues=new HashMap<>(), descriptions=new HashMap<>();
        final Map<BluetoothDevice,Integer> mtus=new HashMap<>();
        final ArrayDeque<byte[]> beforeSubscribe=new ArrayDeque<>();
        final ArrayDeque<Queued> queue=new ArrayDeque<>();
        final boolean fast=listener.fastMode();
        final int batchLimit;
        int group,pendingTurns;
        long sentTurnAt=-1,quietAfter;
        boolean deferState,deferPower,extraTimer,settled;
        BluetoothGattServer server;
        BluetoothAdapter adapter;
        BluetoothLeAdvertiser radio;
        BluetoothDevice peer, prospective;
        BluetoothGattCharacteristic notifyChar;
        AdvertiseCallback advert;
        boolean subscribed, auxSubscribed, waitReset, resetReadback, closing, namedBroadcast;
        boolean warming, paced, hold, queried, retryWait;
        long sendAfter,sensorAfter;
        byte[] sensor;
        boolean sensorPaused;

        int burst;
        int epoch, mtu=23;
        long lastQuery=-1000;
        byte[] staged, inFlight, mtuBlocked, retrying;
        int retries, callbackErrors, flightEpoch;
        boolean advStarted;

        Session(String app,String profile,Cube initial,int battery) {
            gan="gan".equals(app);
            gan4=gan && "G4".equals(profile);
            qiyi="qiyi".equals(app);
            compact=!(gan || qiyi || "A".equals(profile));
            // GAN Gen2 has 7 slots incl. live, MY32 has 5. Keep a spare.
            // QiYi has 11 older timestamps plus the current move. Limit to 6.
            batchLimit=fast && !gan4 ? (gan || qiyi ? 6 : 4) : 1;
            suggested=suggestedName(app,profile);
            id=identity(app,profile);
            out=gan4?new GanFour(id,initial,battery):new OutputCodec(app,id,initial,battery);
            InputProfile[] options=InputProfile.profiles(app);
            layout=options[gan4?0:options.length-1]; // GAN4, GAN2, QYSC or MY3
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
                addText(dis,0x2a24,gan4?"GANi4":OutputCodec.GAN_NAME);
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
                if (status!=GATT_SUCCESS || service==null || !services.peek().getUuid().equals(service.getUuid())) {
                    error("蓝牙服务注册失败");
                    return;
                }
                services.remove();
                addNext();
            });
        }

        void advertise(boolean allowName) { advertise(allowName,false); }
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
            byte[] payload=new byte[qiyi ? 6 : 9];
            for (int i=0;i<6;i++) payload[payload.length-1-i]=id[i];
            if (qiyi) {
                if(named && split) response.setIncludeDeviceName(true);
                data.addServiceUuid(new ParcelUuid(layout.service));
                response.addManufacturerData(0x0504,payload);
            } else {
                if (!gan) payload[2]=0x30;
                data.addManufacturerData(gan ? 0x0101 : 0,payload);
                if (gan || compact || !named) response.addServiceUuid(new ParcelUuid(layout.service));
                if (!gan) response.setIncludeTxPowerLevel(true);
            }
            final AdvertiseCallback pending=new AdvertiseCallback() {
                @Override public void onStartSuccess(AdvertiseSettings actual) {
                    dispatch.post(() -> {
                        // An asynchronous success may race stop() or a profile switch.
                        if (active!=Session.this || advert!=this) {
                            try { radio.stopAdvertising(this); } catch (RuntimeException ignored) {}
                            return;
                        }
                        advStarted=true;
                        namedBroadcast=named;
                        if (named && split) listener.onEvent("ADV_NAME_RESPONSE");
                        listener.onEvent(named?"ADV_OK":"ADV_NO_NAME");
                        if (prospective==null) advertisingPhase();
                    });
                }
                @Override public void onStartFailure(int code) {
                    post(() -> {
                        if (advert!=this) return;
                        advert=null;
                        if (code==ADVERTISE_FAILED_DATA_TOO_LARGE && named) {
                            if (!split && qiyi) advertise(true,true);
                            else advertise(false);
                            return;
                        }
                        listener.onEvent("ADV_ERROR");
                        error("无法开启蓝牙广播，系统返回 "+code+"。请关闭其他蓝牙广播后重试");
                    });
                }
            };
            advStarted=false;
            advert=pending;
            radio.startAdvertising(settings,data.build(),response.build(),pending);
        }

        void advertisingPhase() {
            listener.onPhase("ADVERTISING",namedBroadcast ? "广播已开启，请在平板中选择 "+suggested :
                    "已广播协议字段。先在另一台设备搜索，搜不到时再试建议名。");
        }

        void stopAdvert() {
            AdvertiseCallback previous=advert;
            advert=null;
            if (previous!=null) radio.stopAdvertising(previous);
        }
        void release() {
            try { stopAdvert(); } catch (RuntimeException ignored) {}
            if (server!=null) {
                try { if (peer!=null) server.cancelConnection(peer); } catch (RuntimeException ignored) {}
                try { server.clearServices(); } catch (RuntimeException ignored) {}
                try { server.close(); } catch (RuntimeException ignored) {}
            }
            resetLink(true);
            mtus.clear();
        }

        void resetLink(boolean disconnect) {
            ++epoch;
            subscribed=waitReset=resetReadback=false;
            warming=paced=queried=retryWait=stateSent=false;
            initialState=null;bootstrap=null;
            callbackErrors=0;
            sensorPaused=false;
            if(disconnect)sensor=null;
            sendAfter=0;
            burst=0;
            sentTurnAt=-1;
            quietAfter=0;
            deferState=deferPower=extraTimer=settled=false;
            lastQuery=-1000;
            staged=retrying=mtuBlocked=null;
            discardQueue();
            beforeSubscribe.clear();
            out.newSession();
            if (disconnect) {
                peer=prospective=null;
                mtu=23;
                inFlight=null;
                auxSubscribed=closing=false;
            }
        }

        // Android can report links outside the chosen service. Only select an
        // owner after an actual read or write to a characteristic we registered.
        boolean claim(BluetoothDevice d) {
            if (closing || !services.isEmpty()) return false;
            if (peer!=null) return peer.equals(d);
            if (advert==null) return false;
            peer=d;
            Integer initialMtu=mtus.get(d);
            mtu=initialMtu==null ? 23 : initialMtu;
            stopAdvert();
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
            post(() -> {
                if (newState==BluetoothProfile.STATE_CONNECTED && status==GATT_SUCCESS &&
                        advert!=null && peer==null && prospective==null) {
                    // Log the link even if the client times out before its first
                    // ATT request. Do not reserve this service for that link yet.
                    prospective=device;
                    listener.onEvent("PEER_UP");
                    listener.onPhase("CONNECTED","蓝牙链路已建立，等待平板访问服务");
                } else if (newState==BluetoothProfile.STATE_DISCONNECTED) {
                    mtus.remove(device);
                    if (device.equals(prospective)) {
                        prospective=null;
                        if (wcu()) listener.onEvent("PEER_STATUS_"+(status&65535));
                        listener.onEvent("PEER_DOWN");
                        if (advert!=null && advStarted) advertisingPhase();
                        return;
                    }
                    if (!device.equals(peer)) return;
                    if (wcu()) listener.onEvent("PEER_STATUS_"+(status&65535));
                    resetLink(true);
                    listener.onEvent("PEER_DOWN");
                    listener.onPhase("STARTING","平板已断开，正在恢复广播");
                    laterEpoch(200,() -> advertise(true));
                }
            });
        }
        @Override public void onMtuChanged(BluetoothDevice device,int value) {
            post(() -> {
                if (value<23 || value>517) return;
                mtus.put(device,value);
                if (device.equals(peer)) {
                    mtu=value;
                    listener.onEvent(qiyi && mtu<99 ? "MTU_SMALL" : "MTU_OK");
                    pump();
                } else if (device.equals(prospective))
                    listener.onEvent(qiyi && value<99 ? "MTU_SMALL" : "MTU_OK");
            });
        }
        void respond(BluetoothDevice device,int request,int status,int offset,byte[] data) {
            if (!server.sendResponse(device,request,status,offset,data) && device.equals(peer)) {
                listener.onEvent("RESPONSE_FAIL");
                disconnect("蓝牙应答失败，等待重新连接");
            }
        }
        void read(BluetoothDevice d,int req,int off,byte[] value) {
            if (value==null || !claim(d)) { respond(d,req,GATT_READ_NOT_PERMITTED,0,null); return; }
            if (off<0 || off>value.length) { respond(d,req,GATT_INVALID_OFFSET,0,null); return; }
            respond(d,req,GATT_SUCCESS,off,Arrays.copyOfRange(value,off,Math.min(value.length,off+mtu-1)));
        }
        @Override public void onCharacteristicReadRequest(BluetoothDevice d,int req,int off,BluetoothGattCharacteristic c) {
            post(() -> {
                UUID u=c.getUuid();
                byte[] data=(gan || compact) && u.equals(layout.notify) ?
                        (hold ? null : out.snapshot()) : readValues.get(u);
                if (data!=null && d.equals(peer)) ++group;
                read(d,req,off,data);
            });
        }
        @Override public void onDescriptorReadRequest(BluetoothDevice d,int req,int off,BluetoothGattDescriptor desc) {
            post(() -> {
                UUID c=desc.getCharacteristic().getUuid();
                byte[] value=null;
                if (desc.getUuid().equals(DESC)) value=descriptions.get(c);
                if (desc.getUuid().equals(CCCD)) value=(layout.notify.equals(c)?subscribed:auxSubscribed) ? ENABLE : DISABLE;
                read(d,req,off,value);
            });
        }
        @Override public void onDescriptorWriteRequest(BluetoothDevice d,int req,BluetoothGattDescriptor desc,
                boolean prepare,boolean response,int off,byte[] data) {
            final byte[] value=data==null ? EMPTY : data.clone();
            post(() -> {
                boolean enable=Arrays.equals(value,ENABLE);
                int status=GATT_SUCCESS;
                if (!desc.getUuid().equals(CCCD) || !claim(d)) status=GATT_WRITE_NOT_PERMITTED;
                else if (prepare) status=GATT_REQUEST_NOT_SUPPORTED;
                else if (off!=0) status=GATT_INVALID_OFFSET;
                else if (!enable && !Arrays.equals(value,DISABLE)) status=GATT_INVALID_ATTRIBUTE_LENGTH;
                if (response) respond(d,req,status,0,null);
                if (status!=GATT_SUCCESS || closing) return;
                if (!desc.getCharacteristic().getUuid().equals(layout.notify)) { auxSubscribed=enable; return; }
                if (subscribed==enable) return;
                if (enable) subscribe();
                else {
                    resetLink(false);
                    listener.onEvent("UNSUBSCRIBE");
                    listener.onPhase("CONNECTED","平板已取消订阅");
                }
            });
        }

        @Override public void onCharacteristicWriteRequest(BluetoothDevice d,int req,
                BluetoothGattCharacteristic c,boolean prepare,boolean response,int off,byte[] data) {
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
                if(gan && status==GATT_INVALID_ATTRIBUTE_LENGTH && d.equals(peer))listener.onEvent("GAN_BAD_LENGTH");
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
                if(gan && status==GATT_INVALID_ATTRIBUTE_LENGTH)listener.onEvent("GAN_BAD_LENGTH");
                respond(d,req,status,0,null);
                if (execute && status==GATT_SUCCESS && !closing) receive(bytes);
            });
        }

        void subscribe() {
            subscribed=true;
            sensorAfter=now()+1200;
            listener.onEvent("SUBSCRIBE");
            listener.onEvent(qiyi && mtu<99 ? "MTU_SMALL" : "MTU_OK");
            listener.onPhase("SUBSCRIBED","平板已订阅，MTU "+mtu);
            if (gan) {
                // Wake on a query or a turn. The timer only serves passive clients.
                warming=true;
                if (!beforeSubscribe.isEmpty()) startGan();
                laterEpoch(140,this::startGan);
                laterEpoch(1090,() -> repeatGanState(3));
                return;
            }
            if (hold) return;
            drainEarly();
            if (!closing) laterEpoch(qiyi?800:750,() -> {
                if (subscribed && !out.ready() && !closing && !hold) emit(out.initial(now()));
            });
        }

        // The first valid query must be answered before unsolicited startup
        // traffic. Reuse identical replies instead of sending each one twice.
        void startGan() {
            if (!warming || !subscribed || closing) return;
            warming=false;
            bootstrap=new java.util.ArrayList<>(out.initial(now()));
            initialState=bootstrap.get(1);
            drainEarly();
            List<byte[]> remaining=bootstrap;
            bootstrap=null;
            if(!closing && remaining!=null)emit(remaining);
        }

        void repeatGanState(int tries) {
            if (!streaming() || queried || settled || waitReset) return;
            if (!stateSent || pendingTurns>2 || queue.size()>3 || retryWait) {
                if (tries>0) laterEpoch(200,() -> repeatGanState(tries-1));
                return;
            }
            // A client that missed the initial snapshot cannot consume a
            // continuous burst. Never replay turns. Queue one current state.
            listener.onEvent("GAN_BASELINE");
            ++group;
            emit(out.snapshot());
        }

        void drainEarly() {
            while (!beforeSubscribe.isEmpty() && !closing) process(beforeSubscribe.remove(),true);
        }

        // Only redundant snapshots and unsolicited battery changes can wait.
        // Requests from the peer, a changed state, and reset readbacks remain FIFO.
        boolean moving() {
            return fast && (now()<quietAfter || pendingTurns!=0 || sentTurnAt>=0);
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
            int ticket=++burst;
            laterEpoch(500,() -> {
                if (ticket!=burst || !streaming() || waitReset || !queue.isEmpty()) return;
                if (fast && (settled || deferState)) return;
                settled=true;
                listener.onEvent("GAN_SETTLE");
                emit(out.snapshot());
            });
        }

        void receive(byte[] frame) {
            listener.onEvent("RX");
            if (hold && wcu()) {
                // A client can poll repeatedly before we finish re-reading.
                // Retain just one of each request, never execute a queued reset.
                for (byte[] old : beforeSubscribe) if (Arrays.equals(old,frame)) return;
                if (beforeSubscribe.size()>=16) { listener.onEvent("HOLD_FULL"); return; }
            }
            if (subscribed && warming && !hold) {
                beforeSubscribe.add(frame);
                startGan();
            } else if (subscribed && !hold) process(frame,false);
            else if (beforeSubscribe.size()<16) beforeSubscribe.add(frame);
            else { listener.onEvent("QUEUE_FULL"); disconnect("订阅前指令过多，请重新连接"); }
        }

        void process(byte[] frame,boolean early) {
            ++group; // A command can also be ACK-only, with no reply in the FIFO.
            OutputCodec.Reply reply=out.command(frame,now());
            if (reply.ignored) { listener.onEvent("RX_INVALID"); return; }
            if (wcu()) {
                listener.onEvent("MY32_REQUEST");
                if (reply.stateQuery) listener.onEvent("MY32_STATE_QUERY");
                else if (reply.query) listener.onEvent("MY32_POWER_QUERY");
            }
            if (gan) {
                listener.onEvent("GAN_REQUEST");
                if (reply.stateQuery) {
                    queried=true;
                    listener.onEvent("GAN_STATE_QUERY");
                }
            }
            if (reply.close) {
                listener.onEvent("PEER_REQUEST_CLOSE");
                disconnect("平板请求断开");
                return;
            }
            if(fast && reply.query){
                if(reply.stateQuery || qiyi)deferState=false;
                if(!reply.stateQuery)deferPower=false;
            }
            if(bootstrap!=null) {
                for(byte[] data:reply.data){
                    if(Arrays.equals(data,initialState))initialState=data;
                    bootstrap.removeIf(candidate -> Arrays.equals(data,candidate));
                }
            }
            emit(reply.data);
            if (closing) return;
            if (reply.reset) {
                if (early || !out.ready()) { listener.onEvent("RX_INVALID"); return; }
                if (!waitReset) {
                    waitReset=true;
                    listener.onEvent("RESET_REQUEST");
                    listener.onReset();
                }
            } else if (reply.query && (!wcu() || reply.stateQuery) && now()-lastQuery>=750) {
                lastQuery=now();
                listener.onEvent("QUERY");
                listener.onQuery();
            }
        }

        void emit(List<byte[]> frames) {
            for (byte[] f:frames) emit(f);
        }
        void discardQueue() {
            queue.clear();
            ++group;
            if(pendingTurns>0) {
                pendingTurns=0;
                listener.onTraffic(0,0,-1,-1);
            }
        }
        void emit(byte[] f) { enqueue(f,-1); }
        void enqueue(byte[] f,long queuedAt) {
            if (!subscribed || closing) return;
            if (wcu() && queue.size()==48) listener.onEvent("QUEUE_HIGH");
            if (queue.size()>=(wcu()?128:48)) {
                listener.onEvent("QUEUE_FULL");
                disconnect("平板接收速度不足，重新连接后同步当前状态");
                return;
            }
            queue.add(new Queued(f,group,queuedAt));
            if(queuedAt>=0)listener.onTraffic(++pendingTurns,0,-1,-1);
            pump();
        }

        // Only one outstanding notification. Android's onNotificationSent is
        // the point at which the next characteristic value may be submitted.
        @SuppressWarnings("deprecation")
        void pump() {
            if (!subscribed || closing || peer==null || inFlight!=null || retryWait ||
                    (hold && wcu()) || queue.isEmpty()) return;
            long delay=sendAfter-now();
            if (gan && delay>0) {
                if (!paced) {
                    paced=true;
                    laterEpoch(delay,() -> { paced=false; pump(); });
                }
                return;
            }
            final Queued head=queue.peek();
            int size=head.queuedAt<0 ? 0 : 1;
            byte[] candidate=head.bytes;
            if(size==1 && batchLimit>1 && callbackErrors==0 && pendingTurns>1) {
                // No coalescing delay. Never take anything out of the FIFO until
                // Android accepts this exact window. A retry keeps the same head.
                int n=0;
                for(Queued item:queue) {
                    if(item.queuedAt<0 || item.group!=head.group)break;
                    candidate=item.bytes;
                    if(++n==batchLimit)break;
                }
                size=n;
            }
            final byte[] f=candidate;
            if (mtu<f.length+3) {
                // QiYi has no application-level fragments. Never truncate a 48-
                // or 96-byte packet to the ATT default payload of 20 bytes.
                if (mtuBlocked!=head.bytes) {
                    mtuBlocked=head.bytes;
                    listener.onEvent("MTU_SMALL");
                    laterEpoch(1500,() -> {
                        if (mtuBlocked==head.bytes && mtu<f.length+3)
                            disconnect("平板协商的 MTU 不足，本帧至少需要 "+(f.length+3));
                    });
                }
                return;
            }
            mtuBlocked=null;
            final long submit=now();
            boolean ok;
            if (Build.VERSION.SDK_INT>=33) {
                int result=server.notifyCharacteristicChanged(peer,notifyChar,false,f);
                ok=result==android.bluetooth.BluetoothStatusCodes.SUCCESS;
                if (!ok && wcu()) listener.onEvent("REJECT_STATUS_"+(result&65535));
            } else {
                ok=notifyChar.setValue(f) && server.notifyCharacteristicChanged(peer,notifyChar,false);
            }
            if (!ok && f==sensor) {
                queue.remove();sensor=null;sensorPaused=true;
                listener.onEvent("POSE_PAUSED");
                pump();return;
            }
            if (!ok) {
                if (retrying!=head.bytes) { retrying=head.bytes; retries=0; }
                listener.onEvent("TX_REJECT");
                if (++retries>(wcu()?11:5)) { txFailure(); return; }
                // Enqueuing more turns or a new MTU must not advance this retry.
                // Retry only a frame the platform did not accept.
                retryWait=true;
                int backoff=wcu()?Math.min(240,40 << Math.min(3,retries-1)):40;
                laterEpoch(backoff,() -> {
                    if (retrying!=head.bytes) return;
                    retryWait=false;
                    pump();
                });
                return;
            }
            retrying=null;
            if (gan && f!=sensor) sendAfter=now()+20;
            for(int i=0;i<Math.max(1,size);i++)queue.remove();
            inFlight=f;
            flightEpoch=epoch;
            sentTurnAt=size>0 ? submit : -1;
            if(size>0){
                pendingTurns-=size;
                listener.onTraffic(pendingTurns,size,submit-head.queuedAt,-1);
            }
            if (wcu()) later(2500,() -> {
                if (inFlight==f && !closing) listener.onEvent("TX_SLOW");
            });
            later(wcu()?6000:2500,() -> {
                if (inFlight!=f || closing) return;
                // Clearing inFlight here would risk acknowledging a later move
                // with the missing callback. Close only the destination link.
                if(flightEpoch!=epoch)listener.onEvent("PREVIOUS_TX_TIMEOUT");
                else if(f==sensor)listener.onEvent("POSE_TIMEOUT");
                listener.onEvent("TX_TIMEOUT");
                txFailure();
            });
        }

        void txFailure() {
            listener.onEvent("TX_ERROR");
            disconnect("通知发送失败，请在平板上重新连接");
        }
        @Override public void onNotificationSent(BluetoothDevice d,int status) {
            final long callback=now();
            post(() -> {
                if (!d.equals(peer) || inFlight==null || closing) return;
                boolean firstState=inFlight==initialState;
                boolean orientation=inFlight==sensor;
                if(orientation)sensor=null;
                long submitted=sentTurnAt;
                sentTurnAt=-1;
                boolean turn=submitted>=0;
                inFlight=null;
                if (flightEpoch!=epoch) { pump(); return; }
                if (turn) listener.onTraffic(pendingTurns,0,-1,Math.max(0,callback-submitted));
                if(orientation) {
                    if(status!=GATT_SUCCESS) {
                        sensorPaused=true;
                        listener.onEvent("POSE_PAUSED");
                }
                    else listener.onEvent("POSE_TX");
                    pump();return;
                }
                if (status!=GATT_SUCCESS) {
                    listener.onEvent("TX_CALLBACK_"+(status&65535));
                    if (!wcu() || ++callbackErrors>=3) { txFailure(); return; }
                    // Delivery of the failed frame is uncertain. Never replay a turn.
                    // Correct the state AFTER all already queued turns, in FIFO order.
                    if (streaming()) {
                        listener.onEvent("TX_CORRECTION");
                        emit(out.snapshot());
                    } else pump();
                    return;
                }
                callbackErrors=0;
                if(firstState && !stateSent) {
                    stateSent=true;
                    initialState=null;
                    listener.onEvent("GAN_STATE_TX");
                }
                listener.onEvent("TX");
                if (turn) listener.onEvent("MOVE_TX");
                pump();
            });
        }
    }
}
