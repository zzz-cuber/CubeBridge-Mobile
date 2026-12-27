// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanResult;
import android.os.Build;
import android.os.Handler;
import java.util.Arrays;
import java.util.Collections;

/** Virtual Android time, actual central/parser and real encrypted test frames. */
final class FastInput extends FakeGatt {
    private void setup(int sdk,String brand,int size){
        Build.VERSION.SDK_INT=sdk;
        boolean two=size==2, gan="gan".equals(brand), qy="qiyi".equals(brand);
        input.scan();
        ScanResult ad=new ScanResult();
        ad.r.name=gan?(two?"GAN251Ui_TEST":"GAN356iCarry"):qy?"QY-QYSC-A-1234":
                (two?"WCU_MY22_BB66":"WCU_MY32_BB66");
        ad.d.address=gan?"C0:00:00:01:02:03":qy?"CC:A2:00:00:12:34":"CF:30:16:20:BB:66";
        BluetoothLeScanner.active.onScanResult(0,ad);
        input.connect(address,brand,size,two&&gan);
        g=BluetoothGatt.latest;
        g.gan2=gan&&!two;
        if(qy)g.service.wr=g.service.nt;
        id=InputProfile.fallback(brand,ad.r.name,address);
        peripheral=new LegacyOutput(brand,id,new Cube(),70);
        reader=new InputCodec(brand,two?4:2,id,false,size);
        g.cb.onConnectionStateChange(g,0,2);
        if(!g.discovered)g.cb.onMtuChanged(g,247,0);
        g.cb.onServicesDiscovered(g,0);
        g.cb.onDescriptorWrite(g,g.service.nt.d,0);
        while(g.active!=null)answer();
        ck("RUN".equals(phase) && states==1 && displayed.solved(),"baseline "+brand+size);
    }

    private void burst(int sdk,String brand,int size){
        setup(sdk,brand,size);
        Cube expected=new Cube(size);
        boolean qy=brand.equals("qiyi"),gan=brand.equals("gan");
        for(int i=0;i<2600;i++){
            int face=(i*7+i/13)%(size==2?3:6), turn=(i%5>1?0:2);
            expected.move(face,turn);
            byte[] packet=peripheral.move(face,turn,i*50L).get(0);
            g.notify(packet);
            if(i%91==30)g.notify(packet);
            if(i%10==0)input.query(true);
            if(qy && expected.solved() && g.active!=null)answer(); // mandatory QiYi ack
            Handler.tick(50);
            ck(g.active==null&&!g.closed&&moves==i+1&&states==1,
                    "unexpected poll or motion loss "+brand+size+" at "+i);
        }
        ck(expected.facelets().equals(displayed.facelets()),"burst matches source");
        // Drop the last turn with no successor. The quiet check must find it
        // even if the source sends no more notifications.
        expected.move(2,0);
        peripheral.move(2,0,130000);
        for(int t=0;t<33&&states==1;t++){
            Handler.tick(100);
            if(g.active!=null)answer();
        }
        ck(states==2 && moves==2600 && reconnects==0 && !g.closed &&
                expected.facelets().equals(displayed.facelets()),"lost final turn as absolute state "+brand+size);
        if(gan && size==2)ck(events.contains("GAN251_LAST_QUERY"),"history tried before picture");
        input.stop();
    }

    private void declined(int sdk,int size){
        setup(sdk,"gan",size);
        g.notify(peripheral.move(1,0,50).get(0));
        Handler.tick(2000);
        ck(g.active!=null,"probe pending");
        g.active=null;
        g.cb.onCharacteristicWrite(g,g.service.wr,133);
        Handler.tick(2000);
        g.notify(peripheral.move(1,2,100).get(0));
        ck(moves==2 && displayed.solved() && reconnects==0 && !g.closed,
                "declined background probe must not cancel stream");
        input.stop();
    }
    private void lateAck(int sdk,int size){
        setup(sdk,"gan",size);
        g.notify(peripheral.move(1,0,50).get(0));
        peripheral.move(0,2,100);
        Handler.tick(2000);
        byte[] active=g.active;
        ck(active!=null,"tail read expected");
        g.notify(peripheral.snapshot());
        Handler.tick(30000);
        ck(active==g.active && !g.closed && states==2 && moves==1,"no overlapping ATT and no idle reset");
        g.notify(peripheral.move(1,2,31000).get(0));
        g.done();
        ck(reconnects==0 && moves==2 && displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),
                "late optional callback does not freeze notifications");
        input.stop();
    }

    private int poses;
    @Override public void onPose(Attitude pose){
        ck(pose!=null && moves==poses+1,"deliver the turn before a simultaneous pose");
        ++poses;
    }
    private void mixed(int sdk){
        gan3Start(sdk,true,4);
        byte[] seed=new byte[16];
        for(int i=0;i<7;i++)Wire.put(seed,16+i*3,3,i);
        for(int i=0;i<11;i++)Wire.put(seed,53+i*4,4,i);
        g.notify(record4(0xed,seed));
        for(int i=1;i<=512;++i){
            byte[] raw=new byte[24]; int time=i*55;
            // Reverse record order on alternate packets; delivery stays turn-first.
            int p=(i%2==0)?0:10, a=(i%2==0)?9:0;
            raw[p]=1;raw[p+1]=7;raw[p+2]=(byte)time;raw[p+3]=(byte)(time>>>8);
            raw[p+6]=(byte)i;raw[p+7]=(byte)(i>>>8);raw[p+8]=(byte)(32+((i%2)<<6));
            raw[a]=(byte)0xec;raw[a+1]=8;raw[a+2]=0x7f;raw[a+3]=(byte)0xff;
            int crc=Wire.ccitt(raw,0,22);raw[22]=(byte)crc;raw[23]=(byte)(crc>>>8);
            g.notify(Wire.gan(id,false).encrypt(raw));Handler.tick(55);
            ck(moves==i && poses==i && states==1 && !g.closed,"mixed gen4 "+i);
        }
        ck(reconnects==0 && displayed.solved(),"mixed stream wraps without drift");
        input.stop();
    }
    private void priority(int sdk,boolean allow){
        setup(sdk,"moyu",3);
        g.denyPriority=!allow;
        ck(!input.gyro(false,true) && input.gyro(true,true),"optional MY3 startup sensor");
        byte[] ac=new byte[20];ac[0]=(byte)0xac;ac[2]=1;
        ck(Arrays.equals(Wire.moyu(id).encrypt(ac),g.active),"only AC for gyro");
        if(allow)g.done();else{
            g.active=null;g.cb.onCharacteristicWrite(g,g.service.wr,133);
            ck(events.contains("SENSOR_DECLINED"),"optional AC failure");
        }
        ck(!input.gyro(true,true),"no duplicate probes before the first turn");
        for(int i=0;i<42;i++){
            g.notify(peripheral.move(1,i%2==0?0:2,i*60L).get(0));
            Handler.tick(60);
            ck(g.active==null && g.boosted==(i<4?0:1) && moves==i+1,"one priority hint per burst");
        }
        for(int i=0;i<30;i++){Handler.tick(100);while(g.active!=null)answer();}
        ck(g.balanced==(allow?1:0) && displayed.solved() && states==1 && reconnects==0,"release after idle");
        ck(!input.gyro(true,true) && input.gyro(false),"manual only after turns");
        g.done();input.stop();
    }
    private void qiyiRecover(int sdk){
        setup(sdk,"qiyi",3);
        int opens=BluetoothGatt.opens;
        byte[] stale=peripheral.snapshot();
        g.notify(peripheral.move(0,0,5).get(0));
        ck(moves==1 && g.active==null,"first QiYi step");
        // Lose twelve packets, then receive a truncated packet, followed by
        // buffered responses. Only the solicited, recent op-05 may reanchor.
        for(int i=0;i<12;i++)peripheral.move(i%6,0,50+i*50);
        g.notify(new byte[2]);
        ck(events.contains("RESYNC_START") && Arrays.equals(g.active,reader.stateRequest()),"read QiYi state on same GATT");
        g.notify(stale);
        g.notify(peripheral.move(1,0,745).get(0));
        ck(states==1 && moves==1 && !input.reset(),"stale reply and unanchored moves ignored");
        answer();
        ck(states==2 && moves==1 && events.contains("RESYNC_OK"),"absolute state without invented moves");
        g.notify(peripheral.move(3,2,850).get(0));
        byte[] absolute=Wire.qyOpen(peripheral.snapshot());
        ck(moves==2 && reconnects==0 && BluetoothGatt.opens==opens && !g.closed &&
                displayed.facelets().equals(Wire.qyUnpack(absolute,7).facelets()),"QiYi continues after in-place sync");
        input.stop();
    }
    private void gen4(int sdk){
        gan3Start(sdk,true,4);
        byte[] payload=new byte[16];
        for(int i=0;i<7;i++)Wire.put(payload,16+i*3,3,i);
        for(int i=0;i<11;i++)Wire.put(payload,53+i*4,4,i);
        byte[] seed=record4(0xed,payload);
        g.notify(seed);
        Cube expected=new Cube();
        byte[] bad=record4(0xec,new byte[8]);
        bad[18]^=1;
        int[] masks={2,32,8,1,16,4};
        for(int i=1;i<=2600;i++){
            if(i%100==0){g.notify(bad);g.notify(seed);}
            int time=i*50;
            int face=i%6,direction=i%2;
            byte[] live={(byte)time,(byte)(time>>8),(byte)(time>>16),0,
                    (byte)i,(byte)(i>>8),(byte)(masks[face]|direction<<6)};
            g.notify(record4(1,live));
            expected.move(face,direction*2);
            Handler.tick(50);
            ck(moves==i && states==1 && g.active==null && !g.closed,"fast Gen4 "+i);
        }
        ck(reconnects==0 && Collections.frequency(events,"GAN_CRC")==26 &&
                expected.facelets().equals(displayed.facelets()),"Gen4 CRC isolation and stale ED suppression");
        input.stop();
    }

    private void inputReorder(int sdk,String brand,boolean complete){
        setup(sdk,brand,3);
        int span="gan".equals(brand)?8:"moyu".equals(brand)?6:2;
        LiveFrames device=Frames.create(brand,id,new Cube(),78);
        device.initial(0);
        Cube expected=new Cube();
        byte[] early=null,tail=null;
        for(int i=0;i<span;i++){
            expected.move(i%6,0);
            tail=device.move(i%6,0,50L*(i+1)).get(0);
            if(i==0)early=tail;
        }
        g.notify(tail);
        Handler.tick(InputWindow.WAIT_MS-1);
        ck(moves==0 && states==1 && events.contains("REORDER_WAIT") && !input.reset() && g.active==null,
           "unresolved gap must not publish, write, or accept a reset");
        if(complete){
            g.notify(early);Handler.tick(InputWindow.WAIT_MS+1);
            ck(moves==span && states==1 && events.contains("REORDER_OK") && !events.contains("RESYNC_START")
               && expected.facelets().equals(displayed.facelets()),"real late prefix and notification order");
        }else{
            Handler.tick(1);
            ck(moves==0 && states==1 && events.contains("REORDER_TIMEOUT") &&
               Arrays.equals(g.active,reader.stateRequest()),"bounded wait, state-only recovery");
            g.done();g.notify(device.snapshot());g.notify(tail);
            ck(states==2 && moves==0 && events.contains("RESYNC_OK") &&
               expected.facelets().equals(displayed.facelets()),"no made-up moves after expiry");
        }
        ck(reconnects==0 && !g.closed,"kept the GATT link");input.stop();
    }

    static void test(int sdk){
        for(String brand:Arrays.asList("gan","moyu","qiyi")){
            new FastInput().burst(sdk,brand,3);
            new FastInput().inputReorder(sdk,brand,true);
            new FastInput().inputReorder(sdk,brand,false);
        }
        new FastInput().declined(sdk,3);
        new FastInput().lateAck(sdk,3);
        new FastInput().gen4(sdk);
        new FastInput().mixed(sdk);
        new FastInput().priority(sdk,true);
        new FastInput().priority(sdk,false);
        new FastInput().qiyiRecover(sdk);
        System.out.println("API "+sdk+" priority hints, sensor startup/refusal, QiYi live reanchor, 512 aggregate Gen4 packets OK");
        System.out.println("API "+sdk+" 3x3 input profiles x 2600 moves at 20 TPS, lost finals, rejected polls OK");
    }
}
