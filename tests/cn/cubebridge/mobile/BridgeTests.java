// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.List;

/**
 * In-memory pairs of real packet codecs surround the two relay endpoints.
 * This exercises the packets, not Android GATT, radio timing or vendor apps.
 */
public final class BridgeTests {
    private static final String[] BRANDS = {"moyu", "qiyi", "gan"};
    private static final byte[] PHYSICAL = Wire.mac("D2:68:3B:23:E4:10");
    private static final byte[] VIRTUAL = Wire.mac("C2:B2:14:6E:78:20");
    private static String route;
    private static int turns, resets, reconnects, dropped;
    private static long now;

    private static void check(boolean ok, String context) {
        if (!ok) throw new AssertionError(route + " / " + context);
    }

    private static boolean equal(Cube a, Cube b) {
        return a != null && b != null && a.facelets().equals(b.facelets());
    }

    private static final class Link {
        final String brand;
        final byte[] address;
        final LiveFrames server;
        InputCodec client;
        Cube viewed;
        long lastMove = -1;

        Link(String brand, byte[] address, Cube cube, int battery) {
            this.brand = brand;
            this.address = address;
            // This suite deliberately drops complete notifications on
            // both links. Select the history-capable SC peer for that test.
            // QiyiBridgeTests separately verifies loss with empty history.
            server = Frames.output(brand, "B", address, cube, battery, true);
            connect(cube, battery);
        }

        void connect(Cube expected, int battery) {
            server.newSession();
            client = new InputCodec(brand, 2, address, false);
            viewed = null;
            lastMove = -1;
            for (byte[] request : client.begin()) {
                OutputCodec.Reply reply = server.command(request, now);
                check(!reply.ignored && !reply.reset && !reply.close, "handshake request");
                for (byte[] packet : reply.data) feed(packet);
            }
            for (byte[] packet : server.initial(now)) feed(packet);
            check(server.ready() && client.ready(), "handshake");
            check(equal(expected, viewed) && client.battery() == battery, "opening state / battery");
        }

        InputCodec.Batch feed(byte[] packet) {
            InputCodec.Batch b = client.feed(packet);
            check(!b.mismatch && !b.unsupportedSlice, "snapshot mismatch");
            if (b.state != null) viewed = b.state.copy();
            for (InputCodec.Move m : b.moves) {
                check(m.timeMs >= lastMove, "event clock");
                lastMove = m.timeMs;
                viewed.move(m.face, m.turn);
            }
            // Responses to control messages travel in reverse.
            for (byte[] write : b.writes) {
                OutputCodec.Reply ack = server.command(write, now);
                check(!ack.reset && !ack.close, "unexpected reverse command");
                for (byte[] response : ack.data) {
                    InputCodec.Batch extra = client.feed(response);
                    check(extra.moves.isEmpty() && extra.writes.isEmpty() && extra.state == null,
                            "unexpected ACK payload");
                }
            }
            return b;
        }

        InputCodec.Batch query() {
            OutputCodec.Reply reply = server.command(client.stateRequest(), now);
            check(reply.query && !reply.reset && reply.data.size() == 1, "state request");
            return feed(reply.data.get(0));
        }

        void resetRequest() {
            OutputCodec.Reply reply = server.command(client.reset(), now);
            check(reply.reset && reply.data.isEmpty() && !reply.close && client.verifying(),
                    "reset must wait for readback");
        }
    }

    private static int code(InputCodec.Move move) {
        return (move.face << 1) | (move.turn == 2 ? 1 : 0);
    }

    private static void exercise(String source, String target) {
        route = source + " -> " + target;
        now = 1000;
        Cube expected = new Cube();
        expected.move(1, 0);
        expected.move(4, 2);
        expected.move(5, 1);
        Link incoming = new Link(source, PHYSICAL, expected, 84);
        Link outgoing = new Link(target, VIRTUAL, incoming.viewed, incoming.client.battery());
        List<Integer> reference = new ArrayList<>();
        int sent = 0, received = 0;
        // 288 quarter turns cover each direction, split half turns and 8-bit rollover.
        for (int step = 0; step < 216; step++) {
            int face = step % 6, turn = (step / 6) % 3;
            now += 61;
            expected.move(face, turn);
            reference.add((face << 1) | (turn == 2 ? 1 : 0));
            if (turn == 1) reference.add(face << 1);
            List<byte[]> frames = incoming.server.move(face, turn, now);
            incoming.server.movePublished(now);
            for (byte[] frame : frames) {
                // Lose one notification on each side, repeat another on each.
                if (step == 2) { dropped++; continue; }
                InputCodec.Batch decoded = incoming.feed(frame);
                if (step == 4) check(incoming.feed(frame).moves.isEmpty(), "input duplicate");
                for (InputCodec.Move m : decoded.moves) {
                    check(reference.get(sent++) == code(m), "input direction");
                    List<byte[]> published = outgoing.server.move(m.face, m.turn, m.timeMs);
                    outgoing.server.movePublished(now);
                    for (byte[] output : published) {
                        if (step == 15) { dropped++; continue; }
                        InputCodec.Batch translated = outgoing.feed(output);
                        if (step == 16) check(outgoing.feed(output).moves.isEmpty(), "output duplicate");
                        for (InputCodec.Move t : translated.moves) {
                            check(reference.get(received++) == code(t), "output direction");
                            turns++;
                        }
                    }
                }
            }
            if (step != 2 && step != 15)
                check(equal(incoming.viewed, expected) && equal(outgoing.viewed, expected), "step " + step);
        }
        check(reference.size() == 288 && sent == 288 && received == 288, "event counts");
        check(equal(outgoing.query().state, expected) && equal(incoming.query().state, expected),
                "bidirectional state read");
        incoming.server.setBattery(57);
        InputCodec.Batch power = incoming.feed(incoming.server.power());
        check(power.battery == 57 && outgoing.server.setBattery(power.battery), "update battery");
        check(outgoing.feed(outgoing.server.power()).battery == 57, "publish battery");

        now += 2000;
        outgoing.resetRequest();
        check(!incoming.client.verifying() && !incoming.server.solved(), "await simulated consent");
        // Simulate explicit approval. Acknowledgements alone do not prove a reset.
        incoming.resetRequest();
        incoming.server.state(new Cube(), 57);
        check(!incoming.feed(incoming.server.refreshed(now, true)).resetConfirmed, "early reset ACK");
        InputCodec.Batch verified = incoming.query();
        check(verified.resetConfirmed && verified.state.solved(), "physical solved readback");
        outgoing.server.state(verified.state, 57);
        check(!outgoing.feed(outgoing.server.refreshed(now, true)).resetConfirmed, "early app ACK");
        check(outgoing.query().resetConfirmed && outgoing.viewed.solved(), "virtual solved readback");
        resets++;

        now += 2000;
        incoming.connect(new Cube(), 57);
        outgoing.connect(incoming.viewed, 57);
        InputCodec.Batch b = incoming.feed(incoming.server.move(1, 2, now).get(0));
        check(b.moves.size() == 1, "post-reconnect source");
        InputCodec.Move m = b.moves.get(0);
        InputCodec.Batch t = outgoing.feed(outgoing.server.move(m.face, m.turn, m.timeMs).get(0));
        check(t.moves.size() == 1 && code(t.moves.get(0)) == 3 && equal(incoming.viewed, outgoing.viewed),
                "post-reconnect translation");
        reconnects++;
    }

    public static void main(String[] args) {
        // Same-brand pairs are codec controls. The Android UI uses direct connection.
        for (String source : BRANDS) for (String target : BRANDS) exercise(source, target);
        System.out.println("BridgeTests PASS: 6 cross-brand routes + 3 same-brand codec controls, "
                + turns + " quarter turns (QiYi with history), " + dropped + " lost frames recovered, "
                + resets + " verified simulated resets, " + reconnects + " reconnections");
    }
}
