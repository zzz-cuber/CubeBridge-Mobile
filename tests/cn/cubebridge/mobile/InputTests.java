// SPDX-License-Identifier: GPL-3.0-only
// Offline tests. GAN3/4 vectors ported from CubeBridge3/tests/gan_source_test.c.
package cn.cubebridge.mobile;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

public final class InputTests {
    private static final byte[] MAC = Wire.mac("CF:30:16:00:01:23");
    private static final Wire.Codec GAN = Wire.gan(MAC,false);

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    private static void rejected(Runnable operation) {
        try { operation.run(); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Malformed notification was accepted");
    }

    private static void profiles() {
        check("moyu".equals(InputProfile.classify("WCU_MY32_0123")));
        check("moyu".equals(InputProfile.classify("wcu_my30_1234")));
        check("qiyi".equals(InputProfile.classify("QY-QYSC-S-0123")));
        check("qiyi".equals(InputProfile.classify("XMD-TornadoV4-i-1234")));
        check("gan".equals(InputProfile.classify("GAN356iCarry")));
        check("gan".equals(InputProfile.classify("AiCube-1234")));
        check("".equals(InputProfile.classify("WCU_1234")));
        check("".equals(InputProfile.classify(null)));
        check(InputProfile.profiles("gan").length == 3);
        InputProfile p = InputProfile.profiles("moyu")[0];
        check("0783b03e-7735-b5a0-1760-a305d2795cb0".equals(p.service.toString()));
        check(p.notify.toString().endsWith("b1") && p.write.toString().endsWith("b2"));
        byte[] my = {0,0,0x30,0x23,0x01,0x00,0x16,0x30,(byte)0xcf};
        check(Arrays.equals(InputProfile.advertised("moyu",0,my),Wire.mac("CF:30:16:00:01:23")));
        byte[] payload = {6,5,4,3,2,1,0,0,0,7};
        check(Arrays.equals(InputProfile.advertised("qiyi",0x0504,payload),Wire.mac("01:02:03:04:05:06")));
        check(Arrays.equals(InputProfile.advertised("gan",0x0101,payload),Wire.mac("00:00:00:01:02:03")));
        check(InputProfile.advertised("gan",0x0102,payload)==null);
        check(InputProfile.advertised("qiyi",0,new byte[5])==null);
        check(Arrays.equals(InputProfile.fallback("qiyi","QY-QYSC-A-1234",null),Wire.mac("CC:A2:00:00:12:34")));
        check(Arrays.equals(InputProfile.fallback("moyu","WCU_MY32_9999","CF:30:16:00:01:23"),MAC));
    }

    private static void loop(String brand,int depth,int count) {
        Cube original = new Cube();
        original.move(1,0);
        original.move(3,2);
        Cube expected = original.copy();
        InputCodec in = new InputCodec(brand,2,MAC,false);
        OutputCodec out = new OutputCodec(brand,MAC,original,77);
        check(in.reset() == null && !in.ready());
        ArrayDeque<byte[]> request = new ArrayDeque<>(in.begin());
        int emitted = 0;
        while (!request.isEmpty()) {
            OutputCodec.Reply reply = out.command(request.removeFirst(),0);
            check(!reply.ignored && !reply.reset && !reply.close);
            for (byte[] data : reply.data) {
                InputCodec.Batch b = in.feed(data);
                if (b.state != null) {
                    check(b.state.facelets().equals(original.facelets()));
                    emitted++;
                }
                check(b.moves.isEmpty());
                request.addAll(b.writes);
            }
        }
        // A GAN peripheral also sends its own unsolicited startup batch.
        if (brand.equals("gan")) {
            for (byte[] packet : out.initial(10)) check(in.feed(packet).state==null);
        }
        check(in.ready() && emitted == 1 && in.battery()==77 && out.ready());
        int delivered=0;
        long last=-1;
        for (int i=0; i<count; i++) {
            int code = (i*7+1)%12;
            int face = code/2, turn = code%2*2;
            expected.move(face,turn);
            byte[] packet = out.move(face,turn,50L*i+50).get(0);
            if ((i+1)%depth != 0) continue;  // discard the entire available history except its tail
            InputCodec.Batch b = in.feed(packet);
            check(b.moves.size() == depth);
            for (InputCodec.Move m : b.moves) {
                check(m.face*2+m.turn/2 == (delivered*7+1)%12);
                check(m.timeMs>=last);
                last = m.timeMs;
                delivered++;
            }
            check(in.feed(packet).moves.isEmpty()); // duplicate
            in.stateRequest();
            InputCodec.Batch readback = in.feed(out.snapshot());
            check(readback.state != null && readback.state.facelets().equals(expected.facelets()));
        }
        check(delivered==count);
        out.setBattery(71);
        check(in.feed(out.power()).battery==71 && in.feed(out.power()).battery==-1);
        if (out.solved()) in.feed(out.move(1,0,50000).get(0));
        byte[] reset = in.reset();
        check(reset!=null && in.verifying() && in.reset()==null);
        check(out.command(reset,80000).reset);
        byte[] pre = out.snapshot();
        out.state(new Cube(),71);
        // A write callback, an immediate echo, and an old or unsolved state are not proof.
        check(in.feed(out.refreshed(80020,true)).state == null);
        check(in.feed(out.snapshot()).state == null && in.verifying());
        byte[] verify = in.stateRequest();
        check(!in.feed(pre).resetConfirmed && in.verifying());
        OutputCodec.Reply r = out.command(verify,81000);
        check(r.query && !r.reset && r.data.size()==1);
        InputCodec.Batch done = in.feed(r.data.get(0));
        check(done.resetConfirmed && done.state.solved() && !in.verifying());
        check(!in.feed(r.data.get(0)).resetConfirmed);

        InputCodec fresh = new InputCodec(brand,2,MAC,false);
        check(!fresh.ready());
        check(fresh.feed(out.move(5,2,90000).get(0)).moves.isEmpty());
        check(!fresh.ready()); // a live move alone must never imply a solved baseline
        rejected(() -> fresh.feed(new byte[15]));
        rejected(() -> fresh.feed(new byte[97]));
        System.out.println(brand+" passed "+delivered+" turns, depth "+depth+", readback and reset");
    }

    private static void moyuChecks() {
        Wire.Codec wire = Wire.moyu(MAC);
        InputCodec in = new InputCodec("moyu",0,MAC,false);
        List<byte[]> init = in.begin();
        check(init.size()==3);
        check((wire.decrypt(init.get(0))[0]&255)==0xa1);
        check((wire.decrypt(init.get(1))[0]&255)==0xa3);
        check((wire.decrypt(init.get(2))[0]&255)==0xa4);
        byte[] d = new byte[20];
        d[0] = (byte)0xa4;
        d[1] = 67;
        InputCodec.Batch power = in.feed(wire.encrypt(d));
        check(power.battery==67 && power.writes.size()==1 && (wire.decrypt(power.writes.get(0))[0]&255)==0xac);
        check(in.feed(wire.encrypt(d)).writes.isEmpty());
        check(in.feed(wire.encrypt(Wire.moyuState(new Cube(),254))).state.solved());
        // A delayed or ahead-of-moves snapshot cannot advance the serial counter.
        check(in.feed(wire.encrypt(Wire.moyuState(new Cube(),0))).state==null && in.anchor()==254);
        Arrays.fill(d,(byte)0);
        d[0]=(byte)0xa5;
        Wire.put(d,8,16,50); Wire.put(d,24,16,100);
        Wire.put(d,96,5,11); Wire.put(d,101,5,10);
        InputCodec.Batch b=in.feed(wire.encrypt(d));
        check(b.moves.size()==2 && b.moves.get(0).face==1 && b.moves.get(0).turn==0);
        check(b.moves.get(1).face==1 && b.moves.get(1).turn==2);
        check(b.moves.get(0).timeMs==100 && b.moves.get(1).timeMs==150 && in.anchor()==0);
        d[11]=2;
        Wire.put(d,96,5,12);
        InputCodec.Batch slice=in.feed(wire.encrypt(d));
        check(slice.unsupportedSlice && slice.moves.isEmpty() && !in.ready() && in.reset()==null);
        InputCodec another = new InputCodec("moyu",0,MAC,false);
        another.feed(wire.encrypt(Wire.moyuState(new Cube(),0)));
        d[11]=6;
        rejected(() -> another.feed(wire.encrypt(d))); // six missing turns exceed the five-turn buffer
    }

    private static void checkQuery(String brand) {
        OutputCodec out = new OutputCodec(brand,MAC,new Cube(),73);
        InputCodec in = new InputCodec(brand,2,MAC,false);
        for (byte[] data : out.initial(0)) in.feed(data);
        byte[] old = out.snapshot();
        in.stateRequest();
        check(in.feed(out.move(1,0,110).get(0)).moves.size()==1);
        check(in.feed(old).state==null && in.ready()); // query predates the move
        in.stateRequest();
        check(in.feed(old).state==null && in.ready()); // old serial or timestamp
        check(in.feed(out.snapshot()).state!=null);
        out.move(3,2,200); // drop the last live notification, then query while idle
        in.stateRequest();
        InputCodec.Batch gap=in.feed(out.snapshot());
        check(gap.mismatch && gap.state==null && !in.ready() && in.reset()==null);
        InputCodec fresh=new InputCodec(brand,2,MAC,false);
        out.newSession();
        for (byte[] data : out.initial(300)) fresh.feed(data);
        check(fresh.ready());
        out.state(new Cube(),73); // state was edited without a move-counter increment
        fresh.stateRequest();
        check(fresh.feed(out.snapshot()).mismatch && !fresh.ready());
    }

    private static void qiyiClock() {
        Cube cube = new Cube();
        InputCodec in = new InputCodec("qiyi",0,MAC,false);
        byte[] hello = new byte[34];
        hello[0]=2;
        Wire.put(hello,8,32,-8);
        Wire.qyPack(hello,5,cube);
        InputCodec.Batch initial = in.feed(Wire.qySeal(hello));
        check(initial.state.solved() && initial.writes.size()==1);
        byte[] data=new byte[90];
        data[0]=3;
        Wire.put(data,8,32,8);
        cube.move(0,0);
        Wire.qyPack(data,5,cube);
        data[32]=8;
        Wire.put(data,34*8,32,8);
        data[38]=8; // copy of the current turn
        byte[] packet = Wire.qySeal(data);
        InputCodec.Batch b=in.feed(packet);
        check(b.moves.size()==1 && b.moves.get(0).timeMs==10 && b.moves.get(0).face==0);
        check(in.feed(packet).moves.isEmpty());
        packet[83]^=1;
        check(in.feed(packet).moves.isEmpty());
        data[38]=0;
        data[32]=4;
        cube.move(1,0);
        Wire.qyPack(data,5,cube);
        check(in.feed(Wire.qySeal(data)).moves.size()==1); // distinct move at equal timestamp
        Wire.put(data,8,32,200);
        rejected(() -> in.feed(Wire.qySeal(data))); // current move conflicts with absolute state
    }

    private static byte[] modernPacket(int gen,int op,byte[] payload) {
        byte[] frame = new byte[gen==3?19:20];
        int pos = gen==3?1:0;
        frame[0]=0x55;
        frame[pos]=(byte)op;
        frame[pos+1]=(byte)payload.length;
        System.arraycopy(payload,0,frame,pos+2,payload.length);
        if (gen==4) {
            int crc=Wire.ccitt(frame,0,18);
            frame[18]=(byte)crc;
            frame[19]=(byte)(crc>>>8);
        }
        return GAN.encrypt(frame);
    }

    private static void modern(int gen) {
        InputCodec in=new InputCodec("gan",gen,MAC,false);
        check(in.begin().get(0).length==(gen==3?16:20));
        byte[] state=new byte[16];
        state[0]=(byte)254;
        for(int i=0;i<7;i++) Wire.put(state,16+i*3,3,i);
        for(int i=0;i<11;i++) Wire.put(state,53+i*4,4,i);
        int snapshot=gen==3?2:0xed, history=gen==3?6:0xd1;
        check(in.feed(modernPacket(gen,snapshot,state)).state.solved());
        byte[] move={0x78,0x56,0x34,0x12,1,0,0x60};
        check(in.feed(modernPacket(gen,1,move)).moves.isEmpty());
        check(in.missing() && in.reset()==null);
        byte[] req=GAN.decrypt(in.historyRequest());
        check((req[2]&255)==255 && req[4]==2);
        InputCodec.Batch b=in.feed(modernPacket(gen,history,new byte[]{(byte)255,0x20}));
        check(b.moves.size()==1 && b.moves.get(0).face==0 && b.moves.get(0).turn==0);
        req=GAN.decrypt(in.historyRequest());
        check(req[2]==1 && req[4]==2);
        b=in.feed(modernPacket(gen,history,new byte[]{1,(byte)0xb7}));
        check(b.moves.size()==2 && b.moves.get(0).face==2 && b.moves.get(0).turn==2);
        check(b.moves.get(1).face==1 && b.moves.get(1).turn==2);
        check(!in.missing() && in.historyRequest()==null);
        int[] masks={2,32,8,1,16,4};
        for(int i=0;i<12;i++) {
            move[6]=(byte)(masks[i/2]|((i&1)<<6));
            move[4]++;
            move[0]++;
            byte[] packet=modernPacket(gen,1,move);
            b=in.feed(packet);
            check(b.moves.size()==1 && b.moves.get(0).face*2+b.moves.get(0).turn/2==i);
            check(b.moves.get(0).timeMs==i+1);
            check(in.feed(packet).moves.isEmpty());
        }
        byte[] bat=modernPacket(gen,gen==3?0x10:0xef,gen==3?new byte[]{85}:new byte[]{0,85});
        check(in.feed(bat).battery==85);
        byte[] reset=GAN.decrypt(in.reset());
        check(gen==3?reset[0]==0x68 && reset[1]==5:(reset[0]&255)==0xd2 && reset[1]==13);
        in.stateRequest();
        state[0]=0;
        check(in.feed(modernPacket(gen,snapshot,state)).resetConfirmed);
        if (gen==4) {
            bat[18]^=1;
            rejected(() -> in.feed(bat));
        } else {
            move[4]=1; move[6]=(byte)255;
            rejected(() -> in.feed(modernPacket(gen,1,move)));
        }
    }

    private static void wcuGap(int gen) {
        InputCodec in=new InputCodec("gan",gen,MAC,false,3,true);
        byte[] state=new byte[16];
        state[0]=(byte)254;
        for(int i=0;i<7;i++) Wire.put(state,16+i*3,3,i);
        for(int i=0;i<11;i++) Wire.put(state,53+i*4,4,i);
        int snapshot=gen==3?2:0xed, history=gen==3?6:0xd1;
        check(in.feed(modernPacket(gen,snapshot,state)).state.solved());
        in.stateRequest();
        state[0]=0; state[1]=1;
        byte[] wrap=modernPacket(gen,snapshot,state);
        check(!in.feed(wrap).mismatch && in.missing());
        byte[] live={1,0,0,0,1,1,0x20};
        check(in.feed(modernPacket(gen,1,live)).moves.isEmpty());
        check(in.feed(modernPacket(gen,history,new byte[]{(byte)255,0x20})).moves.size()==1);
        check(in.feed(modernPacket(gen,history,new byte[]{1,0x03})).moves.size()==2);
        check(in.anchor()==1 && !in.missing());
        live[4]=3;
        check(in.feed(modernPacket(gen,1,live)).moves.isEmpty() && in.missing());
        in.reanchor();
        check(!in.ready() && !in.missing() && in.reset()==null && in.historyRequest()==null);
        state[0]=3;
        byte[] older=modernPacket(gen,snapshot,state);
        check(in.feed(older).state==null);
        in.stateRequest();
        byte[] badMove={1,0,0,0,50,1,(byte)255};
        check(in.feed(modernPacket(gen,1,badMove)).moves.isEmpty());
        live[4]=4;
        check(in.feed(modernPacket(gen,1,live)).moves.isEmpty());
        check(in.feed(older).state==null && in.feed(wrap).state==null);
        state[0]=4;
        check(in.feed(modernPacket(gen,snapshot,state)).state.solved());
        check(in.feed(modernPacket(gen,history,new byte[]{3,0x20})).moves.isEmpty());
        live[4]=5;
        check(in.feed(modernPacket(gen,1,live)).moves.size()==1 && !in.missing());
        try { in.feed(modernPacket(gen,gen==3?0x11:0xea,new byte[]{1})); }
        catch (InputCodec.DeviceDisconnect ended) { return; }
        throw new AssertionError("real disconnect treated as a recoverable data gap");
    }

    public static void main(String[] args) {
        wcuGap(3);
        wcuGap(4);
        profiles();
        moyuChecks();
        checkQuery("moyu");
        checkQuery("gan");
        checkQuery("qiyi");
        loop("moyu",5,840);
        loop("gan",7,840);
        loop("qiyi",12,840);
        qiyiClock();
        modern(3);
        modern(4);
        System.out.println("InputTests OK: profiles, handshakes, wrap, gaps, duplicate suppression, GAN 3/4 recovery.");
    }
}
