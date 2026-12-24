// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

/** Host-side regression tests. No Android classes or hardware are required. */
public final class CoreTests {
    private static int checks;
    private static final String SOLVED = "UUUUUUUUURRRRRRRRRFFFFFFFFFDDDDDDDDDLLLLLLLLLBBBBBBBBB";
    private static final byte[] MAC = Wire.mac("E2:D3:B4:9A:AB:FF");

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    private static byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++)
            bytes[i] = (byte)Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        return bytes;
    }

    private static void same(Cube cube, Cube decoded, String field) {
        check(decoded != null && Arrays.equals(cube.ca, decoded.ca)
                && Arrays.equals(cube.ea, decoded.ea), field);
    }

    private static void packets() {
        check(Arrays.equals(MAC, hex("e2d3b49aabff")), "display address");
        check(Wire.mac("E2-D3-B4-9A-AB-FF") == null && Wire.mac("00:41") == null
                && Wire.mac("GG:00:00:00:00:00") == null && Wire.mac(null) == null, "bad addresses");
        byte[] checkBytes = ".123456789.".getBytes(StandardCharsets.US_ASCII);
        check(Wire.ccitt(checkBytes, 1, 9) == 0x29b1, "CCITT-FALSE");
        check(Wire.crc16(checkBytes, 1, 9) == 0x4b37, "MODBUS");
        byte[] frame = hex("ffffff");
        Wire.put(frame, 3, 16, 0x3456);
        check(Arrays.equals(frame, hex("e68adf")) && Wire.get(frame, 3, 16) == 0x3456,
                "MSB first, overwrite, guard bits");
        for (int width = 0; width <= 32; width++) {
            byte[] raw = new byte[6];
            int v = 0xabcdef12;
            Wire.put(raw, 7, width, v);
            check(Wire.get(raw, 7, width) == (int)(v & ((1L << width) - 1)), "width " + width);
        }
        try {
            Wire.get(new byte[4], Integer.MAX_VALUE, 8);
            throw new AssertionError("overflow");
        } catch (IllegalArgumentException expected) { checks++; }
        int[] qy = {8,7,4,3,10,9,6,5,2,1,12,11};
        int[] my = {4,5,10,11,0,1,6,7,8,9,2,3};
        for (int i = 0; i < 12; i++) {
            int face = i >> 1, turn = (i & 1) * 2;
            check(Wire.qyCode(face, turn) == qy[i] && Wire.qyMove(qy[i]) == i, "QY turn " + i);
            check(Wire.moyuCode(face, turn) == my[i] && Wire.moyuMove(my[i]) == i, "MY turn " + i);
        }
        check(Wire.qyCode(0, 1) == -1 && Wire.moyuCode(2, 1) == -1
                && Wire.qyMove(0) == -1 && Wire.moyuMove(12) == -1, "unsupported codes");

        Random random = new Random(12345);
        for (Wire.Codec codec : new Wire.Codec[] {Wire.gan(MAC, false), Wire.gan(MAC, true), Wire.moyu(MAC)}) {
            for (int len : new int[] {16, 17, 19, 20, 31, 32, 33, 64, 96}) {
                byte[] raw = new byte[len];
                random.nextBytes(raw);
                byte[] expected = raw.clone(), encoded = codec.encrypt(raw), saved = encoded.clone();
                check(Arrays.equals(expected, codec.decrypt(encoded)) && Arrays.equals(expected, raw)
                        && Arrays.equals(encoded, saved), "immutable codec " + len);
            }
        }
        for (int len = 5; len <= 92; len++) {
            byte[] content = new byte[len];
            random.nextBytes(content);
            byte[] encoded = Wire.qySeal(content);
            byte[] opened = Wire.qyOpen(encoded);
            check(encoded.length == ((len + 19) & ~15) && opened != null && opened.length == len + 4
                    && (opened[1] & 255) == len + 4 && Wire.crc16(opened, 0, opened.length) == 0
                    && Arrays.equals(content, Arrays.copyOfRange(opened, 2, len + 2)), "QY " + len);
        }
        check(Wire.qyOpen(new byte[0]) == null && Wire.qyOpen(new byte[15]) == null
                && Wire.qyOpen(new byte[112]) == null && Wire.qyOpen(null) == null, "bad QY length");
    }

    // Fixtures generated independently with CubeBridge3/main C functions,
    // esp_aes backed by BCrypt from tests/protocol, on a synthetic BLE address.
    private static void firmwareVectors() {
        Cube cube = new Cube();
        for (int move : new int[] {3,0,5,2,7,11,14,15,6,1,9,12,17}) cube.move(move / 3, move % 3);
        check(cube.facelets().equals("RUURUUURULBRDRFRFDFBBFFFBLDLBBRDLFDRFULDLRLDDBLUUBBFLD"), "C facelets");
        byte[] gan = hex("4a5443fa842a7605348cb0ed5400000000000000");
        check(Arrays.equals(Wire.ganState(cube, 0xa5), gan), "C GAN frame");
        same(cube, Wire.ganUnpack(gan, 12, true), "C GAN decode");
        byte[] gan0 = hex("0e47c5ce46ae8a9197643dee876160f37dca158b");
        byte[] gan1 = hex("8959bc42a3226884a393395c04736b3cc5d30ee4");
        check(Arrays.equals(Wire.gan(MAC, false).encrypt(gan), gan0)
                && Arrays.equals(Wire.gan(MAC, false).decrypt(gan0), gan), "C GAN");
        check(Arrays.equals(Wire.gan(MAC, true).encrypt(gan), gan1)
                && Arrays.equals(Wire.gan(MAC, true).decrypt(gan1), gan), "C AiCube");
        byte[] my = hex("a3048063312223a954aa84d81d0a3b1b86b143a5");
        check(Arrays.equals(Wire.moyuState(cube, 0xa5), my), "C MY3 frame");
        same(cube, Wire.moyuUnpack(my), "C MY3 decode");
        byte[] myEnc = hex("01a91e08ffa652fae2bf94b4b38aca60db1b1563");
        check(Arrays.equals(Wire.moyu(MAC).encrypt(my), myEnc)
                && Arrays.equals(Wire.moyu(MAC).decrypt(myEnc), my), "C MY3");
        byte[] qy = hex("0312345678311333130315121424544544050255214012342010205230534520");
        byte[] packed = qy.clone();
        Arrays.fill(packed, 5, 32, (byte)0xff);
        Wire.qyPack(packed, 5, cube);
        check(Arrays.equals(packed, qy), "C QYSC state");
        same(cube, Wire.qyUnpack(qy, 5), "C QYSC decode");
        byte[] qyEnc = hex("a3796343d5ce0de21d41d485669ef0754be99fe48b651221368020f44ce96b5e"
                + "6a1f4861e0ec4df22bc3aa4f6038fae4");
        check(Arrays.equals(Wire.qySeal(qy), qyEnc)
                && Arrays.equals(Arrays.copyOfRange(Wire.qyOpen(qyEnc), 2, 34), qy), "C QYSC");
        qyEnc[18] = (byte)(qyEnc[18] ^ 1);
        check(Wire.qyOpen(qyEnc) == null, "QYSC bad checksum");
    }

    private static void cubies() {
        Cube cube = new Cube();
        check(cube.solved() && SOLVED.equals(cube.facelets()), "solved");
        same(cube, Cube.fromFacelets("000000000111111111222222222333333333444444444555555555"), "centers");
        for (int f = 0; f < 6; f++) {
            for (int t = 0; t < 3; t++) {
                Cube other = cube.copy();
                other.move(f, t);
                check(!other.solved() && cube.solved(), "deep copy");
                other.move(f, 2 - t);
                check(other.solved(), "turn inverse");
            }
        }
        Random random = new Random(9502);
        for (int i = 0; i < 1000; i++) {
            cube.move(random.nextInt(6), random.nextInt(3));
            check(cube.valid(), "valid walk");
            same(cube, Cube.fromFacelets(cube.facelets()), "facelet walk");
            byte[] qy = new byte[34];
            Wire.qyPack(qy, 7, cube);
            same(cube, Wire.qyUnpack(qy, 7), "QY walk");
            byte[] my = Wire.moyuState(cube, i);
            check((my[19] & 255) == (i & 255), "MY counter wrap");
            same(cube, Wire.moyuUnpack(my), "MY walk");
            my[0] = (byte)0xa2;
            same(cube, Wire.moyuUnpack(my), "MY sync");
            byte[] gan = Wire.ganState(cube, i);
            check(Wire.get(gan, 4, 8) == (i & 255), "GAN counter wrap");
            same(cube, Wire.ganUnpack(gan, 12, true), "GAN walk");
            byte[] modern = new byte[19];
            for (int j = 0; j < 90; j++)
                Wire.put(modern, 40 + j + (j < 35 ? 0 : 2), 1, Wire.get(gan, 12 + j, 1));
            Wire.put(modern, 75, 2, 3);
            same(cube, Wire.ganUnpack(modern, 40, false), "GAN3/4 reserved bits");
        }
    }

    private static void malformed() {
        check(Cube.fromFacelets(null) == null && Cube.fromFacelets("") == null
                && Cube.fromFacelets("?" + SOLVED.substring(1)) == null, "invalid sticker");
        Cube bad = new Cube();
        bad.ca[0] = 8;
        check(Cube.fromFacelets(bad.facelets()) == null, "corner twist");
        bad = new Cube();
        bad.ea[0] = 1;
        check(Cube.fromFacelets(bad.facelets()) == null, "edge flip");
        bad = new Cube();
        bad.ea[0] = 2;
        bad.ea[1] = 0;
        check(Cube.fromFacelets(bad.facelets()) == null
                && Wire.ganUnpack(Wire.ganState(bad, 0), 12, true) == null, "parity");
        bad = new Cube();
        bad.ca[0] = 1;
        check(Cube.fromFacelets(bad.facelets()) == null
                && Wire.ganUnpack(Wire.ganState(bad, 0), 12, true) == null, "duplicate");
        byte[] gan = Wire.ganState(new Cube(), 1);
        Wire.put(gan, 47, 4, 15);
        check(Wire.ganUnpack(gan, 12, true) == null, "GAN piece index");
        Wire.put(gan, 47, 4, 0);
        Wire.put(gan, 33, 2, 3);
        check(Wire.ganUnpack(gan, 12, true) == null, "GAN orientation");
        check(Wire.ganUnpack(gan, Integer.MAX_VALUE, false) == null
                && Wire.ganUnpack(new byte[12], 12, true) == null, "GAN length");
        byte[] my = Wire.moyuState(new Cube(), 1);
        my[1] = (byte)0xff;
        check(Wire.moyuUnpack(my) == null && Wire.moyuUnpack(new byte[19]) == null, "MY malformed");
        byte[] qy = new byte[27];
        Wire.qyPack(qy, 0, new Cube());
        qy[0] = (byte)0xff;
        check(Wire.qyUnpack(qy, 0) == null && Wire.qyUnpack(qy, 1) == null, "QY malformed");
    }

    public static void main(String[] args) {
        packets();
        firmwareVectors();
        cubies();
        malformed();
        System.out.println("CoreTests PASS: " + checks + " checks including C packet fixtures and 1000 cube states");
    }
}
