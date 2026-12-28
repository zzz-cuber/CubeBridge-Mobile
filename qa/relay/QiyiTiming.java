// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Locale;

/** An additional test receiver that only consumes the CURRENT action in
 * each QiYi notification. This is a stress model, not the vendor app.
 * The ordinary RelayFlow receiver also processes history on the same link. */
final class QiyiTiming {
    private static final int[] CODES={8,7,4,3,10,9,6,5,2,1,12,11};
    private static final int[] ALG={2,0,3,1}; // (R U R' U') x6
    private final Cube live=new Cube();
    private final int pause;
    private final boolean history;
    private final long[] recent = new long[11];
    private int events,requests,wrong,patternErrors,solves;
    private long stamp=-1;
    QiyiTiming(int pause,boolean history){ this.pause=pause; this.history=history; }
    int delay(byte[] frame){
        if(frame.length==96 && requests++%11==0)return pause;
        return 6;
    }
    void accept(byte[] packet){
        if(packet.length!=96)return;
        byte[] raw=Wire.qyOpen(packet);
        if(raw==null || raw.length!=94 || raw[2]!=3)throw new AssertionError("invalid turn");
        int key=-1;
        for(int i=0;i<CODES.length;i++)if(CODES[i]==(raw[34]&255))key=i;
        if(key<0)throw new AssertionError("invalid face");
        if(key!=ALG[events%4])wrong++;
        long tick=0;
        for(int i=3;i<7;i++)tick=(tick<<8)|(raw[i]&255);
        if(tick<=stamp)throw new AssertionError("time not increasing");
        if(!history && stamp>=0 && tick*5/8<=stamp*5/8)throw new AssertionError("ms collision");
        for(int i=0;i<11;i++){
            int off=36+5*i;
            if(history && i<events){
                long old=0;
                for(int k=0;k<4;k++)old=(old<<8)|(raw[off+k]&255);
                if(old!=recent[i] || raw[off+4]!=CODES[ALG[(events-i-1)%4]])
                    throw new AssertionError("previous action or timestamp");
            }else{
                for(int k=0;k<5;k++)if(raw[off+k]!=-1)throw new AssertionError("non-empty history slot");
            }
        }
        System.arraycopy(recent,0,recent,1,10);
        recent[0]=tick;
        stamp=tick;
        live.move(key/2,2*(key%2));
        if(!live.facelets().equals(Wire.qyUnpack(raw,7).facelets()))patternErrors++;
        if(raw[91]!=(live.solved()?1:0))throw new AssertionError("finish marker");
        if(live.solved())solves++;
        events++;
    }
    private boolean trial(RelayFlow f,int tps,int count){
        f.qyHistory=history;
        f.boot();
        if(f.hasSensor)f.pose(1);
        f.run(1800);f.named();f.attach();
        f.timer=this;
        for(int i=0;i<count;i++){
            int period=(i+1)*1000/tps-i*1000/tps;
            int key=ALG[i%4],face=key/2,turn=2*(key%2);
            f.cube.move(face,turn);f.fifo.add(key);f.submitted++;
            for(byte[] frame:f.source.move(face,turn,RelayFlow.now()))f.physical.notify(frame);
            f.run(period/2);
            if(f.hasSensor)f.pose(i+2);
            f.run(period-period/2);
        }
        f.run(1500);
        f.check(f.completed==count && f.fifo.isEmpty() && f.cube.solved() && f.target.solved(),"history receiver");
        f.check(f.orientations==0 && !f.yes("motionSupported") && !f.yes("poseWanted"),"QiYi orientation leaked");
        f.check(f.num("turns")==count && f.num("qyEnqueued")==count && f.num("submitted")==count &&
                f.num("qyCleared")==0 && f.num("queued")==0 && f.num("qyUncertain")==0 &&
                f.num("qyResyncs")==0 && f.num("packed")==0 && f.num("linkMoves")==events,"diagnostic accounting");
        f.check(f.num("qyTurnAcks")==solves,"action ACKs exclude hello");
        f.check(f.app.report().contains(history?"附带历史":"仅当前步"),"timing choice in report");
        System.out.printf(Locale.ROOT,"Timing %s -> %s mode=%s frames=%s %dTPS delay=%dms sent=%d history=%d live=%d solves=%d/%d%n",
                f.from,f.hasSensor?"SC (sensor input)":"SC",f.fast?"fast":"standard",history?"history":"single",tps,pause,count,f.completed,events,solves,count/24);
        f.finish();
        return events==count && wrong==0 && patternErrors==0 && solves==count/24;
    }
    private static void interruptedCheck(String from) {
        RelayFlow f=new RelayFlow(31,from,"qiyi",false,true);
        f.boot(); f.run(1800); f.named(); f.attach();
        f.burst(17,false);
        int before=f.seen;
        Cube bad=f.cube.copy(); bad.move(4,0);
        f.source.state(bad,73); // same move counter, inconsistent sticker report
        f.run(650);
        f.check(f.num("qyRechecks")==1 && f.num("qyResyncs")==0 &&
                f.str("faces").equals(f.cube.facelets()) && f.seen==before,"do not publish stale poll");
        f.source.state(f.cube,73);
        f.burst(16,false); // moves must still work while waiting for confirmation
        f.run(850);
        f.check(f.num("qyResyncs")==0 && f.num("qyCleared")==0 &&
                f.num("linkMoves")==33 && f.seen==before+16,"preserve live record after poll");
        before=f.seen;
        f.send(f.display.stateRequest()); f.run(1800);
        f.check(f.seen==before+1 && f.num("qyQueries")==1,"one reply per explicit query");
        f.burst(7,false);
        bad=f.cube.copy(); bad.move(3,0);
        f.source.state(bad,73);
        f.run(3200);
        f.check(f.num("qyRechecks")==2 && f.num("qyResyncs")==1 &&
                f.str("faces").equals(bad.facelets()) && f.num("turns")==40,
                "persistent mismatch must recover without inventing turns");
        f.finish();
    }
    private static void uncertain(){
        RelayFlow f=new RelayFlow(31,"gan","qiyi",false,true);
        f.boot();f.run(1800);f.named();f.attach();
        f.cube.move(1,0);
        for(byte[] packet:f.source.move(1,0,RelayFlow.now()))f.physical.notify(packet);
        f.run(0);
        f.check(f.peripheral.pending && f.peripheral.packets.get(f.seen).length==96,"pending move");
        f.peripheral.ack(f.client,143);f.ackAt=-1;f.seen++;
        f.run(120);
        f.check(f.num("qyEnqueued")==1 && f.num("submitted")==1 && f.num("linkMoves")==0 &&
                f.num("qyUncertain")==1 && f.app.report().contains("回调报错 1 次"),"uncertain, no replay");
        f.peripheral.cb.onConnectionStateChange(f.client,0,0);f.run(750);
        f.check(f.num("qyUncertain")==1,"keep last subscription after disconnect");
        f.named();f.attach();
        f.check(f.num("qyEnqueued")==0 && f.num("qyUncertain")==0 && f.num("qyCleared")==0 &&
                f.num("submitted")==0 && f.num("linkMoves")==0,"new subscription starts clean");
        f.finish();
    }
    static void verify(){
        int failures=0;
        for(boolean history:new boolean[]{false,true})
        for(String from:new String[]{"gan","moyu"})for(boolean gyro:new boolean[]{false,true})
            for(boolean fast:new boolean[]{false,true})for(int delay:new int[]{6,135})
                for(int tps:new int[]{15,20}){
                    if(!new QiyiTiming(delay,history).trial(new RelayFlow(31,from,"qiyi",gyro,fast),tps,240))failures++;
                }
        interruptedCheck("gan");
        interruptedCheck("moyu");
        uncertain();
        if(failures!=0)throw new AssertionError("Missing current-action notifications in "+failures+" timing cases");
    }
}
