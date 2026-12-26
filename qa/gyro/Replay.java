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

    /** The reference emits FACELETS after each MOVE and also for standalone
     * probes. Compare every probe with the state at the same move count. */
    private static final class ScCheck {
        private final LocalCheck gen2 = new LocalCheck("gan", false);
        private final LocalCheck gen4 = new LocalCheck("gan", true);
        private final List<String> moves = new ArrayList<>(), positions = new ArrayList<>();
        private Cube cube;
        private int matched, snapshots;
        private boolean needSnapshot;

        void receive(InputCodec.Batch batch, boolean connected, int battery) {
            if (batch.state != null) {
                if (!positions.isEmpty() && !batch.state.facelets().equals(cube.facelets()))
                    throw new AssertionError("QiYi SC unexpected baseline change");
                cube = batch.state.copy();
            }
            if (connected && cube != null && positions.isEmpty()) {
                positions.add(cube.facelets());
                gen2.seed(cube, battery);
                gen4.seed(cube, battery);
            }
            for (InputCodec.Move move : batch.moves) {
                if (cube == null) throw new AssertionError("QiYi SC move before baseline");
                cube.move(move.face, move.turn);
                if (!connected) continue;
                moves.add("MOVE " + move.face + " " + move.turn / 2);
                positions.add(cube.facelets());
                gen2.verify(move.face, move.turn, move.timeMs, cube);
                gen4.verify(move.face, move.turn, move.timeMs, cube);
                if (gen2.failed() || gen4.failed() ||
                        gen2.checked() != moves.size() || gen4.checked() != moves.size())
                    throw new AssertionError("QiYi SC step " + moves.size() +
                            " GAN checked Gen2=" + gen2.checked() + " Gen4=" + gen4.checked());
            }
        }

        void compare(String row) {
            if (row.startsWith("MOVE ")) {
                if (needSnapshot || matched >= moves.size() || !moves.get(matched).equals(row))
                    throw new AssertionError("QiYi SC reference MOVE " + (matched + 1));
                ++matched;
                needSnapshot = true;
            } else {
                if (matched >= positions.size() || !row.equals("FACELETS " + positions.get(matched)))
                    throw new AssertionError("QiYi SC reference FACELETS after move " + matched);
                ++snapshots;
                needSnapshot = false;
            }
        }

        void finish() {
            if (matched == 0 || needSnapshot || matched != moves.size())
                throw new AssertionError("QiYi SC unmatched moves or missing reference state");
            System.out.println("QiYi SC PASS: MOVE=" + matched + " FACELETS=" + snapshots +
                    " GAN Gen2=" + gen2.checked() + " Gen4=" + gen4.checked());
        }
    }

    public static void main(String[] args) throws Exception {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.US_ASCII));
        int sessions = 0, controls = 0, notifications = 0, events = 0, failures = 0, before = 0, scSessions = 0;
        double peak = 0;
        for (String header; (header = in.readLine()) != null; ) {
            String[] id = header.split(" ");
            if (id.length != 5) throw new AssertionError("fixture header");
            String label = id[0];
            // Compare the beta.13 MY22 adapter against an independent decoder.
            BridgeProtocol g2m=BridgeProtocol.INSTANCE;
            G2mReverse adapter=new G2mReverse();
            adapter.start(true);
            int generated=0, moves=0;
            TwoInput fixture="2".equals(id[3])?new TwoInput(false,Wire.mac(id[4]),false):null;
            ScCheck sc = label.startsWith("QYSC-S-") ? new ScCheck() : null;
            InputCodec codec = fixture!=null?null:new InputCodec(id[1], Integer.parseInt(id[2]), Wire.mac(id[4]),
                    false, Integer.parseInt(id[3]), sc != null);
            if(fixture!=null)fixture.begin();else codec.begin();
            List<Attitude> samples = new ArrayList<>();
            int received = 0, rejected = 0, startup = 0;
            boolean connected = false;
            String row;
            while (!"events".equals(row = in.readLine())) {
                // Raw notifications include connection setup, reference events begin at the marker.
                if ("connected".equals(row)) { connected = true; continue; }
                ++received;
                try {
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
                    if (sc != null) sc.receive(b, connected, codec.battery());
                } catch (RuntimeException e) {
                    if (rejected++ == 0) System.err.println(label+" first rejected notification "
                            +received+" ("+e.getClass().getSimpleName()+")");
                }
            }
            int expected = 0;
            double worst = 0;
            while (!"end".equals(row = in.readLine())) {
                if (sc != null && (row.startsWith("MOVE ") || row.startsWith("FACELETS "))) {
                    sc.compare(row);
                    continue;
                }
                if (expected < samples.size()) worst = Math.max(worst, error(row, samples.get(expected)));
                ++expected;
            }
            if (sc != null) {
                sc.finish();
                ++scSessions;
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
