// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import java.util.*;

/** Real protocol encoders/decoders on both sides of a mock Android peripheral.
 * A successful decoding here is NOT confirmation by a vendor app. */
final class MotionSimulation extends GattSimulation {
    static final byte[] SOURCE={(byte)0xcc,(byte)0xa6,0,0,5,8};
    static int runs,total,poses,high,stressed,empty;
    static long normalWorst,stressWorst,jitterWorst;
    static int irregular,irregularTurns,irregularPoses,irregularPeak,topTps;
    static final int[] submissionDelays=new int[1000];
    static int percentile(int percent){
        int seen=0;
        for(int i=0;i<submissionDelays.length;i++){
            seen+=submissionDelays[i];
            if(seen*100>=irregularTurns*percent)return i;
        }
        throw new AssertionError("empty latency distribution");
    }
    static int ackDelay(int index){
        // Short variable acknowledgements, with correlated slow periods.
        if(index%137<=1)return 84;
        if(index%53==0)return 60;
        return 5+(index*31%15);
    }
    static long time(){return SystemClock.elapsedRealtime();}
    static int version(String type,String mode){
        return !"gan".equals(type)?0:("G4".equals(mode)?4:2);
    }
    static Attitude orientation(int i){
        double a=i*0.017;
        byte[] frame=new byte[20];
        frame[0]=(byte)0xab;
        double[] q={Math.cos(a),Math.sin(a)*0.8,0,Math.sin(a)*0.6};
        for(int k=0;k<4;k++){
            int v=(int)Math.round(q[k]*1073741824.0);
            for(int b=0;b<4;b++)frame[1+k*4+b]=(byte)(v>>>(b*8));
        }
        return Attitude.moyu(frame);
    }
    static double dot(Attitude a,Attitude b){return Math.abs(a.x*b.x+a.y*b.y+a.z*b.z+a.w*b.w);}
    static String sensorProfile(String target){
        return MotionRoute.choose(target,"B","auto",true);
    }
    InputCodec startTarget(String dest,String profile,boolean fast){
        speed=fast;
        setup(dest,profile,true);
        link();cb.onMtuChanged(tablet,185);run();subscribe();elapse(1500);
        InputCodec display=new InputCodec(dest,version(dest,profile),id,false);
        for(byte[] data:s.packets)display.feed(data);
        chk(display.ready()&&!s.pending&&!s.cancel,"initial position for "+dest+"/"+profile);
        measure=true;
        return display;
    }
    // Synthetic sensor input at 50 Hz, with asymmetric axes; turn events are
    // passed through the physical-brand wire format before entering the relay.
    void exercise(String src,String sourceModel,String dest,String profile,boolean fast,
                  int tps,int latency,int steps,boolean sensor){
        String note=src+"/"+sourceModel+" -> "+dest+"/"+profile+" "+tps+" TPS "+latency+"ms";
        LiveFrames source=Frames.output(src,sourceModel,SOURCE,new Cube(),61);
        InputCodec decode=new InputCodec(src,version(src,sourceModel),SOURCE,false,3,true);
        for(byte[] d:source.initial(0))decode.feed(d);
        chk(decode.ready(),"physical input "+note);
        InputCodec display=startTarget(dest,profile,fast);
        int first=s.packets.size(),sent=0,read=0,received=0,offered=0;
        int[] face=new int[steps],turn=new int[steps];
        Cube oracle=new Cube(),shown=new Cube();
        Random rng=new Random(11147);
        ArrayList<Attitude> real=new ArrayList<>();
        long origin=time();
        boolean jitter=latency<0;
        int[] due=new int[steps];
        Random timing=new Random(8035);
        for(int i=1,left=0;i<steps;i++){
            due[i]=jitter?due[i-1]+26+timing.nextInt(58)+(i%97==0?620:0):i*1000/tps;
            while(due[i]-due[left]>=1000)left++;
            if(jitter)topTps=Math.max(topTps,i-left+1);
        }
        int length=due[steps-1]+1;
        int quiet=1000;
        // If more actions arrive than callbacks can complete, a client
        // requiring individual notifications cannot keep real time. Check
        // the exact predicted drain time instead of pretending otherwise.
        boolean serialPressure=!dest.equals("moyu") && latency>1000/tps;
        long deadline=serialPressure?(long)steps*latency+quiet:length+10000;
        for(int t=0;t<length+quiet || waiting>0 || s.pending;t++){
            chk(!s.cancel && time()-origin<deadline,"no disconnect or stall "+note);
            int lag=jitter?ackDelay(s.times.size()):latency;
            if(s.pending && time()-s.times.get(s.times.size()-1)>=lag)ack();
            // Simulate repeated direct queries from an app in a practice room.
            if(jitter && t<length && t%2011==173)write(display.stateRequest());
            if(sent<steps && t>=due[sent]){
                face[sent]=rng.nextInt(6);turn[sent]=rng.nextBoolean()?0:2;
                oracle.move(face[sent],turn[sent]);
                for(byte[] d:source.move(face[sent],turn[sent],t)){
                    InputCodec.Batch b=decode.feed(d);
                    chk(!b.mismatch && !b.unsupportedSlice && b.accepted,"physical turn "+note);
                    for(InputCodec.Move m:b.moves){
                        chk(m.face==face[received] && m.turn==turn[received],"source sequence "+note);
                        v.move(m.face,m.turn,m.timeMs);
                        ++received;
                    }
                }
                source.movePublished(t);
                ++sent;
            }
            if(t<length+240 && sensor && t%20==0){
                Attitude physical=orientation(offered++);
                byte[] data=src.equals("qiyi")?Wire.qySensor(physical.qiyiFrame(offered%100,t*8L/5,61)):source.pose(physical,t);
                chk(data!=null,"source orientation "+note);
                InputCodec.Batch b=decode.feed(data);
                chk(b.pose!=null && b.moves.isEmpty() && dot(b.pose,physical)>0.99999,"input axes and zero turns "+note);
                real.add(b.pose);
                v.pose(b.pose);
            }
            Handler.run(1);
        }
        chk(waiting==0 && received==steps && submitted==steps && sent==steps,"delivery "+note);
        chk(completions==sizes.size() && sizes.size()==num("MOVE_TX"),"move callback count "+note);
        int forwarded=0,whileTurning=0,previous=-1;
        for(int i=first;i<s.packets.size();i++){
            long t=s.times.get(i)-origin;
            InputCodec.Batch b=display.feed(s.packets.get(i));
            chk(!b.mismatch && !b.unsupportedSlice && b.accepted,"destination parse "+note);
            if(b.pose!=null){
                chk(sensor && !real.isEmpty() && b.moves.isEmpty(),"real sample required "+note);
                int hi=Math.min(real.size()-1,(int)(t/20));
                int age=0;
                while(hi>previous && dot(real.get(hi),b.pose)<0.99999 && age<=MotionRoute.MAX_AGE){--hi;age+=20;}
                chk(hi>previous && t-hi*20<=MotionRoute.MAX_AGE && dot(real.get(hi),b.pose)>0.99999,
                    "no stale or duplicate poses at "+t+" ms "+note);
                previous=hi;
                ++forwarded;
                if(t<length)++whileTurning;
            }
            for(InputCodec.Move m:b.moves){
                chk(read<steps && m.face==face[read] && m.turn==turn[read],"destination order step "+read+" "+note);
                if(jitter){
                    long wait=t-due[read];
                    chk(wait>=0 && wait<submissionDelays.length,"submission delay "+wait);
                    ++submissionDelays[(int)wait];jitterWorst=Math.max(jitterWorst,wait);
                }
                shown.move(m.face,m.turn);++read;
            }
        }
        chk(read==steps && shown.facelets().equals(oracle.facelets()),"all 54 stickers "+note);
        chk(forwarded==num("POSE_TX"),"orientation callback count "+note);
        if(!dest.equals("moyu"))chk(sizes.size()==steps && maxBatch==1,"one live turn per packet "+note);
        if(dest.equals("qiyi"))chk(forwarded==0 && whileTurning==0,"inactive QiYi pose lane");
        if(!sensor){chk(forwarded==0,"no synthetic gyro");++empty;}
        else if(jitter){
            chk((dest.equals("qiyi") || whileTurning>length/160) && peak<=8 && maxDelay<=350 && num("RX_INVALID")==0 &&
                    num("RX")>40,"irregular input and queries "+note);
            irregular++;irregularTurns+=read;irregularPoses+=forwarded;irregularPeak=Math.max(irregularPeak,peak);
        }else if(latency<=20){
            chk(dest.equals("qiyi") || whileTurning>=length/125,"live update rate "+whileTurning+" "+note);
            chk(maxDelay<=latency+22,"turn priority "+maxDelay+" "+note);
            normalWorst=Math.max(normalWorst,maxDelay);
        }else if(serialPressure){
            chk(maxDelay==(steps-1)*latency-due[steps-1] && peak<=256 && num(dest.equals("gan")?"GAN_BACKLOG":"QY_BACKLOG")>0,
                    "explicit overload without losing or delaying extra turns "+note);
            chk(forwarded==0,"do not put stale poses behind buffered moves");
            int start=s.packets.size();
            v.pose(orientation(offered));elapse(200);
            chk(dest.equals("qiyi") ? s.packets.size()==start : s.packets.size()==start+1 && display.feed(s.packets.get(start)).pose!=null,
                    "fresh pose immediately after pressure");
            if(Build.VERSION.SDK_INT==35)System.out.println(note+" sustained overload, drain wait "+maxDelay+"ms");
        }else{
            chk(maxDelay<=latency*2 && peak<=6,"bounded under pressure "+maxDelay+" "+note);
            stressWorst=Math.max(stressWorst,maxDelay);
            ++stressed;
        }
        chk(num("TX_TIMEOUT")==0 && num("QUEUE_FULL")==0 && num("POSE_PAUSED")==0,"no timeout "+note);
        if(Build.VERSION.SDK_INT==35 && sensor && latency==12 && fast)
            System.out.println(note+" turns="+read+" real poses during turns="+whileTurning+
                " max queue="+peak+" peak turn wait="+maxDelay+"ms");
        if(!jitter){total+=read;poses+=forwarded;++runs;high=Math.max(high,peak);}
        stop();
    }
    void guardCases(String dest){
        String variant=sensorProfile(dest);
        if(dest.equals("qiyi"))radio.failSize=true;
        InputCodec app=startTarget(dest,variant,true);
        if(dest.equals("qiyi")){
            chk(radio.rsp.company==0x0504 && radio.rsp.name && id[1]==(byte)0xa3,"SC split name/ID");
            chk(v.suggestedName(dest,"XMD").startsWith("QY-QYSC-S-"),"old XMD forces SC too");
            chk(!MotionRoute.needsSamples(dest,"auto") && MotionRoute.alternative(dest,variant,"auto",true)==null,"no profile change");
            int count=s.packets.size();
            for(int n=0;n<25;n++){v.pose(orientation(n));elapse(80);}
            chk(s.packets.size()==count && num("POSE_TX")==0,"no pose on QiYi");
            v.move(0,0,100);elapse(200);chk(num("MOVE_TX")==1,"QiYi moves retained");
            stop();return;
        }
        // Target commands cannot cause a fabricated pose or replay the last
        // sample it disabled. Do not turn on a sensor that doesn't exist.
        if(dest.equals("moyu")){
            int before=s.packets.size();
            byte[] ac=new byte[20];ac[0]=(byte)0xac;
            write(Wire.moyu(id).encrypt(ac));flush();v.pose(orientation(1));elapse(220);
            chk(num("TARGET_POSE_OFF")==1 && num("POSE_TX")==0,"WCU AC off");
            ac[2]=1;write(Wire.moyu(id).encrypt(ac));flush();elapse(260);
            chk(num("TARGET_POSE_ON")==1 && num("POSE_TX")==0,"WCU AC on without source");
            for(int i=before;i<s.packets.size();i++)
                chk((Wire.moyu(id).decrypt(s.packets.get(i))[0]&255)!=0xac,"WCU AC handled without unsafe echo");
        }
        v.move(0,0,40);v.pose(orientation(3));v.pose(orientation(4));
        Handler.run(200);ack();elapse(110);
        chk(num("POSE_TX")==0 && num("MOVE_TX")==1,"stale attitude dropped");
        v.pose(orientation(6));run();chk(s.pending,"accepted fresh frame");
        Handler.run(95);
        v.pose(orientation(7));v.pose(orientation(8));v.pose(orientation(9));
        v.move(1,2,200);Handler.run(40);ack();
        chk(s.pending,"a waiting turn goes first");
        ack();elapse(230);
        chk(num("MOVE_TX")==2 && num("POSE_TX")==2,"only last pending sample "+dest+" "+num("POSE_TX"));
        InputCodec.Batch newest=app.feed(s.packets.get(s.packets.size()-1));
        chk(newest.pose!=null && dot(newest.pose,orientation(9))>0.99999,"latest sample chosen");
        // The next slot must not cross a pause or a subscription boundary.
        elapse(210);
        v.pose(orientation(10));v.pose(orientation(11));v.pose(null);ack();elapse(240);
        chk(num("POSE_TX")==3,"off clears pending frame");
        v.pose(orientation(12));v.pose(orientation(13));
        unsubscribe();ack();subscribe();elapse(1600);
        chk(num("POSE_TX")==3,"no old orientation after re-subscribe");
        // A single rejected sample must not mute a whole solve.
        s.retries=1;v.pose(orientation(14));elapse(510);v.pose(orientation(15));elapse(130);
        chk(num("POSE_TX")==4 && num("POSE_BACKOFF")==1 && num("POSE_PAUSED")==0,
            "sensor retries on fresh sample only");
        for(int i=0;i<3;i++){s.retries=1;v.pose(orientation(16+i));elapse(1300);}
        v.pose(orientation(22));elapse(200);
        chk(num("POSE_PAUSED")==1 && num("POSE_TX")==4 && !s.cancel,"persistent failure isolated");
        v.move(2,2,2000);elapse(200);
        chk(num("MOVE_TX")==3 && !s.cancel,"turns after refused orientation");
        stop();
    }
    void recovery(String dest){
        startTarget(dest,sensorProfile(dest),true);
        Cube c=new Cube();
        int prior=s.packets.size();
        v.pauseForState();
        v.pose(orientation(2));v.pose(orientation(3));
        elapse(600);
        chk(s.packets.size()==prior,"no stale traffic while waiting for snapshot");
        c.move(3,0);v.state(c,37);elapse(150);
        chk(s.packets.size()==prior+1,"correction on same link "+dest);
        v.move(1,0,120);run();
        chk(s.pending,"first turn after physical recovery");
        s.ack(tablet,143);run();elapse(200);
        chk(!s.cancel && num("TX_CORRECTION")==1 && num("MOVE_TX")==0,"no uncertain turn replay");
        v.move(2,2,165);elapse(700);
        chk(num("MOVE_TX")==1 && !s.cancel && num("PEER_DOWN")==0,"link after congestion");
        stop();
    }
    void startupRetry(String dest,int mode){
        String variant=sensorProfile(dest);
        context.m.adapter.name=v.suggestedName(dest,variant);
        if(mode==1)radio.failNext=2;
        if(mode==2)radio.delay=true;
        if(mode==3)radio.forcedFailure=4;
        v.start(dest,variant,new Cube(),60);
        run();
        radio.delay=false;
        Handler.run(7000);
        if(mode==3)chk(phase.equals("ERROR") && radio.starts==3 && !radio.active,"bounded retries");
        else chk(phase.equals("ADVERTISING") && radio.starts==2 && num("ADV_RETRY")==1,"recover advertising");
        v.stop();Handler.run(8000);chk(!radio.active,"no stale recovery");
    }
    static void matrix(){
        for(String dest:new String[]{"gan","moyu","qiyi"}){
            for(String src:new String[]{"gan","moyu","qiyi"}){
                if(src.equals(dest))continue;
                String model=sensorProfile(src);
                String out=sensorProfile(dest);
                for(boolean fast:new boolean[]{false,true})
                    new MotionSimulation().exercise(src,model,dest,out,fast,20,12,320,true);
                new MotionSimulation().exercise(src,model,dest,out,true,20,120,272,true);
                new MotionSimulation().exercise(src,MotionRoute.choose(src,"B","auto",false),dest,
                    MotionRoute.choose(dest,"B","auto",false),true,18,14,270,false);
                if(dest.equals("gan"))new MotionSimulation().exercise(src,model,dest,"G4",false,18,15,284,true);
                if(src.equals("gan"))new MotionSimulation().exercise(src,"G4",dest,out,true,20,12,284,true);
                new MotionSimulation().exercise(src,model,dest,out,true,18,-1,2048,true);
                if(dest.equals("gan"))new MotionSimulation().exercise(src,model,dest,"G4",false,18,-1,2048,true);
                if(dest.equals("moyu"))new MotionSimulation().exercise(src,model,dest,"A",true,18,15,300,true);
            }
            new MotionSimulation().guardCases(dest);
            new MotionSimulation().recovery(dest);
            for(int mode=1;mode<=3;mode++)new MotionSimulation().startupRetry(dest,mode);
        }
    }
    public static void main(String[] args){
        for(int api:new int[]{26,33,35}){
            Build.VERSION.SDK_INT=api;
            matrix();
        }
        System.out.println("Irregular intervals 26-83ms, 620ms solve gaps, 5-84ms BLE callbacks plus state queries | "+
             irregular+" runs | "+irregularTurns+" turns, "+irregularPoses+" orientations | peak TPS "+topTps+
             " peak queue "+irregularPeak+" submission P50/P95/P99/max ms "+
             percentile(50)+"/"+percentile(95)+"/"+percentile(99)+"/"+jitterWorst);
        System.out.println("6 routes | API 26/33/35 | "+runs+" runs, "+stressed+" congested, "+empty+
            " no-sensor | "+total+" turns, "+poses+" verified orientations | peak queue "+high+
            ", max wait normal "+normalWorst+"ms, history batching under pressure "+stressWorst+"ms");
    }
}
