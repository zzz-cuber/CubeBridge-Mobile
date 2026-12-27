// SPDX-License-Identifier: GPL-3.0-only
// Two independent, deterministic Android observers. The real radio routine
// consumes the relay service's own emitted data and the real companion reply.
package cn.cubebridge.mobile;

import java.util.*;
import android.os.*;
import android.bluetooth.*;
import android.bluetooth.le.*;

final class BuddyFlow {
    private static final String SECOND="43:32:63:AA:11:B0";
    private static final class Scanner extends BluetoothLeScanner {
        ScanCallback registered;
        @Override public void startScan(List<?> f,ScanSettings s,ScanCallback cb){
            if(registered!=null)throw new AssertionError("duplicate scan");
            registered=cb;
        }
        @Override public void stopScan(ScanCallback cb){if(cb==registered)registered=null;}
        void deliver(ScanResult r){if(registered!=null)registered.onScanResult(1,r);}
    }
    private static final class Side extends BluetoothLeAdvertiser {
        boolean unsupported;
        @Override public void startAdvertising(AdvertiseSettings settings,AdvertiseData d,AdvertiseCallback callback){
            if(unsupported){callback.onStartFailure(2);return;}
            if(active || settings.connection || d.tag==null || d.value==null || d.payload!=null || d.name ||
               3+18+d.value.length>31 || settings.timeout!=(d.value.length==10?30000:4000))
                throw new AssertionError("companion size, setup or lifetime");
            cb=callback;active=true;data=d;
            callback.onStartSuccess(settings);
        }
    }
    private static final class Air extends BluetoothAdapter {
        final Scanner scan=new Scanner();
        final Side side=new Side();
        @Override public BluetoothLeScanner getBluetoothLeScanner(){return scan;}
        @Override public BluetoothLeAdvertiser getBluetoothLeAdvertiser(){return side;}
        void idle(){if(scan.registered!=null||side.active)throw new AssertionError("leaked radio");}
    }
    private static ScanResult packet(AdvertiseData d){
        ScanResult result=new ScanResult(){public boolean isConnectable(){return false;}};
        result.r=new ScanRecord(){
            public Map<ParcelUuid,byte[]> getServiceData(){return Collections.singletonMap(d.tag,d.value);}
        };
        return result;
    }
    private final Air relay=new Air(),helper=new Air();
    private final RelayFlow f;
    private final String token;
    private final byte[] selected;
    private final BuddyRadio left,right;
    private String leftText="",rightText="";
    private boolean visible=true;
    private int attempts;
    BuddyFlow(RelayFlow flow,String owner,String peer){
        f=flow;token=f.app.buddyWindow();selected=f.app.buddyIdentity(token);
        f.check(!token.isEmpty() && selected!=null,"observer not offered");
        left=new BuddyRadio(relay,new BuddyRadio.Host(){
            public boolean current(){return visible && token.equals(f.app.buddyWindow());}
            public void progress(String message){leftText=message;}
            public boolean apply(byte[] observed){attempts++;return f.app.buddyUpdate(token,selected,observed);}
        },owner,f.app.previewName(),selected);
        right=new BuddyRadio(helper,new BuddyRadio.Host(){
            public boolean current(){return visible;}
            public void progress(String message){rightText=message;}
            public boolean apply(byte[] observed){throw new AssertionError("helper cannot apply");}
        },peer,null,null);
    }
    void start(){
        right.start();left.start();Handler.run(0);
    }
    void primary(String address){
        BluetoothLeAdvertiser actual=f.app.m.adapter.radio;
        if(!actual.active)return;
        final String visibleName=f.app.m.adapter.name;
        ScanResult primary=new ScanResult();
        primary.d=new BluetoothDevice(){public String getName(){return visibleName;}};
        primary.d.address=address;
        // Some adapters report service UUIDs separately from the primary data.
        if(f.api==26 || f.api==31){
            ScanResult part=new ScanResult();
            part.d=primary.d;
            part.r=new ScanRecord(){
                public List<ParcelUuid> getServiceUuids(){return Collections.singletonList(actual.rsp.svc);}
            };
            helper.scan.deliver(part);
        }
        primary.r=new ScanRecord(){
            public String getDeviceName(){return actual.data.name?visibleName:null;}
            public byte[] getManufacturerSpecificData(int c){return c==actual.data.company?actual.data.payload:null;}
            public List<ParcelUuid> getServiceUuids(){return f.api<33?null:Collections.singletonList(actual.rsp.svc);}
        };
        helper.scan.deliver(primary);
    }
    void exchange(String address,int ticks,boolean conflict){
        for(int i=0;i<ticks;i++){
            if(relay.side.active)helper.scan.deliver(packet(relay.side.data));
            primary(address);
            if(conflict)primary(SECOND);
            if(helper.side.active)relay.scan.deliver(packet(helper.side.data));
            Handler.run(110);
        }
    }
    AdvertiseData checkPair(String actual,boolean same,AdvertiseData oldReply){
        start();
        if(oldReply!=null){
            relay.scan.deliver(packet(oldReply));Handler.run(380);relay.scan.deliver(packet(oldReply));Handler.run(350);
            f.check(attempts==0,"late reply from previous subscription");
        }
        exchange(actual,32,false);
        f.check(!left.waiting() && !right.waiting() && rightText.contains("已核对") && attempts==1,
                "observer completion "+leftText+" / "+rightText);
        f.check(!f.yes("ganVerified") && f.yes("ganSaved")==same,"wait for app query");
        f.check(!f.app.buddyUpdate("expired",selected,Wire.mac(actual)),"accepted old ticket");
        relay.idle();helper.idle();
        f.checkOverAir(actual);
        f.attach();
        f.check(f.yes("ganVerified") && f.yes("ganSaved"),"verified broadcast missing");
        f.check(actual.equals(f.app.getSharedPreferences("settings",0).getString(f.memory(),"")),
                "expected saved observation");
        f.check(f.app.getSharedPreferences("settings",0).getBoolean(f.memory()+".rename",false),
                "alias choice lost during confirmed update");
        f.burst(32,f.hasSensor);
        f.finish();
        return helper.side.data;
    }
    void end(){left.close();right.close();relay.idle();helper.idle();}
    private static void adverse(RelayFlow f,String code){
        f.readyForName();f.applyName();
        BluetoothLeAdvertiser radio=f.app.m.adapter.radio;
        int starts=radio.starts;
        BuddyFlow other=new BuddyFlow(f,code,BuddyProof.generate());
        other.start();other.exchange(RelayFlow.observed,20,false);
        Handler.run(46000);
        f.check(other.attempts==0 && !other.left.waiting() && !other.right.waiting(),"foreign code or timeout");
        other.end();
        BuddyFlow crowded=new BuddyFlow(f,code,code);
        crowded.start();crowded.exchange(RelayFlow.observed,35,true);
        f.check(crowded.attempts==0 && !crowded.helper.side.active,"ambiguous result");
        crowded.end();
        BuddyFlow single=new BuddyFlow(f,code,code);
        single.relay.side.unsupported=true;single.start();
        f.check(!single.left.waiting() && single.leftText.contains("手动"),"second advertiser unavailable");
        single.end();
        BuddyFlow stop=new BuddyFlow(f,code,code);
        stop.start();stop.exchange(RelayFlow.observed,8,false);
        stop.visible=false;Handler.run(500);
        stop.relay.idle();stop.helper.idle();
        f.check(stop.attempts==0 && radio.starts==starts && radio.active && !f.yes("ganSaved"),
                "aborted companion disturbed live relay");
        f.verifyAgain(RelayFlow.observed,false);f.attach();f.burst(20,f.hasSensor);f.finish();
    }
    static void verify(){
        int pairs=0;
        for(int api:new int[]{26,31,33,35})for(String src:new String[]{"qiyi","moyu"})
            for(String mode:new String[]{"gen2","i3","gen4"}){
                String code=BuddyProof.generate();
                RelayFlow flow=new RelayFlow(api,src,"gan",!mode.equals("gen2"),true);
                flow.override=mode;
                AdvertiseData previous=null;
                for(int pass=0;pass<3;pass++){
                    flow.readyForName();
                    if(pass==0){
                        flow.check(flow.app.allowSavedAlias(flow.str("session"),flow.str("alias"),true),"first-run opt-in");
                        flow.check(!flow.app.getSharedPreferences("settings",0).contains(flow.memory()+".rename"),
                                "persisted name consent without a saved observation");
                    }else flow.check(flow.app.autoAlias(flow.str("session"),flow.str("alias")),"no saved consent");
                    flow.applyName();
                    flow.check(flow.yes("ganReuse")== (pass>0),"remembered direct connect");
                    previous=new BuddyFlow(flow,code,code).checkPair(
                        pass==2?SECOND:RelayFlow.observed,pass==1,previous);
                    flow=flow.cold();pairs++;
                }
            }
        adverse(new RelayFlow(31,"qiyi","gan",false,true),BuddyProof.generate());
        System.out.println(pairs+" live observer exchanges (initial, unchanged, rotated), expiry, conflict, cancellation, fallback PASS");
    }
}
