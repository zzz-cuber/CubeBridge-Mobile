// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

final class SelfCheck {
    private static final String[] FAMILIES={"moyu","gan","qiyi"};
    private static final byte[] FIRST={(byte)0xc2,13,3,21,8,13};
    private static final byte[] SECOND={(byte)0xc6,6,19,2,71,21};

    // A closed, strictly in-memory check. No advertising or physical writes.
    static String run(){
        int pairs=0;
        for(String a:FAMILIES)for(String b:FAMILIES)if(!a.equals(b)){
            try{
                Cube ref=new Cube();
                ref.move(1,0);ref.move(0,2);
                OutputCodec src=new OutputCodec(a,FIRST,ref,81);
                InputCodec read=new InputCodec(a,2,FIRST,false);
                OutputCodec out=new OutputCodec(b,SECOND,ref,81);
                InputCodec client=new InputCodec(b,2,SECOND,false);
                for(byte[] frame:src.initial(1000))read.feed(frame);
                for(byte[] frame:out.initial(1000))client.feed(frame);
                if(!read.ready()||!client.ready())throw new IllegalStateException();
                for(int k=0;k<12;k++){
                    int face=k/2,turn=(k%2)*2;
                    long ms=1300+100*k;
                    int count=0;
                    for(byte[] raw:src.move(face,turn,ms)){
                        for(InputCodec.Move m:read.feed(raw).moves){
                            for(byte[] rep:out.move(m.face,m.turn,ms)){
                                for(InputCodec.Move result:client.feed(rep).moves){
                                    if(result.face!=face||result.turn!=turn)throw new IllegalStateException();
                                    count++;
                                }
                            }
                        }
                    }
                    if(count!=1)throw new IllegalStateException();
                }
                pairs++;
            } catch(RuntimeException e){return "未通过  "+a+" → "+b;}
        }
        return pairs+" 条转译路径通过，共核对 72 步";
    }
}
