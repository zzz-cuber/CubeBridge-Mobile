// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.Random;

public final class AttitudeTests {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    private static byte[] hex(String s) {
        byte[] bytes = new byte[s.length()/2];
        for (int i = 0; i < bytes.length; i++)
            bytes[i] = (byte)Integer.parseInt(s.substring(2*i, 2*i+2), 16);
        return bytes;
    }

    private static void near(Attitude q, double x, double y, double z, double w, double epsilon) {
        check(q != null);
        check(Math.abs(q.x-x) < epsilon && Math.abs(q.y-y) < epsilon
                && Math.abs(q.z-z) < epsilon && Math.abs(q.w-w) < epsilon);
        check(Math.abs(q.x*q.x + q.y*q.y + q.z*q.z + q.w*q.w - 1) < 1e-12);
    }

    private static void vectors() {
        // Independent frame constants for a single orientation with four nonzero components.
        byte[] gan = hex("1c000c0004000400000000000000000000000000");
        byte[] my = hex("ab000000e0000000e00000002000000020000000");
        byte[] qi = hex("cc1000000064fe0c01f4fe0cfe0c80dd");
        Attitude q = Attitude.gan(gan, 4);
        near(q, -.5, .5, .5, -.5, 1e-12);
        near(Attitude.moyu(my), -.5, .5, .5, -.5, 1e-12);
        near(Attitude.qiyi(qi), -.5, .5, .5, -.5, 1e-12);
        check(Arrays.equals(q.ganFrame(), gan));
        check(Arrays.equals(q.moyuFrame(), my));
        check(Arrays.equals(q.qiyiFrame(100, 65536, 100), qi));
        near(Attitude.gan(hex("ec08c000c00040004000"), 16), -.5, .5, .5, -.5, 1e-12);
        near(Attitude.gan(hex("000000ec08c000c00040004000"), 40), -.5, .5, .5, -.5, 1e-12);
        // WeiLong V10 AI public 0xAB example from lukeburong/weilong-v10-ai-protocol.
        // Compare the transmitted components in smartcube-web-bluetooth order.
        near(Attitude.moyu(hex("ab47882cfff873493fa2b87509ecb43aff000000")),
                .988858215, .147810133, -.012041826, -.012906962, 1e-8);
        // First XMD-TornadoV4-i quaternion, poliva/smartcube-web-bluetooth @ 2077416d.
        near(Attitude.qiyi(hex("cc100004f663fdbcfe59fea0fdacdea1")),
                -.581616523, .352981062, -.424178947, -.597661117, 1e-8);
        q = Attitude.qiyi(hex("cc100000006400000000000003e8c321"));
        near(q, 0, 0, 0, 1, 1e-12);
        check(Arrays.equals(q.ganFrame(), hex("17fff00000000000000000000000000000000000")));
        check(Arrays.equals(q.moyuFrame(), hex("ab00000040000000000000000000000000000000")));
        byte[] wrapped = q.qiyiFrame(-1, 0x1ffff, -1);
        check(wrapped[2] == 99 && wrapped[3] == -1 && wrapped[4] == -1 && wrapped[5] == 0);
        check(q.qiyiFrame(99, 1, 200)[5] == 100);
    }

    private static void reject() {
        check(Attitude.gan(null, 4) == null && Attitude.moyu(null) == null && Attitude.qiyi(null) == null);
        byte[] good = hex("cc100004f663fdbcfe59fea0fdacdea1");
        for (int bit = 0; bit < 128; bit++) {
            byte[] damaged = good.clone();
            damaged[bit/8] ^= (byte)(1 << (bit%8));
            check(Attitude.qiyi(damaged) == null);
        }
        for (int size = 0; size <= 25; size++) {
            if (size != 16) check(Attitude.qiyi(Arrays.copyOf(good, size)) == null);
            if (size != 20) {
                check(Attitude.moyu(Arrays.copyOf(hex("ab00000040"), size)) == null);
                check(Attitude.gan(Arrays.copyOf(hex("17fff0"), size), 4) == null);
            }
        }
        for (int offset : new int[] {-1, 2, 15, 104, Integer.MAX_VALUE}) {
            check(Attitude.gan(new byte[20], offset) == null);
        }
        check(Attitude.gan(hex("47fff00000000000000000000000000000000000"), 4) == null);
        check(Attitude.gan(hex("ec087fff7fff00000000"), 16) == null);
        check(Attitude.gan(hex("ec088000000000000000"), 16) == null);
        check(Attitude.moyu(hex("a300000040000000000000000000000000000000")) == null);
        check(Attitude.moyu(hex("ab00000020000000000000000000000000000000")) == null);
        check(Attitude.moyu(hex("ab00000080000000000000000000000000000000")) == null);
        for (String invalid : new String[] {"fe100000006400000000000003e8",
                "cc110000006400000000000003e8", "cc10000000640000000000000000",
                "cc10000000640000000000000500"}) {
            byte[] bad = Arrays.copyOf(hex(invalid), 16);
            int crc = Wire.crc16(bad, 0, 14);
            bad[14] = (byte)crc;
            bad[15] = (byte)(crc >>> 8);
            check(Attitude.qiyi(bad) == null);
        }
    }

    private static void roundTrips() {
        Random random = new Random(20261225);
        for (int i = 0; i < 1024; i++) {
            double x = random.nextGaussian(), y = random.nextGaussian();
            double z = random.nextGaussian(), w = random.nextGaussian();
            double norm = Math.sqrt(x*x + y*y + z*z + w*w);
            byte[] payload = new byte[8];
            int pos = 0;
            for (double c : new double[] {w, x, y, z}) {
                int mag = (int)(Math.abs(c) / norm * 32767);
                payload[pos++] = (byte)((mag >>> 8) | (c < 0 ? 128 : 0));
                payload[pos++] = (byte)mag;
            }
            Attitude q = Attitude.gan(payload, 0);
            near(q, x/norm, y/norm, z/norm, w/norm, .0001);
            near(Attitude.gan(q.ganFrame(), 4), q.x, q.y, q.z, q.w, .00005);
            near(Attitude.moyu(q.moyuFrame()), q.x, q.y, q.z, q.w, 1e-8);
            near(Attitude.qiyi(q.qiyiFrame(i, 96L*i, i%101)), q.x, q.y, q.z, q.w, .0011);
        }
    }

    public static void main(String[] args) {
        vectors();
        reject();
        roundTrips();
        System.out.println("AttitudeTests PASS: GAN, MoYu and QiYi vectors, invalid samples, 1024 orientations");
    }
}
