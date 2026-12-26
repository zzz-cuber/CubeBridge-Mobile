// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方. Three-layer GAN Gen4 peripheral.
// Packet reference: GANi4 fixture in poliva/smartcube-web-bluetooth (2077416d).
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One virtual 3x3. Its serial, time and history belong to this output only. */
final class GanFour extends LiveFrames {
    private static final int[] FACE = {2, 32, 8, 1, 16, 4};
    private static final int[] HISTORY = {1, 5, 3, 0, 4, 2};
    private static final byte[] SOLVED_REQUEST = {
        (byte)0xd2, 13, 5, 0x39, 0x77, 0, 0, 1, 0x23, 0x45, 0x67,
        (byte)0x89, (byte)0xab, 0, 0, 0, 0, 0, 0, 0
    };
    private final Wire.Codec wire;
    private final byte[] id;
    private final int[] history = new int[128];
    private int used, serial, level;
    private long stamp, previous = -1;
    private Cube cube;
    private boolean ready;

    GanFour(byte[] id, Cube initial, int battery) {
        if (initial.order != 3) throw new IllegalArgumentException("3x3 only");
        wire = Wire.gan(id, false);
        this.id = id.clone();
        cube = initial.copy();
        setBattery(battery);
    }

    void newSession() {
        ready = false;
        forgetHistory();
    }

    void forgetHistory() {
        used = 0;
        previous = -1;
    }

    boolean ready() { return ready; }
    boolean solved() { return cube.solved(); }

    boolean setBattery(int battery) {
        if (battery < 0 || battery > 100 || level == battery) return false;
        level = battery;
        return true;
    }

    boolean state(Cube value, int battery) {
        if (value.order != 3) throw new IllegalArgumentException("3x3 only");
        setBattery(battery);
        if (Arrays.equals(cube.ca, value.ca) && Arrays.equals(cube.ea, value.ea)) return false;
        cube = value.copy();
        forgetHistory();
        return true;
    }

    private static byte[] frame(int opcode, int length) {
        byte[] raw = new byte[20];
        raw[0] = (byte)opcode;
        raw[1] = (byte)length;
        return raw;
    }

    private byte[] seal(byte[] raw) {
        int crc = Wire.ccitt(raw, 0, 18);
        raw[18] = (byte)crc;
        raw[19] = (byte)(crc >>> 8);
        return wire.encrypt(raw);
    }

    private byte[] record(int opcode, int... values) {
        byte[] raw = frame(opcode, values.length);
        for (int i = 0; i < values.length; i++) raw[i + 2] = (byte)values[i];
        return seal(raw);
    }

    byte[] info() { return record(0xfc, 0, 'G', 'A', 'N', 'i', '4'); }
    byte[] power() { return record(0xef, 0, level); }
    // Only Virtual's user-confirmed, verified solved readback may emit this record.
    byte[] resetAck() { return record(0xd2, 1); }

    private void hardware(List<byte[]> replies) {
        // Use the virtual identity from our advertisement, never a physical cube ID.
        replies.add(record(0xff, 0, id[5], id[4], id[3], id[2], id[1], id[0]));
        // Emulated model metadata, matching the captured i4 report order.
        replies.add(record(0xfe, 0, 0x10));
        replies.add(record(0xfd, 0, 0x1c));
        replies.add(info());
        replies.add(record(0xfa, 0, 0xe9, 7, 12, 11));
        replies.add(record(0xf6, 0, 1, 0));
        replies.add(record(0xf5, 0, 0xe9, 7, 12, 11, 0x12, 0x33));
    }

    public byte[] snapshot() {
        byte[] raw = frame(0xed, 14);
        raw[2] = (byte)serial;
        raw[3] = (byte)(serial >>> 8);
        // The last permutations are implicit, but all 8 twists and 12 flips are sent.
        for (int i = 0; i < 8; i++) {
            if (i < 7) Wire.put(raw, 32 + 3*i, 3, cube.ca[i] & 7);
            Wire.put(raw, 53 + 2*i, 2, cube.ca[i] >>> 3);
        }
        for (int i = 0; i < 12; i++) {
            if (i < 11) Wire.put(raw, 69 + 4*i, 4, cube.ea[i] >>> 1);
            Wire.put(raw, 113 + i, 1, cube.ea[i] & 1);
        }
        return seal(raw);
    }

    byte[] refreshed(long now, boolean confirmReset) {
        if (confirmReset) forgetHistory();
        return snapshot();
    }

    public List<byte[]> initial(long now) {
        List<byte[]> result = new ArrayList<>(3);
        if (!ready) {
            forgetHistory();
            result.add(info());
            result.add(snapshot());
            result.add(power());
            ready = true;
        }
        return result;
    }

    byte[] pose(Attitude sample, long now) {
        if (sample == null || !ready) return null;
        byte[] raw = frame(0xec, 10);
        byte[] gan = sample.ganFrame();
        for (int i = 0; i < 4; i++)
            Wire.put(raw, 16 + 16*i, 16, Wire.get(gan, 4 + 16*i, 16));
        return seal(raw);
    }

    public List<byte[]> move(int face, int turn, long timeMs) {
        if (face < 0 || face >= 6 || turn < 0 || turn > 2) throw new IllegalArgumentException("move");
        List<byte[]> result = new ArrayList<>(2);
        int direction = turn == 2 ? 1 : 0;
        for (int n = turn == 1 ? 2 : 1; n > 0; n--) {
            cube.move(face, direction * 2);
            serial = (serial + 1) & 65535;
            history[serial & 127] = (HISTORY[face] << 1) | direction;
            used = Math.min(used + 1, history.length);
            // QiYi time can restart after a readback or coincide on a half-turn.
            long dt = previous < 0 ? 1 : Math.max(1, Math.min(0x7fffffffL, timeMs - previous));
            previous = timeMs;
            stamp = (stamp + dt) & 0xffffffffL;
            byte[] raw = frame(1, 7);
            for (int i = 0; i < 4; i++) raw[2+i] = (byte)(stamp >>> (8*i));
            raw[6] = (byte)serial;
            raw[7] = (byte)(serial >>> 8);
            raw[8] = (byte)(FACE[face] | (direction << 6));
            result.add(seal(raw));
        }
        return result;
    }

    private void history(List<byte[]> result, int end, int count) {
        // D1 uses low-byte serials and newest-first pairs. Never invent history
        // across a lost baseline, a subscription boundary or a correction.
        int age = (serial - end) & 255;
        if (age + count > used) {
            result.add(snapshot());
            return;
        }
        for (int offset = 0; offset < count; offset += 30) {
            int take = Math.min(30, count - offset);
            byte[] raw = frame(0xd1, 1 + take / 2);
            raw[2] = (byte)(end - offset);
            for (int i = 0; i < take; i++)
                Wire.put(raw, 24 + 4*i, 4, history[(end - offset - i) & 127]);
            result.add(seal(raw));
        }
    }

    OutputCodec.Reply command(byte[] data, long now) {
        OutputCodec.Reply reply = new OutputCodec.Reply();
        if (data == null || !validLength(data.length)) {
            reply.ignored = true;
            return reply;
        }
        byte[] raw = wire.decrypt(data);
        int op = raw[0] & 255;
        int len = raw[1] & 255;
        if (op == 0xdf && len == 3 && raw[2] == 0) {
            hardware(reply.data);
        } else if (op == 0xdd && len == 4 && raw[2] == 0 && (raw[3] & 255) == 0xed) {
            reply.query = reply.stateQuery = true;
            reply.data.add(snapshot());
        } else if (op == 0xdd && len == 4 && raw[2] == 0 && (raw[3] & 255) == 0xef) {
            reply.query = true;
            reply.data.add(power());
        } else if (op == 0xd1 && len == 4 && ready && raw[4] >= 2 && raw[4] <= 32 && (raw[4] & 1) == 0) {
            history(reply.data, raw[2] & 255, raw[4]);
        } else if (ready && Arrays.equals(raw, SOLVED_REQUEST)) {
            reply.reset = true;
        } else {
            reply.ignored = true;
        }
        return reply;
    }
}
