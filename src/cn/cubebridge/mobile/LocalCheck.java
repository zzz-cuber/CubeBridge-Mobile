// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

// An independent three-layer decoder for the selected target profile. No radio objects or
// callbacks, so this path cannot broadcast, issue a reset or reach the real App.
final class LocalCheck {
    private final String target;
    private static final byte[] FIXTURE={(byte)0xc1,7,9,2,18,6};
    private InputCodec receiver;
    private Frames sender;
    private Cube mirror;
    private int verified;
    private boolean fault;
    private final boolean gan4;
    private final String model;
    LocalCheck(String target){this(target,false);}
    LocalCheck(String target,boolean modern){this(target,modern?"G4":"B");}
    LocalCheck(String target,String model){this.target=target;this.model=model;gan4="G4".equals(model)&&"gan".equals(target);}
    boolean failed(){return fault;}
    int checked(){return verified;}
    void seed(Cube source,int level){
        if(fault)return;
        try{
            sender=Frames.output(target,model,FIXTURE,source,level);
            receiver=new InputCodec(target,gan4?4:2,FIXTURE,false);
            mirror=null;
            for(byte[] data:sender.initial(0)){
                InputCodec.Batch batch=receiver.feed(data);
                if(batch.state!=null)mirror=batch.state.copy();
            }
            fault=mirror==null||!source.facelets().equals(mirror.facelets());
        }catch(RuntimeException e){fault=true;}
    }
    void verify(int face,int turn,long timeMs,Cube actual){
        if(fault)return;
        try{
            int n=0;
            for(byte[] data:sender.move(face,turn,timeMs)){
                InputCodec.Batch b=receiver.feed(data);
                if(b.mismatch||b.unsupportedSlice){fault=true;return;}
                for(InputCodec.Move m:b.moves){
                    if(m.face!=face||m.turn!=(turn==1?0:turn)){fault=true;return;}
                    mirror.move(m.face,m.turn);
                    n++;
                }
            }
            if(n!=(turn==1?2:1)||!mirror.facelets().equals(actual.facelets()))fault=true;
            else verified+=n;
        }catch(RuntimeException e){fault=true;}
    }
}
