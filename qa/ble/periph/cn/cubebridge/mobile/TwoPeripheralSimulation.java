// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import java.util.*;

/** Independent 2x2 peripheral fixtures. No actual radios or third-party applications are used. */
public final class TwoPeripheralSimulation implements OutputPort.Listener {
    private static int checks;
    private final Context ctx=new Context();
    private final BluetoothLeAdvertiser radio=ctx.m.adapter.radio;
    private final BluetoothDevice peer=new BluetoothDevice();
    private OutputPort v=new TwoPeripheral(ctx,this,false);
    private final Map<String,Integer> counts=new HashMap<>();
    private BluetoothGattServer server;
    private BluetoothGattServerCallback cb;
    private BluetoothGattCharacteristic input;
    private BluetoothGattDescriptor cccd;
    private Wire.Codec wire;
    private byte[] id;
    private int approvals;
    private String phase="";
    private boolean allowed=true,fast;
    private int pending,peak,submitted,callbacks,maxBatch;
    private final List<Integer> batches=new ArrayList<>();
    private final List<Long> waits=new ArrayList<>(),delays=new ArrayList<>();
    @Override public boolean fastMode(){return fast;}
    @Override public void onTraffic(int depth,int batch,long waitMs,long callbackMs){
        check(depth>=0 && batch>=0 && (batch>0 ? waitMs>=0 && callbackMs==-1 : waitMs==-1),
                "traffic measurement fields");
        if(batch>0){
            check(depth+batch==pending && batch<=(fast?5:1),"only accepted turns leave the queue");
            submitted+=batch;maxBatch=Math.max(maxBatch,batch);
            batches.add(batch);waits.add(waitMs);
        }
        if(callbackMs>=0){
            check(batch==0 && depth==pending,"callback does not submit another turn");
            callbacks++;delays.add(callbackMs);
        }
        pending=depth;peak=Math.max(peak,pending);
    }

    @Override public void onEvent(String event){counts.put(event,n(event)+1);}
    @Override public void onPhase(String phase,String text){this.phase=phase;}
    @Override public void onQuery(){}
    @Override public void onReset(){approvals++;}
    @Override public boolean allowPocketStatus(){return allowed;}
    private int n(String event){return counts.getOrDefault(event,0);}
    private static void check(boolean ok,String label){
        checks++;
        if(!ok)throw new AssertionError("TwoPeripheral API "+Build.VERSION.SDK_INT+" #"+checks+" "+label);
    }
    private static long now(){return SystemClock.elapsedRealtime();}
    private static void tick(long ms){Handler.run(ms);}
    private int size(){return server.packets.size();}
    private byte[] raw(int index){return wire.decrypt(server.packets.get(index));}
    private int opcode(int index){return raw(index)[0]&255;}
    private void ack(int status){server.ack(peer,status);tick(0);}
    private void drain(){
        int limit=130;
        while(server.pending){
            if(--limit==0)throw new AssertionError("unbounded notification loop");
            ack(0);
        }
    }
    private void advance(long ms){
        long target=now()+ms;
        drain();
        while(now()<target){tick(Math.min(10,target-now()));drain();}
    }
    private void finished(){
        int before=size();v.stop();tick(10000);
        check(server.closed && !radio.active && size()==before,"stop cancels old timers");
    }
    private void start(String dest,String profile,boolean named){
        String alias=v.suggestedName(dest,profile);
        if(named)ctx.m.adapter.name=alias;
        v.start(dest,profile,new Cube(2),79);tick(0);
        attach(dest,profile,named);
    }
    private void attach(String dest,String profile,boolean named){
        String alias=v.suggestedName(dest,profile);
        server=ctx.m.server;cb=server.cb;
        check(radio.active && phase.equals("ADVERTISING"),"service registered before advertising");
        check(!radio.data.name && !radio.rsp.name || named,"never broadcast owner's personal name");
        check(radio.data.size(alias)+3<=31 && radio.rsp.size(alias)<=31,"both advertising packet budgets");
        AdvertiseData ad=radio.data.payload==null?radio.rsp:radio.data;
        id=InputProfile.advertised(dest,ad.company,ad.payload);
        check(id!=null && id.length==6,"usable advertised protocol identifier");
        boolean my="moyu".equals(dest);
        wire=my?Wire.moyu(id):Wire.gan251(id);
        InputProfile layout=InputProfile.profiles(dest,2)[0];
        BluetoothGattService svc=server.svc.get(layout.service);
        check(svc!=null,"2x2 service discoverable");
        input=svc.chars.get(layout.write);
        BluetoothGattCharacteristic output=svc.chars.get(layout.notify);
        check(input!=null && output!=null,"registered write and notification characteristics");
        cccd=output.desc.get(InputProfile.CCCD);
        check(cccd!=null,"subscription descriptor");
        if(my){
            check(server.svc.size()==1 && svc.chars.size()==2,"MY22 no extraneous OTA service");
            check(output.properties==16 && input.properties==12,"notify only / write with and without response");
            check(alias.equals(String.format(Locale.US,"WCU_MY22_%02X%02X",id[4]&255,id[5]&255)),
                  "MY22 suffix matches advertised identity");
            if(profile.equals("B") && named){
                check(radio.data.svc!=null && radio.data.svc.id.equals(layout.service) &&
                      radio.data.payload==null && !radio.data.name && !radio.data.tx,"MY22 B service-only primary");
                check(radio.rsp.name && !radio.rsp.tx && radio.rsp.company==0 &&
                      radio.rsp.payload.length==9 && radio.rsp.payload[2]==0x20,"MY22 name and marker in scan response");
            }
        }
    }
    private void connect(int mtu){
        cb.onConnectionStateChange(peer,0,BluetoothProfile.STATE_CONNECTED);tick(0);
        if(mtu>0){cb.onMtuChanged(peer,mtu);tick(0);}
        ccc(true);
    }
    private void ccc(boolean enabled){
        server.response=-1;
        cb.onDescriptorWriteRequest(peer,1,cccd,false,true,0,new byte[]{(byte)(enabled?1:0),0});
        tick(0);
        check(server.response==0 && phase.equals(enabled?"SUBSCRIBED":"CONNECTED"),"CCCD response and phase");
    }
    private void write(byte[] packet){
        server.response=-1;
        cb.onCharacteristicWriteRequest(peer,2,input,false,true,0,packet);tick(0);
        check(server.response==0,"ATT write response");
    }
    private void command(int op,int value){
        byte[] data=new byte[20];data[0]=(byte)op;data[2]=(byte)value;
        write(wire.encrypt(data));
    }
    private void request(int op){command(op,0);}
    private void baseline(){request(0xa3);drain();tick(250);}
    private static Attitude sample(int component){
        byte[] q=new byte[20];q[0]=(byte)0xab;q[4+4*component]=0x40;
        return Attitude.moyu(q);
    }
    private void sameState(int index,Cube actual){
        byte[] bytes=raw(index);
        Cube seen=Pocket.readMy(bytes);
        check((bytes[0]&255)==0xa3 && seen!=null && seen.facelets().equals(actual.facelets()),
              "A3 represents current 24 stickers");
    }
    private void step(int index,int sequence,int face,int turn){
        byte[] bytes=raw(index);
        int code=(bytes[14]&255)>>>5;
        check((bytes[0]&255)==0xa5 && (bytes[13]&255)==(sequence&255) &&
              code==Pocket.myEncode(face,turn),"ordered MY22 move "+sequence);
    }

    private void handshake(String profile){
        start("moyu",profile,true);connect(517);
        Cube actual=new Cube(2);
        v.move(1,0,now());actual.move(1,0);
        v.battery(45);v.pose(sample(1));advance(2200);
        check(size()==0,"no unsolicited state, power, pose or turn before WCU requests");
        request(0xaa);drain();
        check(size()==0,"AA acknowledged only at ATT");
        request(0xa1);drain();request(0xa4);drain();
        check(size()==2 && opcode(0)==0xa1 && opcode(1)==0xa4,"only the requested information returned");
        check("WCU_MY22".equals(new String(raw(0),1,8,java.nio.charset.StandardCharsets.US_ASCII)) &&
              raw(1)[1]==45,"MY22 hardware identity and current battery");
        request(0xa3);
        check(server.pending && size()==3,"state submitted to Android");
        sameState(2,actual);int base=raw(2)[10]&255;
        v.move(0,2,now());tick(420);v.pose(sample(2));
        check(size()==3,"pending A3 blocks moves even after 250ms");
        ack(0);tick(249);v.move(2,0,now());v.pose(sample(3));tick(0);
        check(size()==3,"settle measured from callback, not request");
        tick(1);drain();
        check(size()==5 && n("MOVE_TX")==2,"exactly two deferred turns");
        step(3,base+1,0,2);step(4,base+2,2,0);
        v.battery(35);advance(3000);
        check(size()==5 && approvals==0,"no idle A3 or A4 echoes");
        request(0xa4);drain();check(size()==6 && raw(5)[1]==35,"battery query sees latest reading");
        finished();
    }
    private void repeatedState(){
        start("moyu","B",false);connect(517);
        Cube actual=new Cube(2);
        request(0xa3);drain();tick(150);
        actual.move(1,0);v.move(1,0,now());
        request(0xa3);drain();
        int base=raw(0)[10]&255;
        v.move(0,2,now());tick(99);
        check(size()==1 && pending==2,"first gate holds both turns and intermediate snapshot");
        tick(1);drain();
        check(size()==4 && n("MOVE_TX")==2,"A3 neither subsumes turns nor restarts the gate");
        step(1,base+1,1,0);sameState(2,actual);step(3,base+2,0,2);
        request(0xa3);v.move(1,2,now());tick(100);
        check(pending==1,"one turn waiting behind the read");
        ccc(false);int at=size();advance(500);
        check(size()==at && !server.cancel && pending==0,"cancelled CCCD cannot leak deferred moves");
        ccc(true);advance(2000);
        check(size()==at && !server.cancel,"fresh subscription waits for its own A3");
        baseline();int serial=raw(at)[10]&255;v.move(2,2,now());drain();
        step(at+1,serial+1,2,2);
        check(size()==at+2 && n("MOVE_TX")==3,"old subscription cannot replay turns");
        finished();
    }
    private void overlappingReads(){
        start("moyu","B",true);connect(517);
        Cube actual=new Cube(2);
        request(0xa3);
        actual.move(2,2);v.move(2,2,now());
        request(0xa3);
        v.move(0,0,now());tick(50);
        check(size()==1 && server.pending,"second read cannot overwrite a submitted reply");
        ack(0);tick(249);
        check(size()==1,"first callback still requires the full initial gate");
        tick(1);int base=raw(0)[10]&255;step(1,base+1,2,2);
        ack(0);sameState(2,actual);
        check(size()==3 && server.pending && pending==1,"snapshot lies between the two turns");
        ack(0);step(3,base+2,0,0);drain();
        check(size()==4 && n("MOVE_TX")==2 && n("MY22_BASE_READY")==1,"no second settle delay");
        finished();
    }
    private void congestion(){
        start("moyu","B",true);connect(517);baseline();
        int base=raw(0)[10]&255;
        server.retries=2;
        v.move(1,0,now());v.move(2,2,now());
        advance(1250);
        check(size()==3 && !server.cancel && n("MOVE_TX")==2,"rejected submissions preserve FIFO");
        step(1,base+1,1,0);step(2,base+2,2,2);
        v.move(0,0,now());
        for(int i=0;i<60;i++){v.pose(sample(i%4));tick(10);}
        v.move(0,2,now());
        check(server.pending && size()==4,"only one notification in flight");
        drain();
        int count=0;
        for(int i=3;i<size();i++){
            if(opcode(i)==0xa5){
                step(i,base+3+count,0,count==0?0:2);
                count++;
            }else check(opcode(i)==0xab,"no polling or fake moves during congestion");
        }
        check(size()<=6 && count==2 && n("MOVE_TX")==4 && !server.cancel,
              "orientation backlog coalesced, both turns delivered");
        finished();
    }
    private void idle(int mtu){
        start("moyu","B",true);connect(mtu);
        advance(1600);
        check(size()==0,"MY22 stays silent before A3");
        baseline();
        boolean low=mtu>0 && mtu<=64;
        advance(3000);
        if(low){
            check(size()>=5 && size()<=8 && n("MY22_IDLE_TX")==size()-1,"idle AB cadence");
            for(int i=1;i<size();i++){
                check(Arrays.equals(raw(i),sample(0).moyuFrame()),"only neutral when no real sample");
                if(i>1)check(server.times.get(i)-server.times.get(i-1)>=500,"at most two idle AB per second");
            }
        }else check(size()==1,"no synthetic low-MTU signal without a qualifying MTU");
        if(mtu==0){finished();return;}
        int before=size();
        for(int i=0;i<24;i++){v.pose(sample(2));drain();tick(50);}
        drain();
        check(n("MY22_POSE_TX")>0 && size()>before && n("MOVE_TX")==0,"real pose reaches WCU");
        advance(1400);
        for(int i=before;i<size();i++)
            check(Arrays.equals(raw(i),sample(2).moyuFrame()),"idle retains latest orientation");
        command(0xac,0);drain();
        byte[] status=raw(size()-1);
        check((status[0]&255)==0xac && status[1]==1 && status[2]==0,"AC off acknowledgement");
        before=size();v.pose(sample(1));advance(2000);
        check(size()==before,"client disabled reports");
        command(0xac,1);drain();status=raw(size()-1);
        check((status[0]&255)==0xac && status[1]==1 && status[2]==1,"AC on acknowledgement");
        int previous=n("MY22_POSE_TX");
        for(int i=0;i<10;i++){v.pose(sample(1));advance(50);}
        check(n("MY22_POSE_TX")>previous,"AC on resumes real pose without reconnect");
        allowed=false;before=size();v.pose(sample(2));advance(1500);
        check(size()==before,"reset or verification suppresses optional samples");
        finished();
    }

    // Synthetic stress profile matching elapsed time, negotiated MTU and move
    // count from the report. No assumption about the exact on-air chronology.
    private void longSession(){
        start("moyu","B",true);connect(517);
        long start=now();baseline();
        int base=raw(0)[10]&255;
        Cube actual=new Cube(2);
        int moves=0,poses=0,next=size();
        for(int i=0;i<8255;i++){
            boolean moving=i%1000<31 && moves<248;
            if(moving){
                int face=moves%3,turn=moves%2*2;
                actual.move(face,turn);v.move(face,turn,now());moves++;
            }
            v.pose(sample(i%4));drain();tick(50);drain();
            for(;next<size();next++){
                if(opcode(next)==0xa5){
                    check(moving,"no stale or spontaneous turn during rest");
                    step(next,base+moves,(moves-1)%3,(moves-1)%2*2);
                }else{
                    check(opcode(next)==0xab && Attitude.moyu(raw(next))!=null,"only orientation besides moves");
                    poses++;
                }
            }
        }
        check(now()-start==413000 && moves==248 && n("MOVE_TX")==248,"413s 248 turns");
        check(!server.cancel && n("SUBSCRIBE")==1 && n("PEER_DOWN")==0 &&
              n("MY22_IDLE_TX")==0 && n("MY22_POSE_TX")==poses,"517 MTU no idle injection or link churn");
        // A 20 Hz source and prompt callbacks should not be capped at 10 Hz.
        check(poses>7400 && poses<=8255,"20 Hz sustained input, received "+poses+" of 8255 real samples");
        System.out.println("MTU 517 simulation: "+poses+"/8255 real poses, "+moves+" turns, no idle frames");
        request(0xa3);drain();sameState(next,actual);
        check((raw(next)[10]&255)==((base+moves)&255),"poses do not advance serial");
        finished();
    }
    // Synthetic GAN 251 -> live decoder -> Android peripheral -> separate MY22
    // receiver. Each 45 s round contains 4 s of pose samples and 41 s of silence.
    private void practice(){
        byte[] sourceId={2,0,0,0,0,1};
        Wire.Codec gan=Wire.gan251(sourceId);
        TwoInput source=new TwoInput(true,sourceId,true);
        Cube physical=new Cube(2);
        int origin=0xff00;
        source.begin();
        InputCodec.Batch initial=source.feed(gan.encrypt(Pocket.ganState(physical,origin)));
        check(source.ready() && initial.state!=null && source.anchor()==origin,"GAN 251 initial ED");
        start("moyu","B",true);v.state(initial.state,79);connect(517);
        TwoInput target=new TwoInput(false,id,true);
        write(target.stateRequest());drain();tick(250);
        Cube display=target.feed(server.packets.get(0)).state;
        check(display!=null && display.facelets().equals(physical.facelets()),"WCU initial A3");
        int base=target.anchor(),sent=0,seen=0,poses=0,next=1;
        long start=now();
        Random random=new Random(25122);
        int[] faces=new int[720],turns=new int[720];
        long[] times=new long[720];
        String[] patterns=new String[720];
        for(int round=0;round<20;round++){
            for(int frame=0;frame<80;frame++){
                boolean pending=server.pending;
                boolean turning=frame<72 && frame%2==0;
                int axis=frame%4;
                int[] q=new int[8];q[2*axis]=127;q[2*axis+1]=255;
                byte[] packet=gan.encrypt(Pocket.ganRecord(0xec,q));
                if(turning){
                    int f=faces[sent]=random.nextInt(3),t=turns[sent]=2*random.nextInt(2);
                    physical.move(f,t);patterns[sent]=physical.facelets();times[sent]=now()-start;
                    byte[] move=gan.encrypt(Pocket.ganMove(f,t,origin+sent+1,times[sent]));
                    // Joined BLE notification, each record has its own CRC.
                    byte[] joined=Arrays.copyOf(move,40);
                    System.arraycopy(packet,0,joined,20,20);packet=joined;sent++;
                }
                InputCodec.Batch b=source.feed(packet);
                check(b.accepted && !b.suspect && !b.mismatch && !source.missing() &&
                      b.moves.size()==(turning?1:0) && b.pose!=null &&
                      Arrays.equals(b.pose.moyuFrame(),sample(axis).moyuFrame()),"GAN joined MOVE/EC");
                for(InputCodec.Move m:b.moves)v.move(m.face,m.turn,m.timeMs);
                v.pose(b.pose);
                // Complete only the preceding submission, after the next sample.
                if(pending)ack(0);
                tick(50);
            }
            drain();int quiet=size();tick(41000);
            check(size()==quiet && !server.cancel,"no idle injection or cancel in 41 s pause");
            for(;next<size();next++){
                InputCodec.Batch b=target.feed(server.packets.get(next));
                check(b.accepted && !b.suspect && !b.mismatch && b.state==null,"MY22 decodable stream");
                if(b.pose!=null){
                    check(b.moves.isEmpty() && opcode(next)==0xab,"pose carries no turns");
                    poses++;continue;
                }
                check(seen<sent && b.moves.size()==1,"exactly one delivered turn");
                step(next,base+seen+1,faces[seen],turns[seen]);
                InputCodec.Move m=b.moves.get(0);
                display.move(m.face,m.turn);
                check(m.face==faces[seen] && m.turn==turns[seen] && m.timeMs==times[seen] &&
                      display.facelets().equals(patterns[seen]),"order, time and 24 stickers at turn "+seen);
                seen++;
            }
            check(seen==sent && source.anchor()==((origin+sent)&65535) &&
                  target.anchor()==((base+sent)&255),"both sequence counters across wrap");
        }
        check(now()-start==900000 && seen==720 && n("MOVE_TX")==720 && n("SUBSCRIBE")==1 &&
              n("PEER_DOWN")==0 && n("MY22_IDLE_TX")==0 && n("MY22_MERGED")>0 &&
              n("MY22_POSE_TX")==poses && poses>=720,"keep orientations when both fit at 10 turns/sec");
        write(target.stateRequest());drain();sameState(next,physical);
        InputCodec.Batch last=target.feed(server.packets.get(next));
        check(!last.mismatch && last.state!=null && last.state.facelets().equals(display.facelets()),
              "final WCU readback agrees with independent replay");
        System.out.println("GAN 251 -> MY22 MTU 517: 900 s, 720 turns, "+poses+"/1600 poses after filtering, 50 ms callbacks");
        finished();
    }
    // Sustained moves, a sample every 25 ms, and an A3 read
    // every 200 ms including the initial gate. Callback latency is fixed for
    // every packet, including status and polling replies. No real BLE radio.
    private void pressure(boolean accelerated,int mtu,int tps,int latency,int seconds){
        fast=accelerated;
        start("moyu","B",true);connect(mtu);
        TwoInput receiver=new TwoInput(false,id,true);
        long begin=now();
        int steps=tps*seconds,issued=0,seen=0,turnPackets=0,states=0;
        int[] faces=new int[steps],turns=new int[steps];
        long[] times=new long[steps];
        String[] pictures=new String[steps+1];
        Cube cube=new Cube(2);pictures[0]=cube.facelets();
        Random moves=new Random(251);
        for(int ms=0;ms<seconds*1000+24000;ms++){
            if(ms<seconds*1000){
                if(ms%200==0)write(receiver.stateRequest());
                if(issued<steps && ms==issued*1000/tps){
                    int f=faces[issued]=moves.nextInt(3),t=turns[issued]=2*moves.nextInt(2);
                    times[issued]=ms;
                    cube.move(f,t);pictures[++issued]=cube.facelets();
                    v.move(f,t,ms);
                }
                if(ms%25==0)v.pose(sample((ms/25)%4));
            }
            if(server.pending && now()-server.times.get(size()-1)>=latency)ack(0);
            if(ms>=seconds*1000 && !server.pending && pending==0)break;
            tick(1);
        }
        check(!server.pending && !server.cancel && pending==0 && submitted==steps && issued==steps,
              "all queued steps drained");
        Cube display=new Cube(2);
        for(int i=0;i<size();i++){
            if(opcode(i)==0xa3){
                receiver.stateRequest();
                InputCodec.Batch b=receiver.feed(server.packets.get(i));
                check(b.state!=null && b.state.facelets().equals(pictures[seen]) &&
                      (raw(i)[10]&255)==(seen&255),"poll did not jump past queued turns "+seen);
                states++;
            }else if(opcode(i)==0xa5){
                InputCodec.Batch b=receiver.feed(server.packets.get(i));
                int batch=batches.get(turnPackets);
                check(batch==b.moves.size() && !b.mismatch && batch>0 && batch<=(fast?5:1),
                      "history matches submitted turn count");
                check(delays.get(turnPackets)==latency &&
                      waits.get(turnPackets)==server.times.get(i)-begin-times[seen],"callback and oldest queue time");
                turnPackets++;
                for(InputCodec.Move m:b.moves){
                    check(seen<steps && m.face==faces[seen] && m.turn==turns[seen] &&
                          m.timeMs==times[seen],"ordered turn including original interval "+seen);
                    display.move(m.face,m.turn);
                    check(display.facelets().equals(pictures[++seen]),"24 stickers after turn "+seen);
                }
            }else check(!fast && opcode(i)==0xab,"no optional frames in fast mode");
        }
        long worst=Collections.max(waits);
        check(seen==steps && callbacks==turnPackets && turnPackets==n("MOVE_TX") &&
              states>1 && n("MY22_STATE_QUERY")==seconds*5 && n("MY22_BASE_READY")==1,"polling preserves every step");
        int last=size();write(receiver.stateRequest());drain();sameState(last,cube);
        check(receiver.anchor()==(steps&255) && receiver.feed(server.packets.get(last)).state!=null,
              "final readback and MY22 sequence after sustained moves");
        check(fast ? maxBatch>1 && worst<1500 && peak<32 : turnPackets==steps && maxBatch==1,
              "batching policy and fast queue bound, max wait "+worst+", peak "+peak);
        if(Build.VERSION.SDK_INT==35)System.out.println((fast?"fast":"normal")+" MY22 MTU "+mtu+" "+tps+
              " TPS "+latency+" ms ACK: "+steps+" turns in "+turnPackets+" packets, peak "+peak+
              ", max wait "+worst+" ms, "+states+" snapshots");
        finished();
    }
    // Turns queued before a long UI task must keep draining on the peripheral handler.
    private void delayedUi(boolean accelerated){
        fast=accelerated;
        Handler worker=new Handler(android.os.Looper.getMainLooper());
        Queue<Runnable> paused=new ArrayDeque<>();
        boolean[] busy={false};
        v=new RadioPort(worker::post,r->{if(busy[0])paused.add(r);else r.run();},this,
                        l->new TwoPeripheral(ctx,l,false,worker));
        start("moyu","B",true);connect(517);baseline();
        int begin=size();
        busy[0]=true;
        for(int i=0;i<20;i++)v.move(i%3,2*(i%2),i*50);
        tick(0);
        check(server.pending,"first turn entered busy radio");
        int limit=22;
        while(server.pending && --limit>0){tick(80);ack(0);}
        int sent=size()-begin;
        check(limit>0 && !server.cancel && !paused.isEmpty() && submitted==0 && sent>1,
              "GATT progresses before UI resumes");
        check(accelerated?sent<20:sent==20,"submit policy independent of UI");
        check((raw(size()-1)[13]&255)==20,"last sequence while UI busy");
        busy[0]=false;
        while(!paused.isEmpty())paused.remove().run();
        check(submitted==20 && callbacks==sent && pending==0,"delayed UI accounting current");
        finished();
    }

    private void posePriority(){
        start("moyu","B",true);connect(517);baseline();
        v.move(0,0,0);tick(50);v.move(1,0,50);
        v.pose(sample(1));tick(40);ack(0);tick(90);ack(0);
        v.pose(sample(2));tick(49);
        check(size()==3 && pending==0,"slow callback suppresses pose during burst");
        tick(1);v.pose(sample(3));drain();
        check(size()==4 && Arrays.equals(raw(3),sample(3).moyuFrame()),"pose resumes on latest sample");
        fast=true;v.pose(sample(0));tick(200);
        check(size()==4,"fast mode disables optional samples");
        v.move(1,0,230);v.move(1,2,280);v.move(2,2,330);fast=false;drain();
        check(maxBatch==1 && n("MOVE_TX")==5,"pending moves obey current mode");
        v.move(2,2,380);v.move(1,0,430);check(pending==1,"one unsent turn before stop");
        finished();check(pending==0,"stop clears pending count");
    }
    private void failedBatch(){
        fast=true;
        start("moyu","B",true);connect(23);
        cb.onCharacteristicWriteRequest(peer,3,input,false,true,0,new byte[19]);tick(0);
        check(server.response==BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH && size()==0,"short write rejected");
        cb.onCharacteristicWriteRequest(peer,4,input,false,true,1,new byte[20]);tick(0);
        check(server.response==BluetoothGatt.GATT_INVALID_OFFSET && size()==0,"fragment offset rejected");
        request(0x19);check(n("RX_INVALID")==1 && size()==0,"unknown command cannot open gate");
        command(0xac,2);check(n("RX_INVALID")==2 && size()==0,"invalid pose switch ignored");
        baseline();v.pose(sample(2));advance(1600);
        check(size()==1,"fast mode also suppresses optional idle reports at MTU 23");
        for(int i=0;i<8;i++){v.move(i%3,0,i*50);tick(10);}
        check(size()==2 && pending==7 && submitted==1,"no intentional wait for a batch");
        server.retries=1;ack(0);
        check(size()==2 && pending==7 && submitted==1 && callbacks==1,"Android refused batch, nothing removed");
        tick(150);
        check(size()==3 && pending==6 && submitted==2 && batches.get(1)==1 && waits.get(1)==220,
              "fallback retries oldest turn alone with original timestamp");
        step(2,2,1,0);ack(0);
        check(size()==4 && pending==1 && submitted==7 && batches.get(2)==5,"batch size bounded by MY22 history");
        step(3,7,0,0);
        ack(7);
        check(size()==5 && opcode(4)==0xa3 && pending==0 && callbacks==3 && n("MOVE_TX")==2 &&
              n("TX_CORRECTION")==1,"uncertain batch reconciles once without replay");
        ack(0);tick(250);v.move(0,2,900);drain();step(5,9,0,2);
        check(size()==6 && submitted==8 && n("MOVE_TX")==3 && !server.cancel,"new baseline cannot reuse stale batch");
        finished();
    }
    private void replacedBaseline(){
        fast=true;
        start("moyu","B",true);connect(517);
        request(0xa1);request(0xa3);
        v.move(1,0,0);request(0xa3);v.move(0,2,80);
        check(pending==2 && size()==1,"original baseline and refresh wait behind device info");
        v.pauseForState();v.move(2,0,100);
        Cube readback=new Cube(2);readback.move(0,0);
        v.state(readback,62);
        check(pending==0,"corrected state retires turns and polling marker");
        ack(0);sameState(1,readback);
        check((raw(1)[10]&255)==2,"unverified turn cannot contaminate new history");
        v.move(2,2,200);v.move(1,2,250);
        ack(0);tick(249);
        check(size()==2 && pending==2,"replacement state keeps its own gate");
        tick(1);drain();
        check(size()==3 && submitted==2 && maxBatch==2 && pending==0,"only post-correction steps batched");
        step(2,4,1,2);
        finished();
    }
    private void reversePressure(){
        fast=true;
        start("gan","B",true);connect(185);advance(300);
        TwoInput receiver=new TwoInput(true,id,true);
        for(int i=0;i<3;i++)receiver.feed(server.packets.get(i));
        for(int i=0;i<20;i++){v.move(i%3,i%2*2,i*50);tick(50);}
        check(submitted==1 && pending==19,"GAN 251 retains individual queued steps");
        drain();
        for(int i=0;i<20;i++){
            InputCodec.Batch b=receiver.feed(server.packets.get(3+i));
            check(!b.mismatch && b.moves.size()==1 && b.moves.get(0).face==i%3 &&
                  b.moves.get(0).turn==i%2*2,"GAN 251 step order");
        }
        check(maxBatch==1 && pending==0 && submitted==20 && callbacks==20 && n("MOVE_TX")==20,
              "no GAN 251 batching even in fast mode");
        finished();
    }
    private void reconnect(){
        start("moyu","B",true);connect(517);baseline();
        Cube actual=new Cube(2);
        actual.move(0,0);v.move(0,0,now());
        actual.move(1,0);v.move(1,0,now());
        check(server.pending && size()==2,"one submitted, second pending");
        BluetoothGattServer old=server;
        byte[] originalId=id.clone();
        cb.onConnectionStateChange(peer,8,BluetoothProfile.STATE_DISCONNECTED);tick(0);
        actual.move(2,2);v.move(2,2,now());tick(1600);
        check(radio.active && n("PEER_DOWN")==1 && size()==2,"client can rediscover without offline turns");
        attach("moyu","B",true);
        check(old!=server && old.closed && Arrays.equals(id,originalId),"unconfirmed operation replaced server, not identity");
        connect(517);advance(1500);check(size()==0,"reconnect waits for new A3");
        request(0xa3);sameState(0,actual);int base=raw(0)[10]&255;
        v.move(2,0,now());
        old.ack(peer,0);tick(300);
        check(size()==1 && server.pending && n("MOVE_TX")==0,"late callback cannot acknowledge a new subscription");
        ack(0);tick(250);drain();step(1,base+1,2,0);advance(7000);
        check(size()==2 && n("MOVE_TX")==1 && !server.cancel,"no stale timeout or replay after reconnect");
        finished();
    }
    private void reread(){
        start("moyu","B",true);connect(517);baseline();
        Cube actual=new Cube(2);
        int base=raw(0)[10]&255;
        actual.move(1,0);v.move(1,0,now());drain();step(1,base+1,1,0);
        v.pauseForState();v.pose(sample(1));advance(1200);
        check(size()==2,"no pose while waiting for physical state");
        v.state(actual.copy(),67);advance(500);
        check(size()==2 && !server.cancel,"matching state stays silent and retains subscription");
        actual.move(0,2);v.move(0,2,now());drain();step(2,base+2,0,2);
        v.pauseForState();actual.move(2,0);v.state(actual.copy(),67);tick(0);
        check(size()==4 && server.pending,"changed readback sends one fresh baseline");
        sameState(3,actual);base=raw(3)[10]&255;
        check(n("MOVE_TX")==2,"recovered position is not a move");
        v.move(2,2,now());ack(0);tick(249);
        check(size()==4,"recovery holds subsequent turn until baseline settles");
        tick(1);drain();step(4,base+1,2,2);
        check(size()==5 && !server.cancel && n("SUBSCRIBE")==1,"recovery preserves the original subscription");
        finished();
    }
    private void reverseReset(){
        start("gan","B",true);
        byte[] exact=new byte[]{(byte)0xd2,13,5,0x39,0x77,0,0,1,0x23,0x45,0x67,(byte)0x89,(byte)0xab,0,0,0,0,0,0,0};
        write(wire.encrypt(exact));connect(185);advance(400);
        check(approvals==0 && size()==3,"pre-subscription reset never delayed or applied");
        byte[] wrong=exact.clone();wrong[19]=1;
        write(wire.encrypt(wrong));drain();
        check(approvals==0 && size()==3,"invalid reset ignored");
        write(wire.encrypt(exact));write(wire.encrypt(exact));drain();
        check(approvals==1 && size()==3,"one confirmation and no automatic response");
        v.cancelReset();v.state(new Cube(2),73);drain();
        check(size()==3,"no affirmative response after cancel");
        write(wire.encrypt(exact));v.confirmReset();v.state(new Cube(2),73);drain();
        check(approvals==2 && size()==5 && opcode(3)==0xd2 && opcode(4)==0xed,"explicit calibration confirmation then state");
        finished();
    }
    private void adverse(){
        start("moyu","B",true);
        request(0xa3);tick(100);
        check(size()==0,"pre-subscription A3 waits");
        connect(517);drain();tick(250);
        check(size()==1 && opcode(0)==0xa3,"early A3 honored");
        request(0xa1);drain();
        check(Arrays.equals(Arrays.copyOfRange(raw(1),9,15),new byte[]{2,1,2,12,(byte)0xe0,(byte)0xb1}),"MY22 profile fields");
        v.move(1,0,now());ack(7);drain();tick(250);
        check(size()==4 && opcode(2)==0xa5 && opcode(3)==0xa3 && n("MOVE_TX")==0,"uncertain turn replaced by baseline only");
        server.retries=4;
        for(int i=0;i<10;i++){v.pose(sample(1));tick(100);}
        check(n("MY22_FEED_PAUSED")==1 && size()==4 && !server.cancel,"repeated pose rejection does not stop turns");
        v.move(0,0,now());drain();
        check(size()==5 && opcode(4)==0xa5,"turn delivery continues");
        v.my22Compatibility(false);v.my22Compatibility(true);v.pose(sample(3));drain();
        check(size()==6 && opcode(5)==0xab,"user can resume poses");
        v.move(1,2,now());tick(6100);
        check(server.cancel && n("TX_TIMEOUT")==1 && size()==7,"no duplicated turn after timeout");
        finished();
    }
    private void reverse(){
        start("gan","B",true);connect(185);advance(1200);
        check(size()==3 && opcode(0)==0xfc && opcode(1)==0xed && opcode(2)==0xef,
              "GAN 251 device, state and battery announcements");
        InputCodec gan=new InputCodec("gan",4,id,false,2);
        for(int i=0;i<3;i++)gan.feed(server.packets.get(i));
        check(gan.ready() && gan.battery()==79,"reverse initial state and power readable");
        for(byte[] request:gan.begin()){write(request);advance(100);}
        check(size()==9 && opcode(3)==0xfc && opcode(4)==0xfd && opcode(5)==0xfe &&
              opcode(6)==0xfa && opcode(7)==0xed && opcode(8)==0xef,"GAN device requests");
        for(int i=3;i<9;i++)gan.feed(server.packets.get(i));
        v.move(1,0,now());advance(100);
        InputCodec.Batch b=gan.feed(server.packets.get(9));
        check(!b.mismatch && b.moves.size()==1 && b.moves.get(0).face==1 && b.moves.get(0).turn==0,
              "MY22 turn reaches GAN 251 profile");
        finished();
    }

    public static void main(String[] args){
        for(int api:new int[]{26,33,35}){
            Build.VERSION.SDK_INT=api;
            for(String profile:new String[]{"A","B"})new TwoPeripheralSimulation().handshake(profile);
            new TwoPeripheralSimulation().repeatedState();
            new TwoPeripheralSimulation().overlappingReads();
            new TwoPeripheralSimulation().congestion();
            for(int mtu:new int[]{0,23,64,65,517})new TwoPeripheralSimulation().idle(mtu);
            new TwoPeripheralSimulation().longSession();
            new TwoPeripheralSimulation().practice();
            for(boolean fast:new boolean[]{false,true}){
                new TwoPeripheralSimulation().delayedUi(fast);
                new TwoPeripheralSimulation().pressure(fast,517,20,25,6);
                new TwoPeripheralSimulation().pressure(fast,23,15,90,6);
                new TwoPeripheralSimulation().pressure(fast,517,20,120,6);
            }
            new TwoPeripheralSimulation().pressure(true,185,20,120,30);
            new TwoPeripheralSimulation().posePriority();
            new TwoPeripheralSimulation().failedBatch();
            new TwoPeripheralSimulation().replacedBaseline();
            new TwoPeripheralSimulation().reversePressure();
            new TwoPeripheralSimulation().reconnect();
            new TwoPeripheralSimulation().reread();
            new TwoPeripheralSimulation().reverse();
            new TwoPeripheralSimulation().reverseReset();
            new TwoPeripheralSimulation().adverse();
            System.out.println("TwoPeripheral API "+api+" passed: A3 ACK + 250ms, CCCD, MTU, 413s 248 turns, reconnect, GAN 251");
        }
        System.out.println("TwoPeripheral "+checks+" checks");
    }
}
