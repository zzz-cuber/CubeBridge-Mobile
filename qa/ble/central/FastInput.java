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
        peripheral=two?new TwoWire(brand,id,new Cube(2),70):new OutputCodec(brand,id,new Cube(),70);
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

    private void overtaken(int sdk,String brand){
        setup(sdk,brand,2);
        Cube expected=new Cube(2);
        for(int i=0;i<22;i++){
            expected.move(i%3,0);
            byte[] motion=peripheral.move(i%3,0,i*50L).get(0);
            if(i==21)g.notify(motion);
        }
        ck(g.active!=null && events.contains("RESYNC_START"),"long hole triggers read");
        byte[] picture=peripheral.snapshot();
        // Keep turning while the picture is in flight, then deliver the
        // picture *before* the ATT completion, a common callback order.
        for(int i=0;i<17;i++){
            expected.move(i%3,2);
            g.notify(peripheral.move(i%3,2,1100+i*50L).get(0));
            Handler.tick(50);
        }
        ck(moves==0 && states==1,"unverified moves remain buffered");
        g.notify(picture);
        g.done();
        ck(moves==17 && states==2 && reconnects==0 && !g.closed &&
                expected.facelets().equals(displayed.facelets()),"stale read caught up from complete suffix");
        ck(Collections.frequency(events,"RESYNC_OK")==1,"one recovery");
        g.notify(picture);
        ck(moves==17 && states==2,"do not replay delayed state twice");
        input.stop();
    }

    private void lostLastHistory(int sdk){
        setup(sdk,"gan",2);
        g.notify(peripheral.move(1,0,50).get(0));
        peripheral.move(0,2,100);
        Handler.tick(1500);
        answer();
        Handler.tick(450);
        ck(g.active!=null && events.contains("GAN251_LAST_QUERY"),"missing final move queried");
        g.done();
        g.notify(Wire.gan251(id).encrypt(Pocket.ganRecord(0xd1,3,0x03)));
        ck(events.contains("GAN251_LAST_OK") && moves==2 && states==1 &&
                !events.contains("RESYNC_START"),"final U' restored from matching history and ED");
        ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"correct final picture");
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

    static void test(int sdk){
        for(String brand:Arrays.asList("gan","moyu","qiyi")){
            new FastInput().burst(sdk,brand,3);
            if(!brand.equals("qiyi")){
                new FastInput().burst(sdk,brand,2);
                new FastInput().overtaken(sdk,brand);
            }
        }
        new FastInput().lostLastHistory(sdk);
        new FastInput().declined(sdk,2);
        new FastInput().declined(sdk,3);
        new FastInput().lateAck(sdk,2);
        new FastInput().lateAck(sdk,3);
        new FastInput().gen4(sdk);
        System.out.println("API "+sdk+" six input profiles x 2600 moves at 20 TPS, lost finals, overtaken reads and rejected polls OK");
    }
}
