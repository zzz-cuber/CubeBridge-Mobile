// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;

/** Verify real frame sequencing without Android, including contradictory history. */
public final class InputRecoveryTests {
    private static final byte[] ID=Wire.mac("C0:00:00:01:02:03");
    private static final Wire.Codec W=Wire.gan251(ID);
    private static int checks;
    private static void ck(boolean value,String label){
        checks++;
        if(!value)throw new AssertionError(label);
    }
    private static byte[] state(Cube c,int seq){return W.encrypt(Pocket.ganState(c,seq));}
    private static byte[] turn(int face,int t,int seq,long ms){return W.encrypt(Pocket.ganMove(face,t,seq,ms));}
    private static TwoInput start(int seq){
        TwoInput src=new TwoInput(true,ID,true);
        ck(src.feed(state(new Cube(2),seq)).state!=null,"seed");
        return src;
    }
    private static void sequence(int first,boolean compact){
        TwoInput src=start(first);
        Cube cube=new Cube(2);
        int n=0;
        for(int i=1;i<=805;i++){
            int actual=(first+i)&65535;
            int wire=compact?(first&0xff00)|(actual&255):actual;
            int f=i%3, t=(i%7==3?1:(i&1)*2);
            byte[] move=turn(f,t,wire,50L*i);
            InputCodec.Batch b=src.feed(move);
            cube.move(f,t);
            ck(!b.mismatch && src.anchor()==actual && b.moves.size()==(t==1?2:1),"wire sequence "+actual);
            if("GAN251_SERIAL8".equals(b.diagnostic))n++;
            ck(src.feed(move).moves.isEmpty(),"no duplicate");
            if(i%43==0 || (actual&255)==0){
                src.stateRequest();
                InputCodec.Batch verify=src.feed(state(cube,wire));
                ck(verify.state!=null && !verify.mismatch && verify.moves.isEmpty(),"matching state "+actual);
                ck(src.feed(state(cube,wire)).state==null,"ignore unsolicited repeated state");
            }
        }
        ck(n==(compact?1:0),"retain full 16 bits when present");
    }
    private static void composite(){
        TwoInput src=start(65534);
        byte[] frame=new byte[20];
        System.arraycopy(Pocket.ganMove(0,1,65535,50),0,frame,0,9);
        System.arraycopy(Pocket.ganMove(1,2,0,100),0,frame,9,9);
        byte[] packet=W.encrypt(Pocket.finish(frame));
        InputCodec.Batch b=src.feed(packet);
        ck(b.moves.size()==3 && b.moves.get(0).face==0 && b.moves.get(1).face==0 &&
                b.moves.get(2).turn==2 && src.anchor()==0,"U2 R' spans 65535→0");
        ck(src.feed(packet).moves.isEmpty(),"suppress repeated composite");
        Cube cube=new Cube(2);cube.move(0,1);cube.move(1,2);
        src.stateRequest();
        ck(src.feed(state(cube,0)).state!=null,"U2 R' picture");
    }
    private static void last(){
        for(int seq:new int[]{0,1,254,255,65535}){
            TwoInput src=start(seq);
            Cube next=new Cube(2);next.move(1,0);
            src.stateRequest();
            ck(src.feed(state(next,seq+1)).state==null && src.waitingForTurn(),"hold ED");
            int end=W.decrypt(src.lastTurnRequest())[2]&255;
            ck(src.feed(W.encrypt(Pocket.ganRecord(0xd1,end,0x22))).moves.isEmpty(),"reject wrong face");
            ck(src.waitingForTurn() && src.anchor()==seq,"history must agree with real picture");
            src.lastTurnRequest();
            InputCodec.Batch b=src.feed(W.encrypt(Pocket.ganRecord(0xd1,end,(seq&1)==0?0xa0:0x0a)));
            ck(b.moves.size()==1 && b.moves.get(0).face==1 && !src.waitingForTurn(),"verified last R");
            ck(src.feed(turn(1,0,seq+1,100)).moves.isEmpty(),"no late duplicate");
        }
    }
    private static void replay(){
        TwoInput src=start(65530);
        src.reanchor();src.stateRequest();
        Cube actual=new Cube(2);
        byte[] delayed=state(actual,65530);
        for(int i=1;i<=32;i++){
            int f=i%3,t=i%2==0?2:1;
            actual.move(f,t);
            ck(src.feed(turn(f,t,65530+i,i*50L)).moves.isEmpty(),"wait for a baseline");
        }
        InputCodec.Batch b=src.feed(delayed);
        ck(b.state!=null && b.state.solved() && b.moves.size()==48 &&
                "GAN251_TAIL_OK".equals(b.diagnostic),"32 real records include 16 half-turns");
        Cube copy=b.state.copy();
        for(InputCodec.Move m:b.moves)copy.move(m.face,m.turn);
        ck(Arrays.equals(copy.ca,actual.ca) && src.anchor()==26,"correct turn order over wrap");
        src.reanchor();src.stateRequest();
        src.feed(turn(1,0,27,2000));
        src.feed(turn(1,2,29,2100));
        ck(src.feed(state(actual,26)).state==null && !src.ready(),"cannot bridge a missing action");
        actual.move(1,0);actual.move(0,2);
        b=src.feed(state(actual,28));
        ck(b.state!=null && b.moves.size()==1 && b.moves.get(0).turn==2,"only replay contiguous suffix");
        src.reanchor();src.stateRequest();
        for(int i=30;i<=62;i++)src.feed(turn(0,0,i,100L*i));
        ck(src.feed(state(new Cube(2),29)).state==null,"bounded replay window");
    }
    private static void stale(){
        TwoInput src=start(254);
        src.feed(turn(0,0,255,5000));
        ck(src.feed(turn(1,0,0,100)).moves.isEmpty()&&src.anchor()==255,"do not infer wrap from an older timestamp");
        ck(src.feed(turn(1,0,256,5050)).moves.size()==1 && src.anchor()==256,"real counter preserved");
    }
    public static void main(String[] args){
        sequence(244,false);sequence(65530,false);
        sequence(244,true);sequence(0x18f9,true);
        stale();composite();last();replay();
        System.out.println("InputRecoveryTests PASS: "+checks+" checks, 8/16-bit wraps, composite half turns, validated final history and bounded suffix");
    }
}
