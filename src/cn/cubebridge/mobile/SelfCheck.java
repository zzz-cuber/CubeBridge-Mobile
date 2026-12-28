// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

final class SelfCheck {
    private static final String[] FAMILIES={"moyu","gan","qiyi"};
    private static final byte[] FIRST={(byte)0xc2,13,3,21,8,13};
    private static final byte[] SECOND={(byte)0xc6,6,19,2,71,21};

    // Synthetic vectors never leave these temporary, isolated test encoders.
    private static void orientation(String source,String target){
        String src=MotionRoute.choose(source,"B","auto",true);
        String dst=MotionRoute.choose(target,"B","auto",true);
        LiveFrames real=Frames.output(source,src,FIRST,new Cube(),80);
        LiveFrames sim=Frames.output(target,dst,SECOND,new Cube(),80);
        InputCodec receive=new InputCodec(source,2,FIRST,false);
        InputCodec display=new InputCodec(target,2,SECOND,false);
        for(byte[] b:real.initial(0))receive.feed(b);
        for(byte[] b:sim.initial(0))display.feed(b);
        for(int i=0;i<4;i++){
            byte[] frame=new byte[20];frame[0]=(byte)0xab;
            for(int axis=0;axis<4;axis++)frame[4+axis*4]=(byte)(axis==i?-32:32);
            Attitude ref=Attitude.moyu(frame);
            long ms=50L*i;
            byte[] sample="qiyi".equals(source)?Wire.qySensor(ref.qiyiFrame(i,ms,80)):real.pose(ref,ms);
            InputCodec.Batch a=receive.feed(sample);
            if(a.pose==null || !a.moves.isEmpty() || a.state!=null)throw new IllegalStateException("source");
            byte[] translated=sim.pose(a.pose,ms);
            if("qiyi".equals(target)){
                if(translated!=null)throw new IllegalStateException("turns only");
                continue;
            }
            InputCodec.Batch b=display.feed(translated);
            Attitude q=b.pose;
            if(!a.moves.isEmpty() || !b.moves.isEmpty() || a.state!=null || b.state!=null || q==null ||
                    Math.abs(q.x*ref.x+q.y*ref.y+q.z*ref.z+q.w*ref.w)<0.99999)
                throw new IllegalStateException("orientation");
        }
    }

    // A closed, strictly in-memory check. No advertising or physical writes.
    static String run(){
        int pairs=0;
        for(int order:new int[]{3})for(String a:FAMILIES)for(String b:FAMILIES)
            if(!a.equals(b) && InputProfile.route(order,a,b)){
            try{
                Cube ref=new Cube(order);
                ref.move(1,0);ref.move(0,2);
                Frames src=Frames.create(a,FIRST,ref,81);
                InputCodec read=new InputCodec(a,2,FIRST,false,order);
                Frames out=Frames.create(b,SECOND,ref,81);
                InputCodec client=new InputCodec(b,2,SECOND,false,order);
                LocalCheck[] variants=GanBridge.route(order,a,b)?
                    new LocalCheck[]{new LocalCheck(b,GanBridge.I3),new LocalCheck(b,GanBridge.FOUR)}:new LocalCheck[0];
                for(LocalCheck extra:variants)extra.seed(ref,81);
                for(byte[] frame:src.initial(1000))read.feed(frame);
                for(byte[] frame:out.initial(1000))client.feed(frame);
                if(!read.ready()||!client.ready())throw new IllegalStateException();
                for(int k=0;k<12;k++){
                    int face=k/2,turn=(k%2)*2;
                    long ms=1300+50*k;
                    int count=0;
                    ref.move(face,turn);
                    for(byte[] raw:src.move(face,turn,ms)){
                        for(InputCodec.Move m:read.feed(raw).moves){
                            for(LocalCheck extra:variants){
                                extra.verify(m.face,m.turn,m.timeMs,ref);
                                if(extra.failed() || extra.checked()!=k+1)return "未通过  "+a+" 转魔方星球兼容方案";
                            }
                            for(byte[] rep:out.move(m.face,m.turn,ms)){
                                for(InputCodec.Move result:client.feed(rep).moves){
                                    if(result.face!=face||result.turn!=turn)throw new IllegalStateException();
                                    count++;
                                }
                            }
                        }
                    }
                    if(count!=1)throw new IllegalStateException();
                    client.stateRequest();
                    InputCodec.Batch snap=client.feed(out.snapshot());
                    if(snap.state==null||!snap.state.facelets().equals(ref.facelets()))throw new IllegalStateException();
                }
                orientation(a,b);
                pairs++;
            } catch(RuntimeException e){return "未通过  "+order+"阶 "+a+" → "+b;}
        }
        try{
            com.example.cubebridge.G2mPocket.INSTANCE.verify();
            pairs+=2;
        }catch(RuntimeException invalid){return "未通过  二阶 G2M 双向转译";}
        return pairs+" 条路径离线通过。三阶 72 步、模拟姿态转发 16 帧、奇艺拦截 8 帧，二阶 12 步。另验 GAN 方案 48 步。实机跟转请看目标 App。";
    }
}
