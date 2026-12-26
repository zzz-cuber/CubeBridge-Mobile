// SPDX-License-Identifier: GPL-3.0-only
// Ported from CubeBridge3/main/cube_client.c and gan_source.c.
// Copyright (C) 2026 The cubebridge authors.
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One physical connection. Wire frames never leave the session. A malformed
 * notification aborts its whole batch. Pocket and GAN-to-WCU sessions can
 * re-anchor from a fresh absolute state without recycling their BLE link.
 */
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
        boolean resetConfirmed, unsupportedSlice, mismatch;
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

    private final boolean moyu, qiyi, pocket, ganToWcu;
    private final int gen;
    private final byte[] mac;
    private final Wire.Codec wire;
    private boolean stateWanted, resetPending, readAfterReset, discarded;
    private int serial = -1, battery = -1;
    private Cube shadow;
    private long ms, qyTicks, rawTime = -1;
    // GAN Gen3/4. Only release a contiguous prefix, never fill holes with guesses.
    private int pending;
    private final int[] future = new int[16]; // code + 1, zero if absent
    private final long[] timestamps = new long[16]; // -1 for untimed history

    InputCodec(String brand, int generation, byte[] displayMac, boolean ai) {
        this(brand,generation,displayMac,ai,3);
    }

    InputCodec(String brand,int generation,byte[] displayMac,boolean ai,int order) {
        this(brand,generation,displayMac,ai,order,false);
    }

    InputCodec(String brand,int generation,byte[] displayMac,boolean ai,int order,boolean wcuTarget) {
        pocket = order == 2;
        ganToWcu = wcuTarget && order==3 && "gan".equals(brand);
        require(InputProfile.route(order,brand,brand) && (!pocket || !"gan".equals(brand) || generation==4));
        require(displayMac != null && displayMac.length == 6);
        mac = displayMac.clone();
        moyu = "moyu".equals(brand);
        qiyi = "qiyi".equals(brand);
        require(moyu || qiyi || ("gan".equals(brand) && generation >= 2 && generation <= 4));
        gen = (moyu || qiyi) ? 0 : generation;
        wire = qiyi ? null : moyu ? Wire.moyu(mac) : pocket ? Wire.gan251(mac) : Wire.gan(mac, ai);
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("invalid frame");
    }

    boolean ready() { return !discarded && shadow != null; }
    boolean verifying() { return resetPending; }
    int battery() { return battery; }
    int anchor() { return serial; }
    boolean missing() { return pending != 0; }

    // Reject snapshots predating the newest known turn, even across wrap.
    // GAN 251 uses a full 16-bit serial. The 3x3 history window is 8-bit.
    private int floor = -1;
    private int serialMask() { return pocket && !moyu ? 65535 : 255; }
    private void observe(int seq) {
        int mask=serialMask();
        if (floor<0 || ((seq-floor)&mask) <= mask/2) floor=seq;
    }
    void reanchorPocket() {
        require(pocket);
        reanchor();
    }
    void reanchor() {
        require((pocket || ganToWcu) && !resetPending);
        if (serial>=0) observe((serial+pending)&serialMask());
        if (ahead!=null) observe(aheadSeq);
        pending=0;
        Arrays.fill(future,0);
        Arrays.fill(timestamps,0);
        shadow=ahead=null;
        discarded=stateWanted=false;
        rawTime=-1;
        serial=-1;
    }
    private boolean stale(int seq) {
        int mask=serialMask();
        return floor>=0 && ((seq-floor)&mask)>mask/2;
    }

    // Before the first recovery read an earlier ATT operation may still be
    // completing. A delayed reply must not become the new baseline.
    private boolean staleGan(int seq) {
        return ganToWcu && floor>=0 && (!stateWanted || stale(seq));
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

    byte[] stateRequest() {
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
        if (!ready() || resetPending || missing() || (pocket && moyu)) return null;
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
        return pending == 0 || resetPending ? null : ganCommand(HISTORY);
    }

    // MoYu's AC command only changes the stream, not the cube's facelets.
    byte[] requestGyro(boolean enable) {
        if(!moyu || pocket || !ready() || resetPending) return null;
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
            int last = first;
            while (last < 255 && last-first+1 < pending && future[last-first+1] == 0) ++last;
            out[2] = (byte)(last | 1);
            out[4] = (byte)((last | 1) - (first & ~1) + 1);
        }
        return wire.encrypt(out);
    }

    Batch feed(byte[] packet) {
        require(!discarded && packet != null && packet.length >= 16 && packet.length <= 96);
        Batch out = new Batch();
        if (qiyi) {
            byte[] frame = Wire.qyInput(packet);
            if (frame != null && (frame[0]&255)==0xcc) out.pose=Attitude.qiyi(frame);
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
            if (pocket) rawTime=-1;
            b.resetConfirmed = true;
        } else if (ready()) {
            if (!stateWanted || count != serial) return;
            if (!state.facelets().equals(shadow.facelets())) {
                // A delayed snapshot must never roll the displayed model back.
                b.mismatch = true;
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
    private static String model(byte[] d,int start,int length){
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
            case 0xa1: b.hardware=model(d,1,8);break;
            case 0xab: b.pose=Attitude.moyu(d);break;
            case 0xa3:
                if (pocket) {
                    int seq=d[10]&255;
                    if (stale(seq)) return;
                    // A requested A3 sometimes overtakes the corresponding A5.
                    // Hold the newer snapshot until that same move arrives.
                    if (ready() && seq!=serial && stateWanted) {
                        int delta=(seq-serial)&255;
                        if (delta>=128) return;
                        if (delta>6) { observe(seq); b.mismatch=true;return; }
                        ahead=Pocket.readMy(d); require(ahead!=null); aheadSeq=seq;
                        stateWanted=false;
                        return;
                    }
                    if (expectedSnapshot(seq,b)) snapshot(Pocket.readMy(d),seq,b);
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
                if (pocket) pocketMoves(d,b);
                else buffered(d,d[11]&255,5,96,8,b);
                break;
            default: break; // Info, gyro and A2 acknowledgements don't prove a state change.
        }
    }

    private Cube ahead;
    private int aheadSeq;
    boolean waitingForTurn() { return ahead != null; }
    private void checkAhead(Batch b) {
        if (ahead!=null && serial==aheadSeq) {
            if (!shadow.facelets().equals(ahead.facelets())) b.mismatch=true;
            ahead=null;
        }
    }
    private void pocketMoves(byte[] d,Batch b) {
        int seq=d[13]&255, diff=(seq-serial)&255;
        if (!ready()) { if(floor>=0)observe(seq); return; }
        if (diff==0 || diff>=128) return;
        if (diff>6) { observe(seq); b.mismatch=true;return; }
        for(int i=diff-1;i>=0;i--) {
            int code=Pocket.myDecode(Wire.get(d,112+3*i,3));
            ms+=Wire.get(d,8+16*i,16);
            append(code,b);
            serial=(serial+1)&255;
            checkAhead(b);
        }
    }

    private void gan2Frame(byte[] d, Batch b) {
        int count = Wire.get(d,4,8);
        switch ((d[0]&255) >> 4) {
            case 1: b.pose=Attitude.gan(d,4);break;
            case 5: b.hardware=model(d,5,8);b.gyroFlag=Wire.get(d,104,1);break;
            case 4:
                if (staleGan(count)) return;
                if (ganToWcu && ready() && !resetPending && stateWanted && count!=serial) {
                    int delta=(count-serial)&255;
                    if (delta>=128) return;
                    ahead=Wire.ganUnpack(d,12,true);
                    require(ahead!=null);
                    aheadSeq=count;
                    stateWanted=false;
                    if (delta>7) b.mismatch=true;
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
            if (ganToWcu && floor>=0 && Wire.get(d,codeBit,5)<12) observe(count);
            return;
        }
        int diff = (count - serial) & 255;
        if (diff == 0 || diff >= 128) return;
        if (ganToWcu && diff>depth && Wire.get(d,codeBit,5)<12) observe(count);
        require(!resetPending && diff <= depth);
        for (int i=diff-1; i>=0; --i) {
            int raw = Wire.get(d,codeBit+5*i,5);
            ms += Wire.get(d,timeBit+16*i,16);
            if (moyu && raw >= 12 && raw <= 17) {
                b.unsupportedSlice = true;
                return;
            }
            append(moyu ? Wire.moyuMove(raw) : raw,b);
            if (ganToWcu) {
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
        if (!ready() && op != 2) return;
        reportBattery(d[35]&255,b);
        Cube target = Wire.qyUnpack(d,7);
        require(target != null);
        long ts = ticks(d,3);
        if (op != 3) {
            // 04 echoes a token supplied by the app, not the cube's clock.
            if (op == 4 || (resetPending && op != 5)) return;
            if (ready() && !resetPending && ((ts-rawTime)&U32) >= 0x80000000L) return;
            boolean setClock = !ready() || resetPending;
            snapshot(target,0,b);
            if (setClock && b.state != null) rawTime = ts;
            return;
        }
        require(!resetPending);
        long frameDelta = (ts-rawTime)&U32;
        if (frameDelta >= 0x80000000L ||
            (frameDelta == 0 && target.facelets().equals(shadow.facelets()))) return;

        // Sort history by unsigned offset from the last accepted frame. Some
        // cubes include a mirror of the current move among the eleven slots.
        long[] delta = new long[12];
        int[] code = new int[12];
        int n = 0;
        for (int i=0; i<11; ++i) {
            int off = 36 + i*5;
            int mapped = Wire.qyMove(d[off+4]&255);
            if (mapped < 0) continue;
            long dt = (ticks(d,off)-rawTime)&U32;
            if (dt == 0 || dt > frameDelta) continue;
            int j = n++;
            while (j > 0 && dt < delta[j-1]) {
                code[j] = code[j-1];
                delta[j] = delta[j-1];
                --j;
            }
            delta[j] = dt;
            code[j] = mapped;
        }
        int live = Wire.qyMove(d[34]&255);
        int mirror = -1;
        if (live >= 0) {
            for (int i=0; i<n; ++i) if (code[i] == live && delta[i] == frameDelta) mirror = i;
            delta[n] = frameDelta;
            code[n++] = live;
        }
        for (int i=0; i<n; ++i) if (i != mirror) {
            ms = (qyTicks + delta[i]) * 1000 / 1600;
            append(code[i],b);
        }
        require(shadow.facelets().equals(target.facelets()));
        qyTicks += frameDelta;
        rawTime = ts;
    }

    private void modernFrame(byte[] d, Batch b) {
        if (gen == 3) {
            int len = d[2]&255;
            require((d[0]&255) == 0x55 && len > 0 && len <= d.length-3);
            record(d[1]&255,d,3,len,b);
            return;
        }
        int end = d.length-2;
        require(Wire.ccitt(d,0,end) == ((d[end]&255) | ((d[end+1]&255)<<8)));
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
            if(len>=8)b.pose=Attitude.gan(d,pos*8);
            return;
        }
        if(gen==4 && op==0xfc) { if(len>1)b.hardware=model(d,pos+1,len-1);return; }
        if(gen==3 && op==7) { if(len>=6)b.hardware=model(d,pos+1,5);return; }
        if (pocket) { gan251Record(op,d,pos,len,b);return; }
        boolean v3 = gen == 3;
        if (op == (v3 ? 2 : 0xed)) {
            require(len >= 14);
            int count = d[pos]&255;
            if (staleGan(count)) return;
            if (ready() && !resetPending && count != serial) {
                int diff = (count-serial)&255;
                if ((count != 0 || (ganToWcu && stateWanted)) && diff < 128) {
                    if (ganToWcu && diff>future.length) observe(count);
                    require(diff <= future.length);
                    pending = Math.max(pending,diff);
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
        } else if (op == 1 && (ready() || (ganToWcu && floor>=0))) {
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
            if (ganToWcu && diff>future.length) observe(seq);
            require(diff <= future.length);
            future[diff-1] = 1 + face*2 + (bits>>6);
            timestamps[diff-1] = (d[pos]&255L) | ((d[pos+1]&255L)<<8)
                    | ((d[pos+2]&255L)<<16) | ((d[pos+3]&255L)<<24);
            pending = Math.max(diff,pending);
            drain(b);
        } else if (pending > 0 && op == (v3 ? 6 : 0xd1)) {
            require(len >= 2);
            for (int i=0; i<2*(len-1); ++i) {
                int diff = (d[pos]-i-serial)&255;
                if (diff == 0 || diff > pending || future[diff-1] != 0) continue;
                int raw = Wire.get(d,(pos+1)*8+i*4,4);
                require(raw < 12);
                future[diff-1] = 1 + 2*HISTORY_FACE[raw>>1] + (raw&1);
                timestamps[diff-1] = -1;
            }
            drain(b);
        }
    }

    // Select a packing per connection once an unambiguous move arrives.
    // For ambiguous first turns, the documented high-direction layout wins.
    private int packing;
    private void gan251Record(int op,byte[] d,int pos,int len,Batch b) {
        if (op==0xed) {
            require(len>=7);
            int seq=(d[pos]&255)|((d[pos+1]&255)<<8);
            if (stale(seq)) return;
            if (ready() && !resetPending && seq!=serial) {
                if (stateWanted && ((seq-serial)&65535)<32768) {
                    // The requested state can arrive before its live MOVE.
                    ahead=Pocket.readGan(d,pos*8+16);
                    require(ahead!=null);
                    aheadSeq=seq;
                    stateWanted=false;
                }
                return;
            }
            if (b.moves.isEmpty()) snapshot(Pocket.readGan(d,pos*8+16),seq,b);
        } else if (op==0xef) {
            require(len>=2);
            if (d[pos]==0) reportBattery(d[pos+1]&255,b);
        } else if (op==0xea) {
            throw new DeviceDisconnect();
        } else if (op==0xd2 && resetPending) {
            require((len==1 || len>=4) && d[pos]==1 && (len==1 || (d[pos+1]|d[pos+2]|d[pos+3])==0));
        } else if (op==1) {
            require(len==7);
            int seq=(d[pos+4]&255)|((d[pos+5]&255)<<8);
            if (!ready()) { if(floor>=0) observe(seq); return; }
            require(!resetPending);
            int delta=(seq-serial)&65535;
            if (delta==0 || delta>=32768) return;
            // A 251 gap must never inject a history code from a 3x3.
            if (delta!=1) { observe(seq); b.mismatch=true; return; }
            int bits=d[pos+6]&255, face=Pocket.ganFace(bits&63), direction=bits>>>6;
            int alt=Pocket.ganFace(bits>>>2);
            boolean primary=face>=0 && face<3 && direction<3, secondary=alt>=0 && alt<3 && (bits&3)<3;
            if(packing==0 && primary!=secondary) packing=primary?1:2;
            if(packing==2) {face=alt;direction=bits&3;}
            require(face>=0 && face<3 && direction<3);
            long ts=(d[pos]&255L)|((d[pos+1]&255L)<<8)|((d[pos+2]&255L)<<16)|((d[pos+3]&255L)<<24);
            if(rawTime!=-1) {
                long dt=(ts-rawTime)&U32;
                require(dt<0x80000000L);
                ms+=dt;
            }
            rawTime=ts;
            append(2*face+(direction==1?1:0),b);
            if (direction==2) append(2*face,b);
            serial=seq;
            checkAhead(b);
        }
    }

    private void drain(Batch b) {
        int n = 0;
        while (n < pending && future[n] != 0) {
            if (timestamps[n] != -1) {
                long dt = rawTime == -1 ? 0 : (timestamps[n]-rawTime)&U32;
                require(dt < 0x80000000L);
                ms += dt;
                rawTime = timestamps[n];
            }
            append(future[n++]-1,b);
        }
        if (n == 0) return;
        serial = (serial+n)&255;
        pending -= n;
        System.arraycopy(future,n,future,0,pending);
        System.arraycopy(timestamps,n,timestamps,0,pending);
        Arrays.fill(future,pending,pending+n,0);
    }
}
