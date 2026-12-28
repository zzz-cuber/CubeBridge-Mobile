// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方. Independent Java MY32 peripheral.
// Protocol behavior: hjleva (碧绿小兔), G2M Bridge V1.1 d0496d137f,
// BridgeProtocol.kt and MainActivity.kt. Receiver cross-check: bazingamc,
// cubebridge 0dfcb2a9d0, main/cube_client.c. See docs/moyu16-port.md.
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.List;

/** A single three-layer MY32 stream, independent of the physical cube brand.
 * Virtual owns subscription timing, ordered delivery and user confirmation. */
final class MoyuBridge extends LiveFrames {
    private static final int INFO = 0xa1, SYNC = 0xa2, STATE = 0xa3, POWER = 0xa4;
    private static final int TURN = 0xa5, HISTORY = 0xa8, SENSOR = 0xac;
    private static final int SLOTS = 5, RESEND = 6, DEPTH = 28;
    // Preserve the G2M MY32 name and version. In the WCU 2.0.15 layout the
    // trailer is live status, not an immutable part of the model number.
    private static final byte[] IDENTITY = {
        (byte)INFO, 'W','C','U','_','M','Y','3','2',
        2, 1, 2, 12, 0, 0, 0, 0, 0, 0, 0
    };
    private final Wire.Codec wire;
    // Keep a bounded history beyond A5 for explicit A8 requests. A ring index
    // must not be derived from the 8-bit serial (256 is not a multiple of 28).
    private final int[] codes = new int[DEPTH], intervals = new int[DEPTH];
    private int next, available, serial, level, lastCode;
    private boolean realMotion;
    private long previous;
    private Cube cube;
    private boolean sentInfo, sentPower, streaming, sensorEnabled = true;

    MoyuBridge(byte[] id, Cube initial, int battery) {
        requireThree(initial);
        wire = Wire.moyu(id);
        cube = initial.copy();
        setBattery(battery);
    }

    private static void requireThree(Cube value) {
        if (value == null || value.order != 3) throw new IllegalArgumentException("MY32 needs 3x3");
    }

    @Override void newSession() {
        streaming = sentInfo = sentPower = false;
        sensorEnabled = true;
        forgetHistory();
    }

    @Override void forgetHistory() {
        next = available = 0;
    }

    @Override boolean ready() { return streaming; }
    @Override boolean solved() { return cube.solved(); }

    @Override boolean setBattery(int battery) {
        if (battery < 0 || battery > 100 || level == battery) return false;
        level = battery;
        return true;
    }

    @Override boolean state(Cube value, int battery) {
        requireThree(value);
        setBattery(battery);
        if (cube.facelets().equals(value.facelets())) return false;
        cube = value.copy();
        lastCode=0;
        forgetHistory();
        return true;
    }

    @Override public byte[] snapshot() {
        // Wire uses G2M's FBUDLR face/color order and skips all six centers.
        return wire.encrypt(Wire.moyuState(cube, serial));
    }

    @Override byte[] motionInfo(){return information();}
    boolean needsInfo(){return !sentInfo;}
    @Override void sourceMotion(boolean enabled){realMotion=enabled;}

    private byte[] information(){
        byte[] b=IDENTITY.clone();
        // Observed in public MY32 traces with AB: 01100. MY33 without AB:
        // 00000. Never assert an outage or substitute a neutral quaternion.
        Wire.put(b,104,5,realMotion && sensorEnabled?12:0);
        Wire.put(b,109,8,serial);
        Wire.put(b,117,5,lastCode);
        return wire.encrypt(b);
    }

    private byte[] baseline() {
        // Turns before the first A3 are already included in this state.
        // A repeated A3 must neither rewind the cube nor replay its history.
        if (!streaming) forgetHistory();
        streaming = true;
        return snapshot();
    }

    @Override byte[] power() {
        byte[] b = new byte[20];
        b[0] = (byte)POWER;
        b[1] = (byte)level;
        return wire.encrypt(b);
    }

    @Override public List<byte[]> initial(long now) {
        // A first turn also seals the PRE-turn A3 before advancing the serial.
        List<byte[]> packets = new ArrayList<>(3);
        if (!streaming) {
            if (!sentInfo) packets.add(information());
            packets.add(baseline());
            if (!sentPower) packets.add(power());
        }
        return packets;
    }

    @Override byte[] pose(Attitude value, long now) {
        if (!streaming || !sensorEnabled || value == null) return null;
        realMotion=true;
        // The G2M axis conversion and MY32 storage convention compose to
        // w,x,y,z in our normalized frame. Avoid applying the rotation twice.
        return wire.encrypt(value.moyuFrame());
    }

    private byte[] turnFrame(int age, int slots) {
        byte[] b = new byte[20];
        b[0] = (byte)(slots == SLOTS ? TURN : HISTORY);
        int seqByte = 1 + slots * 2;
        b[seqByte] = (byte)(serial - age);
        int n = Math.min(available - age, slots);
        for (int i = 0; i < n; ++i) {
            int index = (next + DEPTH - 1 - age - i) % DEPTH;
            b[1 + i*2] = (byte)(intervals[index] >>> 8);
            b[2 + i*2] = (byte)intervals[index];
            Wire.put(b, (seqByte + 1)*8 + i*5, 5, codes[index]);
        }
        return wire.encrypt(b);
    }

    private byte[] quarter(int face, int direction, int elapsed) {
        cube.move(face, direction);
        serial = (serial + 1) & 255;
        codes[next] = lastCode = Wire.moyuCode(face, direction);
        intervals[next] = elapsed;
        next = (next + 1) % DEPTH;
        if (available < DEPTH) ++available;
        return turnFrame(0, SLOTS);
    }

    @Override public List<byte[]> move(int face, int turn, long timeMs) {
        if (face < 0 || face > 5 || turn < 0 || turn > 2) throw new IllegalArgumentException("move");
        int elapsed = 1;
        if (available > 0 && timeMs > previous) {
            long delta = timeMs - previous;
            elapsed = delta < 0 ? 65535 : (int)Math.min(65535, delta);
        }
        previous = timeMs;
        List<byte[]> frames = new ArrayList<>(turn == 1 ? 2 : 1);
        if (turn == 1) {
            // An A5 reader consumes the serial difference. Two slots need
            // two serials, including on 255 -> 0 and in fast mode.
            int first = Math.max(1, elapsed / 2);
            frames.add(quarter(face, 0, first));
            frames.add(quarter(face, 0, Math.max(1, elapsed - first)));
        } else {
            frames.add(quarter(face, turn, elapsed));
        }
        return frames;
    }

    private byte[] syncAck() {
        byte[] b = Wire.moyuState(cube, 0);
        b[0] = (byte)SYNC;
        return wire.encrypt(b);
    }

    @Override byte[] refreshed(long now, boolean confirmReset) {
        return confirmReset && solved() ? syncAck() : snapshot();
    }

    @Override OutputCodec.Reply command(byte[] bytes, long now) {
        OutputCodec.Reply result = new OutputCodec.Reply();
        if (bytes == null || !validLength(bytes.length)) {
            result.ignored = true;
            return result;
        }
        byte[] request = wire.decrypt(bytes);
        switch (request[0] & 255) {
            case 0xa0:
                result.close = true;
                break;
            case INFO:
                result.info = sentInfo = true;
                result.data.add(information());
                break;
            case STATE:
                result.query = result.stateQuery = true;
                result.data.add(baseline());
                break;
            case POWER:
                sentPower = result.query = true;
                result.data.add(power());
                break;
            case SENSOR:
                if((request[1]!=0 && request[1]!=1) || (request[2]!=0 && request[2]!=1)){
                    result.ignored=true;
                    break;
                }
                sensorEnabled = request[2] != 0;
                result.sensor = sensorEnabled ? 1 : 0;
                byte[] ack = new byte[20];
                ack[0] = (byte)SENSOR;
                ack[1] = 1;
                ack[2] = (byte)(sensorEnabled ? 1 : 0);
                result.data.add(wire.encrypt(ack));
                break;
            case 0xad:
            case 0xae:
                result.localOnly=(request[0]&255)==0xad?"RENAME_IGNORED":"SOLVING_IGNORED";
                result.ignored=true;
                break;
            case HISTORY:
                result.history=true;
                int age = (serial - (request[1] & 255)) & 255;
                result.data.add(streaming && age + RESEND <= available ?
                        turnFrame(age, RESEND) : snapshot());
                break;
            case SYNC:
                Cube requested = Wire.moyuUnpack(request);
                if (!streaming || requested == null) result.ignored = true;
                else if (requested.solved()) {
                    if(request[19]==0)result.reset=true;
                    else result.ignored=true;
                }
                else if (requested.facelets().equals(cube.facelets())) result.data.add(syncAck());
                else result.ignored = true;
                break;
            default:
                result.ignored = true;
        }
        return result;
    }
}
