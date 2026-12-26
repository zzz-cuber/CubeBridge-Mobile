// SPDX-License-Identifier: GPL-3.0-only
// Android-independent port of CubeBridge3's GAN Gen2, QiYi QYSC and MoYu MY32 outputs.
package cn.cubebridge.mobile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class OutputCodec {
    static final String GAN_NAME = "GAN356iCarry";
    static final String MOYU_NAME = "WCU_MY32";
    private static final byte[] GAN_SOLVED = {
        5, 0x39, 0x77, 0, 0, 1, 0x23, 0x45, 0x67, (byte)0x89, (byte)0xab, 0
    };
    private final boolean gan, qiyi, pocket;
    private final Wire.Codec codec;
    private Cube cube;
    private int level, serial;
    private final int[] turns = new int[28], times = new int[28], stamps = new int[28];
    private int used, ticks, tickRemainder;
    private long lastMove = -1;
    private boolean sentInfo, sentPower, ready;
    private String qyEcho;
    private long qySent;
    private boolean moved,poseBlocked;
    private int poseSeq;
    private long poseStart=-1;
    // Best-effort orientation only. Never advance the move serial or alter move history.
    byte[] pose(Attitude a,long now) {
        if (a==null || pocket || !ready || poseBlocked) return null;
        if (qiyi) {
            if (poseStart<0) poseStart=now;
            long ticks=Math.max(0,now-poseStart)*8/5;
            byte[] sample=Wire.qySensor(a.qiyiFrame(poseSeq,ticks,level));
            poseSeq=(poseSeq+1)%100;
            return sample;
        }
        return codec.encrypt(gan ? a.ganFrame() : a.moyuFrame());
    }

    // MY22 status is separate from a turn. No counters, history or power writes.
    byte[] my22Status(Attitude sample) {
        if(!pocket || gan || qiyi || !ready || poseBlocked)return null;
        if(sample!=null)return codec.encrypt(sample.moyuFrame());
        byte[] neutral=new byte[20];
        neutral[0]=(byte)0xab;
        neutral[4]=0x40; // unit quaternion, Q30 little endian
        return codec.encrypt(neutral);
    }

    static final class Reply {
        int my22Gyro=-1;
        final List<byte[]> data = new ArrayList<>(3);
        boolean reset, query, stateQuery, infoQuery, close, ignored, historyFallback;
    }

    OutputCodec(String brand, byte[] displayMac, Cube initial, int battery) {
        pocket = initial.order==2;
        if (!InputProfile.route(initial.order,brand,brand)) throw new IllegalArgumentException("brand");
        gan = "gan".equals(brand);
        qiyi = "qiyi".equals(brand);
        if (!gan && !qiyi && !"moyu".equals(brand)) throw new IllegalArgumentException("brand");
        codec = qiyi ? null : gan ? (pocket ? Wire.gan251(displayMac) : Wire.gan(displayMac, false)) : Wire.moyu(displayMac);
        cube = initial.copy();
        setBattery(battery);
    }

    // A reconnect starts its own history. No stale notifications are replayed.
    void newSession() {
        sentInfo = sentPower = ready = moved = poseBlocked = false;
        poseSeq=0;poseStart=-1;
        forgetHistory();
    }

    // Preserve the virtual serial and subscription across a physical re-read.
    // An A8 request cannot cross a gap, even if the two snapshots look alike.
    void forgetHistory() {
        qyEcho = null;
        used = 0;
        lastMove = -1;
        tickRemainder = 0;
    }

    boolean ready() { return ready; }
    boolean solved() { return cube.solved(); }
    boolean setBattery(int value) {
        if (value < 0 || value > 100 || level == value) return false;
        level = value;
        return true;
    }

    boolean state(Cube value, int battery) {
        if (value.order!=cube.order) throw new IllegalArgumentException("order");
        setBattery(battery);
        if (value.facelets().equals(cube.facelets())) return false;
        cube = value.copy();
        forgetHistory();
        return true;
    }

    byte[] info() {
        if (pocket && gan) return codec.encrypt(Pocket.ganName());
        if (qiyi) return qyFrame(2, 0);
        byte[] f = new byte[20];
        if (gan) {
            f[0] = 0x50; f[1] = f[2] = f[3] = 1;
            System.arraycopy(GAN_NAME.getBytes(StandardCharsets.US_ASCII), 0, f, 5, 8);
        } else {
            f[0] = (byte)0xa1;
            System.arraycopy((pocket ? Pocket.MY_NAME : MOYU_NAME).getBytes(StandardCharsets.US_ASCII), 0, f, 1, 8);
            // Published MY22 HARDWARE events report software 2.1, hardware 2.1.
            f[9] = 2; f[10] = 1; f[11] = 2; f[12] = (byte)(pocket ? 1 : 12);
            Wire.put(f, 109, 8, serial);
        }
        return codec.encrypt(f);
    }

    byte[] snapshot() {
        if (qiyi) return qyFrame(5, 0);
        if (pocket) return codec.encrypt(gan ? Pocket.ganState(cube,serial) : Pocket.myState(cube,serial));
        return codec.encrypt(gan ? Wire.ganState(cube, serial) : Wire.moyuState(cube, serial));
    }

    byte[] power() {
        if (pocket && gan) return codec.encrypt(Pocket.ganRecord(0xef,0,level));
        if (qiyi) return snapshot();
        byte[] f = new byte[20];
        f[0] = (byte)(gan ? 0x90 : 0xa4);
        f[1] = (byte)level;
        return codec.encrypt(f);
    }

    private void remember(long now) {
        qyEcho = cube.facelets();
        qySent = now;
        moved = false;
    }

    byte[] refreshed(long now, boolean confirmReset) {
        if (qiyi) {
            remember(now);
            return qyFrame(confirmReset && solved() ? 4 : 5, 0);
        }
        if (pocket) return snapshot();
        if (!gan && confirmReset && solved()) {
            byte[] state = Wire.moyuState(cube, 0);
            state[0] = (byte)0xa2;
            return codec.encrypt(state);
        }
        return snapshot();
    }

    // GAN calls this immediately, MY32/QYSC after their query/hello timeout.
    List<byte[]> initial(long now) {
        List<byte[]> result = new ArrayList<>(3);
        if (ready) return result;
        used = 0;
        if (!sentInfo) result.add(info());
        if (qiyi) remember(now);
        else {
            result.add(snapshot());
            if (!sentPower) result.add(power());
        }
        sentInfo = sentPower = ready = true;
        return result;
    }

    private static void be32(byte[] f, int pos, int x) {
        for (int j = 3; j >= 0; j--) { f[pos+j] = (byte)x; x >>>= 8; }
    }

    private byte[] qyFrame(int opcode, int code) {
        byte[] f = new byte[opcode == 3 ? 90 : 34];
        f[0] = (byte)opcode;
        be32(f, 1, ticks);
        Wire.qyPack(f, 5, cube);
        f[32] = (byte)code;
        f[33] = (byte)level;
        if (opcode == 3) {
            Arrays.fill(f, 34, 89, (byte)0xff);
            for (int i = 0; i < Math.min(used, 11); i++) {
                be32(f, 34 + 5*i, stamps[i]);
                f[38 + 5*i] = (byte)turns[i];
            }
            f[89] = (byte)(cube.solved() ? 1 : 0);
        }
        return Wire.qySeal(f);
    }

    private void push(int code, int delta) {
        int n = Math.min(used, turns.length-1);
        System.arraycopy(turns, 0, turns, 1, n);
        System.arraycopy(times, 0, times, 1, n);
        System.arraycopy(stamps, 0, stamps, 1, n);
        used = n+1;
        turns[0] = code;
        times[0] = delta;
        stamps[0] = ticks;
    }

    private byte[] ganMove() {
        byte[] f = new byte[20];
        f[0] = 0x20;
        Wire.put(f, 4, 8, serial);
        for (int i = 0; i < 7; i++) {
            int k = i < used ? i : 0;
            Wire.put(f, 12+i*5, 5, turns[k]);
            Wire.put(f, 47+i*16, 16, times[k]);
        }
        return codec.encrypt(f);
    }

    private byte[] ganHistory(int opcode, int end, int count) {
        int start = (serial-end)&255;
        if (start >= used) return snapshot();
        count = Math.min(count, used-start);
        boolean timing = opcode == 6;
        byte[] f = new byte[20];
        Wire.put(f, 0, 4, opcode);
        Wire.put(f, 4, 8, end);
        Wire.put(f, 12, timing ? 4 : 5, count);
        for (int i = 0; i < count; i++) {
            if (timing) {
                f[2+i*2] = (byte)times[start+i];
                f[3+i*2] = (byte)(times[start+i] >>> 8);
            } else Wire.put(f, 17+i*5, 5, turns[start+i]);
        }
        return codec.encrypt(f);
    }

    private byte[] moyuMoves(int offset, int count) {
        if (pocket) {
            if (offset!=0 || count!=5) return snapshot();
            byte[] d=new byte[20];
            d[0]=(byte)0xa5; d[13]=(byte)serial;
            for(int i=0;i<6;i++) {
                Wire.put(d,8+16*i,16,i<used ? times[i] : 0);
                Wire.put(d,112+3*i,3,i<used ? turns[i] : 7);
            }
            return codec.encrypt(d);
        }
        if (count == 6 && offset+count > used) return snapshot();
        byte[] f = new byte[20];
        f[0] = (byte)(count == 5 ? 0xa5 : 0xa8);
        f[1+count*2] = (byte)(serial-offset);
        for (int i = 0; i < count && offset+i < used; i++) {
            Wire.put(f, 8+i*16, 16, times[offset+i]);
            Wire.put(f, 16+count*16+i*5, 5, turns[offset+i]);
        }
        return codec.encrypt(f);
    }

    List<byte[]> move(int face, int turn, long timeMs) {
        if (face < 0 || face >= 6 || turn < 0 || turn > 2) throw new IllegalArgumentException("move");
        List<byte[]> result = new ArrayList<>(2);
        if (pocket && face>=3) throw new IllegalArgumentException("unreported axis");
        int step = turn == 1 ? 0 : turn;
        for (int k = turn == 1 ? 2 : 1; k > 0; --k) {
            cube.move(face, step);
            serial = (serial + 1) & (pocket && gan ? 65535 : 255);
            int delta = lastMove < 0 ? 0 : (int)Math.max(0L, Math.min(65535L, timeMs-lastMove));
            lastMove = timeMs;
            if (pocket && gan) {
                ticks+=Math.max(1,delta);
                result.add(codec.encrypt(Pocket.ganMove(face,step,serial,ticks&0xffffffffL)));
            } else if (qiyi) {
                // The physical timeline can restart at zero on reconnect. Keep an
                // independent QiYi clock, including two turns in the same millisecond.
                int scaled = delta*8 + tickRemainder;
                tickRemainder = scaled%5;
                ticks += Math.max(1, scaled/5);
                int code = Wire.qyCode(face, step);
                result.add(qyFrame(3, code)); // QiYi history excludes the current turn
                push(code, delta);
                moved = true;
            } else {
                push(gan ? face*2 + (step == 2 ? 1 : 0) : pocket ? Pocket.myEncode(face,step) : Wire.moyuCode(face, step), delta);
                result.add(gan ? ganMove() : moyuMoves(0, 5));
            }
        }
        return result;
    }

    void movePublished(long now) {
        if (qiyi && cube.solved()) remember(now);
    }

    boolean validLength(int n) { return qiyi ? n >= 16 && n <= 96 && n%16 == 0 : n == 20; }

    private void gan251Info(List<byte[]> out) {
        // Identification of this virtual profile, not the donor cube.
        out.add(info());
        out.add(codec.encrypt(Pocket.ganRecord(0xfd,0,2)));
        out.add(codec.encrypt(Pocket.ganRecord(0xfe,0,0x10)));
        out.add(codec.encrypt(Pocket.ganRecord(0xfa,0,0xea,7,12,24)));
    }

    byte[] resetAck() {
        return pocket && gan ? codec.encrypt(Pocket.ganRecord(0xd2,1)) : null;
    }

    private Reply gan251Command(byte[] raw) {
        Reply r=new Reply();
        int op=raw[0]&255, len=raw[1]&255;
        if (op==0xdd && len==4 && raw[2]==0 && raw[3]==(byte)0xed) {
            ready=true; r.query=true; r.data.add(snapshot());
        } else if (op==0xdd && len==4 && raw[2]==0 && raw[3]==(byte)0xef) {
            r.data.add(power());
        } else if (op==0xdf && len==3) {
            gan251Info(r.data);
        } else if (op==0xd1 && len==4) {
            // Don't synthesize missing turns with a 3x3 history map.
            r.data.add(snapshot());
        } else if (ready && op==0xd2 && len==13 &&
                   Arrays.equals(GAN_SOLVED,Arrays.copyOfRange(raw,2,14)) &&
                   Arrays.equals(new byte[6],Arrays.copyOfRange(raw,14,20))) {
            r.reset=true;
        } else r.ignored=true;
        return r;
    }

    Reply command(byte[] data, long now) {
        Reply r = new Reply();
        if (data == null || !validLength(data.length)) { r.ignored=true; return r; }
        if (qiyi) {
            byte[] decoded = Wire.qyOpen(data);
            if (decoded == null) { r.ignored=true; return r; }
            int op = decoded[2] & 255;
            if (decoded.length == 21 && op == 0) {
                if (!ready) used = 0;
                r.data.add(info());
                ready = true;
                remember(now);
            } else if (decoded.length == 9 && op == 5) {
                r.query = true;
                r.data.add(refreshed(now, false));
            } else if (decoded.length == 38 && op == 4 && ready) {
                Cube sync = Wire.qyUnpack(decoded, 7);
                boolean equal = sync != null && sync.facelets().equals(cube.facelets());
                boolean echo = sync != null && sync.facelets().equals(qyEcho) &&
                        now-qySent >= 0 && now-qySent < (moved ? 300 : 800);
                if (equal && (echo || !sync.solved())) {
                    // Acknowledge the App's own echo without touching the physical cube.
                    r.data.add(qyFrame(4, 0));
                } else if (sync != null && sync.solved() && !echo) {
                    r.reset = true; // wait for consent and a verified physical readback
                } else r.data.add(echo ? snapshot() : refreshed(now, false));
            } else if (decoded.length != 9) r.ignored = true;
            return r;
        }
        byte[] raw = codec.decrypt(data);
        if (pocket && gan) return gan251Command(raw);
        int op = raw[0]&255;
        int end = raw[1]&255;
        int count = raw[2]&255;
        if (gan) {
            if (op == 4) { r.data.add(snapshot()); r.query = r.stateQuery = true; }
            else if (op == 5) r.data.add(info());
            else if (op == 9) { r.data.add(power()); r.query = true; }
            else if ((op == 6 || op == 7) && count > 0 && count <= (op == 6 ? 9 : 28)) {
                r.data.add(ganHistory(op,end,count));
            } else if (op == 10 && (raw[13]&0xf0)==0 &&
                    Arrays.equals(GAN_SOLVED, Arrays.copyOfRange(raw,1,13))) r.reset = true;
            else r.ignored = true;
        } else {
            switch (op) {
                case 0xa0: r.close = true; break;
                case 0xa1: sentInfo = true; r.infoQuery=true; r.data.add(info()); break;
                case 0xa2: {
                    if (pocket) {
                        // A virtual solved request can only calibrate locally or ask for consent.
                        Cube request=Pocket.readMy(raw);
                        if (ready && request!=null && request.solved()) r.reset=true;
                        else r.ignored=true;
                        break;
                    }
                    Cube requested = Wire.moyuUnpack(raw);
                    if (requested != null && requested.solved()) r.reset = true;
                    else if (requested != null && requested.facelets().equals(cube.facelets())) {
                        byte[] confirm = Wire.moyuState(cube,0);
                        confirm[0] = (byte)0xa2;
                        r.data.add(codec.encrypt(confirm));
                    } else r.ignored = true;
                    break;
                }
                case 0xa3:
                    if (!ready) used = 0;
                    ready = true; r.query = r.stateQuery = true; r.data.add(snapshot()); break;
                case 0xa4: sentPower = true; r.query = true; r.data.add(power()); break;
                case 0xa8:
                    r.historyFallback=pocket;
                    r.data.add(moyuMoves((serial-end)&255, 6)); break;
                case 0xac:
                    byte[] gyro = new byte[20]; gyro[0] = (byte)op;
                    if(pocket){
                        // Acknowledge the client's requested reporting state, including OFF.
                        poseBlocked=count==0;
                        r.my22Gyro=poseBlocked?0:1;
                        gyro[1]=1;gyro[2]=(byte)r.my22Gyro;
                    }else poseBlocked=count!=1;
                    r.data.add(codec.encrypt(gyro)); break;
                default: r.ignored = true;
            }
        }
        return r;
    }
}
