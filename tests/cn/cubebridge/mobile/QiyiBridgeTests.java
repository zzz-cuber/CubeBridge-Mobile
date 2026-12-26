// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.List;

/** No Bluetooth or target app involved. Test the actual virtual peripheral. */
public final class QiyiBridgeTests {
    private static final byte[] ID = Wire.mac("CC:A3:00:00:12:34");
    private static final byte[] SRC = Wire.mac("C1:41:00:00:FE:32");
    private static final int[] CODES = {8,7,4,3,10,9,6,5,2,1,12,11};

    private static void check(boolean pass, String msg) {
        if (!pass) throw new AssertionError(msg);
    }

    private static byte[] one(List<byte[]> frames) {
        check(frames.size() == 1, "must not duplicate notifications");
        return frames.get(0);
    }

    private static byte[] message(byte[] packet, int op, Cube cube, int level) {
        byte[] raw = Wire.qyOpen(packet);
        check(raw != null && raw[2] == op, "opcode " + op);
        check(raw.length == (op == 3 ? 94 : 38) && packet.length == (op == 3 ? 96 : 48), "SC length");
        check(raw[35] == level && Wire.qyUnpack(raw, 7).facelets().equals(cube.facelets()), "power or position");
        if (op == 3) check(raw[91] == (cube.solved() ? 1 : 0), "ACK flag");
        else check(raw[34] == 0, "no phantom turn");
        return raw;
    }

    private static byte[] sync(Cube cube) {
        byte[] body = new byte[34];
        body[0] = 4;
        Wire.qyPack(body, 5, cube);
        return Wire.qySeal(body);
    }

    private static void control() {
        Cube solved = new Cube(), model = new Cube();
        byte[] reset = sync(solved);
        QiyiBridge bridge = new QiyiBridge(ID, model, 67);
        InputCodec player = new InputCodec("qiyi", 0, ID, false);
        byte[] hello = one(player.begin());
        check(!bridge.ready() && bridge.command(reset, 1).ignored, "pre-subscription reset");
        check(bridge.command(null, 1).ignored, "null");
        for (int i = 0; i < 129; i++)
            check(bridge.validLength(i) == (i >= 16 && i <= 96 && i % 16 == 0), "size");
        byte[] first = one(bridge.command(hello, 50).data);
        message(first, 2, model, 67);
        check(bridge.ready() && bridge.initial(850).isEmpty(), "no duplicate startup");
        OutputCodec.Reply ack = bridge.command(one(player.feed(first).writes), 85);
        check(ack.passive && ack.data.isEmpty() && !ack.reset, "ACK loop");
        message(one(bridge.command(reset, 100).data), 4, model, 67);
        model.move(1, 0);
        message(one(bridge.move(1, 0, 50)), 3, model, 67);
        bridge.movePublished(110);
        message(one(bridge.command(reset, 115).data), 5, model, 67);
        message(one(bridge.command(reset, 130).data), 5, model, 67);
        OutputCodec.Reply query = bridge.command(player.stateRequest(), 800);
        check(query.query && !query.reset, "query");
        message(one(query.data), 5, model, 67);
        message(one(bridge.command(sync(model), 860).data), 4, model, 67);
        check(bridge.command(Arrays.copyOf(reset, 64), 1200).ignored, "noncanonical envelope");
        byte[] broken = reset.clone();
        broken[3] ^= 1;
        check(bridge.command(broken, 1200).ignored, "bad checksum");
        byte[] invalid = new byte[34];
        invalid[0] = 4; invalid[5] = 15;
        message(one(bridge.command(Wire.qySeal(invalid), 1300).data), 5, model, 67);
        OutputCodec.Reply request = bridge.command(reset, 2200);
        check(request.reset && request.data.isEmpty() && !bridge.solved(), "wait for consent");
        message(bridge.refreshed(2210, false), 5, model, 67);
        message(bridge.refreshed(2220, true), 5, model, 67);
        check(bridge.state(solved, 49), "verified readback");
        message(bridge.refreshed(2250, true), 4, solved, 49);
        check(!bridge.setBattery(-1) && !bridge.setBattery(101) && bridge.setBattery(48), "level range");
        message(bridge.power(), 5, solved, 48);

        // Cut a half-turn through solved. The delayed solved echo must not reset.
        bridge.move(4, 2, 80);
        bridge.movePublished(3400);
        List<byte[]> half = bridge.move(4, 1, 130);
        check(half.size() == 2, "half move");
        message(half.get(0), 3, solved, 48);
        Cube after = new Cube(); after.move(4, 0);
        message(half.get(1), 3, after, 48);
        bridge.movePublished(3450);
        message(one(bridge.command(reset, 3460).data), 5, after, 48);
        check(bridge.command(reset, 3751).reset, "explicit late reset");
        bridge.newSession();
        check(!bridge.ready(), "connection cleared");
        bridge.move(3, 0, 0); after.move(3, 0);
        message(one(bridge.initial(5000)), 2, after, 48);
        after.move(0, 2);
        byte[] data = message(one(bridge.move(0, 2, 20)), 3, after, 48);
        for (int i = 36; i < 91; i++) check(data[i] == -1, "no prior session history");
    }

    private static int stamp(byte[] packet) { return Wire.get(Wire.qyOpen(packet), 24, 32); }

    private static void timeAndSensors() {
        QiyiBridge bridge = new QiyiBridge(ID, new Cube(), 52);
        byte[] raw = new byte[20]; raw[0] = (byte)0xab; raw[4] = 0x40;
        Attitude identity = Attitude.moyu(raw);
        check(identity != null && bridge.pose(identity, 0) == null, "pre-session sensor");
        bridge.initial(0);
        int anchor = stamp(one(bridge.move(5, 0, 0)));
        for (int i = 1; i <= 100; i++) {
            int before = stamp(bridge.snapshot());
            byte[] sample = bridge.pose(identity, i * 10);
            byte[] decoded = Wire.qyInput(sample);
            check(Attitude.qiyi(decoded).w == 1 && decoded[2] == i - 1 && decoded[5] == 52, "pose");
            check(stamp(bridge.snapshot()) == before, "pose skipped a move");
            List<byte[]> half = bridge.move(1, 1, i * 50);
            check(stamp(half.get(1)) - stamp(half.get(0)) == 1, "same-time ordering");
        }
        check(Wire.qyInput(bridge.pose(identity, 1020))[2] == 0, "sensor sequence");
        check(stamp(one(bridge.move(0, 2, 5050))) - anchor == 8080, "half turns must not drift");
        int last = stamp(bridge.snapshot());
        for (long i = 1; i <= 3; i++) {
            int now = stamp(one(bridge.move(2, 2, 5050 + i * 1000000000L)));
            check((now - last) == 1600000000, "unsigned clock wrap");
            last = now;
        }
        check(stamp(one(bridge.move(2, 0, 0))) - last == 1, "source clock restarted");
    }

    private static void relay(String brand, int gen, int stride) {
        Cube truth = new Cube();
        truth.move(5, 2); truth.move(4, 0); truth.move(3, 0);
        LiveFrames physical = "moyu".equals(brand) ? new MoyuBridge(SRC, truth, 74)
                : gen == 4 ? new GanFour(SRC, truth, 74) : new GanTwo(SRC, truth, 74);
        InputCodec source = new InputCodec(brand, gen, SRC, false, 3, true);
        source.begin();
        Cube baseline = null;
        for (byte[] packet : physical.initial(0)) {
            InputCodec.Batch batch = source.feed(packet);
            if (batch.state != null) baseline = batch.state;
        }
        check(baseline != null && baseline.facelets().equals(truth.facelets()), "actual starting position");
        QiyiBridge out = new QiyiBridge(ID, baseline, source.battery());
        InputCodec player = new InputCodec("qiyi", 0, ID, false);
        byte[] hello = one(out.command(one(player.begin()), 0).data);
        message(hello, 2, truth, 74);
        Cube seen = player.feed(hello).state;
        int received = 0;
        for (int i = 0; i < 1200; i++) {
            int face = i % 6, turn = (i / 6 % 2) * 2;
            truth.move(face, turn);
            InputCodec.Batch event = source.feed(one(physical.move(face, turn, 50L * i)));
            check(!event.mismatch && event.moves.size() == 1, "source " + brand + " " + i);
            InputCodec.Move input = event.moves.get(0);
            byte[] packet = one(out.move(input.face, input.turn, input.timeMs));
            out.movePublished(i * 50L);
            byte[] plain = message(packet, 3, truth, 74);
            check(plain[34] == CODES[2 * face + turn / 2], "live code");
            for (int k = 1; k <= Math.min(i, 11); k++) {
                int previous = i - k;
                check(plain[35 + 5*k] == CODES[2 * (previous % 6) + previous / 6 % 2], "history code");
            }
            if ((i + 1) % stride != 0) continue;
            InputCodec.Batch batch = player.feed(packet);
            check(!batch.mismatch && batch.moves.size() == stride, "window " + stride);
            for (InputCodec.Move observed : batch.moves) {
                check(observed.face == received % 6 && observed.turn == (received / 6 % 2) * 2, "move order");
                seen.move(observed.face, observed.turn);
                ++received;
            }
            check(seen.facelets().equals(truth.facelets()), "replayed position");
        }
        check(received == 1200, "total turns");
    }

    public static void main(String[] args) {
        control();
        timeAndSensors();
        relay("gan", 2, 1);
        relay("gan", 4, 6);
        relay("moyu", 0, 12);
        System.out.println("QiyiBridgeTests PASS: 3 x 1200 turns at 20 TPS, delivery strides 1/6/12, sync, pose, clock");
    }
}
