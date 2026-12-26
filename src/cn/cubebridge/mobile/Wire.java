// SPDX-License-Identifier: GPL-3.0-only
// Port of CubeBridge3/main/{gan_crypto,gan_proto,gan_source,moyu_gatt,moyu_proto,qy_proto}.c
// Copyright (C) 2026 The cubebridge authors
package cn.cubebridge.mobile;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/** Bluetooth packet codecs shared by the physical and virtual endpoints. */
final class Wire {
    private Wire() {}

    private static boolean range(byte[] a, int offset, int count) {
        return a != null && offset >= 0 && count >= 0 && offset <= a.length - count;
    }

    private static void checkBits(byte[] a, int start, int width) {
        if (a == null || start < 0 || width < 0 || width > 32
                || start > Integer.MAX_VALUE - width || start + width > 8L * a.length)
            throw new IllegalArgumentException("bit range");
    }

    // Bit 0 is the high bit of byte 0. The full 32-bit result may be signed.
    static int get(byte[] a, int start, int width) {
        checkBits(a, start, width);
        int value = 0;
        for (int i = start; i < start + width; i++)
            value = (value << 1) | ((a[i >> 3] >>> (7 - (i & 7))) & 1);
        return value;
    }

    static void put(byte[] a, int start, int width, int value) {
        checkBits(a, start, width);
        for (int n = 0; n < width; n++) {
            int i = start + n, index = i >> 3, mask = 0x80 >> (i & 7);
            boolean set = ((value >>> (width - 1 - n)) & 1) != 0;
            a[index] = (byte)(set ? a[index] | mask : a[index] & ~mask);
        }
    }

    static byte[] mac(String address) {
        if (address == null || address.length() != 17) return null;
        byte[] result = new byte[6];
        for (int i = 0; i < result.length; i++) {
            if (i > 0 && address.charAt(i * 3 - 1) != ':') return null;
            int hi = Character.digit(address.charAt(i * 3), 16);
            int lo = Character.digit(address.charAt(i * 3 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            result[i] = (byte)((hi << 4) | lo);
        }
        return result;
    }

    private static final int[] GAN_KEY = {1,2,66,40,49,145,22,7,32,5,24,84,66,17,18,83};
    private static final int[] GAN_IV = {17,3,50,40,33,1,118,39,32,149,120,20,50,18,2,67};
    private static final int[] AI_KEY = {5,18,2,69,2,1,41,86,18,120,18,118,129,1,8,3};
    private static final int[] AI_IV = {1,68,40,6,134,33,34,40,81,5,8,49,130,2,33,6};
    private static final int[] MY_KEY = {21,119,58,92,103,14,45,31,23,103,42,19,155,103,82,87};
    private static final int[] MY_IV = {17,35,38,37,134,42,44,59,85,6,127,49,126,103,33,87};
    private static final SecretKeySpec QY_KEY = new SecretKeySpec(new byte[] {
        87,(byte)177,(byte)249,(byte)171,(byte)205,90,(byte)232,(byte)167,
        (byte)156,(byte)185,(byte)140,(byte)231,87,(byte)140,81,8
    }, "AES");

    static Codec gan(byte[] displayMac, boolean variant1) {
        return new Codec(displayMac, variant1 ? AI_KEY : GAN_KEY, variant1 ? AI_IV : GAN_IV);
    }

    // GAN 251 UI profile, smartcube-web-bluetooth 2077416d (see licenses/).
    static Codec gan251(byte[] displayMac) {
        return new Codec(displayMac, new int[]{0x58, 0x98, 0x61, 0xFC, 0x1F, 0xEC, 0xD7, 0x60, 0x9F, 0x85, 0xD3, 0x62, 0xBE, 0x37, 0x17, 0x2C},
                new int[]{0x7F, 0x61, 0xD0, 0x52, 0x75, 0xC1, 0x39, 0x52, 0x08, 0x2E, 0x54, 0x1D, 0x8A, 0x78, 0x63, 0x4D});
    }

    static Codec moyu(byte[] displayMac) {
        return new Codec(displayMac, MY_KEY, MY_IV);
    }

    // Existing cube protocols require raw AES blocks. Use the system provider.
    private static byte[] aes(SecretKeySpec key, boolean encrypt, byte[] input) {
        try {
            Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
            cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, key);
            return cipher.doFinal(input);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("BLE packet codec", e);
        }
    }

    static final class Codec {
        private final SecretKeySpec key;
        private final byte[] iv;

        private Codec(byte[] mac, int[] keyBase, int[] ivBase) {
            if (mac == null || mac.length != 6) throw new IllegalArgumentException("MAC");
            key = new SecretKeySpec(derive(keyBase, mac), "AES");
            iv = derive(ivBase, mac);
        }

        private static byte[] derive(int[] base, byte[] mac) {
            byte[] result = new byte[16];
            for (int i = 0; i < 16; i++)
                result[i] = (byte)(i < 6 ? (base[i] + (mac[5 - i] & 255)) % 255 : base[i]);
            return result;
        }

        private void xor(byte[] block) {
            for (int i = 0; i < 16; i++) block[i] ^= iv[i];
        }

        private void block(byte[] data, int offset, boolean encrypt) {
            byte[] block = Arrays.copyOfRange(data, offset, offset + 16);
            if (encrypt) xor(block);
            block = aes(key, encrypt, block);
            if (!encrypt) xor(block);
            System.arraycopy(block, 0, data, offset, 16);
        }

        // The first and last AES blocks overlap for 17–31 byte packets.
        // Reversing the order on receipt is required for 20-byte move frames.
        byte[] encrypt(byte[] raw) {
            if (!range(raw, 0, 16)) throw new IllegalArgumentException("short frame");
            byte[] result = raw.clone();
            block(result, 0, true);
            if (result.length > 16) block(result, result.length - 16, true);
            return result;
        }

        byte[] decrypt(byte[] frame) {
            if (!range(frame, 0, 16)) throw new IllegalArgumentException("short frame");
            byte[] result = frame.clone();
            if (result.length > 16) block(result, result.length - 16, false);
            block(result, 0, false);
            return result;
        }
    }

    // Indexed by URFDLB face * 2 + direction. Split half turns at the caller.
    private static final int[] QY_MOVES = {8,7,4,3,10,9,6,5,2,1,12,11};
    private static final int[] MY_MOVES = {4,5,10,11,0,1,6,7,8,9,2,3};

    private static int code(int[] table, int face, int turn) {
        if (face < 0 || face > 5 || (turn != 0 && turn != 2)) return -1;
        return table[face * 2 + turn / 2];
    }

    private static int move(int[] table, int code) {
        for (int i = 0; i < table.length; i++) if (table[i] == code) return i;
        return -1;
    }

    static int qyCode(int face, int turn) { return code(QY_MOVES, face, turn); }
    static int moyuCode(int face, int turn) { return code(MY_MOVES, face, turn); }
    static int qyMove(int code) { return move(QY_MOVES, code); }
    static int moyuMove(int code) { return move(MY_MOVES, code); }

    static int crc16(byte[] raw, int offset, int count) {
        if (!range(raw, offset, count)) throw new IllegalArgumentException("CRC range");
        int crc = 0xffff;
        for (int i = offset; i < offset + count; i++) {
            crc ^= raw[i] & 255;
            for (int b = 0; b < 8; b++) crc = (crc >>> 1) ^ ((crc & 1) != 0 ? 0xa001 : 0);
        }
        return crc;
    }

    static int ccitt(byte[] raw, int offset, int count) {
        if (!range(raw, offset, count)) throw new IllegalArgumentException("CRC range");
        int crc = 0xffff;
        for (int i = offset; i < offset + count; i++) {
            crc ^= (raw[i] & 255) << 8;
            for (int b = 0; b < 8; b++)
                crc = ((crc << 1) & 0xffff) ^ ((crc & 0x8000) != 0 ? 0x1021 : 0);
        }
        return crc;
    }

    private static final int QY_MAX = 96;
    private static final String QY_COLORS = "LRDUFB";

    static byte[] qySeal(byte[] content) {
        if (content == null || content.length < 1 || content.length > QY_MAX - 4)
            throw new IllegalArgumentException("QYSC content");
        int length = content.length + 4;
        byte[] raw = new byte[(length + 15) & ~15];
        raw[0] = (byte)0xfe;
        raw[1] = (byte)length;
        System.arraycopy(content, 0, raw, 2, content.length);
        int crc = crc16(raw, 0, length - 2);
        raw[length - 2] = (byte)crc;
        raw[length - 1] = (byte)(crc >>> 8);
        return aes(QY_KEY, true, raw);
    }

    // Keep the 16-byte sensor packet separate from ordinary FE state and commands.
    static byte[] qySensor(byte[] plain) {
        if (Attitude.qiyi(plain)==null) throw new IllegalArgumentException("QYSC attitude");
        return aes(QY_KEY,true,plain);
    }
    static byte[] qyOpen(byte[] frame) { return qyOpen(frame,false); }
    static byte[] qyInput(byte[] frame) { return qyOpen(frame,true); }
    private static byte[] qyOpen(byte[] frame,boolean sensor) {
        if (frame == null || frame.length < 16 || frame.length > QY_MAX
                || (frame.length & 15) != 0) return null;
        byte[] raw = aes(QY_KEY, false, frame);
        if (sensor && raw.length==16 && (raw[0]&255)==0xcc && raw[1]==16)
            return crc16(raw,0,16)==0 ? raw : null;
        int length = raw[1] & 255;
        if ((raw[0] & 255) != 0xfe || length < 9 || length > raw.length
                || crc16(raw, 0, length) != 0) return null;
        return Arrays.copyOf(raw, length);
    }

    static void qyPack(byte[] raw, int offset, Cube cube) {
        if (!range(raw, offset, 27)) throw new IllegalArgumentException("QYSC state range");
        String s = cube.facelets();
        for (int i = 0; i < 27; i++) {
            int lo = QY_COLORS.indexOf(s.charAt(2 * i));
            int hi = QY_COLORS.indexOf(s.charAt(2 * i + 1));
            raw[offset + i] = (byte)(lo | (hi << 4));
        }
    }

    static Cube qyUnpack(byte[] raw, int offset) {
        if (!range(raw, offset, 27)) return null;
        char[] s = new char[54];
        for (int i = 0; i < 54; i++) {
            int color = (raw[offset + (i >> 1)] >>> ((i & 1) * 4)) & 15;
            if (color >= 6) return null;
            s[i] = QY_COLORS.charAt(color);
        }
        return Cube.fromFacelets(new String(s));
    }

    // MoYu MY3 uses its own face order for both the blocks and their colors.
    private static final String MY_FACES = "FBUDLR";

    static byte[] moyuState(Cube cube, int serial) {
        byte[] raw = new byte[20];
        raw[0] = (byte)0xa3;
        raw[19] = (byte)serial;
        String s = cube.facelets();
        for (int f = 0; f < 6; f++) {
            int start = 8 + MY_FACES.indexOf(Cube.FACES.charAt(f)) * 24;
            for (int j = 0; j < 8; j++) {
                char color = s.charAt(f * 9 + j + (j >= 4 ? 1 : 0));
                put(raw, start + j * 3, 3, MY_FACES.indexOf(color));
            }
        }
        return raw;
    }

    static Cube moyuUnpack(byte[] raw) {
        if (raw == null || raw.length != 20
                || (raw[0] != (byte)0xa2 && raw[0] != (byte)0xa3)) return null;
        char[] s = new char[54];
        for (int f = 0; f < 6; f++) {
            s[f * 9 + 4] = Cube.FACES.charAt(f);
            int start = 8 + MY_FACES.indexOf(s[f * 9 + 4]) * 24;
            for (int j = 0; j < 8; j++) {
                int color = get(raw, start + j * 3, 3);
                if (color >= 6) return null;
                s[f * 9 + j + (j >= 4 ? 1 : 0)] = MY_FACES.charAt(color);
            }
        }
        return Cube.fromFacelets(new String(s));
    }

    static byte[] ganState(Cube cube, int serial) {
        byte[] raw = new byte[20];
        put(raw, 0, 4, 4);
        put(raw, 4, 8, serial);
        for (int i = 0; i < 7; i++) {
            put(raw, 12 + i * 3, 3, cube.ca[i] & 7);
            put(raw, 33 + i * 2, 2, cube.ca[i] >> 3);
        }
        for (int i = 0; i < 11; i++) {
            put(raw, 47 + i * 4, 4, cube.ea[i] >> 1);
            put(raw, 91 + i, 1, cube.ea[i] & 1);
        }
        return raw;
    }

    /** GAN omits the last corner and edge. Gen3/4 reserve two extra bits. */
    static Cube ganUnpack(byte[] raw, int startBit, boolean gen2) {
        int width = gen2 ? 90 : 92;
        if (raw == null || startBit < 0 || startBit > Integer.MAX_VALUE - width
                || startBit + width > 8L * raw.length) return null;
        Cube cube = new Cube();
        int corners = 0xff, edges = 0xfff, twists = 0, flips = 0;
        for (int i = 0; i < 7; i++) {
            int p = get(raw, startBit + i * 3, 3);
            int ori = get(raw, startBit + 21 + i * 2, 2);
            if ((corners & (1 << p)) == 0 || ori == 3) return null;
            corners ^= 1 << p;
            twists += ori;
            cube.ca[i] = p | (ori << 3);
        }
        cube.ca[7] = Integer.numberOfTrailingZeros(corners) | (((3 - twists % 3) % 3) << 3);
        int e = startBit + (gen2 ? 35 : 37);
        for (int i = 0; i < 11; i++) {
            int p = get(raw, e + i * 4, 4);
            int ori = get(raw, e + 44 + i, 1);
            if ((edges & (1 << p)) == 0) return null;
            edges ^= 1 << p;
            flips ^= ori;
            cube.ea[i] = (p << 1) | ori;
        }
        cube.ea[11] = (Integer.numberOfTrailingZeros(edges) << 1) | flips;
        return cube.valid() ? cube : null;
    }
}
