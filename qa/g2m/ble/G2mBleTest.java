// SPDX-License-Identifier: GPL-3.0-only
// In-memory Android callback replay. No radio, network or physical cube.
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.*;
import com.example.cubebridge.BridgeProtocol;
import com.example.cubebridge.G2mSession;
import java.util.*;

public final class G2mBleTest {
    static final BridgeProtocol wire = BridgeProtocol.INSTANCE;
    static final UUID WCU = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb0");
    static final UUID WCU_RX = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb1");
    static final UUID WCU_TX = UUID.fromString("0783b03e-7735-b5a0-1760-a305d2795cb2");
    static final UUID GAN = UUID.fromString("00000010-0000-fff7-fff6-fff5fff4fff0");
    static final UUID GAN_RX = UUID.fromString("0000fff6-0000-1000-8000-00805f9b34fb");
    static final UUID GAN_TX = UUID.fromString("0000fff5-0000-1000-8000-00805f9b34fb");
    static final UUID CCC = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    static final byte[] MAC = {1,2,3,4,5,6}, VIRTUAL = {7,8,9,10,11,12};
    final Context context = new Context();
    final BluetoothAdapter adapter = context.manager.adapter;
    final BluetoothDevice peer = new BluetoothDevice();
    final ScanResult selected = new ScanResult();
    final Map<String,Integer> counts = new HashMap<>();
    final boolean forward;
    String picture="",confirmed="";
    final G2mSession session;
    BluetoothGatt g;
    BluetoothGattServer server;
    BluetoothGattCharacteristic rx, tx;

    G2mBleTest(boolean forward, boolean solo) {
        this.forward=forward;
        adapter.name=forward?"WCU_MY22_0B0C":"GAN251Ui_0B0C";
        peer.address="DD:12:34:56:78:90";
        selected.r.fields.val=new byte[]{0,0,32,6,5,4,3,2,1};
        session=new G2mSession(context,adapter,new Looper(),VIRTUAL,adapter.name,solo,forward,(type,value)->{
            if (type.equals("ERROR")) throw new AssertionError(value);
            if (type.equals("READY") || type.equals("MOVE")) assert value.matches("[URFDLB]{24}") : value;
            if (type.equals("READY") || type.equals("MOVE") || type.equals("SNAPSHOT") || type.equals("REFRESH_CHANGED")) picture=value;
            if (type.equals("SYNC_OK")) confirmed=value;
            counts.merge(type,1,Integer::sum);
        });
        session.start(selected,forward?MAC:null,forward?"GAN251Ui_0506":"WCU_MY22_0506");
        Handler.run(0);
        connect();
    }
    int count(String type) { return counts.getOrDefault(type,0); }
    static byte[] frame(int... head) {
        byte[] b=new byte[20];
        for (int i=0;i<head.length;i++) b[i]=(byte)head[i];
        return b;
    }
    void feed(byte[] raw) {
        g.feed(forward?wire.gan251Encrypt(raw,MAC):wire.moyuEncrypt(raw,MAC));
        Handler.run(0);
    }
    void connect() {
        g=BluetoothGatt.latest;
        g.device=selected.d;
        g.service=new BluetoothGattService(forward?GAN:WCU,0);
        g.rx=new BluetoothGattCharacteristic(forward?GAN_RX:WCU_RX,16,1);
        g.tx=new BluetoothGattCharacteristic(forward?GAN_TX:WCU_TX,8,16);
        g.rx.addDescriptor(new BluetoothGattDescriptor(CCC,17));
        g.service.addCharacteristic(g.rx);
        g.service.addCharacteristic(g.tx);
        g.cb.onConnectionStateChange(g,0,2);
        assert g.discovered;
        g.cb.onServicesDiscovered(g,0);
        assert g.subscribed;
        g.cb.onDescriptorWrite(g,g.rx.descriptor,0);
        for (int expected:forward?new int[]{0xdd}:new int[]{0xa1,0xa3,0xa4}) {
            byte[] raw=forward?wire.gan251Decrypt(g.active,MAC):wire.moyuDecrypt(g.active,MAC);
            assert (raw[0]&255)==expected;
            g.done();
        }
        assert g.active==null;
        feed(forward?frame(0xed,7,0,0,5,0x39,0x70,0,0):wire.makeWcuFaceletStatePocket(wire.solvedFacelets(),0));
        if (!forward) feed(wire.makeWcuBattery(64));
        assert count("READY")>=1;
    }
    void subscribe() {subscribe(true);}
    void subscribe(boolean initialise) {
        server=context.manager.server;
        BluetoothLeAdvertiser ad=adapter.radio;
        assert ad.advertising() && !server.closed;
        assert ad.data.size(adapter.name)+3<=31 && ad.rsp.size(adapter.name)<=31;
        AdvertiseData id=forward?ad.rsp:ad.data;
        assert id.name && id.company==(forward?0:0x101);
        assert Arrays.equals(id.payload,new byte[]{0,0,(byte)(forward?32:0),12,11,10,9,8,7});
        BluetoothGattService svc=server.getService(forward?WCU:GAN);
        rx=svc.getCharacteristic(forward?WCU_RX:GAN_RX);
        tx=svc.getCharacteristic(forward?WCU_TX:GAN_TX);
        // In a dual-role adapter Android can also report the active source link to
        // the GATT server. It must not create, clear or block an output peer.
        int oldPeers=count("PEER"), oldDown=count("DOWN"), oldSubs=count("SUB");
        BluetoothDevice sourceEcho = new BluetoothDevice();
        sourceEcho.address=selected.d.address;
        for (BluetoothDevice reported : forward ? new BluetoothDevice[]{selected.d, sourceEcho} : new BluetoothDevice[]{selected.d}) {
            server.cb.onConnectionStateChange(reported,0,2);
            server.cb.onMtuChanged(reported,247);
            Handler.run(0);
            assert count("PEER")==oldPeers : "source link treated as output";
            server.cb.onConnectionStateChange(reported,0,0);
            Handler.run(0);
            assert count("DOWN")==oldDown && count("SUB")==oldSubs && ad.advertising();
        }
        if (forward) {
            server.cb.onConnectionStateChange(peer,133,2);
            Handler.run(0);
            assert count("PEER")==oldPeers : "failed link treated as connected";
        }
        server.cb.onConnectionStateChange(peer,0,2);
        server.cb.onMtuChanged(peer,517);
        if (!forward) write(frame(0xdd,4,0,0xed)); // read before CCCD
        server.cb.onDescriptorWriteRequest(peer,1,rx.descriptor,false,true,0,new byte[]{1,0});
        Handler.run(0);
        assert server.response==0 && count("SUB")>=1;
        int afterPeer=count("PEER"), afterDown=count("DOWN"), afterSub=count("SUB");
        server.cb.onConnectionStateChange(selected.d,0,2);
        server.cb.onConnectionStateChange(selected.d,0,0);
        Handler.run(0);
        assert count("PEER")==afterPeer && count("DOWN")==afterDown && count("SUB")==afterSub;
        if (!initialise)return;
        if (forward) write(frame(0xa3));
        flush();
        assert server.sent.stream().map(this::decode).anyMatch(b->(b[0]&255)==(forward?0xa3:0xed));
        Handler.run(250);
    }
    byte[] decode(byte[] packet) {
        return forward?wire.moyuDecrypt(packet,VIRTUAL):wire.gan251Decrypt(packet,VIRTUAL);
    }
    void write(byte[] raw) {
        byte[] packet=forward?wire.moyuEncrypt(raw,VIRTUAL):wire.gan251Encrypt(raw,VIRTUAL);
        server.cb.onCharacteristicWriteRequest(peer,2,tx,false,true,0,packet);
        Handler.run(0);
        assert server.response==0;
    }
    void flush() {
        while (server.pending) {
            server.ack(peer,0);
            Handler.run(0);
        }
    }
    void turn(int i) {
        if (forward) feed(frame(1,7,50,0,0,0,i,i>>8,(i%2)*64+32));
        else {
            byte[] b=frame(0xa5,0,50);
            b[13]=(byte)i;
            b[14]=(byte)((4+i%2)<<5);
            feed(b);
        }
    }
    void pose() { feed(forward?frame(0xec,10,127,255):wire.makeWcuNeutralGyroscope()); }
    void stop() {
        session.stop();
        Handler.run(0);
        assert g.closed && (server==null || server.closed) && !adapter.radio.advertising();
        int old=count("MOVE");
        turn(2);
        Handler.run(60_000);
        assert count("MOVE")==old && !adapter.radio.advertising();
    }
    byte[] physicalFrame() {
        assert g.active!=null;
        return forward?wire.gan251Decrypt(g.active,MAC):wire.moyuDecrypt(g.active,MAC);
    }
    static final String SOLVED="UUUURRRRFFFFDDDDLLLLBBBB";
    static final byte[] GAN_RESET=frame(0xd2,13,5,0x39,0x77,0,0,1,0x23,0x45,0x67,0x89,0xab);
    // Four stickers per color, FBUDLR, without an A3 serial.
    static final byte[] WCU_RESET=frame(0xa2,0,2,0x49,0x49,0x26,0xdb,0x92,0x4b,0x6d);
    byte[] fresh(int serial){
        return forward?frame(0xed,7,serial,0,5,0x39,0x70):wire.makeWcuFaceletStatePocket(wire.solvedFacelets(),serial);
    }
    int countOp(int op){
        return (int)server.sent.stream().map(this::decode).filter(b->(b[0]&255)==op).count();
    }
    void confirm(int id,boolean byApp){
        session.writeReset(id,session.stamp(),byApp);
        Handler.run(0);
        assert Arrays.equals(physicalFrame(),forward?GAN_RESET:WCU_RESET);
    }
    void finishWrite(){
        g.done();
        assert Arrays.equals(physicalFrame(),forward?frame(0xdd,4,0,0xed):frame(0xa3));
        g.done();
    }
    void readThrough(){
        subscribe();
        byte[] query=forward?frame(0xa3):frame(0xdd,4,0,0xed);
        byte[] probe=forward?frame(0xdd,4,0,0xed):frame(0xa3);
        Handler.run(6200);
        write(query);write(query);flush();
        assert count("STATE_READ")==1 && Arrays.equals(physicalFrame(),probe);
        g.done();feed(fresh(0));flush();
        assert count("STATE_MATCH")==1 && count("SYNC_REQUEST")==0 && g.active==null;
        turn(1);flush();write(query);flush();
        assert !picture.equals(SOLVED) && g.active==null;
        Handler.run(6300);write(query);flush();g.done();feed(fresh(0));flush();
        assert !picture.equals(SOLVED) && count("REFRESH_CHANGED")==0 : "old serial";
        Handler.run(6300);write(query);flush();g.done();turn(2);turn(3);flush();
        feed(fresh(3));flush();
        assert !picture.equals(SOLVED) && count("REFRESH_CHANGED")==0 : "motion after read";
        Handler.run(6300);write(query);flush();g.done();feed(fresh(3));flush();
        assert picture.equals(SOLVED) && count("REFRESH_CHANGED")==1 : "corrected same-serial picture";
        assert count("MOVE")==3 && count("SYNC_OK")==0 && count("SYNC_REQUEST")==0;
        Handler.run(6300);write(query);flush();g.done();
        write(forward?WCU_RESET:GAN_RESET);flush();
        assert session.quietDelay()>0 && count("SYNC_REQUEST")==1;
        feed(fresh(3));flush();
        assert session.quietDelay()==0 && count("SYNC_OK")==0;
        Handler.run(6500);write(query);flush();
        assert g.active==null : "do not start an advisory query behind the prompt";
        confirm(18,true);finishWrite();feed(fresh(0));flush();
        assert count("SYNC_OK")==1 && count("MOVE")==3;
        stop();
    }
    void controls(){
        subscribe();
        if(forward){
            write(frame(0xac,0,0));write(frame(0xac,0,1));flush();
            assert count("TARGET_POSE_OFF")==0 && count("TARGET_POSE_ON")==0 && countOp(0xac)==0;
        }
        byte[] request=forward?WCU_RESET:GAN_RESET;
        byte[] invalid=request.clone();invalid[19]=1;
        write(invalid);
        write(forward?frame(0xad):frame(0xd2,13));
        write(forward?frame(0xae):frame(0x7d));
        flush();
        assert count("SYNC_REQUEST")==0 && g.active==null;
        write(forward?frame(0xa1):frame(0xdf,3));flush();
        write(forward?frame(0xa4):frame(0xdd,4,0,0xef));flush();
        assert count("INFO_QUERY")==1 && count("POWER_QUERY")==1;
        if(forward){
            assert countOp(0xa4)==0 : "no invented 100 percent";
            assert Arrays.equals(physicalFrame(),frame(0xdd,4,0,0xef));
            g.done();feed(frame(0xef,2,0,37));flush();
            assert countOp(0xa4)==1 && decode(server.sent.get(server.sent.size()-1))[1]==37;
        }
        turn(1);flush();Handler.run(2200);
        assert !picture.equals(SOLVED);
        long before=session.stamp();
        write(request);flush();
        assert count("SYNC_REQUEST")==1 && g.active==null;
        turn(2);flush();Handler.run(2100);
        session.writeReset(11,before,true);Handler.run(0);
        assert count("SYNC_FAILED")==1 && g.active==null : "stale confirmation";
        turn(3);flush();Handler.run(2100);
        write(request);confirm(12,true);
        feed(fresh(0));
        assert count("SYNC_OK")==0 && !picture.equals(SOLVED) : "pre-write snapshot";
        write(request);
        assert count("SYNC_REQUEST")==2 : "duplicate writes";
        finishWrite();
        feed(fresh(0));flush();
        assert confirmed.equals("12") && count("SNAPSHOT")==1 && picture.equals(SOLVED);
        assert count("MOVE")==3 && count("TX")==3;
        if(!forward)assert countOp(0xd2)==1;
        int newest=server.sent.size()-1;
        byte[] sent=decode(server.sent.get(newest));
        assert (sent[0]&255)==(forward?0xa3:0xed) && (sent[forward?10:2]&255)==3;
        turn(1);flush();Handler.run(2300);
        assert count("MOVE")==4 && count("TX")==4 && !picture.equals(SOLVED);
        confirm(13,false);finishWrite();
        byte[] bad=fresh(1);bad[forward?4:1]=(byte)255;
        feed(bad);flush();
        assert count("SYNC_FAILED")==2 && !picture.equals(SOLVED);
        confirm(14,false);finishWrite();
        Handler.run(6100);flush();feed(fresh(0));
        assert count("SYNC_FAILED")==3 && count("SYNC_OK")==1 && !picture.equals(SOLVED) : "late read";
        confirm(15,false);
        g.active=null;g.cb.onCharacteristicWrite(g,g.tx,133);
        Handler.run(800);flush();
        assert count("SYNC_FAILED")==4 && g.active==null : "failed write never retried";
        confirm(16,false);finishWrite();feed(fresh(0));flush();
        assert confirmed.equals("16") && count("SYNC_OK")==2 && picture.equals(SOLVED);
        assert countOp(0xd2)==(forward?0:1) : "phone tap not a client ACK";
        assert count("MOVE")==4 && count("TX")==4;
        confirm(17,false);finishWrite();turn(1);flush();feed(fresh(1));flush();
        assert count("SYNC_FAILED")==5 && !picture.equals(SOLVED) && count("MOVE")==5;
        Handler.run(2100);
        long peer=session.stamp();
        server.cb.onConnectionStateChange(this.peer,0,0);
        Handler.run(100);
        session.writeReset(18,peer,true);Handler.run(0);
        assert g.active==null && count("SYNC_FAILED")==6;
        stop();
        System.out.println("PASS pocket controls "+Build.VERSION.SDK_INT+" "+(forward?"251 -> MY22":"MY22 -> 251")+" "+counts);
    }
    void replay() {
        subscribe();
        // 20 turns/s, two orientation samples while each move is in flight.
        for (int i=1;i<=600;i++) {
            turn(i);
            assert server.pending;
            byte[] sent=decode(server.sent.get(server.sent.size()-1));
            assert (sent[0]&255)==(forward?0xa5:1) && (sent[forward?13:6]&255)==(i&255);
            assert (forward?(sent[14]&255)>>5:(sent[8]&255))==(forward?4+i%2:32+64*(i%2));
            pose();
            pose();
            Handler.run(20);
            flush();
            Handler.run(30);
        }
        assert count("TX")==600 && count("MOVE")==600;
        assert count("POSE")==0 && count("GYRO_TX")==0 && countOp(forward?0xab:0xec)==0 : counts;
        assert g.active==null : "no AC request";
        pose();
        assert !server.pending;
        server.reject=1;
        turn(601);
        assert !server.pending;
        Handler.run(160);
        flush();
        assert count("TX")==601;
        if (forward) {
            // Lose 602 and keep 603. Only the matching 251 D1 reply may close the gap.
            turn(603);
            assert count("MOVE")==601;
            byte[] wanted=wire.gan251Decrypt(g.active,MAC);
            assert (wanted[0]&255)==0xd1 && (wanted[2]&255)==(603&255);
            g.done();
            feed(frame(0xd1,2,601,0xba));
            assert count("MOVE")==601;
            feed(frame(0xd1,2,603,0xba));
            flush();
            assert count("MOVE")==603 && count("TX")==603;
            server.cb.onMtuChanged(peer,23);
            Handler.run(1500);
            assert !server.pending : "gyro off also suppresses idle frames";
            Handler.run(0);
            pose();
            flush();
            assert count("GYRO_TX")==0 && countOp(0xab)==0;
            server.cb.onConnectionStateChange(peer,0,0);
            Handler.run(1100);
            assert count("DOWN")==1 && count("ADV")==2;
            subscribe();
            turn(604);
            flush();
            assert count("TX")==604;
        } else {
            // Gap outside the six-move history must request the state and never fabricate steps.
            turn(610);
            assert count("MOVE")==601 && (wire.moyuDecrypt(g.active,MAC)[0]&255)==0xa3;
            g.done();
            feed(wire.makeWcuFaceletStatePocket(wire.solvedFacelets(),610));
            flush();
            assert count("READY")==2;
            BluetoothGatt old=g;
            old.cb.onConnectionStateChange(old,133,0);
            Handler.run(1000);
            assert old.closed && count("RECONNECT")==1 && BluetoothGatt.latest!=old;
            connect();
            flush();
            assert count("READY")==3 && count("ADV")==1;
            turn(1);
            flush();
            assert count("TX")==602;
            server.cb.onConnectionStateChange(peer,0,0);
            Handler.run(600);
            assert count("DOWN")==1 && count("ADV")==2;
            subscribe();
            turn(2);
            flush();
            assert count("TX")==603;
            // No state answer after an unrecoverable gap must have a bounded wait.
            turn(16);
            for (int i=0;i<25;i++) {
                if (g.active!=null) g.done();
                Handler.run(500);
            }
            assert g.closed && count("RECONNECT")==2 && count("MOVE")==603;
        }
        stop();
        System.out.println("API "+Build.VERSION.SDK_INT+" "+(forward?"GAN -> MY22 ":"MY22 -> GAN ")+counts);
    }
    // Distinguish a CCCD write, a reply to a device-info query and the live
    // state synchronization that actually releases A5 in this WCU profile.
    void stateGate(){
        subscribe(false);
        turn(1);Handler.run(300);
        assert count("MOVE")==1 && server.sent.isEmpty();
        write(frame(0xa1));flush();Handler.run(280);turn(2);Handler.run(10);
        assert server.sent.size()==1 && (decode(server.sent.get(0))[0]&255)==0xa1;
        write(frame(0xa3));
        assert server.pending && server.sent.size()==2;
        byte[] state=decode(server.sent.get(1));
        assert (state[0]&255)==0xa3 && (state[10]&255)==2;
        turn(3);Handler.run(450);
        assert server.sent.size()==2;
        server.ack(peer,0);Handler.run(249);
        assert server.sent.size()==2;
        Handler.run(1);assert server.sent.size()==3;
        byte[] last=decode(server.sent.get(2));
        assert (last[0]&255)==0xa5 && (last[13]&255)==3;
        flush();
        server.cb.onDescriptorWriteRequest(peer,9,rx.descriptor,false,true,0,new byte[]{0,0});
        Handler.run(0);turn(4);Handler.run(80);
        assert server.sent.size()==3;
        stop();
        System.out.println("G2M MY22 gate API "+Build.VERSION.SDK_INT+" CCCD 0, A1 1, A3 2, pending 2, ack+249 2, ack+250 3; unsubscribe 3");
    }
    public static void main(String[] args) {
        for(int api:new int[]{26,31,33,35}){
            Build.VERSION.SDK_INT=api;
            new G2mBleTest(true,false).stateGate();
        }
        for (int sdk:new int[]{26,33}) for (boolean direction:new boolean[]{true,false}) {
            Build.VERSION.SDK_INT=sdk;
            new G2mBleTest(direction,false).readThrough();
            new G2mBleTest(direction,false).controls();
            new G2mBleTest(direction,false).replay();
            G2mBleTest solo=new G2mBleTest(direction,true);
            solo.turn(1);
            assert solo.count("MOVE")==1 && solo.count("ADV")==0 && solo.context.manager.server==null;
            Handler.run(2100);solo.confirm(44,false);solo.finishWrite();
            solo.feed(solo.fresh(0));
            assert solo.picture.equals(SOLVED) && solo.confirmed.equals("44") && solo.context.manager.server==null;
            solo.stop();
        }
        System.out.println("PASS G2M BLE simulation: both directions, sensors blocked, FIFO, retry, solo, stop, MY22 reconnect.");
    }
}
