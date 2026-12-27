// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.security.MessageDigest;
import java.util.Locale;
import java.util.Random;

/**
 * Golden frames from zzz-cuber/qybridge (a61161e), cube_model.c and
 * qy_build_state_change, no history. See docs/qiyi16-port.md. Only
 * synthetic events, no recorded addresses, users or vendor app.
 */
public final class QiyiBoardTests {
    private static final String EXPECTED =
            "d120a2cd5adda3ee43f46ab340308cbb41b30414129f74013c721904019cbc18";

    public static void main(String[] args) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        QiyiBridge out = new QiyiBridge(new byte[6], new Cube(), 87);
        out.initial(0);
        Random random = new Random(20261101L);
        int total = 0, halves = 0, markers = 0;
        long now = 0, last = -1, previous = -1;
        int[] sequence = new int[31];
        for (int round = 0; round < 128; ++round) {
            for (int i = 0; i < 31; ++i) sequence[i] = random.nextInt(18);
            for (int i = 0; i < 62; ++i) {
                int move = i < 31 ? sequence[i] : sequence[61 - i];
                int face = move / 3, turn = i < 31 ? move % 3 : 2 - move % 3;
                out.setBattery(random.nextInt(101));
                now += i == 0 ? 1310 : i % 13 == 0 ? 0 : 27 + random.nextInt(62);
                if (turn == 1) ++halves;
                for (byte[] packet : out.move(face, turn, now)) {
                    byte[] raw = Wire.qyOpen(packet);
                    if (raw == null || raw.length != 94) throw new AssertionError("frame " + total);
                    long stamp = Wire.get(raw, 24, 32) & 0xffffffffL;
                    long expected = Math.max(previous + 2, (now - 1310) * 8 / 5 + 2);
                    if (stamp != expected || stamp * 5 / 8 <= last)
                        throw new AssertionError("clock " + total);
                    previous = stamp;
                    last = stamp * 5 / 8;
                    digest.update(raw);
                    if (raw[91] == 1) ++markers;
                    ++total;
                }
                out.movePublished(now);
            }
            if (!out.solved()) throw new AssertionError("unsolved round " + round);
        }
        StringBuilder hash = new StringBuilder();
        for (byte v : digest.digest()) hash.append(String.format(Locale.ROOT, "%02x", v & 255));
        if (total != 10550 || halves != 2614 || markers != 144 || !EXPECTED.contentEquals(hash))
            throw new AssertionError("board reference " + hash);
        System.out.println("QiyiBoardTests PASS: 128 rounds, 10550 frames, 991700 bytes, 144 solved flags");
    }
}
