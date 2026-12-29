// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方. Three-layer GAN Gen4 peripheral.
// 2026-12-26: Android port of Gen4 sections in shared/src/protocol.rs
// and the request dispatcher in proxy/src/server.rs, Alex-Beng/GAN
// 25e1573b74432de084f9322a5a40cf386e2cfc5e. See docs/gan-four-port.md.
// Packet reference: GANi4 fixture in poliva/smartcube-web-bluetooth (2077416d).
/*
 * MIT License
 *
 * Copyright (c) 2026 Alex Beng
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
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
    // Store the source face and direction once. The live and history records
    // encode a face in different ways. Encode in the appropriate writer only.
    private final byte[] history = new byte[128];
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

    GanFour withIdentity(byte[] address) {
        return new GanFour(address, cube, level);
    }

    GanBridge.Notification inspectOutput(byte[] ownPacket) {
        return GanBridge.inspect(wire.decrypt(ownPacket),true);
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

    // One i4 record in the fixed 20-byte envelope found in the public capture.
    // In this envelope the length covers payload only, not padding or CRC.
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

    private static void little16(byte[] raw, int offset, int n) {
        raw[offset] = (byte)n;
        raw[offset + 1] = (byte)(n >>> 8);
    }

    // The report index is a separate octet in build_hardware_multi and
    // build_battery. The reference GANi4 emits index zero on each report.
    private byte[] report(int opcode, int... values) {
        byte[] raw = frame(opcode, 1 + values.length);
        raw[2] = 0;
        for (int i = 0; i < values.length; i++) raw[i + 3] = (byte)values[i];
        return seal(raw);
    }

    byte[] info() { return report(0xfc, 'G', 'A', 'N', 'i', '4'); }
    byte[] power() { return report(0xef, level); }
    // Only Virtual's user-confirmed, verified solved readback may emit this record.
    byte[] resetAck() {
        byte[] raw = frame(0xd2, 1);
        raw[2] = 1;
        return seal(raw);
    }

    private void hardware(List<byte[]> replies) {
        // Use the virtual identity from our advertisement, never a physical cube ID.
        byte[] address = frame(0xff, 7);
        for (int i = 0; i < 6; i++) address[3+i] = id[5-i];
        replies.add(seal(address));
        // Emulated model metadata, matching the captured i4 report order.
        replies.add(report(0xfe, 0x10));
        replies.add(report(0xfd, 0x1c));
        replies.add(info());
        replies.add(report(0xfa, 0xe9, 7, 12, 11));
        replies.add(report(0xf6, 1, 0));
        replies.add(report(0xf5, 0xe9, 7, 12, 11, 0x12, 0x33));
    }

    public byte[] snapshot() {
        byte[] raw = frame(0xed, 14);
        little16(raw, 2, serial);
        writeState(raw, 32, cube);
        return seal(raw);
    }

    // v3_write_state: 7 permutations, 8 twists, 11 permutations, 12 flips.
    // Wire.put writes MSB first. Three alignment bits in the last byte stay zero.
    private static void writeState(byte[] raw, int bit, Cube state) {
        for (int i = 0; i < 7;  i++, bit += 3) Wire.put(raw, bit, 3, state.ca[i] & 7);
        for (int i = 0; i < 8;  i++, bit += 2) Wire.put(raw, bit, 2, state.ca[i] >>> 3);
        for (int i = 0; i < 11; i++, bit += 4) Wire.put(raw, bit, 4, state.ea[i] >>> 1);
        for (int i = 0; i < 12; i++, bit++)     Wire.put(raw, bit, 1, state.ea[i] & 1);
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
            history[serial & 127] = (byte)((face << 1) | direction);
            used = Math.min(used + 1, history.length);
            // QiYi time can restart after a readback or coincide on a half-turn.
            long dt = previous < 0 ? 1 : Math.max(1, Math.min(0x7fffffffL, timeMs - previous));
            previous = timeMs;
            stamp = (stamp + dt) & 0xffffffffL;
            result.add(buildMove(history[serial & 127]));
        }
        return result;
    }

    private byte[] buildMove(int move) {
        byte[] raw = frame(1, 7);
        little16(raw, 2, (int)stamp);
        little16(raw, 4, (int)(stamp >>> 16));
        little16(raw, 6, serial);
        raw[8] = (byte)(((move & 1) << 6) | FACE[move >>> 1]);
        return seal(raw);
    }

    private int historyCode(int index) {
        int move = history[index & 127];
        return (HISTORY[move >>> 1] << 1) | (move & 1);
    }

    private void history(List<byte[]> result, int end, int count) {
        // D1 uses low-byte serials and newest-first pairs. Never invent history
        // across a lost baseline, a subscription boundary or a correction.
        int age = (serial - end) & (end > 255 ? 65535 : 255);
        if (age + count > used) {
            result.add(snapshot());
            return;
        }
        for (int offset = 0; offset < count; offset += 30) {
            int take = Math.min(30, count - offset);
            byte[] raw = frame(0xd1, 1 + take / 2);
            raw[2] = (byte)(end - offset);
            // build_move_history: pairs are newest first, high nibble first.
            // i4 readers derive the pair count from length. No extra count byte.
            for (int i = 0; i < take; i += 2) {
                int step = end - offset - i;
                raw[3 + i/2] = (byte)((historyCode(step) << 4) | historyCode(step - 1));
            }
            result.add(seal(raw));
        }
    }

    // Android adaptation of parse_command_type. The third byte of DD/DF
    // requests is not a fixed part of their command discriminator.
    private enum Request { HARDWARE, FACELETS, BATTERY, HISTORY, RESET, PASSIVE, UNKNOWN }

    private static Request parse(byte[] raw) {
        int command = ((raw[0] & 255) << 8) | (raw[1] & 255);
        switch (command) {
            case 0xdf03:
                return Request.HARDWARE;
            case 0xdd04:
                switch (raw[3] & 255) {
                    case 0xed: return Request.FACELETS;
                    case 0xef: return Request.BATTERY;
                    default: return Request.UNKNOWN;
                }
            case 0xd104:
                int count = raw[4] & 255;
                return raw[5] == 0 && count >= 2 && count <= 32 && (count & 1) == 0
                        ? Request.HISTORY : Request.UNKNOWN;
            case 0xd20d:
                // No arbitrary facelet write and no implicit reset.
                return Arrays.equals(raw, SOLVED_REQUEST) ? Request.RESET : Request.UNKNOWN;
            case 0xd301:
            case 0xd401:
            case 0xf001:
            case 0x1101:
            case 0x0401:
                // Only the single-field, zero-padded form. A passive record
                // neither acknowledges a query nor changes any session state.
                for (int i = 3; i < raw.length; ++i) if (raw[i] != 0) return Request.UNKNOWN;
                return Request.PASSIVE;
            default:
                return Request.UNKNOWN;
        }
    }

    OutputCodec.Reply command(byte[] data, long now) {
        OutputCodec.Reply reply = new OutputCodec.Reply();
        if (data == null || !validLength(data.length)) {
            reply.ignored = true;
            return reply;
        }
        byte[] raw = wire.decrypt(data);
        switch (parse(raw)) {
            case HARDWARE:
                reply.info=true;
                hardware(reply.data);
                break;
            case FACELETS:
                reply.query = reply.stateQuery = true;
                reply.data.add(snapshot());
                break;
            case BATTERY:
                reply.query = true;
                reply.data.add(power());
                break;
            case HISTORY:
                if (ready) {
                    reply.history=true;
                    history(reply.data, (raw[2] & 255) | ((raw[3] & 255) << 8), raw[4] & 255);
                }
                else reply.ignored = true;
                break;
            case RESET:
                reply.reset = ready;
                reply.ignored = !ready;
                break;
            case PASSIVE:
                reply.passive = true;
                break;
            default:
                reply.ignored = true;
        }
        return reply;
    }
}
