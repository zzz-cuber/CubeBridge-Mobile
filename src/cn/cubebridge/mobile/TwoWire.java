// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One 24-sticker timeline per virtual 2x2. No edges or 3x3 history. */
final class TwoWire implements Frames {
    final boolean gan;
    private final Wire.Codec codec;
    private Cube model;
    private int level, sequence;
    private long clock, previous=-1;
    private final int[] codes=new int[6], intervals=new int[6];

    TwoWire(String brand,byte[] id,Cube initial,int battery) {
        gan="gan".equals(brand);
        if(!gan && !"moyu".equals(brand) || initial.order!=2)throw new IllegalArgumentException("2x2");
        codec=gan ? Wire.gan251(id) : Wire.moyu(id);
        model=initial.copy();
        level=100;
        battery(battery);
    }

    void battery(int value){if(value>=0 && value<=100)level=value;}
    void forget(){
        previous=-1;
        Arrays.fill(codes,0);
        Arrays.fill(intervals,0);
    }
    boolean reconcile(Cube cube,int battery){
        if(cube.order!=2)throw new IllegalArgumentException("2x2");
        battery(battery);
        if(Arrays.equals(cube.ca,model.ca))return false;
        model=cube.copy();
        forget();
        return true;
    }

    byte[] request(byte[] bytes){return codec.decrypt(bytes);}
    byte[] record(int op,int... values){return codec.encrypt(Pocket.ganRecord(op,values));}
    byte[] info(){
        if(gan)return codec.encrypt(Pocket.ganName());
        byte[] frame=new byte[20];
        frame[0]=(byte)0xa1;
        System.arraycopy(Pocket.MY_NAME.getBytes(StandardCharsets.US_ASCII),0,frame,1,8);
        // MY22 profile fields are independent of turn sequence and battery.
        byte[] profile={2,1,2,12,(byte)0xe0,(byte)0xb1};
        System.arraycopy(profile,0,frame,9,profile.length);
        return codec.encrypt(frame);
    }
    public byte[] snapshot(){
        return codec.encrypt(gan ? Pocket.ganState(model,sequence) : Pocket.myState(model,sequence));
    }
    byte[] power(){
        if(gan)return record(0xef,0,level);
        byte[] frame=new byte[20];
        frame[0]=(byte)0xa4;frame[1]=(byte)level;
        return codec.encrypt(frame);
    }
    byte[] switchReply(boolean enabled){
        byte[] frame=new byte[20];
        frame[0]=(byte)0xac;frame[1]=1;frame[2]=(byte)(enabled?1:0);
        return codec.encrypt(frame);
    }
    byte[] attitude(Attitude sample){
        if(gan)throw new IllegalStateException("MY22 only");
        if(sample!=null)return codec.encrypt(sample.moyuFrame());
        byte[] unit=new byte[20];unit[0]=(byte)0xab;unit[4]=64;
        return codec.encrypt(unit);
    }
    static boolean validReset(byte[] d){
        return Arrays.equals(d,new byte[]{(byte)0xd2,13,5,0x39,0x77,0,0,1,0x23,0x45,0x67,
                                         (byte)0x89,(byte)0xab,0,0,0,0,0,0,0});
    }
    public List<byte[]> initial(long unused){
        return Arrays.asList(info(),snapshot(),power());
    }
    private byte[] myTurn(int movement,int elapsed){
        System.arraycopy(codes,0,codes,1,5);
        System.arraycopy(intervals,0,intervals,1,5);
        codes[0]=movement;intervals[0]=elapsed;
        byte[] frame=new byte[20];
        frame[0]=(byte)0xa5;frame[13]=(byte)sequence;
        for(int i=0;i<6;i++){
            Wire.put(frame,8+16*i,16,intervals[i]);
            Wire.put(frame,112+3*i,3,codes[i]);
        }
        return codec.encrypt(frame);
    }
    public List<byte[]> move(int face,int turn,long ms){
        if(face<0 || face>2 || turn<0 || turn>2)throw new IllegalArgumentException("2x2 turn");
        List<byte[]> frames=new ArrayList<>(2);
        int direction=turn==1?0:turn;
        for(int k=0;k<(turn==1?2:1);k++){
            model.move(face,direction);
            sequence=(sequence+1)&(gan?65535:255);
            int elapsed=previous<0?0:(int)Math.min(65535,Math.max(0,ms-previous));
            previous=ms;
            clock+=Math.max(1,elapsed);
            frames.add(gan ? codec.encrypt(Pocket.ganMove(face,direction,sequence,clock))
                           : myTurn(Pocket.myEncode(face,direction),elapsed));
        }
        return frames;
    }
}
