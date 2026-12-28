// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import com.example.cubebridge.BridgeProtocol;
import com.example.cubebridge.G2mReverse;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Offline replay of poliva/smartcube-web-bluetooth fixture notifications via InputCodec. */
public final class Replay {
    private static byte[] frame(String line) {
        int n = line.length();
        if (n < 32 || n > 192 || (n & 1) != 0) throw new AssertionError("invalid frame size");
        byte[] bytes = new byte[n/2];
        for (int i = 0; i < n; i += 2) {
            int hi = Character.digit(line.charAt(i), 16), lo = Character.digit(line.charAt(i+1), 16);
            if (hi < 0 || lo < 0) throw new AssertionError("invalid frame data");
            bytes[i/2] = (byte)((hi << 4) | lo);
        }
        return bytes;
    }

    private static double error(String expected, Attitude sample) {
        String[] values = expected.split(" ");
        if (values.length != 4) throw new AssertionError("reference quaternion");
        double[] q = new double[4];
        double sq = 0;
        for (int i = 0; i < q.length; ++i) {
            q[i] = Double.parseDouble(values[i]);
            sq += q[i]*q[i];
        }
        double norm = Math.sqrt(sq);
        if (!(norm >= 0.85 && norm <= 1.15)) throw new AssertionError("reference norm");
        double[] actual = {sample.x, sample.y, sample.z, sample.w};
        double max = 0;
        for (int i = 0; i < q.length; ++i)
            max = Math.max(max, Math.abs(actual[i] - q[i]/norm));
        return max;
    }

    /** Pass a captured stream through the production peripheral and another
     * InputCodec acting as a client. No synthetic turns are substituted. */
    private static final class Peer {
        private static final byte[] ID = {(byte)0xc1,7,9,2,18,6};
        private final String target,variant;
        private final InputCodec receiver;
        private LiveFrames output;
        private Cube mirror;
        private int turns, poses;

        Peer(String target) { this(target,"B"); }
        Peer(String target,String variant) {
            this.target=target;this.variant=variant;
            receiver = new InputCodec(target,"G4".equals(variant)?4:2,ID,false);
        }

        private void expect(boolean ok, String what) {
            if (!ok) throw new AssertionError(target + " " + what + " after " + turns + " turns");
        }

        private void query(byte[] request) {
            OutputCodec.Reply reply = output.command(request, 0);
            expect(!reply.ignored && !reply.close && !reply.reset && reply.data.size() == 1, "reply");
            InputCodec.Batch b = receiver.feed(reply.data.get(0));
            expect(!b.mismatch && b.moves.isEmpty() && b.pose == null, "query changed state");
            if (b.state != null) mirror = b.state.copy();
        }

        void seed(Cube cube, int battery) {
            output=Frames.output(target,variant,ID,cube,battery);
            boolean gan="gan".equals(target);
            expect(gan ? ("G4".equals(variant) ? output instanceof GanFour : output instanceof GanTwo)
                    : "moyu".equals(target) ? output instanceof MoyuBridge : output instanceof QiyiBridge,
                    "wrong engine");
            output.newSession();
            if(gan){
                for(byte[] packet:output.initial(0)){
                    InputCodec.Batch b=receiver.feed(packet);
                    expect(!b.mismatch && b.moves.isEmpty(),"initial state changed turns");
                    if(b.state!=null)mirror=b.state.copy();
                }
            }else for (byte[] request : receiver.begin()) query(request);
            expect(output.ready() && receiver.ready() && mirror != null &&
                    mirror.facelets().equals(cube.facelets()), "initial state");
        }

        void move(InputCodec.Move move, Cube cube) {
            List<byte[]> packets = output.move(move.face, move.turn, move.timeMs);
            expect(packets.size() == 1, "quarter turn packet count");
            InputCodec.Batch b = receiver.feed(packets.get(0));
            expect(!b.mismatch && !b.unsupportedSlice && b.moves.size() == 1, "turn count");
            InputCodec.Move received = b.moves.get(0);
            expect(received.face == move.face && received.turn == move.turn, "turn direction");
            mirror.move(received.face, received.turn);
            expect(mirror.facelets().equals(cube.facelets()), "displayed position");
            output.movePublished(move.timeMs);
            ++turns;
        }

        void pose(Attitude sample) {
            if (output == null) return; // Before the first real baseline.
            int before = receiver.anchor();
            // The test clock is independent of the move timestamps.
            byte[] packet = output.pose(sample, poses * 100L);
            if ("qiyi".equals(target)) {
                expect(packet == null && receiver.anchor()==before, "QiYi face turns only");
                return;
            }
            expect(packet != null, "pose output");
            InputCodec.Batch b = receiver.feed(packet);
            expect(b.pose != null && b.moves.isEmpty() && b.state == null && !b.mismatch &&
                    receiver.anchor() == before, "pose changed turns");
            double tolerance="gan".equals(target)?6e-5:"moyu".equals(target)?2e-9:0.002;
            expect(Math.abs(b.pose.x - sample.x) <= tolerance && Math.abs(b.pose.y - sample.y) <= tolerance &&
                    Math.abs(b.pose.z - sample.z) <= tolerance && Math.abs(b.pose.w - sample.w) <= tolerance,
                    "pose axes");
            ++poses;
        }

        String finish(Cube cube, int count, int expectedPoses) {
            expect(turns == count, "translated turn total");
            expect(poses == ("qiyi".equals(target)?0:expectedPoses), "translated pose total");
            mirror = null;
            query(receiver.stateRequest());
            expect(mirror != null && mirror.facelets().equals(cube.facelets()), "final state query");
            String name="gan".equals(target)?variant:target;
            return " " + name + "=" + turns + " " + name + "_poses=" + poses;
        }
    }

    /** Compare each FACELETS probe at its exact move count. The GAN fixtures
     * have sparse probes, while the QiYi and MY3 fixtures label every turn. */
    private static final class MoveCheck {
        private final String label;
        private final boolean fromGan;
        private final List<Peer> peers = new ArrayList<>();
        private final LocalCheck gen2 = new LocalCheck("gan", false);
        private final LocalCheck i3 = new LocalCheck("gan", GanBridge.I3);
        private final LocalCheck gen4 = new LocalCheck("gan", true);
        private final List<String> moves = new ArrayList<>(), positions = new ArrayList<>();
        private Cube cube;
        private int matched, snapshots;
        private boolean needSnapshot;

        MoveCheck(String label, String brand) {
            this.label = label;
            fromGan = "gan".equals(brand);
            if (!"moyu".equals(brand)) peers.add(new Peer("moyu"));
            if (!"qiyi".equals(brand)) peers.add(new Peer("qiyi","B"));
            if(!fromGan){peers.add(new Peer("gan","I3"));peers.add(new Peer("gan","G4"));}
        }

        void receive(InputCodec.Batch batch, boolean connected, int battery) {
            if (batch.state != null) {
                if (!positions.isEmpty() && !batch.state.facelets().equals(cube.facelets()))
                    throw new AssertionError(label + " unexpected baseline change");
                cube = batch.state.copy();
            }
            if (connected && cube != null && positions.isEmpty()) {
                positions.add(cube.facelets());
                for (Peer peer : peers) peer.seed(cube, battery);
                if (!fromGan) {
                    gen2.seed(cube, battery);
                    i3.seed(cube, battery);
                    gen4.seed(cube, battery);
                }
            }
            if (connected && batch.pose != null) for (Peer peer : peers) peer.pose(batch.pose);
            for (InputCodec.Move move : batch.moves) {
                if (cube == null) throw new AssertionError(label + " move before baseline");
                cube.move(move.face, move.turn);
                if (!connected) continue;
                moves.add("MOVE " + move.face + " " + move.turn / 2);
                positions.add(cube.facelets());
                for (Peer peer : peers) peer.move(move, cube);
                if (fromGan) continue;
                gen2.verify(move.face, move.turn, move.timeMs, cube);
                i3.verify(move.face, move.turn, move.timeMs, cube);
                gen4.verify(move.face, move.turn, move.timeMs, cube);
                if (gen2.failed() || gen4.failed() || i3.failed() || i3.checked() != moves.size() ||
                        gen2.checked() != moves.size() || gen4.checked() != moves.size())
                    throw new AssertionError(label + " step " + moves.size() +
                            " GAN checked Gen2=" + gen2.checked() + " i3=" + i3.checked() + " Gen4=" + gen4.checked());
            }
        }

        void compare(String row) {
            if (row.startsWith("MOVE ")) {
                if ((needSnapshot && !fromGan) || matched >= moves.size() || !moves.get(matched).equals(row))
                    throw new AssertionError(label + " reference MOVE " + (matched + 1));
                ++matched;
                needSnapshot = true;
            } else {
                if (matched >= positions.size() || !row.equals("FACELETS " + positions.get(matched)))
                    throw new AssertionError(label + " reference FACELETS after move " + matched);
                ++snapshots;
                needSnapshot = false;
            }
        }

        void finish(int expectedPoses) {
            if (matched == 0 || snapshots == 0 || needSnapshot || matched != moves.size())
                throw new AssertionError(label + " unmatched moves or missing reference state");
            String result = label + " PASS: MOVE=" + matched + " FACELETS=" + snapshots;
            if (!fromGan) result += " GAN iCarry=" + gen2.checked() + " i3=" + i3.checked() +
                    " Gen4=" + gen4.checked();
            for (Peer peer : peers) result += peer.finish(cube, matched, expectedPoses);
            System.out.println(result);
        }
    }

    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.US_ASCII));
        int sessions = 0, controls = 0, notifications = 0, events = 0, failures = 0, before = 0, scSessions = 0;
        double peak = 0;
        for (String header; (header = in.readLine()) != null; ) {
            String[] id = header.split(" ");
            if (id.length != 6 || !("moves".equals(id[5]) || "poses".equals(id[5])))
                throw new AssertionError("fixture header");
            String label = id[0];
            // Compare the beta.13 MY22 adapter against an independent decoder.
            BridgeProtocol g2m=BridgeProtocol.INSTANCE;
            G2mReverse adapter=new G2mReverse();
            adapter.start(true);
            int generated=0, moves=0;
            TwoInput fixture="2".equals(id[3])?new TwoInput(false,Wire.mac(id[4]),false):null;
            boolean sc = label.startsWith("QYSC-S-");
            MoveCheck check = "moves".equals(id[5]) ? new MoveCheck(label, id[1]) : null;
            InputCodec codec = fixture!=null?null:new InputCodec(id[1], Integer.parseInt(id[2]), Wire.mac(id[4]),
                    false, Integer.parseInt(id[3]), check != null);
            if(fixture!=null)fixture.begin();else codec.begin();
            List<Attitude> samples = new ArrayList<>();
            int received = 0, rejected = 0, startup = 0;
            Wire.Codec my3=fixture==null && "moyu".equals(id[1])?Wire.moyu(Wire.mac(id[4])):null;
            int info=-1,pairs=0,flags=-1;
            boolean connected = false;
            String row;
            while (!"events".equals(row = in.readLine())) {
                // Raw notifications include connection setup, reference events begin at the marker.
                if ("connected".equals(row)) { connected = true; continue; }
                ++received;
                try {
                    // Cross-check status fields in real MY3 sessions. Only compare
                    // an A1 and subsequent A3 with no intervening live turns.
                    if(my3!=null){
                        byte[] decoded=my3.decrypt(frame(row));
                        int op=decoded[0]&255;
                        if(op==0xa1){
                            info=Wire.get(decoded,109,8);
                            flags=Wire.get(decoded,104,5);
                            if((label.startsWith("MY32-") && flags!=12)||(label.startsWith("MY33-") && flags!=0))
                                throw new AssertionError(label+" unexpected sensor status "+flags);
                        }else if(op==0xa5)info=-1;
                        else if(op==0xa3 && info!=-1){
                            if(info!=(decoded[19]&255))throw new AssertionError(label+" A1/A3 disagreement");
                            ++pairs;info=-1;
                        }
                    }
                    InputCodec.Batch b = fixture!=null ? fixture.feed(frame(row)) : codec.feed(frame(row));
                    if(fixture!=null) {
                        byte[] clear=g2m.moyuDecrypt(frame(row),Wire.mac(id[4]));
                        List<byte[]> outputs=adapter.fromWcu(clear);
                        moves+=b.moves.size();
                        for(byte[] sent:outputs) if((sent[0]&255)==0xec) {
                            BridgeProtocol.GanQuaternion quat=g2m.parseGanGen4(sent).getQuaternion();
                            Attitude sample=Attitude.moyu(g2m.makeWcuGyroscope(quat));
                            if(b.pose==null || sample==null || Math.abs(sample.x-b.pose.x)>6e-5 ||
                               Math.abs(sample.y-b.pose.y)>6e-5 || Math.abs(sample.z-b.pose.z)>6e-5 ||
                               Math.abs(sample.w-b.pose.w)>6e-5) throw new AssertionError("G2M gyro conversion");
                            if(connected)generated++;
                        }
                    }
                    if (b.pose != null) {
                        if (connected) samples.add(b.pose);
                        else ++startup;
                    }
                    if (b.unsupportedSlice || b.mismatch) throw new IllegalStateException("state mismatch");
                    if (check != null) check.receive(b, connected, codec.battery());
                } catch (RuntimeException e) {
                    if (rejected++ == 0) System.err.println(label+" first rejected notification "
                            +received+" ("+e.getClass().getSimpleName()+")");
                }
            }
            int expected = 0;
            double worst = 0;
            while (!"end".equals(row = in.readLine())) {
                if (check != null && (row.startsWith("MOVE ") || row.startsWith("FACELETS "))) {
                    check.compare(row);
                    continue;
                }
                if (expected < samples.size()) worst = Math.max(worst, error(row, samples.get(expected)));
                ++expected;
            }
            if (check != null) {
                check.finish(expected);
                if (sc) ++scSessions;
            }
            if(my3!=null){
                if(pairs==0)throw new AssertionError(label+" A1/A3 not checked");
                System.out.println(label+" live status OK: pairs="+pairs+" flags="+flags);
            }
            if(fixture!=null){
                System.out.println("G2M reverse: ready="+adapter.getReady()+" converted="+generated+"/"+expected+
                    " moves="+adapter.getTurns()+"/"+moves);
                if(!adapter.getReady() || generated!=expected || adapter.getTurns()!=moves)
                    throw new AssertionError("MY22 replay mismatch");
            }
            boolean ok = rejected == 0 && expected == samples.size() && worst <= 1e-7;
            System.out.printf(Locale.ROOT,"%s %s packets=%d rejected=%d startup=%d poses=%d/%d peak=%.3g%n",
                    ok ? "PASS" : "FAIL", label, received, rejected, startup, samples.size(), expected, worst);
            if (!ok) ++failures;
            if (expected == 0) ++controls;
            ++sessions;
            before += startup;
            notifications += received;
            events += expected;
            peak = Math.max(peak, worst);
        }
        if (sessions == 0 || (events == 0 && scSessions == 0) || failures > 0)
            throw new AssertionError("failed sessions: "+failures);
        System.out.printf(Locale.ROOT,"Replay PASS: %d sessions, %d zero-pose controls, %d notifications, "
                +"%d normalized poses, %d unlabelled startup poses, max absolute component error %.3g%n",
                sessions, controls, notifications, events, before, peak);
    }
}
