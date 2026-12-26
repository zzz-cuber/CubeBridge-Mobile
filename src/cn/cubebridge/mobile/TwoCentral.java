// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;

import java.util.ArrayDeque;

/**
 * One selected 2x2. The BLE link, facelet baseline and one-in-flight GATT write
 * have independent lifetimes. Only the owning Attempt may advance the session.
 */
@SuppressLint("MissingPermission")
@SuppressWarnings("deprecation")
final class TwoCentral {
    private final Context context;
    private final Handler handler;
    private final Physical.Listener sink;
    private final BluetoothDevice device;
    private final String name, brand;
    private final byte[] advertised;
    private final boolean gan, quietChecks;
    private Attempt owner;
    private int failures;
    private boolean stopped;
    private final Runnable retry=this::open;

    TwoCentral(Context context,Handler handler,Physical.Listener sink,BluetoothDevice device,
               String name,String brand,byte[] advertised,boolean wcu){
        this.context=context;
        this.handler=handler;
        this.sink=sink;
        this.device=device;
        this.name=name;
        this.brand=brand;
        this.advertised=advertised;
        gan="gan".equals(brand);
        quietChecks=gan && wcu;
    }
    private static long clock(){return SystemClock.elapsedRealtime();}
    void open(){
        if(stopped || owner!=null)return;
        Attempt attempt=owner=new Attempt();
        sink.onPhase("CONNECT","正在连接选定的二阶魔方");
        attempt.safe(()->{
            attempt.g=device.connectGatt(context,false,attempt,BluetoothDevice.TRANSPORT_LE,
                     BluetoothDevice.PHY_LE_1M_MASK,handler);
            if(attempt.g==null)attempt.lost("OPEN_FAILED");
            else handler.postDelayed(attempt,200);
        });
    }
    void stop(){
        stopped=true;
        handler.removeCallbacks(retry);
        if(owner!=null)owner.dispose();
    }
    private void error(String message){
        stop();
        sink.onPhase("ERROR",message);
    }
    boolean stable(){
        return owner!=null && owner.idle() && !owner.checkNeeded &&
                clock()-owner.lastTurn>=ResetGate.QUIET;
    }
    boolean reset(){
        if(!gan || !stable())return false;
        Attempt a=owner;
        a.safe(()->{
            byte[] command=a.parser.reset();
            if(command==null)return;
            a.resetDeadline=clock()+7000;
            a.nextRead=Long.MAX_VALUE;
            a.send(command,RESET);
        });
        return owner==a && a.resetDeadline>0;
    }
    void query(boolean background){
        Attempt a=owner;
        if(a!=null && a.idle() && clock()-a.lastRead>=450 && (!background || clock()-a.lastTurn>=850))
            a.safe(()->a.read(quietChecks && background));
    }

    private static final int DIAL=0, SERVICES=1, NOTIFY=2, SEED=3, LIVE=4;
    private static final int START=1, CHECK=2, REPAIR=3, HISTORY=4, POWER=5, RESET=6;
    private final class Attempt extends BluetoothGattCallback implements Runnable {
        private BluetoothGatt g;
        private BluetoothGattCharacteristic rx,tx;
        private BluetoothGattDescriptor subscription;
        private TwoInput parser;
        private int stage=DIAL, type, active;
        private long deadline=clock()+14000, sentAt, since, lastPacket, lastRead, nextRead, lastTurn;
        private long nextProbe, nextPower, resetDeadline, leadDeadline, nextHistory;
        private boolean lastRequested, endCheck;
        private int historyTries, historyAnchor=-1, reads;
        private boolean recovering, quiet, checkNeeded, slow;
        private final ArrayDeque<byte[]> startup=new ArrayDeque<>();

        private boolean live(BluetoothGatt link){return owner==this && link==g && link!=null;}
        private boolean idle(){
            return stage==LIVE && !recovering && parser.ready() && !parser.verifying() &&
                    !parser.missing() && !parser.waitingForTurn() && active==0 && startup.isEmpty();
        }
        private void safe(Runnable task){
            if(owner!=this)return;
            try{task.run();}
            catch(SecurityException denied){if(owner==this)error("请允许附近设备和蓝牙连接权限后重试");}
            catch(RuntimeException e){lost("GATT_ERROR");}
        }
        private void dispose(){
            if(owner!=this)return;
            owner=null;
            handler.removeCallbacks(this);
            BluetoothGatt old=g;g=null;
            if(old!=null){
                try{old.disconnect();}catch(RuntimeException ignored){}
                try{old.close();}catch(RuntimeException ignored){}
            }
            if(resetDeadline!=0)sink.onEvent("RESET_FAILED");
        }
        private void lost(String reason){
            if(owner!=this)return;
            if(stage==LIVE){
                long now=clock();
                if(now-since>=30000)failures=0;
                sink.onEvent("SILENT_SEC_"+Math.min(9999,(now-lastPacket)/1000));
            }
            dispose();
            sink.onEvent(reason);
            if(stopped)return;
            if(failures>=4){
                sink.onEvent("RETRY_LIMIT");
                error("二阶实体连续重连仍不稳定。请保存摘要，唤醒魔方后重新搜索。");
                return;
            }
            int delay=1000<<failures++;
            handler.postDelayed(retry,delay);
            sink.onPhase("RECONNECT","二阶实体已断开，"+delay/1000+" 秒后重试（"+failures+"/4）。");
        }

        @Override public void onConnectionStateChange(BluetoothGatt link,int status,int state){
            if(!live(link))return;
            if(status!=BluetoothGatt.GATT_SUCCESS || state==BluetoothProfile.STATE_DISCONNECTED){
                sink.onEvent("GATT_STATUS_"+status);
                lost("LINK_LOST");
            }else if(state==BluetoothProfile.STATE_CONNECTED && stage==DIAL){
                safe(()->{
                    stage=SERVICES;
                    deadline=clock()+9000;
                    if(!g.discoverServices())lost("DISCOVERY_FAILED");
                });
            }
        }
        @Override public void onServicesDiscovered(BluetoothGatt link,int status){
            if(!live(link)||stage!=SERVICES)return;
            if(status!=BluetoothGatt.GATT_SUCCESS)lost("DISCOVERY_FAILED");
            else safe(this::subscribe);
        }
        private boolean writable(BluetoothGattCharacteristic field){
            return field!=null && (field.getProperties()&(BluetoothGattCharacteristic.PROPERTY_WRITE |
                    BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE))!=0;
        }
        private void subscribe(){
            for(InputProfile p:InputProfile.profiles(brand,2)){
                BluetoothGattService service=g.getService(p.service);
                if(service==null)continue;
                rx=service.getCharacteristic(p.notify);
                tx=service.getCharacteristic(p.write);
                if(gan&&!writable(tx))tx=service.getCharacteristic(InputProfile.GAN251_ALT);
                if(rx==null || !writable(tx))continue;
                subscription=rx.getDescriptor(InputProfile.CCCD);
                if(subscription==null)continue;
                type=(tx.getProperties()&BluetoothGattCharacteristic.PROPERTY_WRITE)!=0 ?
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT :
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
                byte[] enable;
                if((rx.getProperties()&BluetoothGattCharacteristic.PROPERTY_NOTIFY)!=0)
                    enable=BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE;
                else if((rx.getProperties()&BluetoothGattCharacteristic.PROPERTY_INDICATE)!=0)
                    enable=BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
                else continue;
                byte[] id=advertised!=null ? advertised : InputProfile.fallback(brand,name,device.getAddress());
                if(id==null){error("无法确认二阶魔方标识，请唤醒后重新搜索");return;}
                parser=new TwoInput(gan,id,true);
                sink.onIdentity(gan?"GAN Gen4":"魔域 MY22",advertised!=null);
                if(owner!=this)return;
                stage=NOTIFY;
                deadline=clock()+7000;
                boolean ok=g.setCharacteristicNotification(rx,true) && (Build.VERSION.SDK_INT>=33 ?
                        g.writeDescriptor(subscription,enable)==0 :
                        subscription.setValue(enable) && g.writeDescriptor(subscription));
                if(!ok)lost("SUBSCRIBE_FAILED");
                return;
            }
            error("未找到这只二阶的蓝牙服务，请核对型号");
        }
        @Override public void onDescriptorWrite(BluetoothGatt link,BluetoothGattDescriptor d,int status){
            if(!live(link)||stage!=NOTIFY||d!=subscription)return;
            if(status!=BluetoothGatt.GATT_SUCCESS){lost("SUBSCRIBE_FAILED");return;}
            stage=SEED;
            deadline=clock()+12000;
            sink.onPhase("SYNC","已订阅，正在读取二阶图案");
            if(owner!=this)return;
            sink.onEvent("INPUT_SUBSCRIBED");
            safe(()->{
                startup.addAll(parser.begin());
                lastRead=clock();
                send(startup.remove(),START);
            });
        }
        private void send(byte[] data,int job){
            if(owner!=this || data==null)return;
            if(active!=0)throw new IllegalStateException("overlapping write");
            active=job;sentAt=clock();slow=false;
            boolean ok;
            if(Build.VERSION.SDK_INT>=33)ok=g.writeCharacteristic(tx,data,type)==0;
            else{tx.setWriteType(type);ok=tx.setValue(data) && g.writeCharacteristic(tx);}
            if(!ok)finished(false);
        }
        private void finished(boolean success){
            int job=active;active=0;
            if(!success){
                sink.onEvent("WRITE_DECLINED");
                if(job==RESET){lost("WRITE_FAILED");return;}
            }else if(job==RESET)nextRead=clock()+200;
            if(!startup.isEmpty())send(startup.remove(),START);
            else if(success && recovering && reads==0)read(false);
        }
        @Override public void onCharacteristicWrite(BluetoothGatt link,BluetoothGattCharacteristic c,int status){
            if(live(link) && c==tx && active!=0)safe(()->finished(status==BluetoothGatt.GATT_SUCCESS));
        }
        @Override public void onCharacteristicChanged(BluetoothGatt link,BluetoothGattCharacteristic c){
            if(live(link)&&c==rx&&stage>=SEED)safe(()->receive(c.getValue()));
        }
        @Override public void onCharacteristicChanged(BluetoothGatt link,BluetoothGattCharacteristic c,byte[] data){
            if(live(link)&&c==rx&&stage>=SEED)safe(()->receive(data));
        }

        private void receive(byte[] data){
            InputCodec.Batch b;
            try{b=parser.feed(data);}
            catch(InputCodec.DeviceDisconnect disconnect){lost("DEVICE_DISCONNECT");return;}
            catch(IllegalArgumentException|IllegalStateException malformed){
                if(parser.verifying())lost("VERIFY_FAILED");
                else repair("TWO_INVALID");
                return;
            }
            if(b.diagnostic!=null)sink.onEvent(b.diagnostic);
            if(b.suspect)checkNeeded=true;
            else if(!b.moves.isEmpty())checkNeeded=false; // contiguous serial proves no missing turn
            if(!b.accepted)return;
            long now=clock();
            lastPacket=now;
            if(b.mismatch){repair("STATE_MISMATCH");return;}
            if(b.hardware!=null)sink.onHardware(b.hardware,-1);
            if(b.resetConfirmed){
                resetDeadline=0;
                sink.onEvent("RESET_OK");
            }
            if(b.state!=null){
                boolean internal=quiet && stage==LIVE && !recovering && !b.resetConfirmed;
                checkNeeded=quiet=endCheck=false;
                if(stage==SEED){
                    stage=LIVE;
                    since=lastTurn=now;
                    nextPower=now+120000;
                    nextProbe=now+5000;
                    sink.onPhase("RUN","二阶实体已同步");
                }else if(recovering){
                    recovering=false;
                    lastTurn=now;
                    nextProbe=now+5000;
                    sink.onEvent("RESYNC_OK");
                }
                if(internal)sink.onEvent("QUIET_MATCH");
                else if(owner==this)sink.onState(b.state,parser.battery());
            }
            if(owner!=this || stage!=LIVE)return;
            if(b.battery>=0)sink.onBattery(b.battery);
            for(InputCodec.Move m:b.moves){
                if(owner!=this)return;
                lastTurn=now;
                endCheck=true;
                sink.onMove(m.face,m.turn,m.timeMs);
            }
            if(b.pose!=null && !recovering && owner==this)sink.onPose(b.pose);
            if(!parser.waitingForTurn())leadDeadline=0;
            else if(leadDeadline==0){leadDeadline=now+200;lastRequested=false;}
            if(!parser.missing())historyAnchor=-1;
            else if(!recovering && active==0 && historyAnchor!=parser.anchor())history(now);
        }

        private void history(long now){
            if(historyAnchor!=parser.anchor()){
                historyAnchor=parser.anchor();
                historyTries=0;
                sink.onEvent("INPUT_HISTORY");
            }
            if(historyTries>=2){repair("HISTORY_TIMEOUT");return;}
            historyTries++;
            nextHistory=now+(historyTries==1?180:260);
            send(parser.historyRequest(),HISTORY);
        }
        private void resolveLead(long now){
            if(!lastRequested){
                lastRequested=true;
                byte[] request=parser.lastTurnRequest();
                if(request!=null){
                    sink.onEvent("GAN251_LAST_QUERY");
                    leadDeadline=now+260;
                    send(request,HISTORY);
                    return;
                }
            }
            // No verified turn was available. This is a requested, validated
            // absolute state newer than the display, with no pending MOVE.
            // Deliver that picture once, without assigning it a move count.
            Cube state=parser.takeLeading();
            leadDeadline=0;
            if(state==null)return;
            lastTurn=now;
            nextProbe=now+15000;
            checkNeeded=quiet=endCheck=false;
            sink.onEvent("STATE_AHEAD");
            sink.onEvent("RESYNC_START");
            if(owner!=this)return;
            sink.onEvent("RESYNC_OK");
            sink.onState(state,parser.battery());
        }
        private void repair(String reason){
            if(stage!=LIVE || owner!=this)return;
            if(!recovering){
                recovering=true;
                reads=0;
                sink.onEvent(reason);
                sink.onEvent("RESYNC_START");
            }
            leadDeadline=0;historyAnchor=-1;
            parser.reanchor();
            startup.clear();
            if(active==0 && reads==0)read(false);
        }
        private void read(boolean internal){
            long now=clock();
            lastRead=now;
            quiet=internal;
            if(recovering){
                reads++;
                // No permission to tear down a healthy bearer when snapshots
                // are missing. Keep a slow, read-only recovery path open.
                nextRead=now+(reads==1?300:reads==2?600:reads==3?1600:5000);
                if(reads==3)sink.onEvent("RESYNC_WAIT");
            }
            send(parser.stateRequest(),recovering?REPAIR:CHECK);
        }
        private void tick(){
            long now=clock();
            if(stage!=LIVE && now>=deadline){lost(stage==SEED?"SYNC_TIMEOUT":"CONNECT_TIMEOUT");return;}
            if(resetDeadline!=0 && now>=resetDeadline){lost("VERIFY_TIMEOUT");return;}
            if(active!=0){
                if(now-sentAt>=3500 && !slow){slow=true;sink.onEvent("WRITE_SLOW");}
                if(leadDeadline!=0 && now>=leadDeadline+350 && !parser.missing()){
                    // The ED/A3 picture has already arrived. Do not wait for
                    // a lost write callback, or issue a second ATT operation.
                    lastRequested=true;
                    resolveLead(now);
                    return;
                }
                // A live orientation stream can conceal an abandoned ATT write.
                // Preserve an otherwise valid turn stream. Once a missing turn
                // requires a read, do not leave both devices frozen indefinitely.
                if(now-sentAt>=12000 && (parser.missing() || parser.waitingForTurn() ||
                        recovering || (active==START && now-lastPacket>=12000)))lost("WRITE_TIMEOUT");
                return;
            }
            if(stage==SEED){if(now-lastRead>=2000)read(false);return;}
            if(stage!=LIVE)return;
            if(parser.verifying()){
                if(now>=nextRead){nextRead=now+700;read(false);}
            }else if(recovering){
                if(reads==0 || now>=nextRead)read(false);
            }else if(parser.missing()){
                if(historyAnchor!=parser.anchor() || now>=nextHistory)history(now);
            }else if(leadDeadline!=0){
                if(now>=leadDeadline)resolveLead(now);
            }else if(checkNeeded && now-lastTurn>=1000 && now-lastRead>=5000){
                sink.onEvent("TWO_CHECK");read(true);
            }else if(now>=nextPower && now-lastTurn>=1500){
                nextPower=now+120000;
                send(parser.batteryRequest(),POWER);
            }else if(endCheck && now-lastTurn>=1200 && now-lastRead>=1200){
                // One local read at the end of a burst, never per turn. A
                // matching picture must not reset the destination's timeline.
                endCheck=false;
                nextProbe=now+15000;
                sink.onEvent("TAIL_CHECK");
                read(true);
            }else if(gan && now>=nextProbe && now-lastRead>=5000 &&
                     now-lastTurn>=5000 && (now-lastPacket>=5000 || now-lastRead>=15000)){
                // Continuous pose traffic does not prove the last move arrived.
                nextProbe=now+15000;
                sink.onEvent("IDLE_READ");
                read(quietChecks);
            }
        }
        @Override public void run(){
            safe(this::tick);
            if(owner==this)handler.postDelayed(this,stage==LIVE &&
                    (parser.missing() || leadDeadline!=0 || (recovering && reads<3)) ? 50 : 200);
        }
    }
}
