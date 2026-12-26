// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.List;

/** Gen4 compatibility mode. Includes GANi4 ED/FC/EF vectors from the public
 * smartcube-web-bluetooth fixture, with a separate, synthetic virtual ID. */
public final class GanFourTests {
    private static final byte[] ID = Wire.mac("C0:00:00:12:34:56");
    private static final Wire.Codec WIRE = Wire.gan(ID, false);

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static byte[] open(byte[] packet) {
        byte[] raw = WIRE.decrypt(packet);
        check(raw.length == 20 && Wire.ccitt(raw, 0, 18) ==
                ((raw[18] & 255) | (raw[19] & 255) << 8), "record checksum");
        return raw;
    }

    private static byte[] request(int... prefix) {
        byte[] data = new byte[20];
        for (int i = 0; i < prefix.length; i++) data[i] = (byte)prefix[i];
        return WIRE.encrypt(data);
    }

    private static void matches(byte[] packet, String expected) {
        byte[] raw = open(packet);
        for (int i = 0; i < raw.length; i++)
            check((raw[i] & 255) == Integer.parseInt(expected.substring(i*2, i*2+2),16),
                    "GANi4 reference mismatch at byte " + i + " for " + expected);
    }

    private static void capturedVectors() {
        GanFour out = new GanFour(ID, new Cube(), 37);
        for (int i = 0; i < 5; i++) out.move(0, 0, i);
        out.state(new Cube(), 37);
        List<byte[]> initial = out.initial(0);
        check(initial.size() == 3 && out.initial(1).isEmpty(), "one baseline");
        matches(initial.get(0), "fc060047414e69340000000000000000000013e4");
        matches(initial.get(1), "ed0e05000539700000091a2b3c4d0000000086b8");
        matches(initial.get(2), "ef0200250000000000000000000000000000d024");
        out.move(1, 0, 0);
        out.move(0, 0, 172);
        matches(out.snapshot(), "ed0e070010af730211c095ab3a4d00000000b0ea");
    }

    private static void controls() {
        GanFour out = new GanFour(ID, new Cube(), 56);
        InputCodec app = new InputCodec("gan", 4, ID, false);
        List<byte[]> commands = app.begin();
        out.initial(0);
        OutputCodec.Reply hardware = out.command(commands.get(0), 0);
        int[] types = {0xff, 0xfe, 0xfd, 0xfc, 0xfa, 0xf6, 0xf5};
        check(!hardware.ignored && hardware.data.size() == types.length, "hardware count");
        for (int i = 0; i < types.length; i++) {
            byte[] frame = hardware.data.get(i);
            byte[] raw = open(frame);
            check((raw[0] & 255) == types[i], "hardware order");
            if (i == 0) for (int j = 0; j < 6; j++)
                check(raw[3+j] == ID[5-j], "virtual identity");
            InputCodec.Batch response = app.feed(frame);
            if (i == 3) check("GANi4".equals(response.hardware), "model");
        }
        OutputCodec.Reply state = out.command(commands.get(1), 0);
        check(state.query && state.stateQuery && app.feed(state.data.get(0)).state.solved(), "state");
        OutputCodec.Reply battery = out.command(commands.get(2), 0);
        check(battery.query && !battery.stateQuery && app.feed(battery.data.get(0)).battery == 56, "power");
        byte[] orientation = new byte[20];
        orientation[0] = 0x10;
        Wire.put(orientation, 4, 16, 32767);
        Attitude q = app.feed(out.pose(Attitude.gan(orientation, 4), 0)).pose;
        check(q != null && q.w == 1 && app.anchor() == 0, "orientation is not a turn");
        byte[] reset = app.reset();
        check(out.command(reset, 0).reset && out.command(reset, 0).data.isEmpty(), "reset requires approval");
        byte[] incorrect = WIRE.decrypt(reset);
        incorrect[19] = 1;
        OutputCodec.Reply bad = out.command(WIRE.encrypt(incorrect), 0);
        check(!bad.reset && bad.ignored && bad.data.isEmpty(), "no approximate reset match");
        check(out.command(request(0xdd, 4, 0, 0xee), 0).ignored &&
                out.command(new byte[19], 0).ignored, "reject unknown commands");
        check((open(out.resetAck())[0] & 255) == 0xd2, "reset result");
        out.newSession();
        check(!out.ready() && out.command(reset, 0).ignored, "no reset before initial state");
    }

    private static void commandFamilies() {
        GanFour out = new GanFour(ID, new Cube(), 63);
        // No history can be requested before a session is established.
        check(out.command(request(0xd1,4,1,0,2,0), 0).ignored, "pre-session history");
        out.initial(0);
        out.move(5, 2, 7);
        byte[] before = out.snapshot();
        // Synthetic non-zero field values exercise the command dispatch in
        // Alex-Beng/GAN. They are not a capture from the tester's phone.
        for (int field : new int[]{0, 1, 7, 128, 255}) {
            OutputCodec.Reply hw = out.command(request(0xdf,3,field), 1);
            check(!hw.ignored && !hw.passive && hw.data.size() == 7 &&
                    Arrays.equals(hw.data.get(3), out.info()), "hardware field " + field);
            OutputCodec.Reply state = out.command(request(0xdd,4,field,0xed), 2);
            check(!state.ignored && !state.passive && state.stateQuery && state.query &&
                    state.data.size() == 1 && Arrays.equals(state.data.get(0), before),
                    "facelets field " + field);
            OutputCodec.Reply power = out.command(request(0xdd,4,field,0xef), 3);
            check(!power.ignored && !power.passive && !power.stateQuery && power.query &&
                    power.data.size() == 1 && Arrays.equals(power.data.get(0), out.power()),
                    "battery field " + field);
        }
        for (int family : new int[]{0xd3,0xd4,0xf0,0x11,0x04}) {
            OutputCodec.Reply receipt = out.command(request(family,1,0x7b), 4);
            check(receipt.passive && !receipt.ignored && !receipt.query && !receipt.stateQuery &&
                    !receipt.reset && !receipt.close && receipt.data.isEmpty(), "passive " + family);
            check(out.command(request(family,2,0x7b), 4).ignored &&
                    out.command(request(family,1,0x7b,1), 4).ignored, "malformed passive");
        }
        for (byte[] packet : new byte[][] {
            null, new byte[21], request(0xdc,4), request(0xdf,4), request(0xdd,3,1,0xed),
            request(0xdd,4,7,0xec), request(0xd2,13), request(0xd1,4,3,0,1,0),
            request(0xd1,4,3,0,0,0), request(0xd1,4,3,0,3,0), request(0xd1,4,3,0,34,0),
            request(0xd1,4,3,0,2,1), request(0x66,1), request(0,0)
        }) {
            OutputCodec.Reply r = out.command(packet, 5);
            check(r.ignored && !r.passive && !r.query && !r.stateQuery &&
                    !r.reset && !r.close && r.data.isEmpty(), "unknown or malformed");
        }
        check(Arrays.equals(before, out.snapshot()), "reading never changes facelets or serial");
    }

    private static void identityBeforeSubscription() {
        GanFour current = new GanFour(ID, new Cube(), 21);
        current.move(1, 2, 0);
        byte[] nextId = Wire.mac("C0:00:00:67:89:AB");
        InputCodec receiver = new InputCodec("gan", 4, nextId, false);
        List<byte[]> commands = receiver.begin();
        GanFour next = current.withIdentity(nextId);
        check(!next.ready(), "new identity has no subscription");
        current.move(1, 0, 1);
        current.setBattery(80);
        check(current.solved() && !next.solved(), "independent position");
        Cube expected = new Cube();
        expected.move(1, 2);
        List<byte[]> baseline = next.initial(2);
        check("GANi4".equals(receiver.feed(baseline.get(0)).hardware), "identity model");
        check(expected.facelets().equals(receiver.feed(baseline.get(1)).state.facelets()), "identity state");
        check(receiver.feed(baseline.get(2)).battery == 21, "identity level");
        Arrays.fill(nextId, (byte)0);
        byte[] info = next.command(commands.get(0), 3).data.get(0);
        Wire.Codec other = Wire.gan(Wire.mac("C0:00:00:67:89:AB"), false);
        byte[] report = other.decrypt(info);
        check((report[0] & 255) == 0xff && (report[3] & 255) == 0xab, "independent report ID");
    }

    private static void historyPairs() {
        GanFour out = new GanFour(ID, new Cube(), 99);
        out.initial(0);
        // Even and odd sequences, all six faces and both directions.
        int[] mask = {2,10,6,0,8,4};
        for (int i = 0; i < 288; i++) out.move(i/2%6, (i&1)*2, i*50L);
        List<byte[]> frames = out.command(request(0xd1,4,31,1,32,0), 0).data;
        check(frames.size() == 2, "16-bit request starting at 287");
        int step = 287;
        for (byte[] data : frames) {
            byte[] raw = open(data);
            check((raw[0]&255) == 0xd1 && (raw[2]&255) == (step&255), "history start");
            for (int i = 0; i < (raw[1]-1)*2; i++, step--) {
                int expected = mask[(step-1)/2%6] | ((step-1)&1);
                check(Wire.get(raw, 24+4*i, 4) == expected, "D1 pair order");
            }
        }
        check(step == 255, "all history steps present");
        check(Arrays.equals(out.command(request(0xd1,4,31,2,2,0),0).data.get(0), out.snapshot()),
                "do not substitute newer low-byte collision for unknown full step");
        out.state(new Cube(), 90);
        out.forgetHistory();
        check(Arrays.equals(out.command(request(0xd1,4,31,0,2,0),0).data.get(0), out.snapshot()),
                "reset history boundary");
    }

    private static void turns() {
        GanFour out = new GanFour(ID, new Cube(), 88);
        InputCodec app = new InputCodec("gan", 4, ID, false);
        for (byte[] packet : out.initial(0)) app.feed(packet);
        Cube expected = new Cube();
        int[] masks = {2, 32, 8, 1, 16, 4};
        for (int i = 1; i <= 1200; i++) {
            int face = (i*5 + i/12) % 6, turn = ((i/6) & 1)*2;
            expected.move(face, turn);
            byte[] packet = out.move(face, turn, 50L*i).get(0);
            byte[] raw = open(packet);
            check(raw[0] == 1 && raw[1] == 7 && ((raw[6]&255) | (raw[7]&255)<<8) == i &&
                    raw[8] == (masks[face] | (turn<<5)), "live code and serial");
            // Skip a step near serial wrap. D1 must recover exactly one missing action.
            if (i == 255) continue;
            InputCodec.Batch b = app.feed(packet);
            if (i == 256) {
                check(app.missing() && b.moves.isEmpty(), "gap");
                OutputCodec.Reply history = out.command(app.historyRequest(), i);
                check(history.data.size() == 1 && (open(history.data.get(0))[0]&255) == 0xd1, "history");
                b = app.feed(history.data.get(0));
                check(b.moves.size() == 2 && !app.missing(), "history gap repaired");
            } else check(b.moves.size() == 1, "single turn");
            InputCodec.Move last = b.moves.get(b.moves.size()-1);
            check(last.face == face && last.turn == turn && last.timeMs == (i-1)*50L, "direction and time");
            byte[] snapshot = open(out.snapshot());
            check(Wire.get(snapshot, 67, 2) == (expected.ca[7] >>> 3) &&
                    Wire.get(snapshot, 124, 1) == (expected.ea[11] & 1), "final twist and flip");
            app.stateRequest();
            check(expected.facelets().equals(app.feed(out.snapshot()).state.facelets()), "matching position");
        }
        byte[] history = request(0xd1, 4, 1199 & 255, 0, 32);
        List<byte[]> parts = out.command(history, 0).data;
        check(parts.size() == 2 && open(parts.get(0))[1] == 16 && open(parts.get(1))[1] == 2, "split D1");
        out.newSession();
        out.initial(0);
        check(Arrays.equals(out.command(history, 0).data.get(0), out.snapshot()), "no stale history");
        List<byte[]> twice = out.move(1, 1, 40);
        check(twice.size() == 2 && open(twice.get(0))[2] != open(twice.get(1))[2], "split half turn");
    }

    public static void main(String[] args) {
        capturedVectors();
        controls();
        commandFamilies();
        identityBeforeSubscription();
        historyPairs();
        turns();
        System.out.println("GAN Gen4 output PASS: i4 vectors, indexed queries, passive and invalid controls, identity, 1200 turns at simulated 20 TPS, D1, resubscribe");
    }
}
