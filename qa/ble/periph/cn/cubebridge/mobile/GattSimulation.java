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

 // Both WCU profiles share transport tests. A successful submit only becomes
 // a confirmed notification when the fake Bluetooth stack calls ack().
 InputCodec wcuClient(){return new InputCodec("moyu",0,id,false,order);}
 int axes(){return order==2?3:6;}
 InputCodec wcu(String mode){
   setup("moyu",mode,true);
   // These transport fixtures count only commands and turns, including an
   // intentionally silent 57-second stretch. Exercise compatibility below.
   if(order==2)v.my22Compatibility(false);
   link();subscribe();
   InputCodec app=wcuClient();
   write(app.stateRequest());flush();Handler.run(800);
   chk(s.packets.size()==1&&app.feed(s.packets.get(0)).state.solved(),"WCU starts with solved A3");
   chk(queries==1&&!s.cancel,"initial WCU state request");
   return app;
 }
 static void oneMove(InputCodec app,byte[] packet,int face,int turn){
   InputCodec.Batch b=app.feed(packet);
   chk(!b.mismatch&&b.moves.size()==1&&b.moves.get(0).face==face&&b.moves.get(0).turn==turn,
       "one WCU turn, no gap or duplicate");
 }
 void checkState(int index,Cube expected){
   InputCodec app=wcuClient();
   InputCodec.Batch b=app.feed(s.packets.get(index));
   chk(b.state!=null&&b.moves.isEmpty()&&b.state.facelets().equals(expected.facelets()),"latest WCU absolute state");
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
 void wcuBusy(String mode){
   InputCodec app=wcu(mode);
   int first=s.attempts.size(),next=s.packets.size();
   s.retries=8;
   for(int i=0;i<12;i++){
     v.move(i%axes(),i%2*2,i*2);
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
   for(int i=0;i<12;i++)oneMove(app,s.packets.get(next+i),i%axes(),i%2*2);
   s.retries=1000;v.move(3%axes(),0,11000);Handler.run(3500);
   chk(s.cancel&&num("TX_ERROR")==1&&!s.pending&&s.packets.size()==next+12,"permanent rejection bounded");
   drop();stop();
 }
 void wcuSlow(String mode){
   InputCodec app=wcu(mode);
   int next=s.packets.size();
   v.move(1,0,10);Handler.run(2499);
   chk(num("TX_SLOW")==0&&s.pending,"slow warning not premature");
   Handler.run(1);v.move(axes()-1,2,3000);Handler.run(2900);
   chk(num("TX_SLOW")==1&&!s.cancel&&s.packets.size()==next+1&&s.pending,"slow callback, no replay");
   flush();Handler.run(6500);
   chk(s.packets.size()==next+2&&num("MOVE_TX")==2&&num("TX_TIMEOUT")==0&&!s.cancel,"late completion drains FIFO");
   oneMove(app,s.packets.get(next),1,0);oneMove(app,s.packets.get(next+1),axes()-1,2);
   v.move(0,0,12000);Handler.run(5999);
   chk(num("TX_SLOW")==2&&!s.cancel&&s.pending,"wait for missing callback");
   Handler.run(1);
   chk(num("TX_TIMEOUT")==1&&num("TX_ERROR")==1&&s.cancel&&s.packets.size()==next+3,"hard timeout without replay");
   drop();stop();
 }
 void wcuQueue(String mode){
   InputCodec app=wcu(mode);
   int next=s.packets.size();
   // One accepted, 128 waiting. Passing the old cap must preserve every turn.
   for(int i=0;i<=128;i++)v.move(i%axes(),i%2*2,10*i);
   chk(num("QUEUE_HIGH")==1&&num("QUEUE_FULL")==0&&!s.cancel&&s.packets.size()==next+1,"WCU high water");
   for(int i=0;i<=128;i++){
     chk(s.pending,"WCU queue draining");
     oneMove(app,s.packets.get(next+i),i%axes(),i%2*2);ack();
   }
   chk(!s.pending&&num("MOVE_TX")==129&&!s.cancel,"complete WCU backlog");
   for(int i=0;i<130;i++)v.move(2,0,1500+i);
   chk(num("QUEUE_FULL")==1&&s.cancel&&s.packets.size()==next+130,"hard cap closes instead of silently dropping");
   drop();stop();
 }
 void wcuCallbacks(String mode){
   wcu(mode);
   int next=s.packets.size();
   Cube actual=new Cube(order);
   int second=order==2?2:4,third=order==2?0:3;
   actual.move(1,0);v.move(1,0,10);
   actual.move(second,2);v.move(second,2,20);
   s.ack(tablet,257);run();
   chk(!s.cancel&&num("TX_CALLBACK_257")==1&&s.pending,"single failed completion does not disconnect");
   // A second move was already waiting. It precedes the final correction.
   InputCodec app=wcuClient();
   app.feed(s.packets.get(0));oneMove(app,s.packets.get(next),1,0);
   oneMove(app,s.packets.get(next+1),second,2);
   flush();checkState(next+2,actual);
   chk(s.packets.size()==next+3&&num("MOVE_TX")==1&&num("TX_ERROR")==0,"single correction, no retry of uncertain move");
   actual.move(third,2);v.move(third,2,40);
   for(int i=0;i<3;i++){
     s.ack(tablet,257);run();
     chk(s.cancel==(i==2),"only three consecutive failures close WCU");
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
 static void wcuTransport(int size,String mode){
   new GattSimulation(size).wcuBusy(mode);
   new GattSimulation(size).wcuSlow(mode);
   new GattSimulation(size).wcuQueue(mode);
   new GattSimulation(size).wcuCallbacks(mode);
 }
 static void my32(){
   for(String mode:new String[]{"A","B"}){
     new GattSimulation().my32Hour(mode);
     wcuTransport(3,mode);
     new GattSimulation().my32Pause(mode);
     new GattSimulation().my32Reconnect(mode);
     System.out.println("GAN -> MY32 "+mode+" API "+Build.VERSION.SDK_INT+
       " passed: simulated 60 min, 3600 turns, busy, slow, congestion, correction, resync, reconnect");
   }
 }

 // A 251 UI reports a 16-bit source sequence and can encode a half turn
 // in a single record. MY22 instead reports individual U/R/F quarter turns.
 final class Gan251 {
   final byte[] sourceId=Wire.mac("C0:00:00:01:02:03");
   final Wire.Codec codec=Wire.gan251(sourceId);
   final InputCodec gan=new InputCodec("gan",4,sourceId,false,2);
   final Cube actual=new Cube(2);
   final long start=SystemClock.elapsedRealtime();
   int serial=65530,steps;
   Gan251(){
     InputCodec.Batch b=gan.feed(codec.encrypt(Pocket.ganState(actual,serial)));
     chk(b.state!=null&&b.state.solved()&&gan.anchor()==serial,"251 UI 16-bit starting sequence");
   }
   void turn(int face,int turn){
     serial=(serial+1)&65535;
     long tick=(0xffffff00L+SystemClock.elapsedRealtime()-start)&0xffffffffL;
     InputCodec.Batch b=gan.feed(codec.encrypt(Pocket.ganMove(face,turn,serial,tick)));
     chk(!b.mismatch&&gan.anchor()==serial&&b.moves.size()==(turn==1?2:1),"251 UI turn and clock wrap");
     actual.move(face,turn);
     for(InputCodec.Move m:b.moves){
       chk(m.face==face&&m.turn==(turn==1?0:turn),"251 UI axis and direction");
       v.move(m.face,m.turn,m.timeMs);steps++;
     }
   }
 }
 void my22Hold(String mode){
   InputCodec app=wcu(mode);
   int before=s.packets.size();
   v.move(0,0,15);v.move(1,0,30);v.pauseForState();
   byte[] reset=Pocket.myState(new Cube(2),0);reset[0]=(byte)0xa2;
   write(Wire.moyu(id).encrypt(reset));
   for(int i=0;i<30;i++)write(app.stateRequest());
   ack();
   chk(!s.pending && !s.cancel && s.packets.size()==before+1 && num("QUEUE_FULL")==0,
       "MY22 queued turn discarded, repeated state queries held");
   Cube fresh=new Cube(2);fresh.move(2,0);
   v.state(fresh,79);flush();
   chk(!s.cancel && s.packets.size()==before+3 && approvals==0,"single held state request, no reset");
   checkState(before+1,fresh);checkState(before+2,fresh);stop();
 }
 void my22Hour(String mode){
   InputCodec app=wcu(mode);
   Gan251 source=new Gan251();
   for(int minute=0;minute<60;minute++){
     // 54 single and 3 double turns, batched completions, then no traffic.
     for(int i=0;i<57;i++){
       int f=(minute+i)%3,t=i>=54?1:((minute+i/3)%2)*2;
       int next=s.packets.size();
       source.turn(f,t);flush();
       chk(s.packets.size()==next+(t==1?2:1),"MY22 half turn split exactly once");
       for(int j=next;j<s.packets.size();j++)oneMove(app,s.packets.get(j),f,t==1?0:t);
       chk(app.anchor()==(source.steps&255),"MY22 8-bit serial independent of GAN source");
       Handler.run(45);
     }
     Handler.run(60000-57*45);
     int next=s.packets.size(),previous=queries;
     write(app.batteryRequest());flush();
     chk(queries==previous&&s.packets.size()==next+1&&app.feed(s.packets.get(next)).writes.isEmpty()&&
         app.battery()==79,"MY22 cached A4, no 3x3 gyro commands or upstream query");
     write(app.stateRequest());flush();
     InputCodec.Batch b=app.feed(s.packets.get(next+1));
     chk(queries==previous+1&&b.state!=null&&b.state.facelets().length()==24&&
         b.state.facelets().equals(source.actual.facelets()),"24 stickers match 251 after idle and A3");
   }
   chk(SystemClock.elapsedRealtime()-source.start==3600000&&source.steps==3600&&
       num("MOVE_TX")==3600&&num("SUBSCRIBE")==1&&num("MY22_STATE_QUERY")==61&&
       num("TX_ERROR")==0&&!s.cancel&&s.packets.size()==3721,"MY22 one simulated hour");
   write(op(Wire.moyu(id),0xa0));
   chk(s.cancel&&num("PEER_REQUEST_CLOSE")==1,"MY22 explicit A0 closure");
   drop();stop();
 }
 void my22Rediscover(String mode,boolean named,boolean failFirst,boolean cancelRetry){
   setup("moyu",mode,named);
   v.my22Compatibility(false);
   byte[] advertised=radio.data.payload.clone();
   String original=context.m.adapter.name;
   link();subscribe();
   write(wcuClient().stateRequest());flush();
   Gan251 source=new Gan251();
   source.turn(1,0);source.turn(0,2);
   chk(s.pending&&s.packets.size()==2,"MY22 one accepted, one queued at link loss");
   s.pending=false;
   if(failFirst)radio.failNext=AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR;
   cb.onConnectionStateChange(tablet,8,BluetoothProfile.STATE_DISCONNECTED);run();
   chk(num("PEER_STATUS_8")==1&&num("PEER_DOWN")==1&&!s.cancel,"MY22 remote loss while GAN remains active");
   Handler.run(199);source.turn(2,0);
   chk(radio.starts==1&&!radio.active,"wait before re-advertising MY22");
   Handler.run(1);
   chk(radio.starts==2&&radio.active!=failFirst,"MY22 recovery begins at 200ms");
   if(failFirst){
     if(cancelRetry){
       stop();chk(radio.starts==2,"stop cancels pending MY22 advertising retry");return;
     }
     source.turn(1,1);Handler.run(699);
     chk(!radio.active&&radio.starts==2,"no premature MY22 restart after internal error");
     Handler.run(1);
     chk(radio.starts==3&&num("ADV_STATUS_4")==1&&num("ADV_RETRY")==1,"recover from one temporary advertising failure");
   }
   chk(radio.active&&radio.mode==AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY&&
       phase.equals("ADVERTISING")&&radio.data.name==named&&
       context.m.adapter.name.equals(original)&&Arrays.equals(advertised,radio.data.payload),
       "MY22 rediscoverable with unchanged name, suffix and manufacturer data");
   source.turn(0,0);
   chk(s.packets.size()==2&&!s.pending,"251 keeps turning offline without replaying stale MY22 turns");
   link();subscribe();
   InputCodec app=wcuClient();
   write(op(Wire.moyu(id),0xa1));write(app.stateRequest());flush();
   chk(num("MY22_INFO_QUERY")==1&&s.packets.size()==4,"MY22 info and one current baseline on reconnect");
   checkState(3,source.actual);
   app.feed(s.packets.get(3));
   source.turn(2,2);flush();oneMove(app,s.packets.get(4),2,2);
   Handler.run(6500);
   chk(!s.cancel&&num("TX_TIMEOUT")==0&&num("TX_ERROR")==0&&num("SUBSCRIBE")==2&&
       s.packets.size()==5&&phase.equals("SUBSCRIBED"),"MY22 first turn and no stale timeout");
   stop();
 }
 void my22FailedRecovery(String mode){
   wcu(mode);
   radio.forcedFailure=AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR;
   cb.onConnectionStateChange(tablet,8,BluetoothProfile.STATE_DISCONNECTED);run();
   Handler.run(10000);
   chk(!radio.active&&radio.starts==4&&num("ADV_RETRY")==2&&phase.equals("ERROR"),
       "MY22 restarts bounded to two retries, no false advertising");
   stop();
 }
 void my22Subscription(String mode,boolean initiallySubscribed,boolean recover){
   setup("moyu",mode,false);v.my22Compatibility(false);link();
   // A transport connection is not yet ownership. Read the registered CCCD
   // to claim the server, then simulate a client stuck before subscribing.
   cb.onDescriptorReadRequest(tablet,5,0,descriptor);run();
   chk(s.response==0&&!radio.active,"MY22 peer claimed server");
   if(initiallySubscribed){
     subscribe();write(wcuClient().stateRequest());flush();
     Handler.run(1500);unsubscribe();
   }
   Handler.run(11999);
   chk(!s.cancel&&num("SUBSCRIBE_TIMEOUT")==0,"allow full MY22 subscription grace");
   if(recover){
     subscribe();write(wcuClient().stateRequest());flush();
     Handler.run(25000);
     chk(!s.cancel&&num("SUBSCRIBE_TIMEOUT")==0&&phase.equals("SUBSCRIBED"),
         "MY22 resubscribed before deadline survives inactive period");
     int next=s.packets.size();
     InputCodec app=wcuClient();app.feed(s.packets.get(next-1));
     v.move(2,2,40000);flush();oneMove(app,s.packets.get(next),2,2);
   }else{
     Handler.run(1);
     chk(s.cancel&&num("SUBSCRIBE_TIMEOUT")==1&&num("TX_ERROR")==0,"MY22 stale peer closed at 12s");
     drop();
   }
   stop();
 }
 void my22NameFallback(String mode,boolean responseTooLarge){
   radio.failSize=true;
   radio.failResponseName=responseTooLarge;
   setup("moyu",mode,true);
   chk(context.m.adapter.name.equals(v.suggestedName("moyu",mode)),"oversized advertisement does not rename phone");
   if(responseTooLarge){
     chk(radio.starts==3&&!radio.data.name&&!radio.rsp.name&&num("ADV_NO_NAME")==1&&
         radio.data.company==0&&radio.data.payload[2]==0x20,"MY22 anonymous only after both named layouts fail");
   }else{
     chk(radio.starts==2&&radio.data.svc!=null&&radio.rsp.name&&!radio.rsp.tx&&
         radio.rsp.company==0&&radio.rsp.payload[2]==0x20&&num("ADV_OK")==1&&num("ADV_NAME_RESPONSE")==1,
         "MY22 retains name and manufacturer fields in scan response");
   }
   link();subscribe();write(wcuClient().stateRequest());flush();checkState(0,new Cube(2));
   stop();
 }
 void my22MissingStart(String mode){
   radio.delay=true;setup("moyu",mode,true);
   Handler.run(4999);
   chk(!radio.active&&phase.equals("STARTING"),"no success reported while waiting for advertisement");
   Handler.run(1);
   chk(!radio.active&&phase.equals("ERROR")&&num("ADV_TIMEOUT")==1,"missing startup callback fails explicitly at 5s");
   radio.success();run();
   chk(!radio.active&&phase.equals("ERROR"),"late start cannot re-enable stale MY22 advertisement");
   stop();
 }
 void my22PartialReconnect(String mode){
   wcu(mode);drop();
   cb.onConnectionStateChange(other,0,BluetoothProfile.STATE_CONNECTED);run();
   Handler.run(13000);
   chk(!s.cancel&&radio.active&&num("SUBSCRIBE_TIMEOUT")==0,"unrelated link cannot block or claim MY22");
   cb.onConnectionStateChange(other,0,BluetoothProfile.STATE_DISCONNECTED);run();
   chk(radio.starts==2&&radio.active,"unrelated disconnect does not restart MY22");
   link();drop();
   chk(num("ADV_RESTART")==1&&radio.starts==3,"same WCU disappears before CCCD, refresh MY22 advertisement");
   link();subscribe();write(wcuClient().stateRequest());flush();checkState(1,new Cube(2));
   stop();
 }
 // Use signed Q30 unit vectors with a single nonzero component (w,x,y,z).
 // The zero-angle standby packet is the first vector, never a turn or A3.
 static byte[] my22Vector(int axis){
   byte[] d=new byte[20];d[0]=(byte)0xab;d[4+4*axis]=0x40;return d;
 }
 void my22Begin(String mode,int mtu){
   setup("moyu",mode,true);link();cb.onMtuChanged(tablet,mtu);run();subscribe();
 }
 InputCodec my22Baseline(){
   int next=s.packets.size();
   InputCodec app=wcuClient();
   write(app.stateRequest());flush();
   chk(s.packets.size()==next+1 && app.feed(s.packets.get(next)).state!=null,
       "MY22 requested A3 arrives before any orientation");
   return app;
 }
 void my22AC(boolean enabled){
   Wire.Codec wire=Wire.moyu(id);
   byte[] d=new byte[20];d[0]=(byte)0xac;d[2]=(byte)(enabled?1:0);
   int next=s.packets.size();
   write(wire.encrypt(d));flush();d[1]=1;
   chk(s.packets.size()==next+1 && Arrays.equals(wire.decrypt(s.packets.get(next)),d),
       "MY22 AC confirmation retains the requested on/off value");
 }
 // A synthetic client watchdog tests the reported symptom. It does not
 // assert that a particular WCU version uses this timeout or packet policy.
 void my22Watchdog(String mode,boolean enabled,int mtu){
   my22Begin(mode,mtu);
   if(!enabled)v.my22Compatibility(false);
   InputCodec app=my22Baseline();
   Wire.Codec wire=Wire.moyu(id);
   long start=SystemClock.elapsedRealtime(),last=start;
   int seen=1;
   boolean disconnected=false;
   while(SystemClock.elapsedRealtime()-start<180000){
     Handler.run(50);flush();
     while(seen<s.packets.size()){
       byte[] packet=s.packets.get(seen);
       long sent=s.times.get(seen);
       chk(sent-last>=500 && sent-last<=(seen==1?2500:1000),"MY22 bounded idle cadence");
       chk(Arrays.equals(wire.decrypt(packet),my22Vector(0)),"MY22 neutral only when no real sample");
       InputCodec.Batch b=app.feed(packet);
       chk(b.pose!=null && b.moves.isEmpty() && b.state==null && !b.mismatch && app.anchor()==0,
           "idle notification never changes physical or virtual steps");
       last=sent;seen++;
     }
     if(s.cancel || !phase.equals("SUBSCRIBED"))throw new AssertionError("MY22 local close while client listens");
     if(SystemClock.elapsedRealtime()-last>=30000){
       disconnected=true;
       cb.onConnectionStateChange(tablet,8,BluetoothProfile.STATE_DISCONNECTED);run();
       break;
     }
   }
   chk(num("MOVE_TX")==0 && num("MY22_IDLE_TX")==seen-1 && num("MY22_POSE_TX")==0 &&
       num("MY22_REQUEST")==1 && queries==1,"MY22 no client polls, source probes or phantom turns");
   if(enabled && mtu<=64){
     chk(!disconnected && seen>175 && SystemClock.elapsedRealtime()-start==180000,
         "MY22 subscribed for three minutes without peer polls");
     new Gan251().turn(1,0);flush();
     chk(s.packets.size()==seen+1 && num("MOVE_TX")==1,"one first turn after three minutes");
     oneMove(app,s.packets.get(seen),1,0);
   }else{
     chk(disconnected && SystemClock.elapsedRealtime()-start==30000 && seen==1 &&
         num("PEER_DOWN")==1 && num("LOCAL_CLOSE")==0,"silent control trips simulated client at 30s");
     Handler.run(201);chk(radio.active,"MY22 available after simulated remote timeout");
   }
   stop();
 }
 void my22Live(String mode,int mtu){
   my22Begin(mode,mtu);
   Attitude real=Attitude.moyu(my22Vector(1));
   // The automatic baseline alone must not opt a client into the stream.
   elapse(2200);int start=s.packets.size();v.pose(real);elapse(1500);
   chk(start==3 && s.packets.size()==start,"MY22 waits for WCU A3 even after fallback initialization");
   InputCodec app=my22Baseline();
   Wire.Codec wire=Wire.moyu(id);
   elapse(1500);int first=s.packets.size();
   for(int i=0;i<100;i++){v.pose(real);flush();Handler.run(10);}
   int end=s.packets.size();
   chk(end-first>=8 && end-first<=10 && num("MY22_POSE_TX")==end-first,"MY22 live samples rate limited");
   for(int i=first;i<end;i++){
     chk(Arrays.equals(wire.decrypt(s.packets.get(i)),my22Vector(1)),"MY22 forwards observed orientation");
     if(i>first)chk(s.times.get(i)-s.times.get(i-1)>=100,"MY22 live minimum interval");
   }
   elapse(2100);
   if(mtu<=64){
     chk(s.packets.size()>end,"MY22 stationary sample repeated at low MTU");
     for(int i=end;i<s.packets.size();i++)
       chk(Arrays.equals(wire.decrypt(s.packets.get(i)),my22Vector(1)),"MY22 standby retains last real sample");
   }else chk(s.packets.size()==end,"MY22 high MTU sends live data only");
   // Do not let an overdue idle packet cut ahead of queued turns.
   int next=s.packets.size();
   v.move(1,0,10);v.move(1,2,40);Handler.run(1300);
   for(int i=0;i<10;i++)v.pose(real);
   chk(s.pending && s.packets.size()==next+1,"MY22 busy transport has one in-flight turn");
   flush();chk(s.packets.size()==next+2,"MY22 no deferred sensor backlog after turns");
   oneMove(app,s.packets.get(next),1,0);oneMove(app,s.packets.get(next+1),1,2);
   v.move(2,0,1400);flush();oneMove(app,s.packets.get(next+2),2,0);
   for(int i=0;i<13;i++){v.pose(real);flush();Handler.run(10);}
   chk(s.packets.size()==next+3 && num("MOVE_TX")==3 && !s.cancel,"MY22 turn priority for first 130ms");
   Handler.run(100);v.pose(real);flush();
   chk(s.packets.size()==next+4 && Arrays.equals(wire.decrypt(s.packets.get(next+3)),my22Vector(1)),
       "MY22 resumes live samples after quiet interval");
   stop();
 }
 void my22Control(String mode){
   my22Begin(mode,23);my22Baseline();elapse(1800);
   Attitude a=Attitude.moyu(my22Vector(2));
   for(int i=0;i<2;i++){
     if(i==0)my22AC(false);else v.my22Compatibility(false);
     int before=s.packets.size();
     for(int j=0;j<20;j++){v.pose(a);elapse(100);}
     chk(s.packets.size()==before,"MY22 client or user disabled both live and idle traffic");
     if(i==0)my22AC(true);else v.my22Compatibility(true);
     int count=num("MY22_POSE_TX");
     for(int j=0;j<20;j++){v.pose(a);elapse(100);}
     chk(num("MY22_POSE_TX")>count,"MY22 resumes after on/off toggle without reconnect");
   }
   v.pauseForState();int before=s.packets.size();v.pose(a);elapse(2100);
   chk(s.packets.size()==before,"MY22 no orientation during baseline recovery");
   Cube fresh=new Cube(2);fresh.move(0,2);v.state(fresh,79);flush();checkState(before,fresh);
   int idle=num("MY22_IDLE_TX");elapse(2000);
   chk(num("MY22_IDLE_TX")>idle,"MY22 idle traffic resumes after fresh baseline");
   my22AC(false);unsubscribe();before=s.packets.size();elapse(2000);
   chk(s.packets.size()==before,"MY22 no compatibility sends without subscription");
   subscribe();my22Baseline();idle=num("MY22_IDLE_TX");elapse(2500);
   chk(num("MY22_IDLE_TX")>idle && num("SUBSCRIBE")==2 && !s.cancel,
       "MY22 disable command from previous subscription does not leak");
   drop();before=s.packets.size();elapse(3000);
   chk(s.packets.size()==before && radio.active,"MY22 no orphaned timers while advertising");
   stop();
 }
 void my22FeedFault(String mode){
   my22Begin(mode,23);InputCodec app=my22Baseline();
   // Refused standby packets must not enter the normal turn retry queue.
   s.retries=1;elapse(1500);
   chk(num("MY22_FEED_PAUSED")==1 && num("MY22_IDLE_TX")==0 && !s.pending &&
       s.attempts.size()==2 && s.packets.size()==1 && num("TX_REJECT")==0,"idle rejection pauses feed only");
   Attitude real=Attitude.moyu(my22Vector(3));
   v.pose(real);v.move(1,0,10);flush();oneMove(app,s.packets.get(1),1,0);
   elapse(1000);
   chk(s.packets.size()==2 && num("MOVE_TX")==1 && !s.cancel,"suspended feed preserves ordinary turns");
   v.my22Compatibility(false);v.my22Compatibility(true);Handler.run(160);
   v.pose(real);chk(s.pending && s.packets.size()==3,"manual re-enable permits a fresh sample");
   v.move(1,2,40);s.ack(tablet,133);run();flush();
   oneMove(app,s.packets.get(3),1,2);
   elapse(1800);v.pose(real);flush();
   chk(num("MY22_FEED_PAUSED")==2 && num("MY22_POSE_TX")==0 && num("MOVE_TX")==2 &&
       num("TX_ERROR")==0 && s.packets.size()==4 && !s.cancel,"failed pose callback drains queued move once");
   unsubscribe();subscribe();my22Baseline();elapse(2000);
   chk(num("MY22_IDLE_TX")>0 && num("MY22_FEED_PAUSED")==2 && !s.cancel,
       "next subscription starts with a healthy feed");
   stop();
 }
 // Synthetic reproduction of the visible counters, not a capture of a user's device.
 // 29 turns, then three minutes at 716 Gen4 posture notifications per 30 s.
 void my22Gen4Soak(String mode,int mtu){
   my22Begin(mode,mtu);
   Gan251 source=new Gan251();
   InputCodec tabletCodec=my22Baseline();
   for(int i=0;i<29;i++){
     int before=s.packets.size();source.turn(i%3,0);flush();
     oneMove(tabletCodec,s.packets.get(before),i%3,0);Handler.run(35);
   }
   int seen=s.packets.size(),serial=source.serial;
   long start=SystemClock.elapsedRealtime(),last=start;
   for(int i=0;i<716*6;i++){
     long time=start+(i+1)*30000L/716;
     Handler.run(time-SystemClock.elapsedRealtime());
     int[] q=new int[8];int axis=(i/30)%4;q[axis*2]=127;q[axis*2+1]=255;
     InputCodec.Batch b=source.gan.feed(source.codec.encrypt(Pocket.ganRecord(0xec,q)));
     chk(b.pose!=null && b.moves.isEmpty() && source.gan.anchor()==serial,"GAN orientation never advances move serial");
     v.pose(b.pose);flush();
     while(seen<s.packets.size()){
        byte[] frame=s.packets.get(seen++);
        InputCodec.Batch event=tabletCodec.feed(frame);
        chk(event.pose!=null && event.moves.isEmpty() && event.state==null &&
            tabletCodec.anchor()==29 && Arrays.equals(Wire.moyu(id).decrypt(frame),my22Vector(axis)),
            "MY22 orientation decoded, no new turn");
        last=time;
     }
     chk(time-last<30000 && !s.cancel,"continuous Gen4 posture feeds synthetic idle watchdog");
   }
   chk(num("MY22_POSE_TX")>1200 && num("MY22_IDLE_TX")==0 && num("MOVE_TX")==29 &&
       SystemClock.elapsedRealtime()-start==180000,"Gen4 stream keeps both MTU groups active without extra data");
   source.turn(1,2);flush();oneMove(tabletCodec,s.packets.get(seen),1,2);
   chk(num("MOVE_TX")==30 && s.packets.size()==seen+1 && tabletCodec.anchor()==30,"first real turn after long gyro-only interval");
   stop();
 }
 static void my22(){
   for(String mode:new String[]{"A","B"}){
     new GattSimulation(2).my22Watchdog(mode,false,23);
     new GattSimulation(2).my22Watchdog(mode,true,23);
     new GattSimulation(2).my22Watchdog(mode,true,64);
     new GattSimulation(2).my22Watchdog(mode,true,65);
     new GattSimulation(2).my22Live(mode,23);
     new GattSimulation(2).my22Live(mode,185);
     new GattSimulation(2).my22Gen4Soak(mode,23);
     new GattSimulation(2).my22Gen4Soak(mode,185);
     new GattSimulation(2).my22Control(mode);
     new GattSimulation(2).my22FeedFault(mode);
     new GattSimulation(2).my22Hour(mode);
     new GattSimulation(2).my22Hold(mode);
     wcuTransport(2,mode);
     for(boolean named:new boolean[]{true,false}){
       new GattSimulation(2).my22Rediscover(mode,named,false,false);
       new GattSimulation(2).my22Rediscover(mode,named,true,false);
     }
     new GattSimulation(2).my22Rediscover(mode,false,true,true);
     new GattSimulation(2).my22FailedRecovery(mode);
     new GattSimulation(2).my22NameFallback(mode,false);
     new GattSimulation(2).my22NameFallback(mode,true);
     new GattSimulation(2).my22MissingStart(mode);
     new GattSimulation(2).my22PartialReconnect(mode);
     for(boolean subscribed:new boolean[]{false,true}){
       new GattSimulation(2).my22Subscription(mode,subscribed,false);
       new GattSimulation(2).my22Subscription(mode,subscribed,true);
     }
     System.out.println("GAN 251 UI -> MY22 "+mode+" API "+Build.VERSION.SDK_INT+
       " passed: 30s client watchdog, 180s idle, pose, AC switch, 60 min, 3600 turns, wrap, congestion, rediscovery and reconnect");
   }
 }
 void poseFault(String dest,boolean throwsError){
   setup(dest,"B",true);
   link();cb.onMtuChanged(tablet,128);run();subscribe();elapse(1500);
   byte[] d=new byte[20];d[0]=(byte)0xab;d[4]=0x40;
   s.throwOnNotify=throwsError;
   v.pose(Attitude.moyu(d));run();
   if(throwsError)chk(s.closed && phase.equals("ERROR") && num("SERVER_ERROR")==1,"notify exception confined to output");
   else{
      chk(s.pending,"pose in flight");v.move(1,0,40);run();
      Handler.run("moyu".equals(dest)?6001:2501);
      chk(s.cancel && num("POSE_TIMEOUT")==1 && num("MOVE_TX")==0,"timeout never acknowledges a queued turn");
   }
   stop();
 }
 void poseTransfer(String dest,boolean busy){
   if("qiyi".equals(dest))radio.failSize=true;
   setup(dest,"B",true);
   if("qiyi".equals(dest))chk(radio.rsp.name && num("ADV_NAME_RESPONSE")==1,"QY split name");
   link();cb.onMtuChanged(tablet,128);run();subscribe();elapse(1500);
   byte[] d=new byte[20];d[0]=(byte)0xab;d[4]=0x40;
   Attitude pose=Attitude.moyu(d);
   chk(pose!=null && !s.pending,"ready");
   int initial=s.packets.size();
   if(busy)s.retries=1;
   v.pose(pose);run();
   if(busy)chk(!s.pending && num("POSE_PAUSED")==1 && !s.cancel,"refused pose dropped");
   else{
      chk(s.pending && s.packets.size()==initial+1,"pose sent");
      byte[] raw=s.packets.get(initial);
      Attitude observed="qiyi".equals(dest)?Attitude.qiyi(Wire.qyInput(raw)):
           "gan".equals(dest)?Attitude.gan(Wire.gan(id,false).decrypt(raw),4):
             Attitude.moyu(Wire.moyu(id).decrypt(raw));
      chk(observed!=null && observed.w==1,"re-read attitude at destination");
   }
   for(int i=0;i<50;i++)v.pose(pose);
   v.move(1,0,40);run();flush();elapse(200);
   chk(!s.cancel && num("MOVE_TX")==1 && num("POSE_TX")== (busy?0:1),"turn delivered once");
   v.pose(pose);run();
   if(!busy){
      chk(s.pending,"second pose");
      s.ack(tablet,133);run();chk(!s.cancel && num("POSE_PAUSED")==1,"failure isolates poses");
   }
   v.move(1,2,250);
   elapse(800);
   chk(num("MOVE_TX")==2 && !s.cancel && num("POSE_TX")== (busy?0:1),"turn unaffected by pose error");
   stop();
 }
 public static void main(String[] args){
 for(int api:new int[]{26,33,35}){
 Build.VERSION.SDK_INT=api;
 for(String dest:new String[]{"qiyi","gan","moyu"})for(boolean busy:new boolean[]{true,false}){
    new GattSimulation().poseTransfer(dest,busy);
    new GattSimulation().poseFault(dest,busy);
 }
 if(args.length==1&&"my22".equals(args[0])){my22();continue;}
 my32();
 if(args.length==1&&"my32".equals(args[0]))continue;
 my22();
 profiles();
 if(args.length==0){new GattSimulation().gan();new GattSimulation().cancelInitial();new GattSimulation().earlyQuery();}new GattSimulation(2).pocket(false);new GattSimulation(2).pocket(true);new GattSimulation().moyu("A");new GattSimulation().moyu("B");
 new GattSimulation().qiyi(false);new GattSimulation().qiyi(true);
 for(int i=0;i<3;i++)new GattSimulation().timeout(i);
 new GattSimulation().race();new GattSimulation().fallback();
 System.out.println("Simulated GATT "+api+" passed");}
 System.out.println(n+" checks");
 }
}

