// SPDX-License-Identifier: GPL-3.0-only
// Ported from CubeBridge3/main/cube_client.c and gan_source.c.
// Copyright (C) 2026 The cubebridge authors.
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Three-layer wire decoder and shared typed events. */
final class InputCodec {
    static final class DeviceDisconnect extends IllegalStateException {}
    static final class Move {
        final int face, turn;
        final long timeMs;
        Move(int code, long ms) {
            face = code >> 1;
            turn = (code & 1) * 2;
            timeMs = ms;
        }
    }

    static final class Batch {
        Cube state;
        Attitude pose;
        String hardware;
        int gyroFlag=-1;
        int battery = -1;
        boolean resetConfirmed, unsupportedSlice, mismatch, recheck;
        String diagnostic;
        boolean suspect, accepted=true;
        final List<Move> moves = new ArrayList<>();
        final List<byte[]> writes = new ArrayList<>();
    }

    private static final int STATE = 0, BATTERY = 1, INFO = 2, RESET = 3, HISTORY = 4;
    private static final int[] GEN2 = {4, 9, 5, 10};
    private static final int[] GEN3 = {1, 7, 4, 5, 3};
    private static final int[][] GEN4 = {{0xdd,4,0,0xed}, {0xdd,4,0,0xef}, {0xdf,3}, {0xd2,13}, {0xd1,4}};
    private static final int[] MASKS = {2,32,8,1,16,4};
    private static final int[] HISTORY_FACE = {3,0,5,2,4,1};
    private static final int[] SOLVED = {5,0x39,0x77,0,0,1,0x23,0x45,0x67,0x89,0xab,0,0};
    private static final long U32 = 0xffffffffL;

    private final boolean moyu, qiyi, stream;
    private final int gen;
    private final byte[] mac;
    private final Wire.Codec wire;
    private boolean stateWanted, allowRecheck, resetPending, readAfterReset, discarded;
    private int serial = -1, battery = -1;
    private Cube shadow;
    private long ms, qyTicks, rawTime = -1;
    // Every decoder has exactly one source clock. No waiting on healthy traffic.
    private final InputWindow held;
    private final QiyiTurns qy;
    private final GanTurnWindow modern;

    InputCodec(String brand, int generation, byte[] displayMac, boolean ai) {
        this(brand,generation,displayMac,ai,3);
    }

    InputCodec(String brand,int generation,byte[] displayMac,boolean ai,int order) {
        this(brand,generation,displayMac,ai,order,false);
    }

    InputCodec(String brand,int generation,byte[] displayMac,boolean ai,int order,boolean live) {
        stream=live;
        require(order==3 && InputProfile.route(order,brand,brand));
        require(displayMac != null && displayMac.length == 6);
        mac = displayMac.clone();
        moyu = "moyu".equals(brand);
        qiyi = "qiyi".equals(brand);
        require(moyu || qiyi || ("gan".equals(brand) && generation >= 2 && generation <= 4));
        gen = (moyu || qiyi) ? 0 : generation;
        held=new InputWindow(qiyi);
        qy=qiyi?new QiyiTurns():null;
        modern=gen>=3?new GanTurnWindow():null;
        wire = qiyi ? null : moyu ? Wire.moyu(mac) : Wire.gan(mac, ai);
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("invalid frame");
    }

    boolean ready() { return !discarded && shadow != null; }
    boolean verifying() { return resetPending; }
    int battery() { return battery; }
    int anchor() { return serial; }
    boolean reordering(){return held.size()!=0;}
    boolean missing() { return reordering() || (modern!=null && modern.count()!=0); }

    // Reject snapshots predating the newest known turn, even across wrap.
    private int floor = -1;
    private long qiyiFloor=-1;
    private void observe(int seq) {
        if (floor<0 || ((seq-floor)&255) < 128) floor=seq;
    }
    void reanchor() {
        require(stream && !resetPending);
        if(qiyi){
            // QiYi has a 32-bit 1600 Hz clock, not an eight-bit turn counter.
            // Keep the high-water mark until an explicitly requested state.
            if(rawTime>=0)qiyiFloor=rawTime;
            if(ahead!=null && (qiyiFloor<0 || ((aheadTime-qiyiFloor)&U32)<0x80000000L))
                qiyiFloor=aheadTime;
            if(reordering() && (qiyiFloor<0 || ((held.last()-qiyiFloor)&U32)<0x80000000L))
                qiyiFloor=held.last();
            held.clear();
            shadow=ahead=null;
            discarded=stateWanted=false;
            serial=-1;
            return;
        }
        if(serial>=0)observe((serial+(modern==null?0:modern.count()))&255);
        if(ahead!=null)observe(aheadSeq);
        if(reordering())observe((int)held.last());
        held.clear();
        if(modern!=null)modern.clear();
        shadow=ahead=null;
        discarded=stateWanted=false;
        rawTime=-1;
        serial=-1;
    }
    private boolean stale(int seq) {
        return floor>=0 && ((seq-floor)&255)>=128;
    }

    // Before the first recovery read an earlier ATT operation may still be
    // completing. A delayed reply must not become the new baseline.
    private boolean staleSnapshot(int seq) {
        return stream && floor>=0 && (!stateWanted || stale(seq));
    }

    List<byte[]> begin() {
        List<byte[]> out = new ArrayList<>();
        if (qiyi) {
            byte[] hello = {0,0x6b,1,0,0,0x22,6,0,2,8,0,0,0,0,0,0,0};
            for (int i=0; i<6; i++) hello[11+i] = mac[5-i];
            out.add(Wire.qySeal(hello));
        } else {
            out.add(moyu ? myCommand(0xa1) : ganCommand(INFO));
            out.add(stateRequest());
            out.add(batteryRequest());
        }
        return out;
    }

    byte[] stateRequest() { return stateRequest(false); }

    byte[] stateRequest(boolean advisory) {
        allowRecheck = advisory && stream && !qiyi && ready() && !resetPending &&
                !missing() && !waitingForTurn();
        stateWanted = true;
        if (resetPending) readAfterReset = true;
        if (qiyi) return Wire.qySeal(new byte[]{5,5,5,5,5});
        return moyu ? myCommand(0xa3) : ganCommand(STATE);
    }

    byte[] batteryRequest() {
        if (qiyi) return stateRequest();
        return moyu ? myCommand(0xa4) : ganCommand(BATTERY);
    }

    /** Only the caller's explicit, confirmed reset may request a physical write. */
    byte[] reset() {
        if (!ready() || resetPending || missing()) return null;
        resetPending = true;
        readAfterReset = stateWanted = false;
        if (qiyi) {
            byte[] payload = new byte[34];
            payload[0] = 4;
            payload[1] = 0x17;
            payload[2] = (byte)0x88;
            payload[3] = (byte)0x8b;
            payload[4] = 0x1d;
            Wire.qyPack(payload, 5, new Cube());
            return Wire.qySeal(payload);
        }
        if (moyu) {
            byte[] payload = Wire.moyuState(new Cube(),0);
            payload[0] = (byte)0xa2;
            return wire.encrypt(payload);
        }
        return ganCommand(RESET);
    }

    byte[] historyRequest() {
        return modern==null || modern.count()==0 || resetPending ? null : ganCommand(HISTORY);
    }

    // MoYu's AC command only changes the stream, not the cube's facelets.
    byte[] requestGyro(boolean enable) {
        if(!moyu || !ready() || resetPending) return null;
        byte[] request=new byte[20];
        request[0]=(byte)0xac;
        request[2]=(byte)(enable?1:0);
        return wire.encrypt(request);
    }

    private byte[] myCommand(int opcode) {
        byte[] out = new byte[20];
        out[0] = (byte)opcode;
        return wire.encrypt(out);
    }

    private byte[] ganCommand(int command) {
        byte[] out = new byte[gen == 3 ? 16 : 20];
        if (gen == 2) out[0] = (byte) GEN2[command];
        else if (gen == 3) {
            out[0] = 0x68;
            out[1] = (byte) GEN3[command];
        } else {
            int[] prefix = GEN4[command];
            for (int i=0; i<prefix.length; ++i) out[i] = (byte)prefix[i];
        }
        if (command == RESET) {
            int offset = gen == 2 ? 1 : 2;
            for (int i=0; i<SOLVED.length; ++i) out[offset+i] = (byte)SOLVED[i];
        } else if (command == HISTORY) {
            int first = (serial + 1) & 255;
            int last=modern.requestEnd(first);
            out[2]=(byte)last;
            out[4]=(byte)(last-(first&~1)+1);
        }
        return wire.encrypt(out);
    }

    Batch feed(byte[] packet) {
        require(!discarded && packet != null && packet.length >= 16 && packet.length <= 96);
        Batch out = new Batch();
        if (qiyi) {
            byte[] frame = Wire.qyInput(packet);
            if (frame != null && (frame[0]&255)==0xcc) {
                if(!stream)out.pose=Attitude.qiyi(frame);
            }
            else if (frame != null) qiyiFrame(frame, out);
        } else {
            if (moyu || gen == 2) require(packet.length == 20);
            byte[] frame = wire.decrypt(packet);
            if (moyu) moyuFrame(frame, out);
            else if (gen == 2) gan2Frame(frame, out);
            else modernFrame(frame, out);
        }
        if (out.unsupportedSlice || out.mismatch) {
            // Invalidates all moves in this notification, including any valid
            // prefix. A fresh absolute baseline is needed to continue.
            discarded = true;
            out.moves.clear();
            out.writes.clear();
            out.state = null;
        }
        return out;
    }

    private void reportBattery(int level, Batch b) {
        if (level <= 100 && level >= 0 && level != battery) {
            battery = level;
            b.battery = level;
        }
    }

    private void snapshot(Cube state, int count, Batch b) {
        require(state != null);
        if (resetPending) {
            if (!readAfterReset || !state.solved()) return;
            resetPending = readAfterReset = false;
            b.resetConfirmed = true;
        } else if (ready()) {
            if (!stateWanted || count != serial) return;
            if (!state.facelets().equals(shadow.facelets())) {
                // Only a background read with the SAME serial may be
                // confirmed once. A gap, reset, or explicit read stays strict.
                if (allowRecheck && !missing() && !waitingForTurn()) b.recheck = true;
                else b.mismatch = true;
                stateWanted = false;
                return;
            }
        }
        stateWanted = false;
        shadow = state.copy();
        floor = -1;
        serial = count;
        b.state = state;
    }

    private void append(int code, Batch b) {
        require(code >= 0 && code < 12);
        // A query predating this live move may still respond with older state.
        stateWanted = false;
        Move m = new Move(code,ms);
        shadow.move(m.face,m.turn);
        b.moves.add(m);
    }

    private boolean expectedSnapshot(int count, Batch b) {
        if (!ready() || resetPending) return true;
        if (!stateWanted) return false;
        int distance = (count-serial)&255;
        if (distance == 0) return true;
        // The last turn can be lost with no subsequent move to carry history.
        // A requested, leading snapshot means that the visible state cannot
        // be trusted. Never advance the move counter from a snapshot alone.
        if (distance <= 128) b.mismatch = true;
        return false; // older packets cannot roll the counter back
    }

    // Bounded printable device-reported model for the local screen only.
    static String model(byte[] d,int start,int length){
        int limit=start+Math.min(24,length),end=start;
        while(end<limit && d[end]!=0) {
            if(d[end]<32 || d[end]>126)return null;
            end++;
        }
        String text=new String(d,start,end-start,java.nio.charset.StandardCharsets.US_ASCII).trim();
        return text.isEmpty()?null:text;
    }
    private void moyuFrame(byte[] d, Batch b) {
        switch (d[0] & 255) {
            case 0xa1:
                b.hardware=model(d,1,8);
                // Offline codec tests may inspect sensors. A live link never decodes them.
                int flag=Wire.get(d,104,5);
                if(flag==12 || flag==0)b.gyroFlag=flag==12?1:0;
                break;
            case 0xab: if(!stream)b.pose=Attitude.moyu(d);break;
            case 0xa3:
                if(staleSnapshot(d[19]&255))return;
                if(stream && ready() && !resetPending && stateWanted && (d[19]&255)!=serial){
                    int delta=((d[19]&255)-serial)&255;
                    if(delta>=128)return;
                    ahead=Wire.moyuUnpack(d);
                    require(ahead!=null);
                    aheadSeq=d[19]&255;
                    stateWanted=false;
                    return;
                }
                if (!expectedSnapshot(d[19]&255,b)) return;
                snapshot(Wire.moyuUnpack(d),d[19]&255,b);
                break;
            case 0xa4:
                reportBattery(d[1]&255,b);
                // A battery read must not turn off a stream the user already enabled.
                break;
            case 0xa5:
                buffered(d,d[11]&255,5,96,8,b);
                break;
            default: break; // Info, gyro and A2 acknowledgements don't prove a state change.
        }
    }

    private Cube ahead;
    private int aheadSeq;
    private long aheadTime;
    Cube takeLeading(){
        if(!ready() || resetPending || missing() || ahead==null)return null;
        Cube state=ahead;
        ahead=null;
        shadow=state.copy();
        serial=aheadSeq;
        stateWanted=false;
        if(qiyi){
            qyTicks+=(aheadTime-rawTime)&U32;
            rawTime=aheadTime;
        }
        return state;
    }
    boolean waitingForTurn() { return ahead != null; }
    private void checkAhead(Batch b) {
        if (ahead!=null && serial==aheadSeq) {
            if (!shadow.facelets().equals(ahead.facelets())) b.mismatch=true;
            ahead=null;
        }
    }
    private void gan2Frame(byte[] d, Batch b) {
        int count = Wire.get(d,4,8);
        switch ((d[0]&255) >> 4) {
            case 1: if(!stream)b.pose=Attitude.gan(d,4);break;
            case 5: b.hardware=model(d,5,8);b.gyroFlag=Wire.get(d,104,1);break;
            case 4:
                if (staleSnapshot(count)) return;
                if (stream && ready() && !resetPending && stateWanted && count!=serial) {
                    int delta=(count-serial)&255;
                    if (delta>=128) return;
                    ahead=Wire.ganUnpack(d,12,true);
                    require(ahead!=null);
                    aheadSeq=count;
                    stateWanted=false;
                    return;
                }
                if (!expectedSnapshot(count,b)) return;
                snapshot(Wire.ganUnpack(d,12,true),count,b);
                break;
            case 2: buffered(d,count,7,12,47,b); break;
            case 9: reportBattery(d[1]&255,b); break;
            case 13: throw new DeviceDisconnect();
            default: break;
        }
    }

    private void buffered(byte[] d, int count, int depth, int codeBit, int timeBit, Batch b) {
        if (!ready()) {
            if (stream && floor>=0 && Wire.get(d,codeBit,5)<12) observe(count);
            return;
        }
        int diff = (count - serial) & 255;
        if (diff == 0 || diff >= 128) return;
        require(!resetPending);
        if(stream && diff>depth && Wire.get(d,codeBit,5)<12){
            if(diff<=2*depth){
                held.hold(serial,count,d,null);
                return;
            }
            observe(count);
        }
        require(diff<=depth);
        applyBuffered(d,count,diff,codeBit,timeBit,b);
        while(reordering() && !b.mismatch && !b.unsupportedSlice){
            InputWindow.Frame first=held.get(0);
            int gap=((int)first.position-serial)&255;
            if(gap>depth && gap<128)break;
            held.remove(1);
            if(gap!=0 && gap<128)applyBuffered(first.bytes,(int)first.position,gap,codeBit,timeBit,b);
        }
    }

    private void applyBuffered(byte[] d,int count,int diff,int codeBit,int timeBit,Batch b){
        for (int i=diff-1; i>=0; --i) {
            int raw = Wire.get(d,codeBit+5*i,5);
            ms += Wire.get(d,timeBit+16*i,16);
            if (moyu && raw >= 12 && raw <= 17) {
                b.unsupportedSlice = true;
                return;
            }
            append(moyu ? Wire.moyuMove(raw) : raw,b);
            if (stream) {
                serial=(serial+1)&255;
                checkAhead(b);
            }
        }
        serial = count;
    }

    private static long ticks(byte[] data, int offset) {
        return Wire.get(data,offset*8,32) & U32;
    }

    private void qiyiFrame(byte[] d, Batch b) {
        require(d.length >= 9);
        int op = d[2]&255;
        if (op != 2 && op != 3 && op != 4 && op != 5) return;
        require(d.length >= (op == 3 ? 94 : 38));
        if (op == 2 || (op == 3 && d[91] == 1))
            b.writes.add(Wire.qySeal(Arrays.copyOfRange(d,2,7)));
        if(qiyiFloor>=0){
            if(!stateWanted || op!=5)return;
            long reply=ticks(d,3);
            if(((reply-qiyiFloor)&U32)>=0x80000000L)return;
            // This is a position read, never a reason to infer a missing turn.
            Cube fresh=Wire.qyUnpack(d,7);
            require(fresh!=null);
            if(rawTime>=0)qyTicks+=(reply-rawTime)&U32;
            rawTime=reply;
            qiyiFloor=-1;
            snapshot(fresh,0,b);
            reportBattery(d[35]&255,b);
            return;
        }
        if (!ready() && op != 2) return;
        reportBattery(d[35]&255,b);
        Cube target = Wire.qyUnpack(d,7);
        require(target != null);
        long ts = ticks(d,3);
        if (op != 3) {
            // 04 echoes a token supplied by the app, not the cube's clock.
            if (op == 4 || (resetPending && op != 5)) return;
            if (ready() && !resetPending && ((ts-rawTime)&U32) >= 0x80000000L) return;
            if(stream && ready() && !resetPending && stateWanted && op==5 && ts!=rawTime &&
                    !target.facelets().equals(shadow.facelets())){
                // A requested snapshot can beat the last live notification.
                // Preserve the live time line until the brief grace expires.
                ahead=target;
                aheadTime=ts;
                stateWanted=false;
                return;
            }
            boolean setClock = !ready() || resetPending;
            snapshot(target,0,b);
            if (setClock && b.state != null) rawTime = ts;
            return;
        }
        require(!resetPending);
        long frameDelta=(ts-rawTime)&U32;
        if(frameDelta>=0x80000000L || (frameDelta==0 && QiyiTurns.same(target,shadow)))return;
        if(!applyQiyi(d,ts,target,b)){
            require(stream);
            held.hold(rawTime,ts,d,target);
            return;
        }
        // The late predecessor may have made a whole series of real packets
        // verifiable. Do not repeat their acknowledgements or battery updates.
        while(reordering()){
            InputWindow.Frame next=held.get(0);
            if(!applyQiyi(next.bytes,next.position,next.picture,b))break;
        }
    }
    private boolean applyQiyi(byte[] packet,long ts,Cube target,Batch b){
        long elapsed=(ts-rawTime)&U32;
        if(!qy.prepare(packet,rawTime,elapsed,shadow,target,held))return false;
        for(int i=0;i<qy.count;i++){
            ms=(qyTicks+qy.at(i))*1000/1600;
            append(qy.code(i),b);
        }
        if(ahead!=null && ((ts-aheadTime)&U32)<0x80000000L)ahead=null;
        qyTicks+=elapsed;rawTime=ts;
        return true;
    }

    private void modernFrame(byte[] d, Batch b) {
        if (gen == 3) {
            int len = d[2]&255;
            require((d[0]&255) == 0x55 && len > 0 && len <= d.length-3);
            record(d[1]&255,d,3,len,b);
            return;
        }
        int end = d.length-2;
        if(Wire.ccitt(d,0,end) != ((d[end]&255) | ((d[end+1]&255)<<8))){
            require(stream && ready() && !resetPending);
            b.suspect=true;
            b.accepted=false;
            b.diagnostic="GAN_CRC";
            return;
        }
        for (int pos=0; pos<end && d[pos] != 0;) {
            require(end-pos >= 2);
            int len = d[pos+1]&255;
            require(len > 0 && len <= end-pos-2);
            record(d[pos]&255,d,pos+2,len,b);
            pos += 2+len;
        }
    }

    private void record(int op, byte[] d, int pos, int len, Batch b) {
        if(gen==4 && op==0xec) {
            if(!stream && len>=8)b.pose=Attitude.gan(d,pos*8);
            return;
        }
        if(gen==4 && op==0xfc) { if(len>1)b.hardware=model(d,pos+1,len-1);return; }
        if(gen==3 && op==7) { if(len>=6)b.hardware=model(d,pos+1,5);return; }
        boolean v3 = gen == 3;
        if (op == (v3 ? 2 : 0xed)) {
            require(len >= 14);
            int count = d[pos]&255;
            if (staleSnapshot(count)) return;
            if (ready() && !resetPending && count != serial) {
                int diff = (count-serial)&255;
                if(stream && !stateWanted)return;
                if ((count != 0 || (stream && stateWanted)) && diff < 128) {
                    if (stream && diff>GanTurnWindow.SIZE) observe(count);
                    modern.expect(diff);
                } else if (count == 0 && stateWanted && diff < 128) b.mismatch = true;
                return;
            }
            // A Gen4 frame may bundle several records. A snapshot after a
            // move already contains that move, so it cannot precede it in
            // the listener's state-then-moves callback sequence.
            if (b.moves.isEmpty()) snapshot(Wire.ganUnpack(d,pos*8+16,false),count,b);
        } else if (op == (v3 ? 0x10 : 0xef)) {
            require(len >= (v3 ? 1 : 2));
            reportBattery(d[pos+(v3 ? 0 : 1)]&255,b);
        } else if (op == (v3 ? 0x11 : 0xea)) {
            throw new DeviceDisconnect();
        } else if (op == 1 && (ready() || (stream && floor>=0))) {
            require(len >= 7 && !resetPending);
            int seq=d[pos+4]&255;
            int diff = (seq-serial)&255;
            if (ready() && (diff == 0 || diff >= 128)) return;
            int bits = d[pos+6]&255, face = 0;
            while (face < 6 && MASKS[face] != (bits&63)) ++face;
            if (!ready()) {
                if (bits<128 && face<6) observe(seq);
                return;
            }
            require(bits < 128 && face < 6);
            if (stream && diff>GanTurnWindow.SIZE) observe(seq);
            modern.expect(diff);
            long time=(d[pos]&255L) | ((d[pos+1]&255L)<<8)
                    | ((d[pos+2]&255L)<<16) | ((d[pos+3]&255L)<<24);
            modern.store(seq,face*2+(bits>>6),time);
            drain(b);
        } else if (modern.count()>0 && op == (v3 ? 6 : 0xd1)) {
            require(len >= 2);
            for (int i=0; i<2*(len-1); ++i) {
                int diff = (d[pos]-i-serial)&255;
                if (diff == 0 || diff>modern.count() || modern.received(serial+diff)) continue;
                int raw = Wire.get(d,(pos+1)*8+i*4,4);
                require(raw < 12);
                modern.store(serial+diff,2*HISTORY_FACE[raw>>1]+(raw&1),-1);
            }
            drain(b);
        }
    }

    private void drain(Batch b) {
        while(modern.count()>0 && modern.received(serial+1)){
            int next=(serial+1)&255;
            long t=modern.time(next);
            if(t>=0){
                long dt=rawTime==-1?0:(t-rawTime)&U32;
                require(dt<0x80000000L);
                ms+=dt;rawTime=t;
            }
            append(modern.code(next),b);
            modern.consume(next);
            serial=next;
        }
    }
}
