// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/**
 * One normalized orientation sample in the bridge's x,y,z,w component order.
 * Packet layouts follow gan-web-bluetooth and smartcube-web-bluetooth.
 * A valid quaternion does not establish the physical zero pose of a cube.
 * All byte arrays here are plaintext. Transport framing belongs to the caller.
 */
final class Attitude {
    final double x, y, z, w;
    private static final double Q30 = 1073741824.0;

    private Attitude(double x, double y, double z, double w, double norm) {
        this.x = x / norm;
        this.y = y / norm;
        this.z = z / norm;
        this.w = w / norm;
    }

    private static Attitude sample(double x, double y, double z, double w) {
        double norm = Math.sqrt(x*x + y*y + z*z + w*w);
        if (!(norm >= 0.85 && norm <= 1.15)) return null;
        return new Attitude(x, y, z, w, norm);
    }

    // GAN uses sign-magnitude, most significant bit first, with w first.
    private static double ganComponent(byte[] d, int bit) {
        int word = Wire.get(d, bit, 16);
        return (word & 0x7fff) / (word >= 0x8000 ? -32767.0 : 32767.0);
    }

    static Attitude gan(byte[] d, int bitOffset) {
        if (d == null || bitOffset < 0 || bitOffset > Integer.MAX_VALUE - 64
                || bitOffset + 64 > d.length * 8L) return null;
        if (bitOffset == 4) {
            if (d.length != 20 || (d[0] & 0xf0) != 0x10) return null;
        } else if ((bitOffset & 7) != 0) return null;
        // The Gen4 record walker checks the containing opcode, length and CRC.
        return sample(ganComponent(d, bitOffset + 16), ganComponent(d, bitOffset + 32),
                ganComponent(d, bitOffset + 48), ganComponent(d, bitOffset));
    }

    private static int ganWord(double v) {
        int mag = (int)Math.round(Math.abs(v) * 32767);
        return v < 0 && mag != 0 ? mag | 0x8000 : mag;
    }

    byte[] ganFrame() {
        byte[] d = new byte[20]; // Gen2, angular velocity unavailable
        d[0] = 0x10;
        Wire.put(d, 4, 16, ganWord(w));
        Wire.put(d, 20, 16, ganWord(x));
        Wire.put(d, 36, 16, ganWord(y));
        Wire.put(d, 52, 16, ganWord(z));
        return d;
    }

    // MY32/MY22 use signed little-endian Q30 with the poliva w,x,y,z convention.
    private static double q30(byte[] d, int i) {
        int word = (d[i] & 255) | (d[i+1] & 255) << 8 | (d[i+2] & 255) << 16 | d[i+3] << 24;
        return word / Q30;
    }

    static Attitude moyu(byte[] d) {
        if (d == null || d.length != 20 || d[0] != (byte)0xab) return null;
        return sample(q30(d, 5), q30(d, 9), q30(d, 13), q30(d, 1));
    }

    private static void putQ30(byte[] d, int i, double v) {
        int word = (int)Math.round(v * Q30);
        for (int k = 0; k < 4; k++) d[i+k] = (byte)(word >>> (8*k));
    }

    byte[] moyuFrame() {
        byte[] d = new byte[20];
        d[0] = (byte)0xab;
        putQ30(d, 1, w);
        putQ30(d, 5, x);
        putQ30(d, 9, y);
        putQ30(d, 13, z);
        return d;
    }

    // QiYi CC 10 is independent of the FE move packets, with raw axes x,z,-y,w.
    private static double milli(byte[] d, int i) {
        return ((d[i] << 8) | (d[i+1] & 255)) / 1000.0;
    }

    static Attitude qiyi(byte[] plain) {
        if (plain == null || plain.length != 16 || plain[0] != (byte)0xcc || plain[1] != 16
                || Wire.crc16(plain, 0, 14) != ((plain[14] & 255) | (plain[15] & 255) << 8))
            return null;
        return sample(milli(plain, 6), -milli(plain, 10), milli(plain, 8), milli(plain, 12));
    }

    byte[] qiyiFrame(int seq, long ticks, int level) {
        byte[] d = new byte[16];
        d[0] = (byte)0xcc;
        d[1] = 16;
        d[2] = (byte)Math.floorMod(seq, 100);
        d[3] = (byte)(ticks >>> 8);
        d[4] = (byte)ticks;
        // On the public Tornado V4 i trace this byte matches the reported battery.
        d[5] = (byte)Math.max(0, Math.min(level, 100));
        Wire.put(d, 48, 16, (int)Math.round(x * 1000));
        Wire.put(d, 64, 16, (int)Math.round(z * 1000));
        Wire.put(d, 80, 16, (int)Math.round(-y * 1000));
        Wire.put(d, 96, 16, (int)Math.round(w * 1000));
        int crc = Wire.crc16(d, 0, 14);
        d[14] = (byte)crc;
        d[15] = (byte)(crc >>> 8);
        return d;
    }
}
