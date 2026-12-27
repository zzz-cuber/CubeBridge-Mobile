// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import java.util.*;

/**
 * Black-box receiver rules over the public Android server fakes. The motor
 * simulation reads the current turn only for GAN, and the serial gap for WCU.
 * Intentionally does not use the bridge's decoder to check output turns.
 */
final class ThreeSimulation extends GattSimulation {
    private static final int[] I4_MASK={2,32,8,1,16,4};
    private static final int[] WCU_FACE={2,5,0,3,4,1};
    private static int recovered,streamed,skipped,checked,burst,dropTrials,early,late;
    private final SessionReport report=new SessionReport();
    @Override public void onEvent(String event){super.onEvent(event);report.event(event);}
    ThreeSimulation(){super(true);}
    static long now(){return SystemClock.elapsedRealtime();}
    static int move(int n){return ((n*11)^(n>>>2)^(n/11))%12;}
    // A busy system will occasionally not take a notification. Never reorder
    // already submitted moves around a retry or a late query.
    void tick(int ms,int lag){
        for(int n=0;n<ms;n++){
            if(s.pending && now()-s.times.get(s.times.size()-1)>=lag)ack();
            Handler.run(1);
        }
        chk(!s.cancel,"no overlapping or stuck transmission");
    }
    void simulateGan(String src,String mode,boolean before){
        setup("gan",mode,true);
        boolean modern=mode.equals("G4");
        int g=modern?4:2;
        String name=context.m.adapter.name;
        long ticket=window;
        // Unknown *synthetic opcode* under the current agreed identity.
        // No guesses or recovery of a session address from a packet.
        link();subscribe();
        for(int j=0;j<3;j++)write(op(Wire.gan(id,false),0x7e));
        elapse(150);
        chk(!report.exchanged && report.unknownBeforeFirst==3 && num("GAN_CHECK_NEEDED")==1 &&
            report.failedGanStart(0,0,3,0),"ambiguous subscription cannot turn green");
        drop();
        chk(window!=0 && window!=ticket && radio.active,"new ticket after disconnect");
        byte[] observed=Wire.mac("42:19:7C:32:0F:A1");
        chk(radio.rsp.name && radio.data.svc!=null && radio.rsp.payload!=null &&
            radio.data.payload==null && num("GAN_NEXT_LAYOUT")==1,"one service-first retry after invalid session");
        byte[] virtual=BroadcastMatch.virtualId(name,radio.rsp.payload);
        byte[] returned=BroadcastMatch.decode(id,BroadcastMatch.encode(virtual,observed));
        chk(Arrays.equals(observed,returned),"explicit observation");
        v.setBroadcastIdentity(window,returned);run();
        BroadcastReview review=new BroadcastReview(name,observed);
        chk(!review.observe(name,"old",observed,radio.rsp.payload,true) && review.result().contains("记住"),
            "real Android cached name is a separate constraint");
        chk(review.observe(name,name,observed,radio.rsp.payload,review.service.equals(radio.data.svc.id)),
            "fresh device, address, payload and service on the same advertisement");
        chk(review.service.equals(radio.data.svc.id),"actual model matches registered service");
        // Physical cube changes while a helper is open. The first state must
        // include this turn without replaying it to a later subscriber.
        Cube start=new Cube();start.move(3,2);v.move(3,2,0);run();
        InputCodec client=new InputCodec("gan",g,observed,false);
        int first=s.packets.size();
        link();
        if(!before)subscribe();
        for(byte[] req:client.begin())write(req);
        if(before)subscribe();
        chk(!report.exchanged,"wait for phone baseline callback");
        elapse(300);
        chk(report.infoQueries==1 && report.stateQueries==1 && report.powerQueries==1 &&
            report.unknownBeforeFirst==0 && report.exchanged && report.stateSent==1 &&
            !report.failedGanStart(3,0,0,0) && num("GAN_EXCHANGE")==1,"client queries recognized");
        int state=0,baseline=-1;
        for(int i=first;i<s.packets.size();i++){
            InputCodec.Batch b=client.feed(s.packets.get(i));
            if(b.state!=null){
                state++;
                byte[] initial=Wire.gan(observed,false).decrypt(s.packets.get(i));
                baseline=modern?((initial[2]&255)|((initial[3]&255)<<8)):Wire.get(initial,4,8);
                chk(start.facelets().equals(b.state.facelets()),"fresh initial state");}
        }
        chk(state==1 && baseline==1 && s.packets.size()-first==(modern?9:3),"no duplicate startup response "+src+"/"+mode+"/"+before+" state="+state+" baseline="+baseline+" count="+(s.packets.size()-first));
        LiveFrames cube=Frames.output(src,"B",MotionSimulation.SOURCE,start,61,true);
        InputCodec reader=new InputCodec(src,0,MotionSimulation.SOURCE,false,3,true);
        for(byte[] packet:cube.initial(0))reader.feed(packet);
        chk(reader.ready(),"physical initial position");
        int moves=720,received=0;
        first=s.packets.size();measure=true;
        for(int n=0;n<moves;n++){
            int code=move(n);
            List<byte[]> packets=cube.move(code/2,code%2*2,(n+1)*50L);
            cube.movePublished((n+1)*50L);
            // Remove two actual input packets in every burst; the next live
            // packet must contain enough history to restore their order.
            if(n%37==9 || n%37==10){skipped++;tick(50,7);continue;}
            if(n%107==42)s.retries=1;
            if(n%113==0)write(client.stateRequest());
            for(byte[] packet:packets){
                InputCodec.Batch b=reader.feed(packet);
                chk(!b.mismatch && !b.unsupportedSlice && b.accepted,"complete physical history");
                recovered+=Math.max(0,b.moves.size()-1);
                for(InputCodec.Move m:b.moves){
                    chk(m.face*2+m.turn/2==move(received++),"source recovery order");
                    v.move(m.face,m.turn,m.timeMs);
                }
            }
            run();tick(50,n%61==37?76:7);
        }
        tick(880,7);
        chk(received==moves && waiting==0 && submitted==moves && completions==moves &&
                maxBatch==1 && num("MOVE_TX")==moves && report.errors==0,"live delivery complete");
        Wire.Codec channel=Wire.gan(observed,false);
        int cursor=0;
        for(int i=first;i<s.packets.size();i++){
            byte[] f=channel.decrypt(s.packets.get(i));
            int serial,mask,code;
            if(modern){
                if((f[0]&255)!=1)continue;
                serial=(f[6]&255)|((f[7]&255)<<8);mask=65535;
                int side=-1;
                for(int j=0;j<6;j++)if((f[8]&63)==I4_MASK[j])side=j;
                code=2*side+((f[8]>>>6)&1);
            }else{
                if((f[0]&0xf0)!=0x20)continue;
                serial=((f[0]&15)<<4)|((f[1]&255)>>>4);mask=255;
                code=((f[1]&15)<<1)|((f[2]&255)>>>7);
            }
            chk(code==move(cursor) && serial==((baseline+cursor+1)&mask),"current-only display "+cursor);
            cursor++;
        }
        chk(cursor==moves,"all 720 current events, no history expansion");
        streamed+=cursor;
        stop();
    }
    void simulateWcu(){
        setup("moyu","B",true);
        link();subscribe();measure=true;
        int steps=840; // Three wraps of the 8-bit serial.
        Wire.Codec channel=Wire.moyu(id);
        for(int i=0;i<steps;i++){
            if(i==13 || i==410)s.retries=1;
            int code=move(i);
            v.move(code/2,code%2*2,i*50L);run();
            tick(50,118);
        }
        tick(3600,118);
        chk(num("MY32_EARLY_TURN")==1 && report.stateSent==1 && !s.pending && !report.exchanged,
            "passive WCU startup sealed, no request invented");
        chk(submitted==steps && waiting==0 && maxBatch==3 && report.errors==0,"pressure drained");
        List<byte[]> events=new ArrayList<>();
        int index=0;
        for(byte[] packet:s.packets){
            byte[] raw=channel.decrypt(packet);
            if((raw[0]&255)==0xa3)chk(index==0 && raw[19]==0 && Wire.moyuUnpack(raw).solved(),"A3 before turn 1");
            if((raw[0]&255)!=0xa5)continue;
            events.add(raw);
            int batch=sizes.get(index);
            chk(batch>=1 && batch<=3 && (index==0 || sizes.get(index-1)+batch<=5),"5-slot recovery budget");
            index++;
        }
        chk(events.size()==sizes.size(),"no extra notification counted");
        for(int omit=-1;omit+1<events.size();omit++){
            // For every recoverable omission independently, require the next
            // live notification to cover the gap without an A3 reset or A8.
            int cursor=0;
            for(int i=0;i<events.size();i++){
                if(i==omit)continue;
                byte[] f=events.get(i);
                int gap=(f[11]-cursor)&255;
                chk(gap>=1 && gap<=5,"cannot depend on more than five history slots");
                for(int j=gap-1;j>=0;j--){
                    int raw=Wire.get(f,96+5*j,5);
                    chk(raw<12 && WCU_FACE[raw>>1]*2+(raw&1)==move(cursor),"WCU serial and move order");
                    cursor++;
                }
            }
            chk(cursor==steps,"recovered exact order including wrap");
            if(omit>=0)dropTrials++;
        }
        burst+=steps;checked+=events.size();
        stop();
    }
    void motion(String dest,boolean onlyState){
        boolean wcu="moyu".equals(dest);
        setup(dest,wcu?"A":"I3",true);
        link();subscribe();
        Wire.Codec channel=wcu?Wire.moyu(id):Wire.gan(id,false);
        if(onlyState)write(op(channel,wcu?0xa3:4));
        elapse(1670);
        chk(report.stateSent==1 && report.exchanged==onlyState && num("POSE_TX")==0,"no movement or fake pose");
        if(!onlyState || !wcu){
            byte[] initial=channel.decrypt(s.packets.get(0));
            chk(Wire.get(initial,104,wcu?5:1)==0,"no initial motion claim");
        }
        int start=s.packets.size();
        if(wcu){
            write(op(channel,0xac));elapse(70);
            v.sourceMotion(true);v.pose(MotionSimulation.orientation(1));elapse(140);
            chk(report.lateInfo==0 && num("POSE_TX")==0,"peer has requested no motion");
            byte[] request=new byte[20];request[0]=(byte)0xac;request[2]=1;
            write(channel.encrypt(request));
        }else v.sourceMotion(true);
        for(int i=1;i<=15;i++){
            v.pose(MotionSimulation.orientation(i));elapse(50);
        }
        elapse(250);
        chk(report.lateInfo==1 && num("POSE_TX")>0 && num("MOVE_TX")==0,"one late capability event");
        int fresh=-1,poses=0;
        for(int i=start;i<s.packets.size();i++){
            byte[] raw=channel.decrypt(s.packets.get(i));
            int kind=wcu?(raw[0]&255):(raw[0]&255)>>>4;
            if(kind==(wcu?0xa1:5)){
                chk(fresh<0 && Wire.get(raw,104,wcu?5:1)==(wcu?12:1),"no duplicated hardware update");
                fresh=i;
            }
            if(kind==(wcu?0xab:1)){
                chk(fresh>=0 && fresh<i,"late capability must precede real orientation");poses++;
            }
        }
        chk(poses==num("POSE_TX"),"real poses complete");
        late+=poses;
        stop();
    }
    void overlap(){
        setup("gan","I3",true);
        link();subscribe();
        InputCodec client=new InputCodec("gan",2,id,false);
        write(client.stateRequest());
        chk(s.pending && report.stateSent==0,"baseline outstanding");
        v.pauseForState();run();
        Cube updated=new Cube();updated.move(5,2);
        v.state(updated,80);run();
        ack();
        chk(!report.exchanged && report.stateSent==0,"stale baseline cannot confirm new position");
        elapse(150);
        chk(report.exchanged && report.stateSent==1,"current baseline acknowledged");
        int count=s.packets.size();
        drop();link();subscribe();
        Attitude sample=MotionSimulation.orientation(7);
        v.sourceMotion(true);v.pose(sample);run();elapse(205);
        chk(num("POSE_TX")==0,"stale warm-up pose suppressed");
        v.pose(sample);elapse(100);
        chk(num("POSE_TX")==1 && count<s.packets.size(),"newest pose visible after warm-up");
        stop();
    }
    void reviewCases(){
        byte[] addr=Wire.mac("42:19:7C:32:0F:A1");
        byte[] data=GanBridge.manufacturer(addr);
        String name=OutputCodec.GAN_NAME;
        BroadcastReview r=new BroadcastReview(name,addr);
        chk(!r.observe(name,name,new byte[6],data,true) && r.result().contains("变化"),"address rotated");
        chk(!r.observe("other",name,addr,data,true),"ignore other model");
        chk(!r.observe(name,name,addr,data,false) && r.result().contains("服务"),"no service observed");
        chk(!r.observe(name,null,addr,data,true) && r.result().contains("名称"),"no Android name");
        chk(r.observe(name,name,addr,data,true) && r.result().contains("一致"),"full review");
        chk(!r.result().contains(BroadcastMatch.format(addr)),"no address in result");
        for(boolean serviceFirst:new boolean[]{true,false}){
            BroadcastReview split=new BroadcastReview(name,addr);
            chk(!split.observe(null,name,new byte[6],null,true),"service from other address");
            chk(!split.observe("other",name,addr,null,true),"conflicting model");
            chk(!split.observe(name,name,addr,new byte[9],true),"conflicting manufacturer");
            if(serviceFirst){
                chk(!split.observe(null,name,addr,null,true),"service alone cannot verify");
                chk(split.observe(name,name,addr,data,false),"service then name");
            }else{
                chk(!split.observe(name,name,addr,data,false),"name then service, await correct service");
                chk(!split.observe(null,"old",addr,null,true),"require current cached name");
                chk(split.observe(null,name,addr,null,true),"split service with fresh name");
            }
        }
        chk(!report.failedGanStart(0,1,5,0) && !report.failedGanStart(0,0,0,0),"passive client safe");
        chk(report.failedGanStart(0,0,0,1),"length issue visible");
    }
    public static void main(String[] args){
        new ThreeSimulation().reviewCases();
        for(int api:new int[]{26,33,35}){
            Build.VERSION.SDK_INT=api;
            for(String src:new String[]{"qiyi","moyu"})for(String mode:new String[]{"B","I3","G4"})
                for(boolean before:new boolean[]{true,false})new ThreeSimulation().simulateGan(src,mode,before);
            new ThreeSimulation().simulateWcu();
            for(String dest:new String[]{"gan","moyu"})for(boolean early:new boolean[]{false,true})
                new ThreeSimulation().motion(dest,early);
            new ThreeSimulation().overlap();
        }
        chk(skipped>0 && skipped==recovered,"all deliberately removed source packets accounted for");
        System.out.println("ThreeSimulation PASS: API 26,33,35; GAN current-only "+streamed+
            " turns; skipped/recovered source notifications "+skipped+"/"+recovered+"; MY32 "+burst+
            " turns, "+checked+" A5 notifications, "+dropTrials+" independent non-tail omissions; "+
            late+" late poses, "+n+" checks.");
    }
}
