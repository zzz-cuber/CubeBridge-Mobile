// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile, z的三次方, 2026-12-27.
// Adapted from Alex-Beng/GAN (25e1573b74432de084f9322a5a40cf386e2cfc5e),
// shared/src/protocol.rs and emu/src/ble.rs. See docs/qiyi16-port.md.
// Default change-frame policy follows zzz-cuber/qybridge (a61161e): one
// live turn with empty history. Optional history and sync guards adapted from
// CubeBridge3/main/{qy_proto,qiyi_gatt}.c,
// Copyright (C) 2026 The cubebridge authors, GPLv3.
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

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** QiYi SC peripheral for a live 3x3. Virtual owns BLE delivery and reset consent. */
final class QiyiBridge extends LiveFrames {
    private static final int HELLO = 2, CHANGE = 3, SYNC = 4, CURRENT = 5;
    // Alex Beng's build_move_qiyi: positions remain URFDLB, codes index LRDUFB.
    private static final int[] FACE = {3, 1, 4, 2, 0, 5};
    private static final int SLOT = 5, HISTORY = 11 * SLOT;
    private final byte[] past;
    private int head, ticks, level;
    private long lastMs, fraction;
    private boolean initialized, timed, solvedInBatch;
    private Cube cube, echoed;
    private long echoedAt;
    private boolean advanced;
    private int poseSeq;
    private long poseStart;

    QiyiBridge(byte[] id, Cube initial, int battery) {
        this(id, initial, battery, false);
    }

    QiyiBridge(byte[] id, Cube initial, int battery, boolean includeHistory) {
        past = includeHistory ? new byte[HISTORY] : null;
        // The displayed identity belongs to advertising, not to the SC state packet.
        if (initial.order != 3) throw new IllegalArgumentException("3x3 only");
        cube = initial.copy();
        setBattery(battery);
        newSession();
    }

    boolean ready() { return initialized; }
    boolean solved() { return cube.solved(); }
    boolean validLength(int n) { return n >= 16 && n <= 96 && (n & 15) == 0; }

    boolean setBattery(int value) {
        if (value < 0 || value > 100 || value == level) return false;
        level = value;
        return true;
    }

    private static boolean same(Cube a, Cube b) {
        return b != null && Arrays.equals(a.ca, b.ca) && Arrays.equals(a.ea, b.ea);
    }

    boolean state(Cube value, int battery) {
        if (value.order != 3) throw new IllegalArgumentException("3x3 only");
        setBattery(battery);
        if (same(value, cube)) return false;
        cube = value.copy();
        forgetHistory();
        return true;
    }

    void newSession() {
        initialized = false;
        poseSeq = 0;
        poseStart = -1;
        forgetHistory();
    }

    void forgetHistory() {
        // The device clock survives a re-read. No old turn may cross the boundary.
        if (past != null) Arrays.fill(past, (byte)0xff);
        head = 0;
        timed = advanced = solvedInBatch = false;
        echoed = null;
        fraction = 0;
    }

    private void remember(Cube published, long now) {
        echoed = published.copy();
        echoedAt = now;
        advanced = false;
    }

    private static void writeTime(byte[] dst, int pos, int stamp) {
        dst[pos] = (byte)(stamp >>> 24);
        dst[pos + 1] = (byte)(stamp >>> 16);
        dst[pos + 2] = (byte)(stamp >>> 8);
        dst[pos + 3] = (byte)stamp;
    }

    private void advanceClock(long ms) {
        // 1,600 ticks/s. Preserve a real pause, including pauses > 65,535 ms.
        // The receiver compares unsigned differences over a half-range. A
        // restarted source clock gets a fresh anchor on this virtual timeline.
        // 1 tick = 0.625 ms. For timing, keep even a split half turn
        // distinct when a receiver converts ticks to whole milliseconds.
        // The history compatibility mode keeps the original 1-tick step.
        int minimum = past == null ? 2 : 1;
        long elapsed = ms - lastMs;
        if (!timed || ms < lastMs || elapsed < 0 || elapsed > Integer.MAX_VALUE * 5L / 8) {
            ticks += minimum;
            fraction = 0;
        } else {
            // Equal-time turns (including split 180s) need distinct stamps.
            // Repay each borrowed tick on the next gap instead of drifting.
            long fifths = elapsed * 8 + fraction;
            long delta = Math.max(minimum, fifths / 5);
            ticks += (int)delta;
            fraction = fifths - delta * 5;
        }
        timed = true;
        lastMs = ms;
    }

    // Port of build_full_qiyi / build_move_qiyi. Wire.qyPack already supplies
    // the URFDLB-position, LRDUFB-color, low-nibble-first state conversion.
    private byte[] frame(int op, int code) {
        byte[] body = new byte[op == CHANGE ? 90 : 34];
        body[0] = (byte)op;
        writeTime(body, 1, ticks);
        Wire.qyPack(body, 5, cube);
        body[32] = (byte)code;
        body[33] = (byte)level;
        if (op == CHANGE) {
            // Never repeat a turn as a live action. In timing mode every
            // byte of the eleven slots (including the times) must be FF.
            if (past == null) {
                Arrays.fill(body, 34, 34 + HISTORY, (byte)0xff);
            } else {
                System.arraycopy(past, head, body, 34, HISTORY - head);
                System.arraycopy(past, 0, body, 34 + HISTORY - head, head);
            }
            body[89] = (byte)(solved() ? 1 : 0);
        }
        return Wire.qySeal(body);
    }

    public byte[] snapshot() { return frame(CURRENT, 0); }
    byte[] power() { return snapshot(); }

    private byte[] hello(long now) {
        if (!initialized) forgetHistory();
        initialized = true;
        remember(cube, now);
        return frame(HELLO, 0);
    }

    public List<byte[]> initial(long now) {
        if (initialized) return Collections.emptyList();
        return Collections.singletonList(hello(now));
    }

    byte[] refreshed(long now, boolean confirmReset) {
        boolean confirmed = confirmReset && solved();
        if (confirmed) forgetHistory();
        remember(cube, now);
        return frame(confirmed ? SYNC : CURRENT, 0);
    }

    private byte[] quarter(int face, int turn, long ms) {
        // emu/src/ble.rs: advance the real state before encoding the move.
        // Never send a second hello per turn, even at the end of a solve.
        cube.move(face, turn);
        advanceClock(ms);
        int code = (FACE[face] << 1) + (turn == 0 ? 2 : 1);
        byte[] packet = frame(CHANGE, code);
        if (past != null) {
            head = (head == 0 ? HISTORY : head) - SLOT;
            writeTime(past, head, ticks);
            past[head + 4] = (byte)code;
        }
        advanced = true;
        if (solved()) solvedInBatch = true;
        return packet;
    }

    public List<byte[]> move(int face, int turn, long timeMs) {
        if (face < 0 || face > 5 || turn < 0 || turn > 2) throw new IllegalArgumentException("move");
        solvedInBatch = false;
        if (turn == 1) return Arrays.asList(quarter(face, 0, timeMs), quarter(face, 0, timeMs));
        return Collections.singletonList(quarter(face, turn, timeMs));
    }

    void movePublished(long now) {
        if (!solvedInBatch) return;
        // A split half turn can pass through solved and leave it immediately.
        // The App may echo that intermediate notification after the next step.
        if (solved()) remember(cube, now);
        else {
            remember(new Cube(), now);
            advanced = true;
        }
        solvedInBatch = false;
    }

    byte[] pose(Attitude sample, long now) {
        if (!initialized || sample == null) return null;
        if (poseStart < 0) poseStart = now;
        long stamp = Math.max(0L, now - poseStart) * 8 / 5;
        byte[] data = Wire.qySensor(sample.qiyiFrame(poseSeq, stamp, level));
        poseSeq = (poseSeq + 1) % 100;
        return data;
    }

    OutputCodec.Reply command(byte[] packet, long now) {
        OutputCodec.Reply result = new OutputCodec.Reply();
        byte[] msg = packet == null || !validLength(packet.length) ? null : Wire.qyOpen(packet);
        if (msg == null || packet.length != ((msg.length + 15) & ~15)) {
            result.ignored = true;
            return result;
        }
        int op = msg[2] & 255;
        if (op == 0 && msg.length == 21) {
            result.hello=true;
            result.data.add(hello(now));
        } else if (op == CURRENT && msg.length == 9) {
            result.query = true;
            result.data.add(refreshed(now, false));
        } else if (msg.length == 9 && (op == HELLO || op == CHANGE)) {
            result.passive = true; // ACKs do not generate another ACK.
            result.turnAck = op == CHANGE;
        } else if (op == SYNC && msg.length == 38 && initialized) {
            sync(result, Wire.qyUnpack(msg, 7), now);
        } else result.ignored = true;
        return result;
    }

    private void sync(OutputCodec.Reply result, Cube request, long now) {
        if (request == null) {
            result.data.add(snapshot());
            return;
        }
        long age = now - echoedAt;
        boolean echo = age >= 0 && age < (advanced ? 300 : 800) && same(request, echoed);
        if (same(request, cube) && (echo || !request.solved())) {
            result.data.add(frame(SYNC, 0));
        } else if (!echo && request.solved()) {
            // Only signal the UI. Virtual confirms after consent and readback.
            result.reset = true;
        } else {
            // Never replace the actual position with a stale or foreign pattern.
            result.data.add(echo ? snapshot() : refreshed(now, false));
        }
    }
}
