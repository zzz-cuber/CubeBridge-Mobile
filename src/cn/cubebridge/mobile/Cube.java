// SPDX-License-Identifier: GPL-3.0-only
// Port of CubeBridge3/main/cube_state.c, Copyright (C) 2026 The cubebridge authors
package cn.cubebridge.mobile;

/** A corner-only 2x2 or a 3x3 in the fixed URFDLB reference frame used by the bridge. */
final class Cube {
    static final String FACES = "URFDLB";

    // ca = corner | (twist << 3), ea = (edge << 1) | flip
    final int[] ca = new int[8];
    final int[] ea;
    final int order;

    private static final int[][] CW_CORNERS = {
        {3, 0, 1, 2, 4, 5, 6, 7},
        {20, 1, 2, 8, 15, 5, 6, 19},
        {9, 21, 2, 3, 16, 12, 6, 7},
        {0, 1, 2, 3, 5, 6, 7, 4},
        {0, 10, 22, 3, 4, 17, 13, 7},
        {0, 1, 11, 23, 4, 5, 18, 14}
    };
    private static final int[][] CW_EDGES = {
        {6, 0, 2, 4, 8, 10, 12, 14, 16, 18, 20, 22},
        {16, 2, 4, 6, 22, 10, 12, 14, 8, 18, 20, 0},
        {0, 19, 4, 6, 8, 17, 12, 14, 3, 11, 20, 22},
        {0, 2, 4, 6, 10, 12, 14, 8, 16, 18, 20, 22},
        {0, 2, 20, 6, 8, 10, 18, 14, 16, 4, 12, 22},
        {0, 2, 4, 23, 8, 10, 12, 21, 16, 18, 7, 15}
    };
    private static final int[][] CORNERS = {
        {8, 9, 20}, {6, 18, 38}, {0, 36, 47}, {2, 45, 11},
        {29, 26, 15}, {27, 44, 24}, {33, 53, 42}, {35, 17, 51}
    };
    private static final int[][] EDGES = {
        {5, 10}, {7, 19}, {3, 37}, {1, 46},
        {32, 16}, {28, 25}, {30, 43}, {34, 52},
        {23, 12}, {21, 41}, {50, 39}, {48, 14}
    };

    Cube() { this(3); }

    Cube(int order) {
        if (order != 2 && order != 3) throw new IllegalArgumentException("order");
        this.order = order;
        ea = new int[order == 2 ? 0 : 12];
        for (int i = 0; i < ca.length; i++) ca[i] = i;
        for (int i = 0; i < ea.length; i++) ea[i] = i * 2;
    }

    Cube copy() {
        Cube other = new Cube(order);
        System.arraycopy(ca, 0, other.ca, 0, ca.length);
        System.arraycopy(ea, 0, other.ea, 0, ea.length);
        return other;
    }

    // Anchor the current corner labels and twists to a user-confirmed solved
    // pose. Every subsequent snapshot and live turn uses the same basis.
    Cube relativeTo(Cube baseline) {
        if (baseline == null) return copy();
        if (order != 2 || baseline.order != 2) throw new IllegalArgumentException("order");
        Cube out = new Cube(2);
        int[] slots = new int[8];
        for (int i=0; i<8; i++) slots[baseline.ca[i]&7] = i;
        for (int i=0; i<8; i++) {
            int home = slots[ca[i]&7];
            out.ca[i] = home | ((((ca[i]>>3) + 3 - (baseline.ca[home]>>3)) % 3) << 3);
        }
        return out;
    }

    boolean solved() {
        if (order == 2) {
            String faces = facelets();
            for (int i=0; i<24; ++i) if (faces.charAt(i) != faces.charAt(i - i%4)) return false;
            return true;
        }
        for (int i = 0; i < ca.length; i++) if (ca[i] != i) return false;
        for (int i = 0; i < ea.length; i++) if (ea[i] != i * 2) return false;
        return true;
    }

    /** Apply the new move to the current state. 0=CW, 1=180, 2=CCW. */
    void move(int face, int turn) {
        if (face < 0 || face > 5 || turn < 0 || turn > 2) return;
        int[] tmp = new int[12];
        for (int step = 0; step <= turn; step++) {
            for (int i = 0; i < ca.length; i++) {
                int b = CW_CORNERS[face][i], a = ca[b & 7];
                tmp[i] = (a & 7) | ((((a >> 3) + (b >> 3)) % 3) << 3);
            }
            System.arraycopy(tmp, 0, ca, 0, ca.length);
            for (int i = 0; i < ea.length; i++) {
                int b = CW_EDGES[face][i];
                tmp[i] = ea[b >> 1] ^ (b & 1);
            }
            System.arraycopy(tmp, 0, ea, 0, ea.length);
        }
    }

    String facelets() {
        char[] s = new char[54];
        for (int i = 0; i < 6; i++) s[9 * i + 4] = FACES.charAt(i);
        for (int i = 0; i < ca.length; i++) {
            int piece = ca[i] & 7, twist = ca[i] >> 3;
            for (int n = 0; n < 3; n++)
                s[CORNERS[i][(n + twist) % 3]] = FACES.charAt(CORNERS[piece][n] / 9);
        }
        for (int i = 0; i < ea.length; i++) {
            int piece = ea[i] >> 1, flip = ea[i] & 1;
            for (int n = 0; n < 2; n++)
                s[EDGES[i][n ^ flip]] = FACES.charAt(EDGES[piece][n] / 9);
        }
        if (order == 2) {
            StringBuilder result = new StringBuilder(24);
            for (int f=0;f<6;f++) for (int k:QUAD) result.append(s[9*f+k]);
            return result.toString();
        }
        return new String(s);
    }

    private static final int[] QUAD = {0,2,6,8};

    static Cube fromPocket(String faces) {
        if (faces == null || faces.length() != 24) return null;
        char[] expanded = new char[54];
        for (int i=0;i<24;i++) expanded[9*(i/4)+QUAD[i%4]] = faces.charAt(i);
        String data = new String(expanded);
        char[] colors = FACES.toCharArray();
        Cube result = new Cube(2);
        for (int i=0;i<8;i++) result.ca[i] = pieceAt(data,colors,CORNERS,i);
        return result.valid() ? result : null;
    }

    // Compare every sticker in cyclic order. A mirrored corner must fail.
    private static int pieceAt(String s, char[] centers, int[][] table, int slot) {
        int size = table[slot].length;
        for (int piece = 0; piece < table.length; piece++) {
            for (int ori = 0; ori < size; ori++) {
                int n = 0;
                while (n < size && s.charAt(table[slot][(n + ori) % size])
                        == centers[table[piece][n] / 9]) n++;
                if (n == size) return size == 3 ? piece | (ori << 3) : (piece << 1) | ori;
            }
        }
        return -1;
    }

    /** The six centers define the colors. Reject unreachable cube states. */
    static Cube fromFacelets(String s) {
        if (s == null || s.length() != 54) return null;
        char[] centers = new char[6];
        for (int i = 0; i < centers.length; i++) {
            centers[i] = s.charAt(9 * i + 4);
            for (int j = 0; j < i; j++) if (centers[i] == centers[j]) return null;
        }
        Cube cube = new Cube();
        for (int i = 0; i < cube.ca.length; i++) cube.ca[i] = pieceAt(s, centers, CORNERS, i);
        for (int i = 0; i < cube.ea.length; i++) cube.ea[i] = pieceAt(s, centers, EDGES, i);
        return cube.valid() ? cube : null;
    }

    boolean valid() {
        int corners = 0, edges = 0, twists = 0, flips = 0, parity = 0;
        for (int i = 0; i < ca.length; i++) {
            if (ca[i] < 0 || ca[i] >= 24) return false;
            int piece = ca[i] & 7;
            if ((corners & (1 << piece)) != 0) return false;
            corners |= 1 << piece;
            twists += ca[i] >> 3;
            for (int j = 0; j < i; j++) if ((ca[j] & 7) > piece) parity ^= 1;
        }
        for (int i = 0; i < ea.length; i++) {
            if (ea[i] < 0 || ea[i] >= 24) return false;
            int piece = ea[i] >> 1;
            if ((edges & (1 << piece)) != 0) return false;
            edges |= 1 << piece;
            flips ^= ea[i] & 1;
            for (int j = 0; j < i; j++) if ((ea[j] >> 1) > piece) parity ^= 1;
        }
        return twists % 3 == 0 && (order == 2 || (flips == 0 && parity == 0));
    }
}
