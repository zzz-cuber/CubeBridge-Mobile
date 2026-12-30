// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The cubebridge authors
// Port of bazingamc/cubebridge main/{gan_proto,cube_state}.c and
// douduidou/cubebridge main/{gan_profile,gan_proto}.c.
// 2026-12-26, CubeBridge Mobile / z的三次方: Java session, bounded history,
// consent-gated reset, iCarry / i3 profiles. See docs/gan-two-port.md.
// Distributed without warranty under GNU GPL version 3. See LICENSE.
package cn.cubebridge.mobile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Virtual three-layer Gen2 peripheral. One instance per advertised identity. */
final class GanTwo extends LiveFrames {
    static final String I3_NAME = "GANi30rb";
    private static final String CARRY_MODEL = "GAN356iC";
    private static final int LIVE = 7, MAX_MOVES = 28, MAX_TIMES = 9;
    private static final byte[] SOLVED_REQUEST = {
        10, 5, 0x39, 0x77, 0, 0, 1, 0x23, 0x45, 0x67,
        (byte)0x89, (byte)0xab, 0, 0, 0, 0, 0, 0, 0, 0
    };

    private final Wire.Codec wire;
    private final boolean i3;
    private final byte[] hardware;
    private Cube cube;
    private int level, serial, available;
    private boolean ready,realMotion;
    private long last;
    // Only the MY3 source supplies an accumulated interval from the start of
    // this physical session. Keep that clock distinct from per-host history.
    private boolean carryClock;
    void carryClock(long origin){
        if(i3 || ready || origin<0)throw new IllegalArgumentException("iCarry source clock");
        carryClock=true;last=origin;
    }
    // 32 divides 256: the same mask indexes the eight-bit serial at wrap.
    // Bits 0..4 are the move and 5..20 the elapsed milliseconds.
    private final int[] ring = new int[32];

    GanTwo(byte[] id, Cube initial, int battery) {
        this(id, initial, battery, false);
    }

    GanTwo(byte[] id, Cube initial, int battery, boolean i3) {
        if (initial.order != 3) throw new IllegalArgumentException("3x3 only");
        wire = Wire.gan(id, false);
        this.i3 = i3;
        hardware = (i3 ? I3_NAME : CARRY_MODEL).getBytes(StandardCharsets.US_ASCII);
        cube = initial.copy();
        setBattery(battery);
    }

    // The caller replaces the peripheral only between subscriptions. Keep the
    // physical position, not the outgoing serial or queue of the previous one.
    GanTwo withIdentity(byte[] address) {
        GanTwo next=new GanTwo(address,cube,level,i3);
        next.realMotion=realMotion;
        if(carryClock)next.carryClock(last);
        return next;
    }

    GanBridge.Notification inspectOutput(byte[] ownPacket) {
        return GanBridge.inspect(wire.decrypt(ownPacket),false);
    }

    void newSession() {
        ready = false;
        forgetHistory();
    }

    // A CCCD toggle by the same owner does not start a new physical stream.
    // A disconnect still calls newSession(), so the next owner gets no old turns.
    void pauseCarryNotifications(){
        if(!carryClock)throw new IllegalStateException("not a board-style session");
        ready=false;
    }

    void forgetHistory() {
        available = 0;
        if(!carryClock)last = 0;
    }

    boolean ready() { return ready; }
    boolean solved() { return cube.solved(); }

    boolean setBattery(int battery) {
        if (battery < 0 || battery > 100 || battery == level) return false;
        level = battery;
        return true;
    }

    boolean state(Cube value, int battery) {
        if (value.order != 3) throw new IllegalArgumentException("3x3 only");
        setBattery(battery);
        if (Arrays.equals(value.ca, cube.ca) && Arrays.equals(value.ea, cube.ea)) return false;
        cube = value.copy();
        forgetHistory();
        return true;
    }

    @Override byte[] motionInfo(){return i3?info():null;}
    @Override void sourceMotion(boolean enabled){realMotion=enabled;}
    byte[] info() {
        // Keep 05 hardware replies distinct from 01 live orientation for both profiles.
        byte[] raw = new byte[20];
        raw[0] = 0x50;
        raw[1] = 1;
        raw[2] = (byte)(i3 ? 0 : 1);
        raw[3] = 1;
        System.arraycopy(hardware, 0, raw, 5, 8);
        Wire.put(raw, 104, 1, i3 && realMotion ? 1 : 0);
        return wire.encrypt(raw);
    }

    byte[] power() {
        byte[] raw = new byte[20];
        raw[0] = (byte)0x90;
        raw[1] = (byte)level;
        return wire.encrypt(raw);
    }

    public byte[] snapshot() {
        // Wire.ganState already implements upstream's 7 corners / 11 edges.
        return wire.encrypt(Wire.ganState(cube, serial));
    }

    byte[] refreshed(long now, boolean confirmReset) {
        if (confirmReset) forgetHistory();
        return snapshot();
    }

    public List<byte[]> initial(long now) {
        List<byte[]> packets = new ArrayList<>(3);
        if (!ready) {
            // The board retains the current owner's history even while the
            // CCCD is off. Receivers with a fresh baseline start at its serial.
            if(!carryClock)forgetHistory();
            packets.add(info());
            packets.add(snapshot());
            packets.add(power());
            ready = true;
        }
        return packets;
    }

    byte[] pose(Attitude sample, long now) {
        if (!ready || sample == null) return null;
        // douduidou/gan_proto.c: the two orientation samples are at bits 4 and 80.
        // No angular velocity is available. Never set the capability bit here:
        // bit 104 is part of the second quaternion in a live orientation packet.
        byte[] raw = sample.ganFrame();
        for (int i = 0; i < 4; i++)
            Wire.put(raw, 80 + 16*i, 16, Wire.get(raw, 4 + 16*i, 16));
        raw[19] = (byte)0x8a;
        return wire.encrypt(raw);
    }

    private byte[] quarter(int face, int direction, long ms) {
        cube.move(face, direction * 2);
        int elapsed = carryClock
                ? (int)Math.min(65535L,ms<last?0:ms-last)
                : available==0 || ms<=last ? 1 : (int)Math.min(65535L,ms-last);
        last = ms;
        serial = (serial + 1) & 255;
        ring[serial & 31] = (elapsed << 5) | (face << 1) | direction;
        if (available < MAX_MOVES) available++;

        byte[] raw = new byte[20];
        Wire.put(raw, 0, 4, 2);
        Wire.put(raw, 4, 8, serial);
        for (int i = 0; i < LIVE; i++) {
            // Newest first. Receivers validate all seven slots, even on turn one.
            int event = ring[(serial - (i < available ? i : 0)) & 31];
            Wire.put(raw, 12 + 5*i, 5, event & 31);
            Wire.put(raw, 47 + 16*i, 16, event >>> 5);
        }
        return wire.encrypt(raw);
    }

    public List<byte[]> move(int face, int turn, long timeMs) {
        if (face < 0 || face >= 6 || turn < 0 || turn > 2) throw new IllegalArgumentException("move");
        // Publish the intermediate state and serial of a half turn, too.
        List<byte[]> result = new ArrayList<>(2);
        result.add(quarter(face, turn == 2 ? 1 : 0, timeMs));
        if (turn == 1) result.add(quarter(face, 0, timeMs));
        return result;
    }

    private byte[] history(int opcode, int end, int count) {
        int age = (serial - end) & 255;
        if (age >= available) return snapshot();
        count = Math.min(count, available - age);
        boolean timing = opcode == 6;
        byte[] raw = new byte[20];
        Wire.put(raw, 0, 4, opcode);
        Wire.put(raw, 4, 8, end);
        Wire.put(raw, 12, timing ? 4 : 5, count);
        for (int i = 0; i < count; i++) {
            int event = ring[(end - i) & 31];
            if (timing) {
                int delta = event >>> 5;
                raw[2 + 2*i] = (byte)delta;
                raw[3 + 2*i] = (byte)(delta >>> 8);
            } else Wire.put(raw, 17 + 5*i, 5, event & 31);
        }
        return wire.encrypt(raw);
    }

    OutputCodec.Reply command(byte[] packet, long now) {
        OutputCodec.Reply r = new OutputCodec.Reply();
        if (packet == null || !validLength(packet.length)) {
            r.ignored = true;
            return r;
        }
        byte[] raw = wire.decrypt(packet);
        int op = raw[0] & 255;
        switch (op) {
            case 4:
                r.query = r.stateQuery = true;
                r.data.add(snapshot());
                break;
            case 5:
                r.info=true;
                r.data.add(info());
                break;
            case 9:
                r.query = true;
                r.data.add(power());
                break;
            case 6:
            case 7:
                int count = raw[2] & 255;
                if (count == 0 || count > (op == 6 ? MAX_TIMES : MAX_MOVES)) r.ignored = true;
                else {r.history=true;r.data.add(history(op, raw[1] & 255, count));}
                break;
            case 10:
                // Request only. Virtual and RelayService require explicit confirmation
                // and a verified physical readback before the baseline is changed.
                if (ready && Arrays.equals(raw, SOLVED_REQUEST)) r.reset = true;
                else r.ignored = true;
                break;
            default:
                r.ignored = true;
        }
        return r;
    }
}
