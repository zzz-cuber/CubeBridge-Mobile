// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import static android.bluetooth.BluetoothGatt.*;
import static android.bluetooth.BluetoothGattCharacteristic.*;

/** 2x2 only. The cube timeline lives longer than any individual tablet subscription. */
final class TwoPeripheral implements OutputPort {
    private final Context context;
    private final OutputPort.Listener listener;
    private final Handler dispatch;
    private final boolean legacy;
    private final long seed;
    private Link current;
    private boolean enabled=true;
    private static final int REPLY=0,BASE=1,TURN=2,POSE=3,IDLE=4;
    // MY22 A5 carries six newest-first intervals and actions. Leave one
    // historical slot unused by this submission. GAN 251 sends one move.
    private static final int MY22_BATCH=5;
    private static long now(){return SystemClock.elapsedRealtime();}
    private static UUID id16(int n){return UUID.fromString(String.format(Locale.US,
        "0000%04x-0000-1000-8000-00805f9b34fb",n));}

    TwoPeripheral(Context c,OutputPort.Listener listener,boolean legacy){
        this(c,listener,legacy,new Handler(Looper.getMainLooper()));
    }
    TwoPeripheral(Context c,OutputPort.Listener listener,boolean legacy,Handler handler){
        this.dispatch=handler;
        context=c.getApplicationContext();this.listener=listener;this.legacy=legacy;
        SharedPreferences prefs=context.getSharedPreferences("peripheral",Context.MODE_PRIVATE);
        if(prefs.contains("local"))seed=prefs.getLong("local",0);
        else{seed=new SecureRandom().nextLong();prefs.edit().putLong("local",seed).apply();}
    }
    private byte[] identity(String app,String profile){
        if("gan".equals(app)){
            byte[] id=new byte[6];
            for(int i=0;i<6;i++)id[i]=(byte)(seed>>>(i*8));
            id[0]|=(byte)0xc0;id[3]^=0x22;
            return id;
        }
        if(!"moyu".equals(app))throw new IllegalArgumentException("2x2 profile");
        return new byte[]{(byte)0xcf,0x30,0x16,1,(byte)((seed>>>56)^0x22),
                (byte)((seed>>>48)^("A".equals(profile)?3:11))};
    }
    public String suggestedName(String app,String profile){
        byte[] id=identity(app,profile);
        return ("gan".equals(app)?Pocket.GAN_NAME:Pocket.MY_NAME)+
                String.format(Locale.US,"_%02X%02X",id[4]&255,id[5]&255);
    }
    public void start(String app,String profile,Cube cube,int level){
        stop();
        listener.onPhase("STARTING","正在准备二阶蓝牙服务");
        try{
            current=new Link(app,profile,cube,level);
            current.open();
        }catch(RuntimeException ex){fail("二阶服务启动失败，请检查蓝牙及附近设备权限。");}
    }
    public void stop(){
        Link old=current;current=null;
        if(old!=null)old.dispose();
    }
    private void fail(String message){
        listener.onEvent("SERVER_ERROR");stop();listener.onPhase("ERROR",message);
    }
    public void battery(int level){if(current!=null)current.wire.battery(level);}
    public void my22Compatibility(boolean on){
        enabled=on;
        if(current!=null){
            current.poseErrors=0;
            if(!on)current.clearAttitude();
        }
    }
    public void pauseForState(){
        if(current==null)return;
        current.paused=true;
        current.clearAttitude();
    }
    public void confirmReset(){if(current!=null)current.forceState=true;}
    public void cancelReset(){if(current!=null)current.resetAsked=current.forceState=false;}
    public void state(Cube value,int level){if(current!=null)current.update(value,level);}
    public void move(int face,int turn,long ms){if(current!=null)current.turn(face,turn,ms);}
    public void pose(Attitude value){if(current!=null)current.sample(value);}

    private static final class Frame {
        final byte[] bytes;
        final int kind,subscription,baseline;
        final long queuedAt;
        Frame(byte[] data,int type,int sub,int base){
            bytes=data;kind=type;subscription=sub;baseline=base;queuedAt=now();
        }
    }

    private final class Link extends BluetoothGattServerCallback {
        final TwoWire wire;
        final String alias;
        final byte[] id;
        final InputProfile layout;
        final ArrayDeque<BluetoothGattService> registrations=new ArrayDeque<>();
        final Map<UUID,byte[]> info=new HashMap<>();
        final Map<BluetoothDevice,Integer> sizes=new HashMap<>();
        final ArrayDeque<byte[]> early=new ArrayDeque<>();
        final ArrayDeque<Frame> replies=new ArrayDeque<>(),moves=new ArrayDeque<>();
        BluetoothAdapter adapter;
        BluetoothGattServer server;
        BluetoothLeAdvertiser radio;
        AdvertiseCallback advertiser;
        BluetoothGattCharacteristic output;
        BluetoothDevice peer;
        boolean started;
        int epoch,sub,base,rejections,mtu,attempts,poseErrors;
        boolean subscribed,settled,requested,paused,off,closing,retry,forceState,resetAsked;
        Frame sending,refresh;
        int beforeRefresh;
        boolean refreshAgain,single;
        Attitude latest,pending;
        long lastTraffic,lastTurn=-1,lastDelay,quietUntil,nextTurn;

        Link(String app,String profile,Cube cube,int level){
            id=identity(app,profile);
            wire=new TwoWire(app,id,cube,level);
            layout=InputProfile.profiles(app,2)[0];
            alias=suggestedName(app,profile);
        }
        void event(String e){listener.onEvent(e);}
        void traffic(){listener.onTraffic(moves.size(),0,-1,-1);}
        void clearTurns(){
            refresh=null;beforeRefresh=0;refreshAgain=single=false;
            if(!moves.isEmpty()){moves.clear();traffic();}
        }
        void later(long delay,Runnable task){
            dispatch.postDelayed(()->{
                if(current!=this)return;
                try{task.run();}catch(RuntimeException ex){fail("二阶蓝牙服务异常，请重新开启广播。");}
            },delay);
        }
        void open(){
            BluetoothManager manager=context.getSystemService(BluetoothManager.class);
            adapter=manager.getAdapter();
            radio=adapter.getBluetoothLeAdvertiser();
            if(radio==null){fail("此手机当前无法开启蓝牙广播。");return;}
            server=manager.openGattServer(context,this);
            if(server==null){fail("二阶蓝牙外设服务不可用。");return;}
            BluetoothGattService service=new BluetoothGattService(layout.service,BluetoothGattService.SERVICE_TYPE_PRIMARY);
            output=new BluetoothGattCharacteristic(layout.notify,PROPERTY_NOTIFY|(wire.gan?PROPERTY_READ:0),PERMISSION_READ);
            output.addDescriptor(new BluetoothGattDescriptor(InputProfile.CCCD,PERMISSION_READ|PERMISSION_WRITE));
            service.addCharacteristic(output);
            service.addCharacteristic(new BluetoothGattCharacteristic(layout.write,PROPERTY_WRITE|PROPERTY_WRITE_NO_RESPONSE,PERMISSION_WRITE));
            registrations.add(service);
            if(wire.gan){
                BluetoothGattService device=new BluetoothGattService(id16(0x180a),BluetoothGattService.SERVICE_TYPE_PRIMARY);
                addInfo(device,0x2a24,Pocket.GAN_NAME);addInfo(device,0x2a26,"1.0");
                addInfo(device,0x2a27,"1.1");addInfo(device,0x2a29,"GANCUBE");
                registrations.add(device);
            }
            register();
        }
        void addInfo(BluetoothGattService svc,int n,String text){
            info.put(id16(n),text.getBytes(StandardCharsets.US_ASCII));
            svc.addCharacteristic(new BluetoothGattCharacteristic(id16(n),PROPERTY_READ,PERMISSION_READ));
        }
        void register(){
            BluetoothGattService next=registrations.peek();
            if(next==null){advertise(true);return;}
            if(!server.addService(next)){fail("二阶蓝牙服务注册失败。");return;}
            later(5000,()->{if(registrations.peek()==next)fail("二阶蓝牙服务注册超时。");});
        }
        @Override public void onServiceAdded(int status,BluetoothGattService service){
            later(0,()->{
                if(registrations.isEmpty() || !registrations.peek().getUuid().equals(service.getUuid()))return;
                if(status!=GATT_SUCCESS){fail("二阶蓝牙服务注册失败。");return;}
                registrations.remove();register();
            });
        }
        void stopRadio(){
            AdvertiseCallback cb=advertiser;advertiser=null;
            if(cb!=null)try{radio.stopAdvertising(cb);}catch(RuntimeException ignored){}
        }
        void dispose(){
            clearTurns();
            stopRadio();
            if(server==null)return;
            if(peer!=null)try{server.cancelConnection(peer);}catch(RuntimeException ignored){}
            try{server.clearServices();}catch(RuntimeException ignored){}
            try{server.close();}catch(RuntimeException ignored){}
        }
        void advertise(boolean allowName){
            if(advertiser!=null || peer!=null || !registrations.isEmpty())return;
            boolean named=allowName && alias.equals(adapter.getName());
            AdvertiseSettings settings=new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                .setTimeout(0).setConnectable(true).build();
            byte[] data=new byte[9];
            for(int i=0;i<6;i++)data[8-i]=id[i];
            AdvertiseData.Builder primary=new AdvertiseData.Builder(),response=new AdvertiseData.Builder();
            if(wire.gan){
                primary.addManufacturerData(0x101,data).setIncludeDeviceName(named);
                response.addServiceUuid(new ParcelUuid(layout.service));
            }else{
                data[2]=(byte)(legacy?0x30:0x20);
                primary.addServiceUuid(new ParcelUuid(layout.service));
                response.addManufacturerData(0,data).setIncludeDeviceName(named);
            }
            AdvertiseCallback cb=new AdvertiseCallback(){
                public void onStartSuccess(AdvertiseSettings settings){
                    dispatch.post(()->{
                        if(current!=Link.this || advertiser!=this){
                            try{radio.stopAdvertising(this);}catch(RuntimeException ignored){}
                            return;
                        }
                        started=true;attempts=0;event(named?"ADV_OK":"ADV_NO_NAME");
                        if(!wire.gan)event(legacy?"MY22_AD_30":"MY22_AD_20");
                        listener.onPhase("ADVERTISING",named?"二阶广播已带建议名，请刷新设备列表。":
                                "二阶广播已开启，请先在另一台设备刷新列表。搜不到时再试建议名。");
                    });
                }
                public void onStartFailure(int code){
                    later(0,()->{
                        if(advertiser!=this)return;
                        advertiser=null;event("ADV_STATUS_"+code);
                        if(code==1 && named){advertise(false);return;}
                        if(++attempts>3){fail("二阶广播失败，可重新开启广播。");return;}
                        event("ADV_RETRY");later(500L*attempts,()->advertise(allowName));
                    });
                }
            };
            started=false;advertiser=cb;
            radio.startAdvertising(settings,primary.build(),response.build(),cb);
            later(6000,()->{
                if(advertiser==cb && !started)fail("二阶广播启动超时。");
            });
        }

        // Android can report unrelated GATT connections, including the donor.
        // Claim a tablet only when it accesses our own service.
        boolean claim(BluetoothDevice device){
            if(closing)return false;
            if(peer!=null)return peer.equals(device);
            peer=device;stopRadio();
            mtu=sizes.getOrDefault(device,0);event("PEER_UP");
            listener.onPhase("CONNECTED","二阶设备已访问，等待订阅");
            int ticket=++epoch;
            later(12000,()->{
                if(epoch==ticket && !subscribed)closePeer("SUBSCRIBE_TIMEOUT");
            });
            return true;
        }
        void closePeer(String reason){
            if(peer==null || closing)return;
            closing=true;clearTurns();event(reason);event("LOCAL_CLOSE");
            int ticket=epoch;
            try{server.cancelConnection(peer);}catch(RuntimeException ignored){}
            later(3000,()->{
                if(epoch==ticket && closing){event("CLOSE_TIMEOUT");fail("二阶连接未能释放，请重开广播。");}
            });
        }
        void clearAttitude(){pending=latest=null;}
        void clearSubscription(){
            subscribed=requested=settled=off=resetAsked=forceState=retry=false;
            waitingState=false;sub++;base++;rejections=poseErrors=0;clearAttitude();replies.clear();clearTurns();early.clear();
            lastTurn=-1;lastDelay=quietUntil=nextTurn=0;
            wire.forget();
        }
        @Override public void onConnectionStateChange(BluetoothDevice d,int status,int state){
            later(0,()->{
                if(state!=BluetoothProfile.STATE_DISCONNECTED)return;
                sizes.remove(d);
                if(!d.equals(peer))return;
                event("PEER_STATUS_"+(status&65535));event("PEER_DOWN");
                clearSubscription();peer=null;closing=false;mtu=0;
                int ticket=++epoch;
                listener.onPhase("STARTING","二阶平板已断开，正在恢复广播");
                // A callback carries no sequence number. If a submitted notification
                // has not completed, retire the server before accepting another client.
                if(sending!=null){
                    sending=null;closing=true;
                    later(500,()->{
                        if(epoch!=ticket || peer!=null)return;
                        Link replacement=new Link(wire,alias,id,layout,paused);
                        current=replacement;dispose();event("ADV_RESTART");
                        try{replacement.open();}catch(RuntimeException ex){fail("无法恢复二阶广播，请重新开启。");}
                    });
                }else later(500,()->{
                    if(epoch==ticket && peer==null){event("ADV_RESTART");advertise(true);}
                });
            });
        }
        Link(TwoWire wire,String alias,byte[] id,InputProfile layout,boolean paused){
            this.wire=wire;this.alias=alias;this.id=id;this.layout=layout;this.paused=paused;
        }
        void sizeEvent(){if(!wire.gan)event("MY22_MTU_"+mtu);}
        @Override public void onMtuChanged(BluetoothDevice d,int size){
            later(0,()->{
                if(size<23 || size>517)return;
                sizes.put(d,size);
                if(d.equals(peer)){mtu=size;if(subscribed)sizeEvent();}
            });
        }
        void respond(BluetoothDevice d,int req,int code,int offset,byte[] data){
            if(!server.sendResponse(d,req,code,offset,data) && d.equals(peer))closePeer("RESPONSE_FAIL");
        }
        void read(BluetoothDevice d,int req,int off,byte[] data){
            if(data==null || !claim(d)){respond(d,req,GATT_READ_NOT_PERMITTED,0,null);return;}
            if(off<0 || off>data.length){respond(d,req,GATT_INVALID_OFFSET,0,null);return;}
            respond(d,req,GATT_SUCCESS,off,Arrays.copyOfRange(data,off,data.length));
        }
        @Override public void onCharacteristicReadRequest(BluetoothDevice d,int req,int off,BluetoothGattCharacteristic c){
            later(0,()->read(d,req,off,wire.gan && layout.notify.equals(c.getUuid())?wire.snapshot():info.get(c.getUuid())));
        }
        boolean valid(BluetoothGattDescriptor desc){
            return InputProfile.CCCD.equals(desc.getUuid()) && layout.notify.equals(desc.getCharacteristic().getUuid());
        }
        @Override public void onDescriptorReadRequest(BluetoothDevice d,int req,int off,BluetoothGattDescriptor desc){
            later(0,()->read(d,req,off,valid(desc)?new byte[]{(byte)(subscribed?1:0),0}:null));
        }
        @Override public void onExecuteWrite(BluetoothDevice d,int req,boolean execute){
            later(0,()->respond(d,req,GATT_REQUEST_NOT_SUPPORTED,0,null));
        }
        @Override public void onDescriptorWriteRequest(BluetoothDevice d,int req,BluetoothGattDescriptor desc,
                boolean prepare,boolean response,int off,byte[] data){
            byte[] bytes=data==null?new byte[0]:data.clone();
            later(0,()->{
                int result=prepare?GATT_REQUEST_NOT_SUPPORTED:off!=0?GATT_INVALID_OFFSET:
                    bytes.length!=2?GATT_INVALID_ATTRIBUTE_LENGTH:
                    !valid(desc) || bytes[1]!=0 || (bytes[0]&255)>1 || !claim(d)?GATT_WRITE_NOT_PERMITTED:GATT_SUCCESS;
                if(response)respond(d,req,result,0,null);
                if(result!=GATT_SUCCESS || closing || (bytes[0]==1)==subscribed)return;
                if(bytes[0]==1)subscribe();
                else{
                    clearSubscription();event("UNSUBSCRIBE");
                    listener.onPhase("CONNECTED","对方已暂停订阅");
                    int ticket=sub;
                    later(2000,()->{if(ticket==sub && !subscribed)closePeer("SUBSCRIBE_TIMEOUT");});
                }
            });
        }
        @Override public void onCharacteristicWriteRequest(BluetoothDevice d,int req,BluetoothGattCharacteristic c,
                boolean prepare,boolean response,int off,byte[] value){
            byte[] bytes=value==null?new byte[0]:value.clone();
            later(0,()->{
                int status=prepare?GATT_REQUEST_NOT_SUPPORTED:off!=0?GATT_INVALID_OFFSET:
                    bytes.length!=20?GATT_INVALID_ATTRIBUTE_LENGTH:
                    !layout.write.equals(c.getUuid()) || !claim(d)?GATT_WRITE_NOT_PERMITTED:GATT_SUCCESS;
                if(response)respond(d,req,status,0,null);
                if(status!=GATT_SUCCESS || closing)return;
                if(subscribed)process(bytes);
                else if(wire.gan && (wire.request(bytes)[0]&255)==0xd2)event("RX_INVALID");
                else if(early.size()<12)early.add(bytes);
                else closePeer("QUEUE_FULL");
            });
        }
        void subscribe(){
            subscribed=true;sub++;lastTraffic=now();event("SUBSCRIBE");sizeEvent();
            listener.onPhase("SUBSCRIBED","二阶已订阅，等待图案同步");
            if(wire.gan){
                reply(wire.info());baseline();reply(wire.power());
            }else idleTimer(sub);
            while(!early.isEmpty() && !closing)process(early.remove());
        }
        void process(byte[] bytes){
            byte[] raw=wire.request(bytes);
            int op=raw[0]&255;
            event("RX");
            if(wire.gan){
                int len=raw[1]&255;
                if(op==0xdf && len==3){
                    reply(wire.info());reply(wire.record(0xfd,0,2));
                    reply(wire.record(0xfe,0,16));reply(wire.record(0xfa,0,0xea,7,12,24));
                }else if(op==0xdd && len==4 && raw[2]==0 && raw[3]==(byte)0xef)reply(wire.power());
                else if((op==0xdd && len==4 && raw[2]==0 && raw[3]==(byte)0xed) || (op==0xd1 && len==4))baseline();
                else if(settled && !paused && TwoWire.validReset(raw) && !resetAsked){resetAsked=true;listener.onReset();}
                else{event("RX_INVALID");return;}
                event("GAN_REQUEST");return;
            }
            switch(op){
            case 0xa1:event("MY22_INFO_QUERY");reply(wire.info());break;
            case 0xa3:event("MY22_STATE_QUERY");readMy22();break;
            case 0xa4:event("MY22_POWER_QUERY");reply(wire.power());break;
            case 0xac:
                if(raw[1]!=0 || (raw[2]!=0 && raw[2]!=1)){event("RX_INVALID");return;}
                off=raw[2]==0;clearAttitude();
                event(off?"MY22_AC_OFF":"MY22_AC_ON");
                reply(wire.switchReply(!off));break;
            case 0xa2:case 0xaa:
                // Only the ATT write is acknowledged. No implicit write to the real cube.
                event("MY22_ACK_ONLY");break;
            default:event("RX_INVALID");return;
            }
            event("MY22_REQUEST");
        }

        void update(Cube value,int level){
            boolean changed=wire.reconcile(value,level);
            paused=false;
            if(subscribed && requested && (changed || forceState || waitingState)){
                if(wire.gan && forceState && resetAsked)reply(wire.record(0xd2,1));
                baseline();
            }
            forceState=resetAsked=false;
            pump();
        }
        boolean waitingState;
        // An ordinary polling read is a snapshot at a position in the move
        // stream. It must neither supersede earlier turns nor restart the
        // initial 250 ms gate. Bound repeated reads to one queued snapshot
        // plus a request for a fresher one if the cube subsequently moved.
        void readMy22(){
            if(!requested){baseline();return;}
            if(waitingState)return;
            if(refresh!=null){
                if(moves.size()>beforeRefresh)refreshAgain=true;
                return;
            }
            markRefresh();
            pump();
        }
        void markRefresh(){
            refresh=new Frame(wire.snapshot(),REPLY,sub,base);
            beforeRefresh=moves.size();
        }
        void baseline(){
            base++;requested=true;settled=false;
            if(!wire.gan)event("MY22_BASE_PENDING");
            pending=null;clearTurns();
            replies.removeIf(f->f.kind==BASE);
            waitingState=paused;
            if(!paused)queue(replies,wire.snapshot(),BASE);
        }
        void turn(int face,int turn,long ms){
            // During donor recovery only the validated readback and its
            // subsequent replay can restart this timeline.
            if(paused)return;
            long t=now();
            long interval=lastTurn<0?Long.MAX_VALUE:t-lastTurn;
            nextTurn=interval<=140?t+interval:0;
            long cost=sending==null?lastDelay:Math.max(lastDelay,t-sentAt);
            if(nextTurn!=0 && (!moves.isEmpty() || 2*cost>interval)){
                // Budget one notification for the turn, then a pose only if
                // both can fit the observed cadence. A pause releases the gate.
                quietUntil=t+180;pending=null;
            }
            lastTurn=t;
            for(byte[] bytes:wire.move(face,turn,ms)){
                if(subscribed && requested && !closing)queue(moves,bytes,TURN);
            }
        }
        void reply(byte[] data){queue(replies,data,REPLY);}
        void queue(ArrayDeque<Frame> queue,byte[] data,int type){
            if(closing || !subscribed)return;
            if(replies.size()+moves.size()>=192){closePeer("QUEUE_FULL");return;}
            if(moves.size()==48 && type==TURN)event("QUEUE_HIGH");
            queue.add(new Frame(data,type,sub,base));
            if(type==TURN)traffic();
            pump();
        }
        void skipSample(){
            event("MY22_SAMPLE_SKIP");
            if(++poseErrors>=4){clearAttitude();event("MY22_FEED_PAUSED");}
        }
        boolean reports(){
            return poseErrors<4 && !wire.gan && subscribed && settled && !closing && !off && enabled && !paused
                    && !listener.fastMode() && listener.allowPocketStatus();
        }
        void sample(Attitude a){
            if(a==null || !reports())return;
            latest=a;
            if(now()<quietUntil)return;
            if(pending!=null)event("MY22_MERGED");
            pending=a;
            pump();
        }
        void idleTimer(int ticket){
            later(250,()->{
                if(ticket!=sub || !subscribed || closing)return;
                if(mtu>=23 && mtu<=64 && reports() && now()-lastTraffic>=500 &&
                        sending==null && !retry && replies.isEmpty() && moves.isEmpty() && pending==null){
                    submit(new Frame(wire.attitude(latest),IDLE,sub,base));
                }
                idleTimer(ticket);
            });
        }
        void pump(){
            if(current!=this || sending!=null || !subscribed || closing || retry)return;
            if(!replies.isEmpty()){submit(replies.remove());return;}
            if(!settled || paused)return;
            if(refresh!=null && beforeRefresh==0){submit(refresh);return;}
            if(!moves.isEmpty()){
                Frame newest=moves.peek();
                int count=1;
                if(!wire.gan && !single && listener.fastMode() && moves.size()>1){
                    int limit=refresh==null?MY22_BATCH:Math.min(MY22_BATCH,beforeRefresh);
                    // TwoWire already captured the exact action history and
                    // times in each queued packet. Only take a continuous
                    // prefix of this subscription and baseline. Never wait
                    // for additional turns or combine across a snapshot.
                    Iterator<Frame> it=moves.iterator();
                    it.next();
                    while(count<limit && it.hasNext()){
                        Frame next=it.next();
                        if(next.subscription!=sub || next.baseline!=base)break;
                        newest=next;count++;
                    }
                }
                submit(newest,count);return;
            }
            Attitude next=pending;pending=null;
            if(next!=null && reports()){
                long t=now();
                if(t>=quietUntil && (t>=nextTurn || t+lastDelay<=nextTurn))
                    submit(new Frame(wire.attitude(next),POSE,sub,base));
            }
        }
        void submit(Frame f){submit(f,0);}
        @SuppressWarnings("deprecation")
        void submit(Frame f,int batch){
            boolean accepted;
            try{
                accepted=Build.VERSION.SDK_INT>=33 ?
                    server.notifyCharacteristicChanged(peer,output,false,f.bytes)==0 :
                    output.setValue(f.bytes) && server.notifyCharacteristicChanged(peer,output,false);
            }catch(RuntimeException ex){closePeer("TX_ERROR");return;}
            if(!accepted){
                event("TX_REJECT");
                if(f.kind==POSE || f.kind==IDLE){skipSample();return;}
                if(++rejections>=4){closePeer("TX_ERROR");return;}
                // Android did not accept the packet. No turns have been
                // removed. Retry the oldest one alone before batching again.
                if(batch>1)single=true;
                if(batch==0 && f!=refresh)replies.addFirst(f);
                retry=true;
                later(150L*rejections,()->{if(sub==f.subscription){retry=false;pump();}});
                return;
            }
            rejections=0;sending=f;sentAt=now();
            if(batch>0){
                long wait=sentAt-moves.peek().queuedAt;
                for(int i=0;i<batch;i++)moves.remove();
                if(refresh!=null)beforeRefresh-=batch;
                single=false;
                listener.onTraffic(moves.size(),batch,wait,-1);
            }else if(f==refresh){
                refresh=null;
                if(refreshAgain){refreshAgain=false;markRefresh();}
            }
            later(6000,()->{
                if(sending==f)closePeer(f.subscription!=sub?"PREVIOUS_TX_TIMEOUT":f.kind>=POSE?"MY22_FEED_TIMEOUT":"TX_TIMEOUT");
            });
        }
        long sentAt;
        @Override public void onNotificationSent(BluetoothDevice device,int status){
            later(0,()->{
                if(!device.equals(peer) || sending==null || closing)return;
                Frame f=sending;sending=null;
                if(f.subscription!=sub){pump();return;}
                lastDelay=now()-sentAt;
                if(f.kind==TURN)listener.onTraffic(moves.size(),0,-1,lastDelay);
                if(lastDelay>=750)event("TX_SLOW");
                if(status!=GATT_SUCCESS){
                    event("TX_CALLBACK_"+(status&65535));
                    // Never repeat a turn with uncertain delivery. Reconcile the absolute picture.
                    if(f.kind==TURN && f.baseline==base){event("TX_CORRECTION");baseline();}
                    else if(f.kind==BASE && f.baseline==base)closePeer("TX_ERROR");
                    else if(f.kind>=POSE)skipSample();
                    pump();return;
                }
                if(f.kind>=POSE)poseErrors=0;
                if(f.kind>=POSE || f.kind==TURN)lastTraffic=now();
                if(f.kind==TURN)event("MOVE_TX");
                event(f.kind==POSE?"MY22_POSE_TX":f.kind==IDLE?"MY22_IDLE_TX":"TX");
                if(f.kind==BASE && f.baseline==base){
                    if(wire.gan)settled=true;
                    else later(250,()->{
                        if(f.subscription!=sub || f.baseline!=base || !subscribed || closing)return;
                        settled=true;event("MY22_BASE_READY");pump();
                    });
                }
                pump();
            });
        }
    }
}
