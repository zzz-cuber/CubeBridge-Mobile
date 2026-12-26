// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;

/** Input-only tests. Explicit CRC boundaries, mixed notifications and serial rollover. */
public final class TwoInputTests {
    private static final byte[] id=Wire.mac("C0:00:00:01:02:03");
    private static final Wire.Codec wire=Wire.gan251(id);
    private static int checks;
    private static void check(boolean ok,String reason){
        checks++;
        if(!ok)throw new AssertionError(reason);
    }
    private static TwoInput start(int serial){
        TwoInput src=new TwoInput(true,id,true);
        byte[] raw=Pocket.ganState(new Cube(2),serial);
        check(src.feed(wire.encrypt(raw)).state.solved() && src.anchor()==serial,"initial state");
        return src;
    }
    private static byte[] cat(byte[]... packets){
        int bytes=0;
        for(byte[] p:packets)bytes+=p.length;
        byte[] out=new byte[bytes];
        int i=0;
        for(byte[] p:packets){System.arraycopy(p,0,out,i,p.length);i+=p.length;}
        return out;
    }
    private static byte[] pack(byte[] records,int size){
        byte[] message=Arrays.copyOf(records,size);
        int crc=Wire.ccitt(message,0,size-2);
        message[size-2]=(byte)crc;
        message[size-1]=(byte)(crc>>>8);
        return wire.encrypt(message);
    }
    private static byte[] step(int face,int serial,int tick){
        return Arrays.copyOf(Pocket.ganMove(face,0,serial,tick),9);
    }
    private static final byte[] unit={(byte)0xec,8,0x7f,(byte)0xff,0,0,0,0,0,0};
    private static void frames(){
        TwoInput waiting=new TwoInput(true,id,true);
        waiting.begin();
        check(waiting.feed(pack(step(0,9,100),20)).moves.isEmpty(),"don't manufacture moves before the baseline");
        check(waiting.feed(wire.encrypt(Pocket.ganState(new Cube(2),8))).state==null,"startup snapshot predating first live turn");
        check(waiting.feed(wire.encrypt(Pocket.ganState(new Cube(2),9))).state!=null,"matching startup snapshot");
        TwoInput src=start(0);
        InputCodec.Batch pair=src.feed(pack(cat(unit,step(0,1,100)),21));
        check(pair.pose!=null && pair.moves.size()==1 && src.anchor()==1,"pose and move in one record set");
        InputCodec.Batch aux=src.feed(pack(cat(step(1,2,200),new byte[]{(byte)0xec,2,0,0}),16));
        check(aux.pose==null && aux.moves.size()==1 && aux.moves.get(0).timeMs==100 &&
                "GAN251_POSE".equals(aux.diagnostic) && !aux.suspect,"bad pose cannot eat move");
        InputCodec.Batch two=src.feed(pack(cat(step(2,3,250),step(1,4,350)),20));
        check(two.moves.size()==2 && two.moves.get(1).turn==0 && src.anchor()==4,"two live turns");
        InputCodec.Batch tail=src.feed(pack(cat(step(0,5,20),new byte[]{(byte)0xff,(byte)0xff}),20));
        check(tail.moves.size()==1 && tail.moves.get(0).timeMs==250 && !tail.mismatch &&
                "GAN251_CLOCK".equals(tail.diagnostic),"clock bounce preserves a consecutive turn");
        byte[] noisy=pack(unit,20);
        noisy[7]^=0x10;
        InputCodec.Batch joined=src.feed(cat(pack(step(1,6,30),20),noisy,pack(step(0,7,50),20)));
        check(joined.moves.size()==2 && joined.suspect && "GAN251_CRC".equals(joined.diagnostic) &&
                joined.moves.get(1).timeMs==280 && src.anchor()==7,"CRC isolated to one notification");
        InputCodec.Batch many=src.feed(cat(pack(unit,20),pack(unit,20),pack(unit,20),pack(unit,20),pack(unit,20)));
        check("GAN251_MULTI".equals(many.diagnostic) && many.pose!=null && many.moves.isEmpty(),"coalesced delivery");
        byte[] corruptMove=pack(step(0,8,80),20);
        corruptMove[9]^=1;
        InputCodec.Batch bad=src.feed(corruptMove);
        check(bad.suspect && !bad.accepted && bad.moves.isEmpty() && src.anchor()==7,"invalid turn cannot advance");
        check(src.feed(new byte[4]).suspect && src.feed(new byte[514]).suspect,"length bounded");
        check(src.feed(pack(step(0,8,80),20)).moves.size()==1 && src.anchor()==8,"valid retransmission");
        InputCodec.Batch padded=src.feed(pack(cat(unit,new byte[]{(byte)0xee,100}),20));
        check("GAN251_TAIL".equals(padded.diagnostic)&&padded.pose!=null&&!padded.suspect,"trailing aux noise");
        InputCodec.Batch badState=src.feed(pack(new byte[]{(byte)0xed,7,9,0,0,0,0,0,0},20));
        check(badState.suspect&&src.ready()&&src.anchor()==8&&badState.state==null,"malformed state is not a new baseline");
        InputCodec.Batch gap=src.feed(pack(step(1,50,100),20));
        check(gap.mismatch && gap.moves.isEmpty()&&!src.ready(),"unrecoverable gap cannot become invented history");
        src.reanchor();src.stateRequest();
        check(src.feed(wire.encrypt(Pocket.ganState(new Cube(2),49))).state==null,"stale recovery rejected");
        check(src.feed(wire.encrypt(Pocket.ganState(new Cube(2),50))).state!=null,"baseline recovered");
    }
    private static void history(){
        for(int anchor:new int[]{0,1,253,254,255,256,32767,65533,65534,65535}){
            TwoInput src=start(anchor);
            check(src.feed(pack(step(2,anchor+2,160),20)).moves.isEmpty() && src.missing(),"held turn");
            byte[] req=wire.decrypt(src.historyRequest());
            int end=req[2]&255;
            check((req[0]&255)==0xd1 && (end&1)==1 && (req[4]&255)==2 && end<=255,"history window");
            InputCodec.Batch stale=src.feed(wire.encrypt(Pocket.ganRecord(0xd1,(end+2)&255,0x33)));
            check(stale.moves.isEmpty() && src.missing(),"wrong reply ignored");
            int raw=(end==((anchor+1)&255))?0x30:0x03;
            InputCodec.Batch valid=src.feed(wire.encrypt(Pocket.ganRecord(0xd1,end,raw)));
            check(valid.moves.size()==2 && valid.moves.get(0).face==0 && valid.moves.get(0).turn==2 &&
                    valid.moves.get(1).face==2 && src.anchor()==((anchor+2)&65535),"16-bit gap recovered with U' then F");
            check(src.feed(wire.encrypt(Pocket.ganRecord(0xd1,end,raw))).moves.isEmpty(),"history not replayed");
        }
        TwoInput src=start(0);
        src.feed(pack(step(2,2,100),20));src.historyRequest();
        InputCodec.Batch bad=src.feed(wire.encrypt(Pocket.ganRecord(0xd1,1,0)));
        check(src.missing()&&bad.moves.isEmpty()&&"GAN251_HISTORY_BAD".equals(bad.diagnostic),"invalid padding");
        check(src.feed(pack(step(0,1,30),20)).moves.size()==2 && src.anchor()==2,"out of order repaired by live moves");
    }
    public static void main(String[] args){
        frames();history();
        System.out.println("TwoInputTests PASS: "+checks+" checks, CRC, 16/20/21 bytes, joined frames, clock, D1 windows");
    }
}
