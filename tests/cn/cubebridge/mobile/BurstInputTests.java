// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.*;

public final class BurstInputTests {
    static int checks, restored;
    static final byte[] ID=Wire.mac("C1:12:32:01:33:40");
    static void ok(boolean test,String message){
        ++checks;
        if(!test)throw new AssertionError(message);
    }
    static int code(int n){return ((n*7)^(n/7))%12;}
    static void verify(InputCodec.Batch b,int start,int count){
        ok(b.moves.size()==count && !b.mismatch && !b.unsupportedSlice,"moves "+b.moves.size()+" at "+start);
        for(InputCodec.Move m:b.moves){
            ok(2*m.face+m.turn/2==code(start++),"wrong move");
            restored++;
        }
    }
    static byte[] next(LiveFrames src,int i){
        int c=code(i);
        List<byte[]> frames=src.move(c/2,2*(c%2),i*50L);
        src.movePublished(i*50L);
        return frames.get(0);
    }
    static InputCodec init(LiveFrames src,String brand,int gen){
        InputCodec in=new InputCodec(brand,gen,ID,false,3,true);
        for(byte[] d:src.initial(0))in.feed(d);
        ok(in.ready(),"ready "+brand);
        return in;
    }
    static void buffered(String brand,int depth){
        LiveFrames src=Frames.create(brand,ID,new Cube(),38);
        InputCodec in=init(src,brand,2);
        int l=0;
        for(int j=0;j<300;j++){
            byte[][] frames=new byte[depth+3][];
            for(int i=0;i<frames.length;i++)frames[i]=next(src,l+i);
            verify(in.feed(frames[depth+1]),l,0);
            verify(in.feed(frames[depth]),l,0);
            verify(in.feed(frames[depth+1]),l,0);
            ok(in.missing() && in.reordering() && in.historyRequest()==null && in.reset()==null,"no write during reorder");
            verify(in.feed(frames[2]),l,depth+2);
            verify(in.feed(frames[depth+2]),l+depth+2,1);
            ok(!in.missing() && !in.reordering(),"reordered in same stream");
            verify(in.feed(frames[depth+1]),l,0);
            in.stateRequest();
            ok(in.feed(src.snapshot()).state!=null,"absolute state after wrap");
            l+=frames.length;
        }
        byte[] old=src.snapshot(),last=null;
        for(int i=0;i<depth+1;i++)last=next(src,l+i);
        verify(in.feed(last),l,0);
        in.reanchor();in.stateRequest();
        ok(in.feed(old).state==null && in.feed(src.snapshot()).state!=null && !in.missing(),"stale anchor");
    }
    static void qiyi(){
        // The real-time-only mode has NO history, so these can only recover
        // by replaying the actual out-of-order notifications.
        LiveFrames src=Frames.create("qiyi",ID,new Cube(),41);
        InputCodec in=init(src,"qiyi",0);
        for(int i=0;i<1200;i+=3){
            byte[] a=next(src,i),b=next(src,i+1),c=next(src,i+2);
            if((code(i)^1)==code(i+1)){
                // Without history, the first two turns cancel and leave no
                // evidence in C. Do not invent moves or replay old timestamps.
                verify(in.feed(c),i+2,1);
                verify(in.feed(b),i,0);verify(in.feed(a),i,0);
                ok(!in.reordering(),"no inferred inverse pair");
                continue;
            }
            verify(in.feed(c),i,0);verify(in.feed(c),i,0);
            verify(in.feed(b),i,0);
            ok(in.missing() && in.reordering() && in.reset()==null && in.historyRequest()==null,"no reads");
            verify(in.feed(a),i,3);
            ok(!in.reordering(),"QiYi replay all held turns");
            verify(in.feed(c),i,0);
        }
        byte[] old=src.snapshot();
        next(src,1200);
        verify(in.feed(next(src,1201)),1200,0);
        in.reanchor();in.stateRequest();
        ok(in.feed(old).state==null && in.feed(src.snapshot()).state!=null && !in.missing(),"QiYi stale read");
    }
    static byte[] qi(int opcode,int ts,Cube picture,int index,boolean history){
        byte[] body=new byte[opcode==3?90:34];
        body[0]=(byte)opcode;Wire.put(body,8,32,ts);
        Wire.qyPack(body,5,picture);
        if(opcode==3){
            int x=code(index);
            body[32]=(byte)Wire.qyCode(x/2,2*(x%2));
            if(history)for(int i=0;i<=index;i++){
                int event=code(i);
                Wire.put(body,8*(34+5*i),32,ts-80*(index-i));
                body[38+5*i]=(byte)Wire.qyCode(event/2,2*(event%2));
            }
        }
        return Wire.qySeal(body);
    }
    static void qiyiClock(){
        for(boolean corrupt:new boolean[]{true,false}){
            InputCodec in=new InputCodec("qiyi",0,ID,false,3,true);
            Cube c=new Cube();
            ok(in.feed(qi(2,-141,c,0,false)).state!=null,"clock baseline");
            for(int i=0;i<2;i++)c.move(code(i)/2,2*(code(i)%2));
            Cube checkpoint=c.copy();
            if(corrupt)checkpoint.move(1,0);
            verify(in.feed(qi(3,19,checkpoint,1,false)),0,0);
            c.move(code(2)/2,2*(code(2)%2));
            InputCodec.Batch result=in.feed(qi(3,99,c,2,true));
            verify(result,0,corrupt?0:3);
            if(corrupt)ok(in.reordering(),"contradictory picture is never a turn");
            else ok(result.moves.get(2).timeMs==150 && !in.missing(),"U32 wrap and current mirror");
        }
    }
    static void gan4(){
        LiveFrames src=Frames.output("gan","G4",ID,new Cube(),59);
        InputCodec in=init(src,"gan",4);
        int start=0;
        for(int j=0;j<115;j++){
            // Push the live stream ahead by more than the old 16-slot limit.
            // History replies are not allowed to overwrite a timestamped move.
            byte[][] packets=new byte[32][];
            for(int i=0;i<32;i++)packets[i]=next(src,start+i);
            verify(in.feed(packets[0]),start,1);
            verify(in.feed(packets[31]),start+1,0);
            verify(in.feed(packets[20]),start+1,0);
            int count=1,queries=0;
            while(in.missing()){
                ok(++queries<=6,"bounded history reads");
                byte[] request=in.historyRequest();
                byte[] clear=Wire.gan(ID,false).decrypt(request);
                int end=clear[2]&255,length=clear[4]&255;
                ok((end&1)==1 && length>0 && length<=16 && (length&1)==0 && end+1>=length,"bounded D1 read");
                OutputCodec.Reply response=src.command(request,0);
                ok(response.history && response.data.size()==1,"history reply");
                for(byte[] packet:response.data){
                    InputCodec.Batch b=in.feed(packet);
                    verify(b,start+count,b.moves.size());count+=b.moves.size();
                }
            }
            ok(count==32 && !in.reordering(),"no holes");
            verify(in.feed(packets[20]),start,0);
            in.stateRequest();ok(in.feed(src.snapshot()).state!=null,"Gen4 expected position");start+=32;
        }
    }
    public static void main(String[] args){
        buffered("moyu",5);buffered("gan",7);qiyi();qiyiClock();gan4();
        System.out.println("BurstInputTests PASS "+checks+" checks, "+restored+" ordered turns including wraps and held notifications");
    }
}
