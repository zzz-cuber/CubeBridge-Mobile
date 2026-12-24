// SPDX-License-Identifier: GPL-3.0-only
// 2x2 wire layouts. Interoperability references and MIT notices in THIRD_PARTY_NOTICES.md.
package cn.cubebridge.mobile;

import java.nio.charset.StandardCharsets;

/** MY22 and GAN 251 UI. Neither model has a 3x3 edge permutation. */
final class Pocket {
    static final String GAN_NAME = "GAN251Ui", MY_NAME = "WCU_MY22";
    private static final String COLORS = "FBUDLR";
    private static final int[] MASK = {2,32,8,1,16,4};
    private static final int[] MY_AXIS = {2,0,1};

    static int myDecode(int raw) {
        if (raw < 0 || raw >= 6) throw new IllegalArgumentException("MY22 move");
        return MY_AXIS[raw/2]*2 + (raw&1);
    }
    static int myEncode(int face,int turn) {
        if (face<0 || face>2 || (turn!=0 && turn!=2)) throw new IllegalArgumentException("MY22 axis");
        return ((face+1)%3)*2 + turn/2;
    }
    static Cube readMy(byte[] raw) {
        if (raw.length!=20) return null;
        char[] faces=new char[24];
        for (int f=0; f<6; f++) {
            int block=COLORS.indexOf(Cube.FACES.charAt(f));
            for (int i=0; i<4; i++) {
                int color=Wire.get(raw,8+12*block+3*i,3);
                if (color>5) return null;
                faces[4*f+i]=COLORS.charAt(color);
            }
        }
        return Cube.fromPocket(new String(faces));
    }
    static byte[] myState(Cube cube,int serial) {
        if (cube.order!=2) throw new IllegalArgumentException("order");
        byte[] raw=new byte[20];
        raw[0]=(byte)0xa3;
        raw[10]=(byte)serial;
        String s=cube.facelets();
        for (int i=0;i<24;i++) {
            int block=COLORS.indexOf(Cube.FACES.charAt(i/4));
            Wire.put(raw,8+12*block+3*(i%4),3,COLORS.indexOf(s.charAt(i)));
        }
        return raw;
    }

    static Cube readGan(byte[] d,int start) {
        Cube cube=new Cube(2);
        int remaining=255,twist=0;
        for(int i=0;i<7;i++) {
            int p=Wire.get(d,start+i*3,3),o=Wire.get(d,start+21+i*2,2);
            if ((remaining & (1<<p))==0 || o>2) return null;
            cube.ca[i]=p|(o<<3);
            remaining^=1<<p;
            twist+=o;
        }
        cube.ca[7]=Integer.numberOfTrailingZeros(remaining)|(((3-twist%3)%3)<<3);
        return cube.valid()?cube:null;
    }

    static int ganFace(int mask) {
        for (int i=0;i<MASK.length;i++) if(mask==MASK[i])return i;
        return -1;
    }

    static byte[] ganState(Cube cube,int serial) {
        byte[] d=new byte[20];
        d[0]=(byte)0xed;d[1]=14;
        d[2]=(byte)serial;d[3]=(byte)(serial>>8);
        for(int i=0;i<7;i++) {
            Wire.put(d,32+3*i,3,cube.ca[i]&7);
            Wire.put(d,53+2*i,2,cube.ca[i]>>3);
        }
        Wire.put(d,67,2,cube.ca[7]>>3);
        // Identity padding for Gen4 readers with a fixed-size state structure.
        for(int i=0;i<11;i++) Wire.put(d,69+4*i,4,i);
        return finish(d);
    }
    static byte[] ganMove(int face,int turn,int serial,long ms) {
        byte[] d=new byte[20];
        d[0]=1;d[1]=7;
        for(int i=0;i<4;i++) d[2+i]=(byte)(ms>>>(8*i));
        d[6]=(byte)serial;d[7]=(byte)(serial>>8);
        d[8]=(byte)(MASK[face] | ((turn==1 ? 2 : turn/2)<<6));
        return finish(d);
    }
    static byte[] ganName() {
        byte[] d=new byte[20], name=GAN_NAME.getBytes(StandardCharsets.US_ASCII);
        d[0]=(byte)0xfc;d[1]=(byte)(1+name.length);
        System.arraycopy(name,0,d,3,name.length);
        return finish(d);
    }
    static byte[] ganRecord(int op,int... bytes) {
        byte[] d=new byte[20];d[0]=(byte)op;d[1]=(byte)bytes.length;
        for(int i=0;i<bytes.length;i++) d[i+2]=(byte)bytes[i];
        return finish(d);
    }
    static byte[] finish(byte[] raw) {
        int end=raw.length-2, crc=Wire.ccitt(raw,0,end);
        raw[end]=(byte)crc;raw[end+1]=(byte)(crc>>8);
        return raw;
    }
}
