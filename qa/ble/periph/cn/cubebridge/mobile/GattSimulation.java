package cn.cubebridge.mobile;
import android.os.*;
import android.content.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import java.util.*;
public final class GattSimulation implements Virtual.Listener {
 static int n;
 static void chk(boolean b,String note){n++;if(!b)throw new AssertionError("check "+n+" "+note);}
 static void run(){Handler.run(0);}
 final Context context=new Context();
 final BluetoothDevice tablet=new BluetoothDevice(),other=new BluetoothDevice();
 final BluetoothLeAdvertiser radio=context.m.adapter.radio;
 final Virtual v; final int order;
 GattSimulation(){this(3);}
 GattSimulation(int size){this(size,false);}
 GattSimulation(int size,boolean legacy){order=size;v=new Virtual(context,this,size,legacy);}
 BluetoothGattServer s;
 BluetoothGattServerCallback cb;
 BluetoothGattCharacteristic input,output;
 BluetoothGattDescriptor descriptor;
 List<String> events=new ArrayList<>();
 String phase="";
 int approvals,queries;
 byte[] id;
 public void onPhase(String p,String info){phase=p;}
 public void onEvent(String e){events.add(e);}
 public void onQuery(){queries++;}
 public void onReset(){approvals++;}
 int num(String e){return Collections.frequency(events,e);}
 void setup(String brand,String variant,boolean named){
 String name=v.suggestedName(brand,variant);
 chk(new Virtual(context,this,order).suggestedName(brand,variant).equals(name),"stable name");
 if(named)context.m.adapter.name=name;
 v.start(brand,variant,new Cube(order),79);s=context.m.server;cb=s.cb;run();
 if(radio.delay)return;
 chk(phase.equals("ADVERTISING")&&radio.active,"advertising");
 chk(radio.data.name==(named&&!radio.failSize),"owner name opt-in");
 chk(radio.data.size(name)+3<=31&&radio.rsp.size(name)<=31,"legacy 31 byte");
 AdvertiseData data=radio.data.company>=0?radio.data:radio.rsp;
 id=InputProfile.advertised(brand,data.company,data.payload);
 chk(id!=null&&id.length==6,"manufacturer id advertised");
 InputProfile[] choices=InputProfile.profiles(brand,order);InputProfile p=choices[choices.length-1];
 input=s.svc.get(p.service).chars.get(p.write);output=s.svc.get(p.service).chars.get(p.notify);
 descriptor=output.desc.get(InputProfile.CCCD);
 chk(input!=null&&output!=null&&descriptor!=null,"service layout");
 }
 void link(){cb.onConnectionStateChange(tablet,0,2);run();chk(phase.equals("CONNECTED"),"physical link detected");}
 void drop(){s.pending=false;cb.onConnectionStateChange(tablet,0,0);run();Handler.run(201);chk(radio.active&&phase.equals("ADVERTISING"),"restored advertising");}
 void subscribe(){cb.onDescriptorWriteRequest(tablet,1,descriptor,false,true,0,new byte[]{1,0});run();
 chk(phase.equals("SUBSCRIBED")&&!radio.active&&s.response==0,"subscribed");}
 void unsubscribe(){cb.onDescriptorWriteRequest(tablet,1,descriptor,false,true,0,new byte[]{0,0});run();
 chk(phase.equals("CONNECTED")&&s.response==0,"unsubscribed");}
 void write(byte[] d){cb.onCharacteristicWriteRequest(tablet,2,input,false,true,0,d);run();chk(s.response==0,"write ack");}
 void ack(){s.ack(tablet,0);run();}
 void flush(){int a=0;while(s.pending){chk(++a<=60,"drain");ack();}}
 void stop(){v.stop();Handler.run(10000);chk(!radio.active&&s.closed&&s.svc.isEmpty(),"released");}
 static byte[] op(Wire.Codec c,int opcode){byte[] b=new byte[20];b[0]=(byte)opcode;return c.encrypt(b);}
 void elapse(int millis){for(int i=0;i<millis;i++){if(s.pending)ack();Handler.run(1);}if(s.pending)ack();}
 void checkPace(){for(int i=1;i<s.times.size();i++)chk(s.times.get(i)-s.times.get(i-1)>=20,"separation 20ms or more "+s.times);}
 void cancelInitial(){
   setup("gan","B",true);link();subscribe();Handler.run(80);
   unsubscribe();Handler.run(3000);
   chk(s.packets.isEmpty(),"no initial after unsubscribe");
   subscribe();Handler.run(80);drop();Handler.run(3000);chk(s.packets.isEmpty(),"no initial after disconnect");
   link();subscribe();Handler.run(80);stop();chk(s.packets.isEmpty(),"no initial after stop");
 }
 void earlyQuery(){
   setup("gan","B",false);link();
   InputCodec app=new InputCodec("gan",2,id,false);
   write(app.stateRequest());subscribe();
   elapse(139);chk(s.packets.isEmpty(),"defer initial and inbound before subscription");
   elapse(400);chk(queries>0&&s.packets.size()>=3,"early query handled");
   checkPace();stop();
 }
 void gan(){
   setup("gan","B",true);link();drop();chk(num("PEER_UP")==1&&num("PEER_DOWN")==1,"pre-CCCD timeout visible");link();
   byte[] testId=Wire.mac("C0:00:00:01:02:03");
   OutputCodec source=new OutputCodec("moyu",testId,new Cube(),79);
   InputCodec moyu=new InputCodec("moyu",0,testId,false);
   for(byte[] pkt:source.initial(0))moyu.feed(pkt);
   InputCodec app=new InputCodec("gan",2,id,false);
   Cube actual=new Cube();
   subscribe();cb.onDescriptorReadRequest(tablet,5,0,descriptor);run();chk(s.data[0]==1,"cccd read on");
   cb.onDescriptorReadRequest(other,5,0,descriptor);run();chk(s.response==2,"other peer cannot read");
   Handler.run(50);
   actual.move(1,0);
   for(InputCodec.Move m:moyu.feed(source.move(1,0,50).get(0)).moves)v.move(m.face,m.turn,m.timeMs);
   Handler.run(89);chk(s.packets.isEmpty(),"before 140ms "+s.packets.size());
   Handler.run(1);chk(s.packets.size()==1 && s.pending,"start at 140ms");elapse(200);
   chk(s.packets.size()==3,"initial count "+s.packets.size());
   Cube seen=null;for(byte[] pkt:s.packets){InputCodec.Batch b=app.feed(pkt);if(b.state!=null)seen=b.state;chk(b.moves.isEmpty(),"no warmup moves repeated");}
   chk(seen!=null&&seen.facelets().equals(actual.facelets())&&app.battery()==79,"warmup move represented in baseline");
   int next=s.packets.size();
   for(int pair=0;pair<6;pair++){
     for(int f=0;f<6;f++)for(int t:new int[]{0,2}){
       actual.move(f,t);
       for(InputCodec.Move m:moyu.feed(source.move(f,t,SystemClock.elapsedRealtime()).get(0)).moves)v.move(m.face,m.turn,m.timeMs);
       elapse(56);
       chk(s.packets.size()>next,"move sent");
       int turns=0;
       while(next<s.packets.size()){
          InputCodec.Batch b=app.feed(s.packets.get(next++));
          for(InputCodec.Move m:b.moves){chk(m.face==f&&m.turn==t,"correct turn");seen.move(m.face,m.turn);turns++;}
       }
       chk(turns==1&&seen.facelets().equals(actual.facelets()),"one decoded move and matching state");
     }
   }
   app.stateRequest();elapse(800);
   chk(s.packets.size()>next,"resting snapshot present");
   boolean matched=false;
   while(next<s.packets.size()){
     InputCodec.Batch b=app.feed(s.packets.get(next++));chk(!b.mismatch&&b.moves.isEmpty(),"no extra moves while idle");
     if(b.state!=null)matched=b.state.facelets().equals(actual.facelets());
   }
   chk(matched,"latest snapshot after burst");checkPace();chk(num("MOVE_TX")==72 && num("GAN_SETTLE")==1,"distinct move counters");
   System.out.println("MoYu -> GAN API "+Build.VERSION.SDK_INT+" OK 72 moves total="+s.packets.size()+" callbacks="+num("TX"));
   v.move(1,1,12345);elapse(75);unsubscribe();int before=s.packets.size();elapse(2000);
   chk(before==s.packets.size(),"no delayed snapshot after unsubscribe");
   subscribe();elapse(450);checkPace();chk(!s.cancel,"subscription can restart");
   v.move(1,0,22000);drop();before=s.packets.size();elapse(3000);
   chk(num("TX_ERROR")==0&&s.packets.size()==before,"no stale retries and snapshots after peer disconnected");
   stop();
 }
 void pocket(boolean pausedAtStart) {
   setup("moyu","B",true);link();
   if(pausedAtStart)v.pauseForState();
   subscribe();elapse(900);
   if(pausedAtStart)chk(s.packets.isEmpty(),"no stale first state");
   else { chk(s.packets.size()==3,"MY22 initial frames");v.pauseForState(); }
   int before=s.packets.size();
   InputCodec target=new InputCodec("moyu",0,id,false,2);
   cb.onCharacteristicReadRequest(tablet,1,0,output);run();
   chk(s.response!=0,"no stale direct read during resync"); 
   write(target.stateRequest());v.battery(93);elapse(500);
   chk(before==s.packets.size() && approvals==0 && queries==0,"no state or query forwarded while paused");
   Cube fresh=new Cube(2);fresh.move(2,2);
   v.state(fresh,93);elapse(300);
   Cube seen=null;
   for(int i=before;i<s.packets.size();i++){
      InputCodec.Batch b=target.feed(s.packets.get(i));chk(b.moves.isEmpty(),"no phantom turn");
      if(b.state!=null)seen=b.state;
   }
   chk(seen!=null&&seen.facelets().equals(fresh.facelets())&&queries==1&&!s.cancel,"MY22 resumes with current state");
   cb.onCharacteristicReadRequest(tablet,2,0,output);run();chk(s.response==0,"direct read restored");
   v.move(1,2,900);elapse(20);
   InputCodec.Batch turn=target.feed(s.packets.get(s.packets.size()-1));
   chk(turn.moves.size()==1&&turn.moves.get(0).face==1&&turn.moves.get(0).turn==2,"resumed MY22");
   v.pauseForState();write(target.stateRequest());unsubscribe();before=s.packets.size();v.state(new Cube(2),90);
   elapse(2000);chk(s.packets.size()==before,"no resumed packet after unsubscribe");stop();
 }
 byte[] profile(String mode,boolean named,boolean control){
   setup("moyu",mode,named);
   boolean two=order==2;
   String expected=String.format(Locale.US,"WCU_MY%d2_%02X%02X",order,id[4]&255,id[5]&255);
   chk(v.suggestedName("moyu",mode).equals(expected),"profile suffix matches ID");
   chk(radio.data.company==0 && radio.data.payload.length==9,"fixed length");
   byte[] data=radio.data.payload.clone();
   chk(data[2]==(two&&!control?0x20:0x30),"marker");
   chk(radio.data.name==named,"privacy with non-matching system name");
   String other=new Virtual(context,this,two?3:2).suggestedName("moyu",mode);
   chk(!other.substring(9).equals(expected.substring(9)),"separate MY22/MY32 suffix");
   link();subscribe();
   Wire.Codec client=Wire.moyu(id);
   write(op(client,0xa1));write(op(client,0xa3));write(op(client,0xa4));flush();
   chk(s.packets.size()==3,"three replies");
   byte[] hw=client.decrypt(s.packets.get(0));
   chk(new String(hw,1,8,java.nio.charset.StandardCharsets.US_ASCII).equals(expected.substring(0,8)),"A1 model");
   chk(hw[9]==2&&hw[10]==1&&hw[11]==2&&hw[12]==(two?1:12),"A1 firmware/hardware");
   chk(num("MY22_REQUEST")==(two?3:0)&&num("MY22_INFO_QUERY")==(two?1:0)
        &&num("MY22_STATE_QUERY")==(two?1:0),"separate request counters");
   InputCodec app=new InputCodec("moyu",0,id,false,order);
   Cube state=app.feed(s.packets.get(1)).state;
   chk(state.order==order && state.facelets().length()==(two?24:54),"A3 face count");
   for(int i=0;i<12;i++){
      v.move(i%3,i%2*2,20L*i);flush();
      InputCodec.Batch step=app.feed(s.packets.get(3+i));
      chk(!step.mismatch&&step.moves.size()==1&&step.moves.get(0).face==i%3&&
          step.moves.get(0).turn==i%2*2,"A5 turn stays in selected order");
   }
   stop();return data;
 }
 static void profiles(){
   for(String mode:new String[]{"A","B"})for(boolean named:new boolean[]{false,true}){
      byte[] candidate=new GattSimulation(2).profile(mode,named,false);
      byte[] control=new GattSimulation(2,true).profile(mode,named,true);
      candidate[2]=control[2];
      chk(Arrays.equals(candidate,control),"only candidate marker changes");
      new GattSimulation(3).profile(mode,named,false);
   }
 }
 void moyu(String profile){
 setup("moyu",profile,true);link();Wire.Codec wire=Wire.moyu(id);
 if(profile.equals("B")){
 cb.onCharacteristicReadRequest(tablet,1,0,output);run();chk(s.response==0&&Wire.moyuUnpack(wire.decrypt(s.data)).solved(),"compact B1 read");
 cb.onCharacteristicReadRequest(tablet,1,21,output);run();chk(s.response==7,"invalid offset");
 }else chk(s.svc.size()==2,"auxiliary profile");
 subscribe();Handler.run(749);chk(!s.pending,"wait for MY query");
 write(op(wire,0xa1));write(op(wire,0xa3));write(op(wire,0xa4));Handler.run(1);flush();
 chk(s.packets.size()==3&&queries==1,"MY requests and throttling");
 v.move(1,0,4000);flush();chk((wire.decrypt(s.packets.get(3))[0]&255)==0xa5,"MY turns");
 byte[] reset=Wire.moyuState(new Cube(),0);reset[0]=(byte)0xa2;
 write(wire.encrypt(reset));write(wire.encrypt(reset));chk(approvals==1,"pending requests deduplicated");
 v.state(new Cube(),79);flush();chk(num("RESET_OK")==0&&(wire.decrypt(s.packets.get(4))[0]&255)==0xa3,"unrelated state not ack");
 v.cancelReset();flush();v.confirmReset();v.state(new Cube(),79);flush();chk(num("RESET_OK")==0&&num("RESET_CANCEL")==1,"cancelled");
 write(wire.encrypt(reset));v.confirmReset();v.state(new Cube(),79);flush();chk(num("RESET_OK")==1&&(wire.decrypt(s.packets.get(7))[0]&255)==0xa2,"consent + readback");
 write(op(wire,0xa0));chk(s.cancel,"MY idle close");drop();link();subscribe();Handler.run(751);flush();
 chk(s.packets.size()==11,"MY default timeout initial");
 stop();
 }
 void qiyi(boolean small){
 setup("qiyi","B",false);link();subscribe();
 byte[] hello=Wire.qySeal(new byte[17]);
 cb.onCharacteristicWriteRequest(tablet,2,input,true,true,3,new byte[16]);run();chk(s.response==7,"bad offset");
 for(int i=0;i<2;i++){byte[] part=Arrays.copyOfRange(hello,i*16,i*16+16);
 cb.onCharacteristicWriteRequest(tablet,3,input,true,true,i*16,part);run();chk(s.response==0&&Arrays.equals(s.data,part),"prepared chunk");}
 cb.onExecuteWrite(tablet,3,true);run();chk(s.response==0&&!s.pending,"small MTU held");
 if(small){Handler.run(1501);chk(s.cancel&&s.packets.isEmpty(),"no truncation");stop();return;}
 cb.onMtuChanged(tablet,99);run();chk(s.pending&&s.packets.get(0).length==48,"MTU ready");
 v.move(1,0,30);ack();chk(s.packets.get(1).length==96,"full turn");ack();
 Handler.run(1600);chk(!s.cancel&&!s.pending,"old MTU timeout cleared");
 cb.onCharacteristicWriteRequest(tablet,4,input,true,true,0,hello);run();cb.onExecuteWrite(tablet,4,false);run();chk(!s.pending,"execute cancel");
 drop();link();cb.onMtuChanged(tablet,247);run();subscribe();Handler.run(800);flush();
 chk(s.packets.size()==3&&s.packets.get(2).length==48,"reconnected fallback");
 stop();
 }
 void timeout(int mode){
 setup("gan","B",false);link();subscribe();Handler.run(150);
 if(mode==0){Handler.run(2501);chk(num("TX_ERROR")==1&&s.cancel,"in flight timeout");}
 if(mode==1){for(int i=0;i<80;i++)v.move(1,0,i);chk(num("QUEUE_FULL")==1&&s.cancel,"overflow");}
 if(mode==2){s.ack(tablet,257);run();chk(num("TX_ERROR")==1&&s.cancel,"failure ack");}
 drop();stop();
 }
 void race(){
 radio.delay=true;setup("gan","B",true);v.stop();radio.success();run();chk(!radio.active,"late ADV success");
 }
 void fallback(){radio.failSize=true;setup("moyu","B",true);chk(num("ADV_NO_NAME")==1,"oversize retry without name");stop();}

 // Model the WCU side of GAN 3x3 -> MY32. A successful submit only becomes
 // a confirmed notification when the fake Bluetooth stack calls ack().
 InputCodec wcu(String mode){
   setup("moyu",mode,true);link();subscribe();
   InputCodec app=new InputCodec("moyu",0,id,false);
   write(app.stateRequest());flush();Handler.run(800);
   chk(s.packets.size()==1&&app.feed(s.packets.get(0)).state.solved(),"MY32 starts with solved A3");
   chk(queries==1&&!s.cancel,"initial MY32 state request");
   return app;
 }
 static void oneMove(InputCodec app,byte[] packet,int face,int turn){
   InputCodec.Batch b=app.feed(packet);
   chk(!b.mismatch&&b.moves.size()==1&&b.moves.get(0).face==face&&b.moves.get(0).turn==turn,
       "one MY32 turn, no gap or duplicate");
 }
 void checkState(int index,Cube expected){
   InputCodec app=new InputCodec("moyu",0,id,false);
   InputCodec.Batch b=app.feed(s.packets.get(index));
   chk(b.state!=null&&b.moves.isEmpty()&&b.state.facelets().equals(expected.facelets()),"latest MY32 absolute state");
 }
 void my32Hour(String mode){
   InputCodec app=wcu(mode);
   byte[] sourceId=Wire.mac("C0:00:00:01:02:03");
   OutputCodec source=new OutputCodec("gan",sourceId,new Cube(),79);
   InputCodec gan=new InputCodec("gan",2,sourceId,false);
   for(byte[] p:source.initial(0))gan.feed(p);
   Cube actual=new Cube();
   long start=SystemClock.elapsedRealtime();
   // Every simulated minute includes a fast solve, long idle and a battery
   // poll. Periodic A3 checks span multiple 8-bit serial counter wraps.
   for(int minute=0;minute<60;minute++){
     for(int i=0;i<60;i++){
       int f=(minute+i*5)%6,t=((minute+i/3)%2)*2;
       actual.move(f,t);
       int next=s.packets.size();
       for(byte[] p:source.move(f,t,SystemClock.elapsedRealtime()))
         for(InputCodec.Move m:gan.feed(p).moves)v.move(m.face,m.turn,m.timeMs);
       flush();chk(s.packets.size()==next+1,"one GAN turn submitted");
       oneMove(app,s.packets.get(next),f,t);
       Handler.run(65);
     }
     Handler.run(60000-60*65);
     int previous=queries, next=s.packets.size();
     write(app.batteryRequest());flush();
     chk(queries==previous&&s.packets.size()==next+1,"MY32 A4 never wakes physical cube");
     app.feed(s.packets.get(next));
     chk(app.battery()==79,"MY32 cached battery");
     if(minute%10==9){
       write(app.stateRequest());flush();
       InputCodec.Batch b=app.feed(s.packets.get(next+1));
       chk(queries==previous+1&&b.state!=null&&b.state.facelets().equals(actual.facelets()),
           "A3 still forwarded after A4; current facelets after serial wrap");
     }
   }
   chk(SystemClock.elapsedRealtime()-start==3600000&&num("MOVE_TX")==3600&&num("TX_ERROR")==0&&
       s.packets.size()==3667&&num("SUBSCRIBE")==1&&!s.cancel,"MY32 one simulated hour");
   write(op(Wire.moyu(id),0xa0));
   chk(s.cancel&&num("PEER_REQUEST_CLOSE")==1&&num("TX_ERROR")==0,"explicit A0 closure respected");
   drop();stop();
 }
 void my32Busy(String mode){
   InputCodec app=wcu(mode);
   int first=s.attempts.size(),next=s.packets.size();
   s.retries=8;
   for(int i=0;i<12;i++){
     v.move(i%6,i%2*2,i*2);
     cb.onMtuChanged(tablet,23+i);run();
   }
   Handler.run(39);
   chk(s.attempts.size()==first+1&&!s.pending&&!s.cancel,"moves and MTU updates cannot exhaust backoff");
   Handler.run(1);
   chk(s.attempts.size()==first+2,"first retry at 40ms");
   Handler.run(1460);
   chk(s.pending&&s.attempts.size()==first+9&&num("TX_REJECT")==8&&s.packets.size()==next+1,
       "eventual acceptance after eight local rejections");
   for(int i=first+1;i<=first+8;i++)
     chk(s.attempts.get(i)-s.attempts.get(i-1)>=(i==first+1?40:80),"retry backoff");
   flush();Handler.run(6500);
   chk(s.packets.size()==next+12&&num("MOVE_TX")==12&&!s.cancel,"retries do not duplicate turns");
   for(int i=0;i<12;i++)oneMove(app,s.packets.get(next+i),i%6,i%2*2);
   s.retries=1000;v.move(3,0,11000);Handler.run(3500);
   chk(s.cancel&&num("TX_ERROR")==1&&!s.pending&&s.packets.size()==next+12,"permanent rejection bounded");
   drop();stop();
 }
 void my32Slow(String mode){
   InputCodec app=wcu(mode);
   int next=s.packets.size();
   v.move(1,0,10);Handler.run(2499);
   chk(num("TX_SLOW")==0&&s.pending,"slow warning not premature");
   Handler.run(1);v.move(5,2,3000);Handler.run(2900);
   chk(num("TX_SLOW")==1&&!s.cancel&&s.packets.size()==next+1&&s.pending,"slow callback, no replay");
   flush();Handler.run(6500);
   chk(s.packets.size()==next+2&&num("MOVE_TX")==2&&num("TX_TIMEOUT")==0&&!s.cancel,"late completion drains FIFO");
   oneMove(app,s.packets.get(next),1,0);oneMove(app,s.packets.get(next+1),5,2);
   v.move(0,0,12000);Handler.run(5999);
   chk(num("TX_SLOW")==2&&!s.cancel&&s.pending,"wait for missing callback");
   Handler.run(1);
   chk(num("TX_TIMEOUT")==1&&num("TX_ERROR")==1&&s.cancel&&s.packets.size()==next+3,"hard timeout without replay");
   drop();stop();
 }
 void my32Queue(String mode){
   InputCodec app=wcu(mode);
   int next=s.packets.size();
   // One accepted, 128 waiting. Passing the old cap must preserve every turn.
   for(int i=0;i<=128;i++)v.move(i%6,i%2*2,10*i);
   chk(num("QUEUE_HIGH")==1&&num("QUEUE_FULL")==0&&!s.cancel&&s.packets.size()==next+1,"MY32 high water");
   for(int i=0;i<=128;i++){
     chk(s.pending,"MY32 queue draining");
     oneMove(app,s.packets.get(next+i),i%6,i%2*2);ack();
   }
   chk(!s.pending&&num("MOVE_TX")==129&&!s.cancel,"complete MY32 backlog");
   for(int i=0;i<130;i++)v.move(2,0,1500+i);
   chk(num("QUEUE_FULL")==1&&s.cancel&&s.packets.size()==next+130,"hard cap closes instead of silently dropping");
   drop();stop();
 }
 void my32Callbacks(String mode){
   wcu(mode);
   int next=s.packets.size();
   Cube actual=new Cube();
   actual.move(1,0);v.move(1,0,10);
   actual.move(4,2);v.move(4,2,20);
   s.ack(tablet,257);run();
   chk(!s.cancel&&num("TX_CALLBACK_257")==1&&s.pending,"single failed completion does not disconnect");
   // A second move was already waiting. It precedes the final correction.
   InputCodec app=new InputCodec("moyu",0,id,false);
   app.feed(s.packets.get(0));oneMove(app,s.packets.get(next),1,0);
   oneMove(app,s.packets.get(next+1),4,2);
   flush();checkState(next+2,actual);
   chk(s.packets.size()==next+3&&num("MOVE_TX")==1&&num("TX_ERROR")==0,"single correction, no retry of uncertain move");
   actual.move(3,2);v.move(3,2,40);
   for(int i=0;i<3;i++){
     s.ack(tablet,257);run();
     chk(s.cancel==(i==2),"only three consecutive failures close MY32");
     if(i!=2)checkState(next+4+i,actual);
   }
   chk(num("TX_CALLBACK_257")==4&&num("TX_ERROR")==1&&!s.pending,"failed completion details recorded");
   drop();stop();
 }
 void my32Pause(String mode){
   wcu(mode);
   int next=s.packets.size();
   v.move(2,0,10);v.move(3,2,20);v.move(4,2,30);
   v.pauseForState();
   byte[] reset=Wire.moyuState(new Cube(),0);reset[0]=(byte)0xa2;
   write(Wire.moyu(id).encrypt(reset));
   Cube fresh=new Cube();fresh.move(5,2);
   v.state(fresh,79);Handler.run(100);
   chk(s.pending&&s.packets.size()==next+1&&!s.cancel,"hold waits for outstanding completion");
   ack();flush();
   chk(s.packets.size()==next+2&&approvals==0,"unsubmitted old moves and queued reset discarded");
   checkState(next+1,fresh);
   InputCodec app=new InputCodec("moyu",0,id,false);
   app.feed(s.packets.get(next+1));
   v.move(1,2,200);flush();oneMove(app,s.packets.get(next+2),1,2);
   s.retries=1;v.move(3,0,300);v.pauseForState();Handler.run(500);
   chk(!s.pending&&s.packets.size()==next+3,"old retry canceled across resync");
   v.state(fresh,79);flush();checkState(next+3,fresh);
   Handler.run(6500);chk(!s.cancel&&num("TX_ERROR")==0,"resync preserves subscription");
   stop();
 }
 void my32Reconnect(String mode){
   wcu(mode);
   int next=s.packets.size();
   Cube actual=new Cube();
   actual.move(1,0);v.move(1,0,10);actual.move(2,2);v.move(2,2,20);
   s.pending=false;
   cb.onConnectionStateChange(tablet,8,BluetoothProfile.STATE_DISCONNECTED);run();
   chk(num("PEER_STATUS_8")==1&&num("PEER_DOWN")==1&&!s.cancel,"remote link loss status distinct from local close");
   actual.move(3,0);v.move(3,0,30);Handler.run(201);
   chk(radio.active&&phase.equals("ADVERTISING"),"WCU can rediscover after link loss");
   link();subscribe();
   InputCodec app=new InputCodec("moyu",0,id,false);
   write(app.stateRequest());flush();
   chk(s.packets.size()==next+2,"no stale turns after real disconnect");
   checkState(next+1,actual);app.feed(s.packets.get(next+1));
   v.move(4,0,400);flush();oneMove(app,s.packets.get(next+2),4,0);
   Handler.run(6500);
   chk(!s.cancel&&num("TX_TIMEOUT")==0&&num("TX_ERROR")==0&&num("SUBSCRIBE")==2&&
       s.packets.size()==next+3,"fresh subscription survives old watchdog");
   stop();
 }
 static void my32(){
   for(String mode:new String[]{"A","B"}){
     new GattSimulation().my32Hour(mode);
     new GattSimulation().my32Busy(mode);
     new GattSimulation().my32Slow(mode);
     new GattSimulation().my32Queue(mode);
     new GattSimulation().my32Callbacks(mode);
     new GattSimulation().my32Pause(mode);
     new GattSimulation().my32Reconnect(mode);
     System.out.println("GAN -> MY32 "+mode+" API "+Build.VERSION.SDK_INT+
       " passed: simulated 60 min, 3600 turns, busy, slow, congestion, correction, resync, reconnect");
   }
 }
 public static void main(String[] args){
 for(int api:new int[]{26,33,35}){
 Build.VERSION.SDK_INT=api;
 my32();
 if(args.length==1&&"my32".equals(args[0]))continue;
 profiles();
 if(args.length==0){new GattSimulation().gan();new GattSimulation().cancelInitial();new GattSimulation().earlyQuery();}new GattSimulation(2).pocket(false);new GattSimulation(2).pocket(true);new GattSimulation().moyu("A");new GattSimulation().moyu("B");
 new GattSimulation().qiyi(false);new GattSimulation().qiyi(true);
 for(int i=0;i<3;i++)new GattSimulation().timeout(i);
 new GattSimulation().race();new GattSimulation().fallback();
 System.out.println("Simulated GATT "+api+" passed");}
 System.out.println(n+" checks");
 }
}

