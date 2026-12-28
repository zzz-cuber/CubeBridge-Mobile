// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Protocol-level checks with synthetic identities, no radio or third-party App. */
public final class MoyuBridgeTests {
    private static final byte[] ID = Wire.mac("C0:00:00:12:34:56");
    private static final Wire.Codec CLIENT = Wire.moyu(ID);
    private static final int[] FACE = {4, 10, 0, 6, 8, 2};

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    private static byte[] hex(String s) {
        byte[] out = new byte[s.length()/2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte)Integer.parseInt(s.substring(2*i, 2*i+2), 16);
        return out;
    }

    private static byte[] request(int... header) {
        byte[] raw = new byte[20];
        for (int i = 0; i < header.length; i++) raw[i] = (byte)header[i];
        return CLIENT.encrypt(raw);
    }

    private static byte[] answer(MoyuBridge out, int... header) {
        OutputCodec.Reply r = out.command(request(header), 1);
        check(!r.ignored && !r.close && !r.reset && r.data.size() == 1, "one reply");
        check(r.query == (header[0] == 0xa3 || header[0] == 0xa4) &&
                r.stateQuery == (header[0] == 0xa3), "query distinction");
        return CLIENT.decrypt(r.data.get(0));
    }

    private static void baseline() {
        try {
            new MoyuBridge(ID, new Cube(2), 1);
            throw new AssertionError("MY22 cannot enter MY32");
        } catch (IllegalArgumentException correct) {}
        Cube original = new Cube();
        for (int m : new int[]{3,0,5,2,7,11,14,15,6,1,9,12,17}) original.move(m/3, m%3);
        MoyuBridge out = new MoyuBridge(ID, original, 38);
        original.move(1, 0);
        byte[] identity = hex("a15743555f4d5933320201020c00000000000000");
        check(Arrays.equals(answer(out, 0xa1), identity), "G2M MY32 A1");
        check(answer(out, 0xa4)[1] == 38 && !out.ready(), "A4 cannot start moves");
        List<byte[]> packets = out.initial(750);
        // Independently generated CubeBridge3 C vector from CoreTests, serial 0.
        check(packets.size() == 1 && Arrays.equals(CLIENT.decrypt(packets.get(0)),
                hex("a3048063312223a954aa84d81d0a3b1b86b14300")), "only missing real A3");
        out.newSession();
        for (int i = 0; i < 7; i++) out.move(0, 2, i);
        check(!out.ready(), "physical turns cannot start a subscription");
        byte[] now = answer(out, 0xa3);
        check(now[19] == 7 && out.ready() && out.initial(780).isEmpty(), "pre-A3 moves included");
        check(Arrays.equals(answer(out, 0xa8, 7), now), "no pre-subscription replay");
        out.move(5, 0, 100);
        byte[] again = answer(out, 0xa3);
        check(again[19] == 8 && Arrays.equals(again, CLIENT.decrypt(out.snapshot())) &&
                !Arrays.equals(again, now), "repeated A3 is live");
        Wire.put(identity,109,8,8); Wire.put(identity,117,5,Wire.moyuCode(5,0));
        check(Arrays.equals(answer(out, 0xa1), identity), "A1 uses the live A3/A5 sequence and last move");
        check(!out.setBattery(-1) && !out.setBattery(101) && out.setBattery(32) &&
                !out.setBattery(32) && answer(out, 0xa4)[1] == 32, "real battery cache");
        out.newSession();
        List<byte[]> fallback = out.initial(750);
        check(fallback.size() == 3 && Arrays.equals(CLIENT.decrypt(fallback.get(0)), identity) &&
                Arrays.equals(CLIENT.decrypt(fallback.get(1)), again) &&
                CLIENT.decrypt(fallback.get(2))[1] == 32, "passive subscription");
    }

    private static void turns() {
        MoyuBridge out = new MoyuBridge(ID, new Cube(), 55);
        out.initial(0);
        out.move(2, 0, 0); out.move(0, 2, 110); out.move(1, 0, 230); out.move(3, 2, 360);
        byte[] a5 = CLIENT.decrypt(out.move(4, 0, 500).get(0));
        check(Arrays.equals(a5, hex("a5008c00820078006e00010541d4500000000000")), "A5 F U' R D' L");
        for (int i = 5; i < 255; i++) out.move(2, 2, 500);
        List<byte[]> half = out.move(1, 1, 601);
        byte[] first = CLIENT.decrypt(half.get(0)), second = CLIENT.decrypt(half.get(1));
        check(half.size() == 2 && first[11] == 0 && second[11] == 1 &&
                Wire.get(second, 96, 5) == 10 && Wire.get(second, 101, 5) == 10, "R2 wraps serial");
        check(Wire.get(second, 8, 16) == 51 && Wire.get(second, 24, 16) == 50 &&
                Wire.get(second, 40, 16) == 1, "R2 timing, tied timestamps");
        check(Wire.get(CLIENT.decrypt(out.move(1, 0, -5).get(0)), 8, 16) == 1 &&
                Wire.get(CLIENT.decrypt(out.move(1, 0, 99999).get(0)), 8, 16) == 65535, "clamp");
        for (int i = 0; i < 512; ++i) {
            out.move(i%6, (i/6%2)*2, 100000L + i*50L);
            byte[] info=answer(out,0xa1);
            check(Wire.get(info,109,8)==((4+i)&255) &&
                    Wire.get(info,109,8)==(answer(out,0xa3)[19]&255) &&
                    Wire.get(info,117,5)==FACE[i%6]+i/6%2 && Wire.get(info,104,5)==0,
                    "live status, last move, two serial wraps and no fabricated sensor");
        }
        for (int age = 0; age <= 22; age++) {
            byte[] b = answer(out, 0xa8, 3-age);
            check((b[0]&255) == 0xa8 && b[13] == (byte)(3-age), "A8 range");
            for (int slot = 0; slot < 6; slot++) {
                int step = 511 - age - slot;
                check(Wire.get(b, 112+slot*5, 5) == FACE[step%6]+step/6%2 &&
                        Wire.get(b, 8+slot*16, 16) == 50, "A8 newest first");
            }
        }
        check((answer(out, 0xa8, 3-23)[0]&255) == 0xa3, "expired A8");
        out.forgetHistory();
        check(out.ready() && (answer(out, 0xa8, 3)[0]&255) == 0xa3, "gap barrier");
    }

    private static void sensorAndReset() {
        MoyuBridge out = new MoyuBridge(ID, new Cube(), 48);
        byte[] sample = hex("ab00000020000000e00000002000000020000000");
        Attitude pose = Attitude.moyu(sample);
        check(pose != null && out.pose(pose, 1) == null, "no early AB");
        byte[] solved = Wire.moyuState(new Cube(), 0);
        solved[0] = (byte)0xa2;
        check(out.command(CLIENT.encrypt(solved), 0).ignored, "no early reset");
        byte[] initial = answer(out, 0xa3);
        check(out.pose(null,1)==null && Wire.get(answer(out,0xa1),104,5)==0, "no neutral AB without a sensor");
        out.sourceMotion(true);
        check(Wire.get(answer(out,0xa1),104,5)==12,"real MY32 before first AB");
        check(Arrays.equals(CLIENT.decrypt(out.pose(pose, 2)), sample), "real orientation");
        check(Arrays.equals(answer(out, 0xac, 0, 0), hex("ac01000000000000000000000000000000000000"))
                && out.pose(pose, 3) == null && Wire.get(answer(out,0xa1),104,5)==0, "AC off");
        check(Arrays.equals(answer(out, 0xac, 0, 1), hex("ac01010000000000000000000000000000000000"))
                && out.pose(pose, 4) != null && Arrays.equals(answer(out, 0xa3), initial) &&
                Wire.get(answer(out,0xa1),104,5)==12, "AC on");
        out.sourceMotion(false);
        check(Wire.get(answer(out,0xa1),104,5)==0,"sender disables AB");
        out.move(0, 0, 100);
        byte[] before = out.snapshot();
        OutputCodec.Reply reset = out.command(CLIENT.encrypt(solved), 5);
        check(reset.reset && reset.data.isEmpty() && !out.solved() &&
                Arrays.equals(before, out.refreshed(6, true)), "no false solved ACK");
        byte[] echo = CLIENT.decrypt(before);
        echo[0] = (byte)0xa2;
        check(CLIENT.decrypt(out.command(CLIENT.encrypt(echo), 7).data.get(0))[0] == (byte)0xa2,
                "state echo");
        Wire.put(echo, 8, 3, 7);
        for (byte[] invalid : new byte[][] {null, new byte[19], new byte[21], request(0x75), CLIENT.encrypt(echo)})
            check(out.command(invalid, 8).ignored && Arrays.equals(before, out.snapshot()), "reject invalid");
        check(out.state(new Cube(), 33) && !out.state(new Cube(), 31) && answer(out, 0xa4)[1] == 31,
                "state and battery independent");
        check((CLIENT.decrypt(out.refreshed(9, false))[0]&255) == 0xa3 &&
                Arrays.equals(CLIENT.decrypt(out.refreshed(9, true)), solved), "user consent and readback");
        check(out.command(request(0xa0), 10).close, "peer close");
        solved[19]=1;
        check(out.command(CLIENT.encrypt(solved),10).ignored, "malformed reset");
        check(out.command(request(0xac,2,1),10).ignored &&
              out.command(request(0xac,0,2),10).ignored,"reject unknown AC flags");
    }

    private static void relay(String brand) {
        byte[] sourceId = Wire.mac("C0:00:00:87:65:43");
        Frames source = brand.equals("gan") ? new GanFour(sourceId, new Cube(), 73) :
                Frames.create(brand, sourceId, new Cube(), 73);
        InputCodec physical = new InputCodec(brand, 4, sourceId, false);
        for (byte[] packet : source.initial(0)) physical.feed(packet);
        check(physical.ready(), "source baseline");
        MoyuBridge out = new MoyuBridge(ID, new Cube(), 73);
        InputCodec receiver = new InputCodec("moyu", 0, ID, false);
        receiver.feed(out.command(receiver.stateRequest(), 0).data.get(0));
        Cube expected = new Cube(), displayed = new Cube();
        for (int i = 0; i < 1200; ++i) {
            int face = i%6, direction = (i/6%2)*2;
            expected.move(face, direction);
            byte[] packet = source.move(face, direction, i*50L).get(0);
            InputCodec.Batch batch = physical.feed(packet);
            check(!batch.mismatch && batch.moves.size() == 1, "source step " + brand + i);
            InputCodec.Move m = batch.moves.get(0);
            byte[] live = out.move(m.face, m.turn, m.timeMs).get(0);
            // Deliberately deliver only every fifth A5. All five moves must survive.
            if (i%5 != 4) continue;
            InputCodec.Batch recovered = receiver.feed(live);
            check(!recovered.mismatch && recovered.moves.size() == 5, "5-slot recovery");
            for (InputCodec.Move step : recovered.moves) displayed.move(step.face, step.turn);
            check(displayed.facelets().equals(expected.facelets()) &&
                    receiver.feed(live).moves.isEmpty(), "MY32 ordering and duplicate suppression");
        }
        check(Wire.moyuUnpack(answer(out, 0xa3)).facelets().equals(displayed.facelets()),
                "final state " + brand);
    }

    // The Android build includes the original G2M Kotlin library. The standalone
    // JVM test can still run the fixtures above without Android or Kotlin.
    private static void upstream() throws ReflectiveOperationException {
        Class<?> protocol;
        try {
            protocol = Class.forName("com.example.cubebridge.BridgeProtocol");
        } catch (ClassNotFoundException javaOnly) {
            System.out.println("Standalone JVM: G2M Kotlin comparison not on classpath");
            return;
        }
        Object library = protocol.getField("INSTANCE").get(null);
        Method info = protocol.getMethod("makeWcuInfo", String.class);
        Method battery = protocol.getMethod("makeWcuBattery", int.class);
        Method sensor = protocol.getMethod("makeWcuGyroscopeStatus", boolean.class);
        Method state = protocol.getMethod("makeWcuFaceletState", char[].class, int.class);
        Method move = protocol.getMethod("makeWcuMove", int.class, List.class);
        Constructor<?> pair = Class.forName("kotlin.Pair").getConstructor(Object.class, Object.class);
        Cube cube = new Cube();
        MoyuBridge out = new MoyuBridge(ID, cube, 72);
        check(Arrays.equals(Arrays.copyOf(answer(out, 0xa1),13),
                Arrays.copyOf((byte[])info.invoke(library, "WCU_MY32"),13)), "G2M name and version prefix");
        check(Arrays.equals(answer(out, 0xa4), (byte[])battery.invoke(library, 72)), "G2M power");
        for (int i = 0; i <= 1; i++)
            check(Arrays.equals(answer(out, 0xac, 0, i), (byte[])sensor.invoke(library, i == 1)), "G2M AC");
        out.initial(0);
        Class<?> q = Class.forName(protocol.getName() + "$GanQuaternion");
        Object sample = q.getConstructor(double.class, double.class, double.class, double.class)
                .newInstance(-0.5, 0.5, 0.5, 0.5);
        byte[] ab = (byte[])protocol.getMethod("makeWcuGyroscope", q).invoke(library, sample);
        byte[] gan = new byte[20];
        gan[0] = 0x10;
        for (int i = 0; i < 4; ++i) Wire.put(gan, 4+16*i, 16, i == 1 ? 0xc000 : 0x4000);
        check(Arrays.equals(CLIENT.decrypt(out.pose(Attitude.gan(gan, 4), 1)), ab), "G2M AB");
        List<Object> history = new ArrayList<>();
        for (int i = 0; i < 320; ++i) {
            int face = i%6, direction = (i/6%2)*2;
            cube.move(face, direction);
            byte[] a5 = CLIENT.decrypt(out.move(face, direction, i*50L).get(0));
            history.add(0, pair.newInstance(FACE[face]+direction/2, i == 0 ? 1 : 50));
            if (history.size() > 5) history.remove(5);
            int seq = (i+1)&255;
            check(Arrays.equals(a5, (byte[])move.invoke(library, seq, history)), "G2M A5 " + i);
            check(Arrays.equals(answer(out, 0xa3),
                    (byte[])state.invoke(library, cube.facelets().toCharArray(), seq)), "G2M A3 " + i);
        }
        System.out.println("G2M Kotlin comparison: 644 matching MY32 frames plus A1 name/version prefix");
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        baseline();
        turns();
        sensorAndReset();
        relay("gan");
        relay("qiyi");
        upstream();
        System.out.println("MY32 G2M behavior, sync, pose, history and two 1200-turn simulated routes passed");
    }
}
