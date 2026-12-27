// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.le.*;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import java.util.*;

/**
 * Optional foreground exchange between two enrolled Android devices. Separate
 * non-connectable packets, never another GATT service. Losing the auxiliary
 * advertiser must not stop, restart or rename the actual output. Main looper.
 */
@SuppressLint("MissingPermission")
final class BuddyRadio {
    interface Host {
        boolean current();
        void progress(String text);
        boolean apply(byte[] observation);
    }
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final BluetoothAdapter adapter;
    private final Host host;
    private final BuddyProof proof;
    private final boolean helper;
    private final String name;
    private final byte[] id;
    private BluetoothLeScanner scanner;
    private BluetoothLeAdvertiser advertiser;
    private BuddyObserver observer;
    private BuddyObserver.Answer answer;
    private BroadcastReview review;
    private byte[] nonce,reply;
    private long start,firstReply,latestReply,sentAt;
    private boolean closed,sending,scanning,reviewed,conflict;
    private final Runnable timeout=this::expired;
    BuddyRadio(BluetoothAdapter adapter,Host host,String code,String selected,byte[] identifier){
        this.host=host;this.adapter=adapter;this.proof=new BuddyProof(code);
        helper=identifier==null;name=selected;id=helper?null:identifier.clone();
    }
    private static long now(){return SystemClock.elapsedRealtimeNanos();}
    void start(){
        if(!current())return;
        try{
            scanner=adapter.getBluetoothLeScanner();
            advertiser=adapter.getBluetoothLeAdvertiser();
            if(scanner==null || advertiser==null){failed();return;}
            start=now();
            if(helper)observer=new BuddyObserver(proof,start);
            scanning=true;
            scanner.startScan(null,new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scan);
            if(closed)return;
            handler.postDelayed(timeout,helper?45000:30000);
            handler.postDelayed(this::tick,220);
            if(helper)host.progress("正在等常用中转手机。请保持此页打开，最多等待 45 秒。");
            else{
                nonce=BuddyProof.challenge();
                host.progress("常用协助已开启 30 秒。可直接连接，也可打开协助设备自动核对。");
                send(proof.sign(name,id,nonce,null),nonce,30000);
            }
        }catch(RuntimeException unavailable){failed();}
    }
    private boolean current(){
        if(closed)return false;
        if(!host.current()){close();return false;}
        return true;
    }
    private void send(UUID tag,byte[] bytes,int duration){
        AdvertiseData data=new AdvertiseData.Builder().addServiceData(new ParcelUuid(tag),bytes).build();
        AdvertiseSettings settings=new AdvertiseSettings.Builder().setConnectable(false)
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTimeout(duration).build();
        sending=true;
        advertiser.startAdvertising(settings,data,sender);
    }
    private final AdvertiseCallback sender=new AdvertiseCallback(){
        @Override public void onStartSuccess(AdvertiseSettings settings){
            handler.post(()->{if(!current() || !sending)stopSend();});
        }
        @Override public void onStartFailure(int error){
            handler.post(()->{if(current() && sending)failed();});
        }
    };
    private final ScanCallback scan=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult result){handler.post(()->receive(result));}
        @Override public void onBatchScanResults(List<ScanResult> results){
            handler.post(()->{if(results!=null)for(ScanResult result:results)receive(result);});
        }
        @Override public void onScanFailed(int error){handler.post(()->{if(current())failed();});}
    };
    private void receive(ScanResult result){
        if(closed || !scanning || result==null)return;
        try{
            long t=result.getTimestampNanos(),clock=now();
            if(!BroadcastMatch.fresh(start,t,clock))return;
            ScanRecord rec=result.getScanRecord();
            if(rec==null)return;
            if(!result.isConnectable()){
                Map<ParcelUuid,byte[]> fields=rec.getServiceData();
                if(fields==null || (helper && answer!=null))return;
                for(Map.Entry<ParcelUuid,byte[]> item:fields.entrySet()){
                    if(item.getKey()==null)continue;
                    UUID tag=item.getKey().getUuid();
                    if(!BuddyProof.tagged(tag))continue;
                    byte[] payload=item.getValue();
                    if(helper)observer.ask(tag,payload,t,clock);
                    else if(BroadcastLease.valid(payload) && proof.matches(tag,name,id,nonce,payload)){
                        if(reply==null){reply=payload.clone();firstReply=t;}
                        else if(!Arrays.equals(reply,payload))conflict=true;
                        latestReply=Math.max(latestReply,t);
                    }
                }
                return;
            }
            if(!helper || result.getDevice()==null)return;
            String seenName=rec.getDeviceName();
            List<ParcelUuid> services=rec.getServiceUuids();
            boolean four=services!=null && services.contains(new ParcelUuid(gan4));
            boolean two=services!=null && services.contains(new ParcelUuid(gan2));
            boolean known=BuddyObserver.nameOK(seenName);
            if(!known && (seenName!=null || (!four && !two)))return;
            byte[] data=rec.getManufacturerSpecificData(BroadcastMatch.COMPANY);
            if(data==null && four!=two){
                byte[] address=GanBridge.localAddress(result.getDevice().getAddress());
                if(address==null || (known && four!=seenName.startsWith("GANi4_")))return;
                if(answer==null)observer.service(address,four,t,clock);
                else if(review!=null && review.observe(seenName,result.getDevice().getName(),address,null,
                    four==answer.name.startsWith("GANi4_")))reviewed=true;
                return;
            }
            if(!known)return;
            if(data==null || data.length!=9 || data[0]!=0 || data[1]!=0 || data[2]!=0)return;
            byte[] value=InputProfile.advertised("gan",BroadcastMatch.COMPANY,data);
            byte[] address=GanBridge.localAddress(result.getDevice().getAddress());
            if(address==null || !BroadcastLease.valid(value))return;
            String cached=result.getDevice().getName();
            boolean match=seenName.startsWith("GANi4_")?four:two;
            if(answer==null)observer.observe(seenName,cached,value,address,match,t,clock);
            else if(review!=null && review.observe(seenName,cached,address,data,match))reviewed=true;
        }catch(RuntimeException unavailable){failed();}
    }
    private static final InputProfile[] GAN=InputProfile.profiles("gan");
    private static final UUID gan4=GAN[0].service,gan2=GAN[GAN.length-1].service;
    private void tick(){
        if(!current())return;
        try{
            long clock=now();
            if(!helper){
                if(conflict){finish("看到多个回传，未更改广播。请手动核对。");return;}
                if(reply!=null && latestReply-firstReply>=250_000_000L &&
                        BroadcastMatch.fresh(start,latestReply,clock)){
                    byte[] observed=reply.clone();
                    boolean same=Arrays.equals(id,observed);
                    close();
                    if(!host.current())return;
                    if(!host.apply(observed))host.progress("广播已变化，请手动核对。");
                    else if(same)host.progress("协助设备观察到的地址与本次广播一致，请在魔方星球连接。");
                    return;
                }
            }else if(answer==null){
                answer=observer.result(clock);
                if(answer!=null){
                    sentAt=clock;review=new BroadcastReview(answer.name,answer.address);
                    send(proof.sign(answer.name,answer.id,answer.nonce,answer.address),answer.address,4000);
                    handler.removeCallbacks(timeout);
                    handler.postDelayed(timeout,10500);
                    handler.postDelayed(this::stopSend,4200);
                    host.progress("已识别 "+answer.name+"，正在回传并复查。请先不要连接魔方星球。");
                }
            }else if(reviewed && clock-sentAt>=1_500_000_000L){
                finish("已核对 "+answer.name+"。请回魔方星球刷新列表并连接，在练习页验证跟转。");return;
            }
            handler.postDelayed(this::tick,220);
        }catch(RuntimeException unavailable){failed();}
    }
    private void expired(){
        if(!current())return;
        if(!helper)finish("未收到常用设备回传，可直接试连或手动核对。");
        else if(review!=null)finish(review.result().replace("已点尾号并显示已更新","已收到回传"));
        else if(observer.conflicting)finish("看到多个相符的广播，请手动核对。");
        else if(observer.wrongName)finish("系统记住的蓝牙名不一致，请刷新后再试。");
        else finish("未发现相符的请求。确认中转端正在带名称广播，再试一次或手动核对。");
    }
    private void failed(){
        if(closed)return;
        finish(helper?"自动协助暂不可用。请检查蓝牙权限或手动核对。":
                "本机暂不能同时开启自动协助。原转译仍可用，必要时手动核对。");
    }
    private void finish(String message){
        if(!current())return;
        close();host.progress(message);
    }
    private void stopSend(){
        sending=false;
        if(advertiser!=null)try{advertiser.stopAdvertising(sender);}catch(RuntimeException ignored){}
    }
    boolean waiting(){return !closed;}
    void close(){
        if(closed)return;
        closed=true;handler.removeCallbacksAndMessages(null);
        if(scanning && scanner!=null)try{scanner.stopScan(scan);}catch(RuntimeException ignored){}
        scanning=false;stopSend();proof.destroy();observer=null;answer=null;nonce=reply=null;review=null;
    }
}
