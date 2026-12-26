// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile / z的三次方. Synthetic transport and receiver fixtures.
package cn.cubebridge.mobile;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public final class GanTwoTests {
    private static final byte[] ID = Wire.mac("C2:00:00:12:34:56");
    private static final Wire.Codec WIRE = Wire.gan(ID, false);

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static byte[] request(int... prefix) {
        byte[] raw = new byte[20];
        for (int i = 0; i < prefix.length; i++) raw[i] = (byte)prefix[i];
        return WIRE.encrypt(raw);
    }

    private static byte[] reply(GanTwo out, int... prefix) {
        OutputCodec.Reply r = out.command(request(prefix), 0);
        check(r.data.size() == 1 && !r.ignored && !r.reset && !r.close, "single reply");
        return WIRE.decrypt(r.data.get(0));
    }

    private static void controls(boolean i3) {
        Cube model = new Cube();
        GanTwo out = new GanTwo(ID, model, 72, i3);
        check(Wire.get(WIRE.decrypt(out.info()),104,1)==0,"no gyro advertised on name alone");
        out.sourceMotion(true);
        InputCodec receiver = new InputCodec("gan", 2, ID, false);
        check(!out.ready() && out.pose(null, 0) == null, "ready at subscription only");
        // Changes on the source before the subscription belong in the initial state.
        model.move(3, 2);
        check(out.solved(), "source state ownership");
        out.move(3, 2, 30);
        List<byte[]> boot = out.initial(50);
        check(boot.size() == 3 && out.ready() && out.initial(52).isEmpty(), "one bootstrap");
        List<byte[]> queries = receiver.begin();
        for (int i = 0; i < 3; i++) {
            OutputCodec.Reply r = out.command(queries.get(i), 55);
            check(!r.ignored && r.data.size() == 1 && Arrays.equals(boot.get(i), r.data.get(0)),
                    "startup and query agree");
            check(r.stateQuery == (i == 1) && r.query == (i != 0), "query categories");
        }
        InputCodec.Batch info = receiver.feed(boot.get(0));
        check((i3 ? "GANi30rb" : "GAN356iC").equals(info.hardware) &&
                info.gyroFlag == (i3 ? 1 : 0) && info.pose == null, "typed hardware response");
        byte[] expected = new byte[20];
        expected[0] = 0x50;
        expected[1] = expected[3] = 1;
        expected[2] = (byte)(i3 ? 0 : 1);
        System.arraycopy((i3 ? "GANi30rb" : "GAN356iC").getBytes(StandardCharsets.US_ASCII),
                0, expected, 5, 8);
        if (i3) expected[13] = (byte)0x80;
        check(Arrays.equals(reply(out, 5), expected), "profile, version and gyro bit");
        check(receiver.feed(boot.get(1)).state.facelets().equals(model.facelets()), "initial state");
        check(receiver.feed(boot.get(2)).battery == 72, "initial battery");
        check(!out.setBattery(-1) && !out.setBattery(101) && out.setBattery(93)
                && reply(out, 9)[1] == 93, "battery");
        check((reply(out, 7, 1, 1)[0] >> 4) == 4, "no pre-session history");

        byte[] next = Wire.mac("C2:00:00:12:34:57");
        GanTwo replacement = out.withIdentity(next);
        InputCodec newReceiver = new InputCodec("gan", 2, next, false);
        check(!replacement.ready(), "new identity not subscribed");
        List<byte[]> init = replacement.initial(70);
        InputCodec.Batch updated=newReceiver.feed(init.get(0));
        check(info.hardware.equals(updated.hardware) && info.gyroFlag==updated.gyroFlag, "preserve profile");
        replacement.sourceMotion(false);
        check(newReceiver.feed(replacement.info()).gyroFlag==0,"user opt-out");
        check(newReceiver.feed(init.get(1)).state.facelets().equals(model.facelets()) &&
                newReceiver.anchor() == 0, "preserve position with a new serial");
        check(newReceiver.feed(init.get(2)).battery == 93, "preserve battery");
        replacement.move(3, 0, 71);
        check(!out.solved() && replacement.solved(), "independent session state");

        byte[] pose = new byte[20];
        pose[0] = 0x10;
        for (int i = 0; i < 4; ++i) Wire.put(pose, 4 + 16*i, 16, i % 2 == 0 ? 16384 : 49152);
        Attitude attitude = Attitude.gan(pose, 4);
        byte[] frame = out.pose(attitude, 80);
        byte[] raw = WIRE.decrypt(frame);
        for (int i = 0; i < 4; ++i)
            check(Wire.get(raw, 4+16*i, 16) == Wire.get(raw, 80+16*i, 16), "paired orientation");
        check((raw[19] & 255) == 0x8a && Wire.get(raw, 68, 12) == 0, "tail and angular velocity");
        check(receiver.feed(frame).pose != null && receiver.anchor() == 1, "pose does not step");

        check(out.command(null, 0).ignored && out.command(new byte[19], 0).ignored &&
                out.command(request(7, 1, 29), 0).ignored && out.command(request(6, 1, 10), 0).ignored,
                "reject invalid history lengths");
        for (int i = 0; i < 16; ++i) {
            OutputCodec.Reply ignored = out.command(request(0xe0 + i), 80 + i);
            check(ignored.ignored && !ignored.reset && ignored.data.isEmpty(), "unknown write");
        }
        byte[] reset = receiver.reset();
        OutputCodec.Reply pending = out.command(reset, 200);
        check(pending.reset && pending.data.isEmpty() && !out.solved(), "no automatic reset");
        byte[] invalid = WIRE.decrypt(reset);
        invalid[19] = 1;
        check(out.command(WIRE.encrypt(invalid), 201).ignored, "reject non-identical reset");
        check(out.state(new Cube(), 94) && !out.state(new Cube(), 95), "readback and battery only");
        check(Wire.ganUnpack(WIRE.decrypt(out.refreshed(250, true)), 12, true).solved(),
                "confirmed state");
        out.newSession();
        check(!out.ready() && out.command(reset, 251).ignored && out.pose(attitude, 251) == null,
                "no stale reset or pose across subscriptions");
        check(out.initial(500).size() == 3 && reply(out, 9)[1] == 95, "new session");
    }

    private static void burst(boolean i3) {
        GanTwo out = new GanTwo(ID, new Cube(), 60, i3);
        InputCodec receiver = new InputCodec("gan", 2, ID, false);
        for (byte[] frame : out.initial(0)) receiver.feed(frame);
        Cube model = new Cube();
        int[] codes = new int[1201];
        for (int n = 1; n <= 1200; n++) {
            int face = n % 6, turn = ((n / 6) & 1) * 2;
            codes[n] = face * 2 + turn / 2;
            byte[] packet = out.move(face, turn, 50L*n).get(0);
            model.move(face, turn);
            byte[] raw = WIRE.decrypt(packet);
            check(Wire.get(raw, 0, 4) == 2 && Wire.get(raw, 4, 8) == (n & 255), "serial");
            for (int age = 0; age < 7; age++) {
                int source = age < n ? n-age : n;
                check(Wire.get(raw, 12 + 5*age, 5) == codes[source], "rolling move");
                check(Wire.get(raw, 47 + 16*age, 16) == (source == 1 ? 1 : 50), "rolling time");
            }
            if (n % 6 == 0) {
                InputCodec.Batch b = receiver.feed(packet);
                check(b.moves.size() == 6, "receiver recovers a six-step group");
                for (int i = 0; i < 6; i++) {
                    InputCodec.Move m = b.moves.get(i);
                    check(2*m.face + m.turn/2 == codes[n-5+i], "receiver order");
                }
            }
            if (n == 260 || n == 1200) {
                byte[] steps = reply(out, 7, n, 28);
                check(Wire.get(steps, 12, 5) == 28, "28 steps across a wrap");
                for (int i = 0; i < 28; i++)
                    check(Wire.get(steps, 17+5*i, 5) == codes[n-i], "stored direction");
                check(Wire.get(reply(out, 7, n-28, 1), 0, 4) == 4, "expired history");
                check(Wire.get(reply(out, 6, n+1, 1), 0, 4) == 4, "future history");
            }
        }
        check(Wire.ganUnpack(reply(out, 4), 12, true).facelets().equals(model.facelets()),
                "position after 1200 turns");
        List<byte[]> split = out.move(4, 1, 130000);
        check(split.size() == 2 && Wire.get(WIRE.decrypt(split.get(0)), 47, 16) == 65535
                && Wire.get(WIRE.decrypt(split.get(1)), 47, 16) == 1, "clamp and split");
        byte[] times = reply(out, 6, 1202, 9);
        check(times[2] == 1 && times[3] == 0 && times[4] == -1 && times[5] == -1, "timing query");
        out.forgetHistory();
        check(Wire.get(reply(out, 7, 1202, 3), 0, 4) == 4, "no history through reset");
        check(Wire.get(WIRE.decrypt(out.move(0, 2, 0).get(0)), 47, 16) == 1, "time restart");
    }

    public static void main(String[] args) {
        check(GanTwo.I3_NAME.equals("GANi30rb"), "advertised name");
        check(new GanTwo(ID, new Cube(), 88).solved(), "default profile");
        for (boolean i3 : new boolean[]{false, true}) {
            controls(i3);
            burst(i3);
        }
        System.out.println("GAN Gen2 port PASS: iCarry + i3, 1200 turns each at 20 TPS, " +
                "6-step groups, wrap, 28-step history, dual quaternion, commands and reset gating");
    }
}
