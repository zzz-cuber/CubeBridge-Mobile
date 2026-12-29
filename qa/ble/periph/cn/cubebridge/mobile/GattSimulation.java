package cn.cubebridge.mobile;
import android.os.*;
import android.content.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import java.util.*;
public class GattSimulation implements OutputPort.Listener {
 static int n;
 static void chk(boolean b,String note){n++;if(!b)throw new AssertionError("check "+n+" "+note);}
 static void run(){Handler.run(0);}
 final Context context=new Context();
 final BluetoothDevice tablet=new BluetoothDevice(),other=new BluetoothDevice();
 final BluetoothLeAdvertiser radio=context.m.adapter.radio;
 final OutputPort v;
 final ArrayDeque<Runnable> uiBacklog=new ArrayDeque<>();
 boolean blockUi;
 GattSimulation(){v=new Virtual(context,this);}
 GattSimulation(boolean fast){
   speed=fast;
   Handler worker=new Handler(Looper.getMainLooper());
   v=new RadioPort(worker::post,task->{if(blockUi)uiBacklog.addLast(task);else task.run();},
       this,listener->new Virtual(context,listener,3,worker));
 }
 BluetoothGattServer s;
 BluetoothGattServerCallback cb;
 BluetoothGattCharacteristic input,output;
 BluetoothGattDescriptor descriptor;
 List<String> events=new ArrayList<>();
 String phase="";
 int approvals,queries;
 long window;
 public void onAddressWindow(long ticket){window=ticket;}
 byte[] id;
 public void onPhase(String p,String info){phase=p;}
 public void onEvent(String e){events.add(e);}
 public void onQuery(){queries++;}
 public void onReset(){approvals++;}
 int num(String e){return Collections.frequency(events,e);}
 void setup(String brand,String variant,boolean named){
 String name=v.suggestedName(brand,variant);
 chk(new Virtual(context,this,3).suggestedName(brand,variant).equals(name),"stable name");
 if(named)context.m.adapter.name=name;
 v.start(brand,variant,new Cube(),79);run();s=context.m.server;cb=s.cb;
 if(radio.delay)return;
 chk(phase.equals("ADVERTISING")&&radio.active,"advertising");
 chk(radio.data.name==(named&&!radio.failSize),"owner name opt-in");
 chk(radio.data.size(name)+3<=31&&radio.rsp.size(name)<=31,"legacy 31 byte");
 AdvertiseData data=radio.data.company>=0?radio.data:radio.rsp;
 id=InputProfile.advertised(brand,data.company,data.payload);
 chk(id!=null&&id.length==6,"manufacturer id advertised");
 InputProfile[] choices=InputProfile.profiles(brand);InputProfile p=choices["G4".equals(variant)?0:choices.length-1];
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
 // An approved set is parked while GATT is owned. Exercise real callback
 // orderings, including a disconnect before the controller acknowledges pause.
 void rememberedRace(String model,int mode){
   setup("gan",model,true);
   byte[] approved=Wire.mac("42:27:19:35:46:AE");
   v.setBroadcastIdentity(window,approved,true);run();
   chk(window==0 && radio.updates==1 && phase.equals("ADVERTISING"),"set approved");
   AdvertisingSet original=radio.currentSet;
   if(mode==0||mode==1||mode==5)radio.delayEnable=true;
   if(mode==2)radio.enableFailure=1;
   if(mode==3)radio.unsupportedEnable=true;
   link();
   cb.onDescriptorWriteRequest(tablet,1,descriptor,false,true,0,new byte[]{1,0});run();
   chk(phase.equals("SUBSCRIBED") && s.response==0,"owner during pause");
   // The client subscribes but never asks. Initial notifications are insufficient.
   elapse(200);chk(num("GAN_REUSE_OK")==0,"passive connection persisted");
   if(mode==5){
      v.stop();run();radio.finishEnable();Handler.run(3500);
      chk(!radio.active && s.closed && radio.starts==1,"late pause after stop");return;
   }
   if(mode==4)radio.enableFailure=2;
   if(mode==6||mode==7)radio.delayEnable=true;
   s.pending=false;cb.onConnectionStateChange(tablet,0,0);run();Handler.run(240);
   if(mode==0){
      radio.finishEnable();run();radio.finishEnable();run();
      chk(phase.equals("ADVERTISING") && radio.active && radio.currentSet==original &&
          num("GAN_CONTINUE")==1 && num("GAN_RESUME")==0,"pending set resumed as saved");
      chk(Arrays.equals(approved,InputProfile.advertised("gan",radio.data.company,radio.data.payload)),"wrong paused data");
   }else if(mode==7){
      v.stop();run();radio.finishEnable();Handler.run(3000);
      chk(!radio.active && s.closed && radio.starts==1,"late resume after stop");return;
   }else{
      Handler.run(3200);
      if(mode==1 || mode==6){radio.finishEnable();run();}
      chk(phase.equals("ADVERTISING") && radio.active && radio.currentSet!=original &&
          num("GAN_SET_FALLBACK")==1 && num("GAN_RESUME")==0 && window!=0,"failed set fallback "+mode);
      chk(Arrays.equals(id,InputProfile.advertised("gan",radio.data.company,radio.data.payload)),
          "unconfirmed value persisted after fallback "+mode);
   }
   stop();
 }
 // Without opt-in, the address belongs exclusively to this running advertisement.
 void checkWindow(String model,boolean supported){
   radio.unsupportedSet=!supported;
   setup("gan",model,true);
   boolean modern="G4".equals(model);
   chk(!"I3".equals(model)||"GANi30rb".equals(context.m.adapter.name),"i3 model");
   byte[] own=GanBridge.localAddress(" d1-31-90-ff-b8-2A ");
   chk(Arrays.equals(own,Wire.mac("D1:31:90:FF:B8:2A")),"parse user-supplied broadcast address");
   for(String bad:new String[]{null,"","0123ab","AA:BB:12:34:56:GH","00:00:00:00:00:00",
           "02:00:00:00:00:00","ff:FF:ff:FF:FF:FF"})chk(GanBridge.localAddress(bad)==null,"invalid input");
   long ticket=window;
   chk((ticket!=0)==supported,"no option for legacy fallback");
   v.setBroadcastIdentity(ticket+1,own);run();
   chk(radio.updates==0,"stale ticket");
   if(!supported){
      v.setBroadcastIdentity(ticket,own);run();
      chk(radio.updates==0,"fallback unchanged");
      link();subscribe();elapse(220);chk(num("GAN_STATE_TX")==1,"fallback startup");stop();return;
   }
   byte[] selected=BroadcastMatch.virtualId(context.m.adapter.name,radio.data.payload);
   chk(Arrays.equals(selected,id),"tablet matched actual advertising payload");
   byte[] approved=BroadcastMatch.decode(id,BroadcastMatch.encode(selected,own));
   chk(Arrays.equals(approved,own),"tablet return for current profile");
   radio.delayUpdate=true;
   v.setBroadcastIdentity(ticket,approved);run();
   chk(window==0 && phase.equals("STARTING") && radio.updates==1,"one pending update");
   v.move(1,0,0);v.battery(57);run();
   v.setBroadcastIdentity(ticket,id);run();
   chk(radio.updates==1,"no repeat");
   radio.finishUpdate();run();
   chk(window==0 && radio.starts==1 && radio.active && radio.data.name &&
       phase.equals("ADVERTISING") && num("GAN_ADDRESS_SET")==1 &&
       Arrays.equals(own,InputProfile.advertised("gan",radio.data.company,radio.data.payload)),"one continuous advertisement");
   chk(BroadcastMatch.readback(context.m.adapter.name,approved,context.m.adapter.name,own,radio.data.payload),
       "tablet verified the updated payload emitted by the same advertising set");
   Cube expected=new Cube();expected.move(1,0);
   link();subscribe();
   InputCodec app=new InputCodec("gan",modern?4:2,own,false);
   write(app.stateRequest());elapse(220);
   chk(num("GAN_STATE_TX")==1 && num("GAN_STATE_QUERY")==1 &&
       app.feed(s.packets.get(0)).state.facelets().equals(expected.facelets()),"latest state across update");
   for(int i=1;i<s.packets.size();i++)app.feed(s.packets.get(i));
   v.move(0,2,127);run();elapse(110);
   oneMove(app,s.packets.get(s.packets.size()-1),0,2);
   expected.move(0,2);
   int count=modern?28:14;
   for(int i=1;i<count;i++){
      int face=i%6,dir=(i/3)%2==0?0:2;
      v.move(face,dir,131);run();elapse(110);
      oneMove(app,s.packets.get(s.packets.size()-1),face,dir);
      expected.move(face,dir);
   }
   chk(num("RX_INVALID")==0 && num("MOVE_TX")==count,"matched subscription callback count");
   v.setBroadcastIdentity(ticket,id);run();chk(radio.updates==1,"client locked");
   drop();chk(window!=0 && window!=ticket &&
       Arrays.equals(id,InputProfile.advertised("gan",radio.data.company,radio.data.payload)),"restore after disconnect");
   v.setBroadcastIdentity(ticket,own);run();chk(radio.updates==1,"never reuse previous update");
   int next=s.packets.size();
   app=new InputCodec("gan",modern?4:2,id,false);
   link();subscribe();write(app.stateRequest());elapse(210);
   chk(app.feed(s.packets.get(next)).state.facelets().equals(expected.facelets()),"reconnect with original identity");
   stop();
 }
 void beforeAtt(){
   setup("gan","I3",true);
   long ticket=window;
   byte[] own=Wire.mac("D1:31:90:FF:B8:2A");
   v.setBroadcastIdentity(ticket,own);run();
   chk(num("GAN_ADDRESS_SET")==1 && window==0,"pre-ATT binding ready");
   link();drop();
   chk(window!=0 && window!=ticket && Arrays.equals(id,InputProfile.advertised("gan",radio.data.company,radio.data.payload)),"expire pre-ATT binding");
   v.setBroadcastIdentity(ticket,own);run();
   chk(radio.updates==1,"pre-ATT stale ticket");stop();
 }
 void windowRace(int mode){
   radio.failNext=mode==3?5:0;
   setup("gan","G4",true);
   if(mode==3){chk(radio.active && window==0 && radio.starts==2,"legacy fallback after unsupported callback");stop();return;}
   radio.delayUpdate=true;
   v.setBroadcastIdentity(window,Wire.mac("D1:31:90:FF:B8:2A"));run();
   if(mode==0){radio.updateFailure=4;radio.finishUpdate();run();}
   if(mode==1){Handler.run(4001);radio.finishUpdate();run();}
   if(mode==2){
       setup("gan","B",true); // start replaces the Virtual session on a live port
       long latest=window;radio.finishUpdate();run();
       chk(window!=0 && window==latest && radio.active && num("GAN_ADDRESS_SET")==0,"late update ignored");stop();return;
   }
   chk(phase.equals("ERROR") && !radio.active && window==0 && num("GAN_ADDRESS_FAILED")==1,"ambiguous update stopped");
   stop();
 }
 void initialReplies(){
   setup("gan","G4",true);link();
   Wire.Codec codec=Wire.gan(id,false);
   InputCodec app=new InputCodec("gan",4,id,false);
   write(app.stateRequest());write(app.stateRequest());subscribe();
   chk(num("GAN_STATE_TX")==0 && num("GAN_REQUEST")==2,"two early queries, no premature success");
   ack();chk(num("GAN_STATE_TX")==1,"first reply confirmed without waiting for second");
   elapse(220);chk(s.packets.size()==4 && num("GAN_STATE_TX")==1,"two responses, one baseline and no redundant copy");
   byte[] passive=new byte[20];passive[0]=(byte)0xd3;passive[1]=1;passive[2]=1;
   write(codec.encrypt(passive));
   for(int i=0;i<16;i++)write(op(codec,0x7e));
   elapse(350);
   chk(num("GAN_CONTROL")==1 && num("RX_INVALID")==16 && num("GAN_REQUEST")==2 &&
       s.packets.size()==4 && approvals==0,"unsupported traffic is not an acknowledgement or a write");
   stop();
 }
 void cancelInitial(){
   setup("gan","B",true);link();subscribe();Handler.run(8);
   unsubscribe();Handler.run(3000);
   chk(s.packets.isEmpty(),"no initial after unsubscribe");
   subscribe();Handler.run(8);drop();Handler.run(3000);chk(s.packets.isEmpty(),"no initial after disconnect");
   link();subscribe();Handler.run(8);stop();chk(s.packets.isEmpty(),"no initial after stop");
 }
 void earlyQuery(){
   setup("gan","B",false);link();
   InputCodec app=new InputCodec("gan",2,id,false);
   write(app.stateRequest());subscribe();
   chk(s.pending && s.packets.size()==1,"reply as soon as a waiting reader subscribes");
   chk(app.feed(s.packets.get(0)).state.solved(),"initial query answered first");
   elapse(400);chk(queries>0&&s.packets.size()>=3,"early query handled");
   checkPace();stop();
 }
 // QYSC through an Android peripheral to a cold GAN client, including
 // the first 24ms, dropped initial state, serial wrap and a new subscription.
 void scGan(String profile,boolean ask,String brand){
   boolean modern=profile.equals("G4");
   setup("gan",profile,true);
   String name=modern?String.format(Locale.US,"GANi4_%02X%02X",id[4]&255,id[5]&255):"I3".equals(profile)?"GANi30rb":"GAN356iCarry";
   chk(name.equals(v.suggestedName("gan",profile)),"advertised virtual model");
   link();subscribe();
   InputCodec app=new InputCodec("gan",modern?4:2,id,false);
   InputCodec late=new InputCodec("gan",modern?4:2,id,false);
   Wire.Codec reader=Wire.gan(id,false);
   byte[] qid=Wire.mac("CC:A3:00:00:12:34");
   InputCodec sc=new InputCodec(brand,0,qid,false);
   LegacyOutput physical=new LegacyOutput(brand,qid,new Cube(),79);
   for(byte[] begin:physical.initial(0))sc.feed(begin);
   if(ask){
      Handler.run(8);
      write(app.stateRequest());
      chk(s.pending && !app.ready() && num("GAN_STATE_TX")==0,"query needs real callback");
      byte[] clear=reader.decrypt(s.packets.get(0));
      chk(modern?(clear[0]&255)==0xed:(clear[0]>>4)==4,"state query answered before hardware");
   }
   Cube seen=new Cube(),actual=new Cube(),caught=null;
   int next=0,moves=0,lateMoves=0;
   for(int i=0;i<600;i++){
      int f=(i*5)%6,t=(i/6)%2*2;
      actual.move(f,t);
      InputCodec.Batch source=sc.feed(physical.move(f,t,50L*i).get(0));
      chk(source.moves.size()==1,"SC physical input");
      for(InputCodec.Move m:source.moves)v.move(m.face,m.turn,m.timeMs);
      run();elapse(i==599?200:50);
      while(next<s.packets.size()){
         byte[] data=s.packets.get(next);
         InputCodec.Batch batch=app.feed(data);
         if(batch.state!=null)chk(batch.state.facelets().equals(seen.facelets()),"correct start");
         for(InputCodec.Move m:batch.moves){
            chk(m.face==moves*5%6&&m.turn==moves/6%2*2,"move order");
            seen.move(m.face,m.turn);moves++;
         }
         if(!ask && next>=3){
            InputCodec.Batch retry=late.feed(data);
            if(retry.state!=null)caught=retry.state.copy();
            for(InputCodec.Move m:retry.moves){caught.move(m.face,m.turn);lateMoves++;}
         }
         next++;
      }
   }
   chk(moves==600 && num("MOVE_TX")==600 && num("GAN_STATE_TX")==1 &&
       seen.facelets().equals(actual.facelets()),"20 TPS QYSC -> GAN and 2 wraps");
   chk(num("GAN_BASELINE")== (ask?0:1),"bounded passive state");
   if(!ask)chk(caught!=null&&lateMoves>550 && caught.facelets().equals(actual.facelets()),
        "recover from missed initial snapshot during continuous burst");
   int before=next;
   drop();link();subscribe();write(app.stateRequest());elapse(200);
   chk(num("GAN_STATE_TX")==2 && num("MOVE_TX")==600 && next<s.packets.size(),"fresh baseline after reconnect");
   InputCodec again=new InputCodec("gan",modern?4:2,id,false);
   chk(again.feed(s.packets.get(before)).state.facelets().equals(actual.facelets()),"reconnect to correct state");
   cb.onCharacteristicWriteRequest(tablet,8,input,false,true,0,new byte[19]);run();
   chk(num("GAN_BAD_LENGTH")==1 && approvals==0,"bad length visible, no reset");
   v.move(1,1,30000);elapse(120);
   if(!modern)chk(Wire.get(reader.decrypt(s.packets.get(s.packets.size()-1)),47,16)>0,"non-zero split delta");
   chk(num("MOVE_TX")==602,"two turns in a half-turn");
   System.out.println(brand+" -> "+name.split("_")[0]+" startup="+(ask?"query":"missed")+" API "+
       Build.VERSION.SDK_INT+" 20 TPS x 600 + reconnect passed");
   stop();
 }
 void carryIdle(){
   setup("gan","B",true);link();subscribe();
   InputCodec receiver=new InputCodec("gan",2,id,false);
   for(byte[] op:receiver.begin())write(op);
   elapse(1400);
   Cube state=new Cube();
   for(byte[] packet:s.packets)receiver.feed(packet);
   chk(receiver.ready(),"iCarry idle baseline");
   int base=s.packets.size();
   // Simulate a quiet one-second drill with loss of the very last notification.
   for(int i=0;i<3;i++){
     v.move(i,0,SystemClock.elapsedRealtime());state.move(i,0);
     elapse(1000);
     chk(s.packets.size()==base+i+1 && num("GAN_SETTLE")==0,"no state between slow turns");
     if(i<2)chk(receiver.feed(s.packets.get(base+i)).moves.size()==1,"prior turn received");
   }
   elapse(1499);chk(s.packets.size()==base+3,"no early idle state");
   elapse(100);
   chk(s.packets.size()==base+4 && num("GAN_SETTLE")==1,"one state after 2.5 seconds");
   // Read the supplied pattern independently of any turn replay.
   InputCodec fresh=new InputCodec("gan",2,id,false);
   InputCodec.Batch recovered=fresh.feed(s.packets.get(base+3));
   chk(recovered.moves.isEmpty() && recovered.state!=null &&
       recovered.state.facelets().equals(state.facelets()),"rest state covers missing last move");
   elapse(5500);chk(s.packets.size()==base+4 && num("MOVE_TX")==3,"no repeat while idle");
   // Replying to a query replaces the trailing state, never the turn.
   v.move(0,2,SystemClock.elapsedRealtime());elapse(700);
   write(receiver.stateRequest());elapse(3000);
   chk(num("GAN_SETTLE")==1 && s.packets.size()==base+6,"query replaces pending idle copy");
   // Hold an older state in flight and enqueue a newer move behind it.
   write(receiver.stateRequest());chk(s.pending,"older state pending");
   v.move(2,2,SystemClock.elapsedRealtime());run();ack();elapse(2770);
   chk(num("GAN_SETTLE")==2 && num("MOVE_TX")==5,"older callback must not cancel newer recovery");
   v.move(1,2,SystemClock.elapsedRealtime());elapse(150);unsubscribe();
   int at=s.packets.size();elapse(3300);chk(s.packets.size()==at,"cancel idle state after unsubscribe");
   stop();
 }
 void gan(){
   setup("gan","B",true);link();drop();chk(num("PEER_UP")==1&&num("PEER_DOWN")==1,"pre-CCCD timeout visible");link();
   byte[] testId=Wire.mac("C0:00:00:01:02:03");
   LegacyOutput source=new LegacyOutput("moyu",testId,new Cube(),79);
   InputCodec moyu=new InputCodec("moyu",0,testId,false);
   for(byte[] pkt:source.initial(0))moyu.feed(pkt);
   InputCodec app=new InputCodec("gan",2,id,false);
   Cube actual=new Cube();
   subscribe();cb.onDescriptorReadRequest(tablet,5,0,descriptor);run();chk(s.data[0]==1,"cccd read on");
   cb.onDescriptorReadRequest(other,5,0,descriptor);run();chk(s.response==2,"other peer cannot read");
   Handler.run(50);
   actual.move(1,0);
   for(InputCodec.Move m:moyu.feed(source.move(1,0,50).get(0)).moves)v.move(m.face,m.turn,m.timeMs);
   chk(s.packets.size()==1 && s.pending,"turn wakes passive client");
   elapse(200);
   chk(s.packets.size()==4,"initial plus first move "+s.packets.size());
   Cube seen=null;
   for(byte[] pkt:s.packets){
      InputCodec.Batch b=app.feed(pkt);
      if(b.state!=null){seen=b.state;chk(seen.solved(),"baseline before first move");}
      for(InputCodec.Move m:b.moves)seen.move(m.face,m.turn);
   }
   chk(num("MOVE_TX")==1&&seen!=null&&seen.facelets().equals(actual.facelets())&&app.battery()==79,"initial turn delivered exactly once");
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
   // A silent interval after a solve must not inject periodic snapshots.
   elapse(900);
   chk(s.packets.size()==next && num("GAN_SETTLE")==0,"iCarry idle without extra traffic");
   write(app.stateRequest());elapse(250);
   chk(s.packets.size()>next,"resting snapshot present");
   boolean matched=false;
   while(next<s.packets.size()){
     InputCodec.Batch b=app.feed(s.packets.get(next++));chk(!b.mismatch&&b.moves.isEmpty(),"no extra moves while idle");
     if(b.state!=null)matched=b.state.facelets().equals(actual.facelets());
   }
   chk(matched,"latest snapshot on request");checkPace();chk(num("MOVE_TX")==73 && num("GAN_SETTLE")==0,"distinct move counters");
   System.out.println("MoYu -> GAN API "+Build.VERSION.SDK_INT+" OK 73 moves total="+s.packets.size()+" callbacks="+num("TX"));
   v.move(1,1,12345);elapse(75);unsubscribe();int before=s.packets.size();elapse(2000);
   chk(before==s.packets.size(),"no delayed snapshot after unsubscribe");
   subscribe();elapse(450);checkPace();chk(!s.cancel,"subscription can restart");
   v.move(1,0,22000);drop();before=s.packets.size();elapse(3000);
   chk(num("TX_ERROR")==0&&s.packets.size()==before,"no stale retries and snapshots after peer disconnected");
   stop();
 }
 void profile(String mode,boolean named){
   setup("moyu",mode,named);
   String expected=String.format(Locale.US,"WCU_MY32_%02X%02X",id[4]&255,id[5]&255);
   chk(v.suggestedName("moyu",mode).equals(expected),"profile suffix matches ID");
   chk(radio.data.company==0 && radio.data.payload.length==9,"fixed length");
   chk(radio.data.payload[2]==0x30,"MY32 marker");
   chk(radio.data.name==named,"privacy with non-matching system name");
   long seed=context.getSharedPreferences("peripheral",Context.MODE_PRIVATE).getLong("local",0);
   chk(id[4]==(byte)(seed>>>56) && id[5]==(byte)((seed>>>48)^("A".equals(mode)?3:11)),
          "3x3 identifier and name suffix remain stable");
   link();subscribe();
   Wire.Codec client=Wire.moyu(id);
   write(op(client,0xa1));write(op(client,0xa3));write(op(client,0xa4));flush();
   chk(s.packets.size()==3,"three replies");
   byte[] hw=client.decrypt(s.packets.get(0));
   chk(new String(hw,1,8,java.nio.charset.StandardCharsets.US_ASCII).equals(expected.substring(0,8)),"A1 model");
   chk(hw[9]==2&&hw[10]==1&&hw[11]==2&&hw[12]==12,"A1 firmware/hardware");
   chk(num("MY32_REQUEST")==3 && num("MY32_STATE_QUERY")==1 && num("MY32_POWER_QUERY")==1,
          "separate request counters");
   InputCodec app=wcuClient();
   Cube state=app.feed(s.packets.get(1)).state;
   chk(state.order==3 && state.facelets().length()==54,"A3 face count");
   for(int i=0;i<12;i++){
      v.move(i%3,i%2*2,20L*i);flush();
      InputCodec.Batch step=app.feed(s.packets.get(3+i));
      chk(!step.mismatch&&step.moves.size()==1&&step.moves.get(0).face==i%3&&
          step.moves.get(0).turn==i%2*2,"A5 turn stays in selected order");
   }
   stop();
 }
 static void profiles(){
   for(String mode:new String[]{"A","B"})for(boolean named:new boolean[]{false,true}){
     new GattSimulation().profile(mode,named);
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
 byte[] live=wire.decrypt(s.packets.get(8));
 chk(live[0]==(byte)0xa3 && live[19]==1 && Wire.moyuUnpack(live).solved(),"post-reset A3 keeps the live serial");
 write(op(wire,0xa0));chk(s.cancel,"MY idle close");drop();link();subscribe();Handler.run(751);flush();
 chk(s.packets.size()==12,"MY default timeout initial");
 stop();
 }
 boolean qyLegacy;
 public boolean qiyiHistory(){return qyLegacy;}
 void qiyiBattery(boolean history){
   qyLegacy=history;
   InputCodec app=trafficStart("qiyi",true);
   int n=s.packets.size();
   v.battery(33);elapse(800);
   chk(s.packets.size()==n+(history?1:0),"idle battery must not interrupt timing");
   n=s.packets.size();
   v.move(1,0,40);run();v.battery(32);v.move(1,2,90);run();elapse(950);
   chk(s.packets.size()==n+(history?3:2),"no synthetic position after live turns");
   byte[] a=Wire.qyOpen(s.packets.get(n)),b=Wire.qyOpen(s.packets.get(n+1));
   chk(a[35]==33&&b[35]==32&&a[91]==0&&b[91]==1,"real battery and final action");
   chk(b[40]==(history?4:-1),"route history");
   write(app.stateRequest());elapse(150);
   byte[] state=Wire.qyOpen(s.packets.get(s.packets.size()-1));
   chk(state[2]==5 && state[35]==32 && Wire.qyUnpack(state,7).solved(),"explicit query still replies");
   stop();
 }
 void qiyi(boolean small){
 setup("qiyi","B",false);link();subscribe();
 byte[] hello=Wire.qySeal(new byte[17]);
 cb.onCharacteristicWriteRequest(tablet,2,input,true,true,3,new byte[16]);run();chk(s.response==7,"bad offset");
 for(int i=0;i<2;i++){byte[] part=Arrays.copyOfRange(hello,i*16,i*16+16);
 cb.onCharacteristicWriteRequest(tablet,3,input,true,true,i*16,part);run();chk(s.response==0&&Arrays.equals(s.data,part),"prepared chunk");}
 cb.onExecuteWrite(tablet,3,true);run();chk(s.response==0&&!s.pending,"small MTU held");
 chk(num("QY_HELLO")==1 && num("QY_STATE_QUERY")==0,"hello is not a later state request");
 Handler.run(2350);chk(!s.cancel && !s.pending && s.packets.isEmpty(),"let delayed MTU finish");
 if(small){Handler.run(1651);chk(s.cancel&&s.packets.isEmpty(),"no truncation");stop();return;}
 cb.onMtuChanged(tablet,99);run();chk(s.pending&&s.packets.get(0).length==48,"MTU ready");
 v.move(1,0,30);ack();chk(s.packets.get(1).length==96,"full turn");ack();
 Handler.run(2000);chk(!s.cancel&&!s.pending && num("MTU_99")==1,"old MTU timeout cleared");
 cb.onCharacteristicWriteRequest(tablet,4,input,true,true,0,hello);run();cb.onExecuteWrite(tablet,4,false);run();chk(!s.pending,"execute cancel");
 drop();link();cb.onMtuChanged(tablet,247);run();subscribe();Handler.run(800);flush();
 chk(s.packets.size()==3&&s.packets.get(2).length==48,"reconnected fallback");
 stop();
 }
 void qiyiFirst(boolean delayedMtu,boolean lateHello,boolean fast){
   speed=fast;
   setup("qiyi","B",false);link();
   if(!delayedMtu){cb.onMtuChanged(tablet,185);run();}
   Cube initial=new Cube();initial.move(1,0);
   v.move(1,0,0); // before subscription, part of the baseline only
   subscribe();
   v.move(0,1,40); // immediate half turn before a hello
   if(lateHello)write(Wire.qySeal(new byte[17]));
   if(delayedMtu){
       Handler.run(900);
       chk(!s.pending && s.packets.isEmpty(),"wait for full MTU");
       cb.onMtuChanged(tablet,99);run();
   }
   elapse(1300);
   chk(!s.cancel && num("QY_EARLY_TURN")==1 && num("MOVE_TX")==2,"first action not swallowed");
   chk(s.packets.size()==(lateHello?4:3),"no repeated fallback or extra moves");
   for(int i=0;i<s.packets.size();i++){
       byte[] msg=Wire.qyOpen(s.packets.get(i));
       if(i==1 || i==2){
           initial.move(0,0);
           chk(msg[2]==3 && msg[34]==8,"quarter turn");
       }else chk(msg[2]==2 && msg[34]==0,"initial state");
       chk(Wire.qyUnpack(msg,7).facelets().equals(initial.facelets()),"startup order");
   }
   stop();
 }
 void qiyiCorrection(){
   InputCodec app=trafficStart("qiyi",true);elapse(900);
   int start=s.packets.size();
   v.move(2,0,1);
   for(int i=0;i<80;i++)write(app.stateRequest());
   v.move(2,2,40);elapse(1800);
   chk(!s.cancel && num("QUEUE_FULL")==0 && num("QY_QUERY_COALESCED")==79,"repeated current queries coalesced");
   chk(s.packets.size()==start+4,"first query, two turns and one fresh correction");
   int[] ops={3,5,3,5};
   for(int i=0;i<4;i++){
       byte[] raw=Wire.qyOpen(s.packets.get(start+i));
       chk(raw[2]==ops[i] && Wire.qyUnpack(raw,7).solved()==(i>=2),"state ordering during correction "+i);
   }
   stop();
 }
 void qiyiPressure(boolean control){
   trafficStart("qiyi",true);
   byte[] hello=Wire.qySeal(new byte[17]); // handshake responses cannot be coalesced
   v.move(2,0,1);
   int limit=control?48:256;
   for(int i=0;i<limit;i++){
      if(control)write(hello);else v.move(i%6,0,i+2);
   }
   chk(!s.cancel && s.pending,"bounded queue accessible");
   if(control)write(hello);else v.move(0,0,500);
   chk(s.cancel && num("QUEUE_FULL")==1,"overflow is explicit");
   drop();stop();
 }
 void timeout(int mode){
 setup("gan","B",false);link();subscribe();Handler.run(150);
 if(mode==0){Handler.run(2501);chk(num("TX_ERROR")==1&&s.cancel,"in flight timeout");}
 if(mode==1){for(int i=0;i<=RelayOutbox.MAX_TURNS;i++)v.move(1,0,i);chk(num("QUEUE_FULL")==1&&s.cancel,"overflow");}
 if(mode==2){s.ack(tablet,257);run();chk(num("TX_ERROR")==1&&s.cancel,"failure ack");}
 drop();stop();
 }
 void race(){
 radio.delay=true;setup("gan","B",true);v.stop();radio.success();run();chk(!radio.active,"late ADV success");
 }
 void fallback(){radio.failSize=true;setup("moyu","B",true);chk(num("ADV_NO_NAME")==1,"oversize retry without name");stop();}

 // Both WCU profiles share transport tests. A successful submit only becomes
 // a confirmed notification when the fake Bluetooth stack calls ack().
 InputCodec wcuClient(){return new InputCodec("moyu",0,id,false);}
 InputCodec wcu(String mode){
   setup("moyu",mode,true);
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
   LegacyOutput source=new LegacyOutput("gan",sourceId,new Cube(),79);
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
 void wcuSlow(String mode){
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
 void wcuQueue(String mode){
   InputCodec app=wcu(mode);
   int next=s.packets.size();
   // One accepted, 128 waiting. Passing the old cap must preserve every turn.
   for(int i=0;i<=128;i++)v.move(i%6,i%2*2,10*i);
   chk(num("QUEUE_HIGH")==1&&num("QUEUE_FULL")==0&&!s.cancel&&s.packets.size()==next+1,"WCU high water");
   for(int i=0;i<=128;i++){
     chk(s.pending,"WCU queue draining");
     oneMove(app,s.packets.get(next+i),i%6,i%2*2);ack();
   }
   chk(!s.pending&&num("MOVE_TX")==129&&!s.cancel,"complete WCU backlog");
   for(int i=0;i<130;i++)v.move(2,0,1500+i);
   chk(num("QUEUE_FULL")==1&&s.cancel&&s.packets.size()==next+130,"hard cap closes instead of silently dropping");
   drop();stop();
 }
 void wcuCallbacks(String mode){
   wcu(mode);
   int next=s.packets.size();
   Cube actual=new Cube();
   int second=4,third=3;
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
 static void wcuTransport(String mode){
   new GattSimulation().wcuBusy(mode);
   new GattSimulation().wcuSlow(mode);
   new GattSimulation().wcuQueue(mode);
   new GattSimulation().wcuCallbacks(mode);
 }
 static void my32(){
   for(String mode:new String[]{"A","B"}){
     new GattSimulation().my32Hour(mode);
     wcuTransport(mode);
     new GattSimulation().my32Pause(mode);
     new GattSimulation().my32Reconnect(mode);
     System.out.println("GAN -> MY32 "+mode+" API "+Build.VERSION.SDK_INT+
       " passed: simulated 60 min, 3600 turns, busy, slow, congestion, correction, resync, reconnect");
   }
 }

 void poseFault(String dest,boolean throwsError){
   setup(dest,MotionRoute.choose(dest,"B","auto",true),true);
   link();cb.onMtuChanged(tablet,128);run();subscribe();elapse(1500);
   byte[] d=new byte[20];d[0]=(byte)0xab;d[4]=0x40;
   s.throwOnNotify=throwsError;
   v.pose(Attitude.moyu(d));run();
   chk(!s.pending && !s.closed,"sensor cannot enter notify");
   v.move(1,0,40);run();
   if(throwsError)chk(s.closed && phase.equals("ERROR") && num("SERVER_ERROR")==1,"notify exception confined to output");
   else{
     chk(s.pending,"turn in flight");v.move(1,2,80);run();
      Handler.run("moyu".equals(dest)?6001:2501);
     chk(s.cancel && num("TX_TIMEOUT")==1 && num("MOVE_TX")==0,"timeout never acknowledges a queued turn");
   }
   stop();
 }
 void poseTransfer(String dest,boolean busy){
   if("qiyi".equals(dest))radio.failSize=true;
   setup(dest,MotionRoute.choose(dest,"B","auto",true),true);
   if("qiyi".equals(dest))chk(radio.rsp.name && num("ADV_NAME_RESPONSE")==1,"QY split name");
   link();cb.onMtuChanged(tablet,128);run();subscribe();elapse(1500);
   byte[] d=new byte[20];d[0]=(byte)0xab;d[4]=0x40;
   Attitude pose=Attitude.moyu(d);
   chk(pose!=null && !s.pending,"ready");
   int initial=s.packets.size();
   if(busy)s.throwOnNotify=true;
   v.sourceMotion(true);
   for(int i=0;i<50;i++)v.pose(pose);
   elapse(200);
   chk(!s.pending && !s.closed && s.packets.size()==initial && num("POSE_TX")==0 && num("POSE_BACKOFF")==0,"no orientation");
   s.throwOnNotify=false;
   if(busy)s.retries=1;
   v.move(1,0,40);v.pose(pose);v.move(1,2,90);elapse(800);
   chk(num("MOVE_TX")==2 && !s.cancel && num("POSE_TX")==0,"turns unaffected by pose input");
   stop();
 }
 // Observe only test sessions which opt into the transport trace.
 boolean speed,measure;
 int waiting,peak,submitted,completions,maxBatch;
 long maxDelay,lastCallback=-1;
 final List<Integer> sizes=new ArrayList<>();
 final List<Long> waits=new ArrayList<>(), callbacks=new ArrayList<>();
 public boolean fastMode(){return speed;}
 public void onTraffic(int pending,int batch,long waitMs,long callbackMs){
   if(!measure)return;
   chk(pending>=0 && batch>=0,"nonnegative accounting");
   chk((batch>0)==(waitMs>=0) && (batch==0 || callbackMs==-1),"separate submission and completion");
   if(batch>0){
      chk(waiting==pending+batch && s.pending,"accepted batch removes only its steps");
      submitted+=batch;sizes.add(batch);waits.add(waitMs);
      maxDelay=Math.max(waitMs,maxDelay);
      maxBatch=Math.max(batch,maxBatch);
   }else if(callbackMs>=0){
      chk(pending==waiting && sizes.size()>completions,"callback depth and corresponding submission");
      callbacks.add(callbackMs);completions++;lastCallback=callbackMs;
   }else chk(pending==waiting+1 || pending==0,"enqueue or clear");
   waiting=pending;peak=Math.max(peak,pending);
 }
 int capacity(String dest){return speed&&"moyu".equals(dest)?3:1;}
 InputCodec trafficStart(String dest,boolean fast){
   speed=fast;
   setup(dest,"B",true);link();cb.onMtuChanged(tablet,185);run();subscribe();elapse(1500);
   InputCodec app=new InputCodec(dest,"gan".equals(dest)?2:0,id,false);
   for(byte[] packet:s.packets)app.feed(packet);
   chk(app.ready() && !s.pending && !s.cancel,"traffic baseline "+dest);
   measure=true;
   return app;
 }
 // Compare emitted frames with the individual physical operations, including
 // time deltas and the serial wrap. The decoder must never need a state repair.
 void timeline(String dest,boolean fast,int tps,int latency,int length){
   InputCodec app=trafficStart(dest,fast);
   int first=s.packets.size(),issued=0,read=0;
   long start=SystemClock.elapsedRealtime();
   int[] faces=new int[length],turns=new int[length];
   Random random=new Random(917);
   while(issued<length || s.pending || waiting>0){
      long now=SystemClock.elapsedRealtime(),elapsed=now-start;
      if(elapsed>=Math.max(30000,length*latency+1000) || s.cancel)throw new AssertionError("slow link stalled "+dest);
      if(s.pending && now-s.times.get(s.times.size()-1)>=latency)ack();
      if(issued<length && elapsed>=issued*1000/tps){
         faces[issued]=random.nextInt(6);turns[issued]=random.nextBoolean()?0:2;
         v.move(faces[issued],turns[issued],elapsed);
         ++issued;
      }
      Handler.run(1);
   }
   int extra=s.packets.size()-first-sizes.size();
   chk((extra==0 || (extra==1 && "gan".equals(dest) && num("GAN_SETTLE")==1))
       && submitted==length && waiting==0,
        "every physical turn was accepted "+dest);
   chk(completions==sizes.size() && num("MOVE_TX")==completions,"MOVE_TX counts successful notifications");
   Cube source=new Cube(),display=new Cube();
   for(int i=0;i<sizes.size();i++){
      InputCodec.Batch b=app.feed(s.packets.get(first+i));
      chk(b.moves.size()==sizes.get(i) && !b.mismatch && b.state==null,"history window "+dest);
      chk(callbacks.get(i)==latency && waits.get(i)==s.times.get(first+i)-start-read*1000/tps,
          "oldest enqueue and callback timing");
      for(InputCodec.Move move:b.moves){
         chk(move.face==faces[read] && move.turn==turns[read],"decoded ordered step "+read);
         source.move(faces[read],turns[read]);display.move(move.face,move.turn);
         chk(source.facelets().equals(display.facelets()),"54 stickers after turn "+read);
         chk(Math.abs(move.timeMs-read*1000/tps)<=1,"time decoded for step "+read);
         ++read;
      }
   }
   if(extra==1){
      app.stateRequest();
      InputCodec.Batch end=app.feed(s.packets.get(s.packets.size()-1));
      chk(end.moves.isEmpty() && !end.mismatch && end.state!=null &&
          source.facelets().equals(end.state.facelets()),"delayed settle follows last acknowledged turn");
   }
   chk(read==length && sizes.get(0)==1 && waits.get(0)==0,"no lost turns or added coalescing delay");
   if(latency<1000/tps)chk(maxBatch==1 && maxDelay==0 && completions==length,
           "never wait intentionally to pack turns");
   else chk(maxBatch<=capacity(dest) && (capacity(dest)>1 ? maxBatch>1 : maxBatch==1),"batch bound");
   if(!"moyu".equals(dest)){
       chk(completions==length && maxBatch==1,"each action stays current for "+dest);
       int expected=Math.max(0,(length-1)*latency-(length-1)*1000/tps);
       chk(maxDelay==expected && (expected<5*latency || num("gan".equals(dest)?"GAN_BACKLOG":"QY_BACKLOG")>0),"FIFO delay visible");
   }else if(fast){
       for(int j=1;j<sizes.size();j++)chk(sizes.get(j-1)+sizes.get(j)<=5,"MY32 adjacent recovery");
       chk(maxDelay<=latency+10 && peak<=3,"no growing backlog in speed mode "+maxDelay+" "+peak);
   }
   if(Build.VERSION.SDK_INT==35)
      System.out.println("3x3 "+dest+" "+(fast?"fast":"standard")+" "+tps+" TPS, "+latency+
           " ms callback: "+read+" steps / "+completions+" moves notified, max queued "+peak+
           ", peak wait "+maxDelay+" ms, mean wait "+
           Math.round(waits.stream().mapToLong(Long::longValue).average().getAsDouble())+" ms");
   stop();
 }
 void burst(String dest){
   InputCodec app=trafficStart(dest,true);
   byte[] pose=new byte[20];pose[0]=(byte)0xab;pose[4]=0x40;
   int start=s.packets.size();
   s.retries=1;
   for(int i=0;i<17;i++)v.move(i%6,(i%2)*2,10*i);
   v.pose(Attitude.moyu(pose));
   chk(!s.pending && waiting==17 && sizes.isEmpty(),"no pose can overtake a rejected turn");
   v.pose(null);
   Handler.run(40);chk(s.pending && sizes.get(0)==1 && waits.get(0)==40,
        "retry preserves exact rejected notification despite backlog");
   elapse(200);
   int count=0;
   for(int i=start;i<s.packets.size();i++){
      InputCodec.Batch b=app.feed(s.packets.get(i));
      int limit=i==start?1:Math.min(capacity(dest),5-sizes.get(i-start-1));
      chk(b.moves.size()==Math.min(limit,17-count),"adjacent recovery bound at backlog");
      for(InputCodec.Move move:b.moves){
         chk(move.face==count%6 && move.turn==(count%2)*2,"burst order");
         count++;
      }
   }
   chk(count==17 && submitted==17 && waiting==0 && maxBatch==capacity(dest),"bounded complete burst");
   elapse(1200);v.move(0,0,200);v.move(1,2,210);v.move(2,2,220);
   chk(waiting==2,"only two not yet submitted");
   unsubscribe();chk(waiting==0,"unsubscribe clears queued counters");
   ack();chk(completions==sizes.size()-1,"old subscription completion excluded");
   stop();
 }
 void barriers(String dest){
   InputCodec app=trafficStart(dest,true);
   int start=s.packets.size(); Cube cube=new Cube();
   for(int i=0;i<9;i++){
      if(i==3)write(app.stateRequest());
      if(i==5)v.state(cube,79);  // unchanged unsolicited state can wait
      if(i==7){v.battery(73);v.battery(68);}
      cube.move(i%6,0);v.move(i%6,0,i*10);
   }
   elapse(280);
   boolean individual=capacity(dest)==1;
   List<Integer> expected=individual?Collections.nCopies(9,1):Arrays.asList(1,2,2,2,2);
   chk(sizes.equals(expected) && waiting==0,"never merge across query, state or power "+sizes);
   int afterTurns=start+expected.size()+1;
   chk(s.packets.size()==afterTurns,"only the immediate command response interrupts turns");
   int read=0;
   for(int i=start;i<s.packets.size();i++){
      InputCodec.Batch b=app.feed(s.packets.get(i));
      chk(!b.mismatch,"command ordering");
      if(i==start+(individual?3:2))chk(b.moves.isEmpty() && read==3,"query remains FIFO");
      for(InputCodec.Move m:b.moves){chk(m.face==read%6 && m.turn==0,"FIFO faces");read++;}
   }
   chk(read==9,"no hidden moves");
   elapse(700);
   chk(s.packets.size()==afterTurns+("qiyi".equals(dest)?1:2),"one final snapshot and latest power");
   for(int i=afterTurns;i<s.packets.size();i++){
      InputCodec.Batch b=app.feed(s.packets.get(i));
      chk(b.moves.isEmpty() && !b.mismatch,"no stale moves from idle update");
   }
   chk(app.battery()==68 && num("MOVE_TX")==expected.size(),"latest power and successful count");
   stop();
 }
 void solvedBarrier(String dest){
   InputCodec app=trafficStart(dest,true);
   int first=s.packets.size();
   v.move(1,0,100);v.move(1,2,150);v.move(2,1,200);
   elapse(250);
   chk(sizes.size()>=3 && sizes.get(1)==1,"solved move stays visible");
   int count=0;
   for(int i=first;i<s.packets.size();i++){
     InputCodec.Batch b=app.feed(s.packets.get(i));
     for(InputCodec.Move m:b.moves){
       chk(m.face==(count<2?1:2) && m.turn==(count==1?2:0),"half turn preserved");
       count++;
     }
   }
   chk(count==4,"four ordered quarter turns");stop();
 }
 // Already queued turns must keep draining while the WebView cannot process
 // its callbacks. This does not model new inputs arriving on a blocked UI.
 void delayedUi(String dest){
   InputCodec app=trafficStart(dest,speed);
   measure=false; // onTraffic in this case runs after the actual GATT operation.
   blockUi=true;
   int first=s.packets.size(),packets=capacity(dest)>1?3:5,read=0;
   long start=SystemClock.elapsedRealtime();
   for(int i=0;i<5;i++)v.move(i,0,i*50);
   run();
   for(int i=0;i<packets;i++){
      chk(s.pending && s.packets.size()==first+i+1 && s.times.get(first+i)==start+i*120,
          "queued turn sent on radio callback while UI is blocked");
      InputCodec.Batch b=app.feed(s.packets.get(first+i));
      chk(!b.mismatch && b.state==null && b.moves.size()==(packets==3 && i==1?3:1),"radio packet size");
      for(InputCodec.Move m:b.moves){
         chk(m.face==read && m.turn==0 && Math.abs(m.timeMs-read*50)<=1,"radio FIFO");read++;
      }
      Handler.run(120);ack();
   }
   chk(read==5 && !s.cancel && !uiBacklog.isEmpty() && num("MOVE_TX")==0,"UI events still held");
   blockUi=false;
   while(!uiBacklog.isEmpty())uiBacklog.removeFirst().run();
   chk(num("MOVE_TX")==packets,"UI caught up without replaying turns");
   stop();
 }
 static void throughput(){
   for(String target:new String[]{"gan","moyu","qiyi"}){
      for(boolean fast:new boolean[]{false,true})new GattSimulation().timeline(target,fast,20,25,120);
      for(int tps:new int[]{15,20})for(int lag:new int[]{90,120}){
         // Identical 48-step sequences for the comparison, plus the long serial-wrap run.
         for(boolean fast:new boolean[]{false,true})new GattSimulation().timeline(target,fast,tps,lag,48);
         new GattSimulation().timeline(target,true,tps,lag,320);
      }
      for(boolean fast:new boolean[]{false,true})new GattSimulation(fast).delayedUi(target);
      new GattSimulation().burst(target);
      new GattSimulation().barriers(target);
      new GattSimulation().solvedBarrier(target);
   }
 }
 public static void main(String[] args){
 for(int api:new int[]{26,33,35}){
 Build.VERSION.SDK_INT=api;
 GattSimulation guard=new GattSimulation();
 try {
   new Virtual(guard.context,guard,2);
   throw new AssertionError("three-layer peripheral accepted an unsupported order");
 } catch (IllegalArgumentException expected) { chk(guard.context.m.server==null,"constructor rejects unsupported orders"); }
 guard.v.start("moyu","B",new Cube(2),79);
 chk(guard.phase.equals("ERROR") && !guard.radio.active && guard.context.m.server==null,
          "wrong initial cube rejected before BLE setup");
 for(String dest:new String[]{"qiyi","gan","moyu"})for(boolean busy:new boolean[]{true,false}){
    new GattSimulation().poseTransfer(dest,busy);
    if(!"qiyi".equals(dest))new GattSimulation().poseFault(dest,busy);
 }
 throughput();
 my32();
 if(args.length==1&&"my32".equals(args[0]))continue;
 profiles();
 if(args.length==0){
    new GattSimulation(false).beforeAtt();
    for(int mode=0;mode<4;mode++)new GattSimulation(false).windowRace(mode);
    for(String model:new String[]{"B","I3","G4"}){
       for(boolean supported:new boolean[]{true,false})new GattSimulation(false).checkWindow(model,supported);
       for(int kind=0;kind<8;kind++)new GattSimulation(false).rememberedRace(model,kind);
       for(String brand:new String[]{"qiyi","moyu"})for(boolean ask:new boolean[]{false,true})
          new GattSimulation(false).scGan(model,ask,brand);
    }
    new GattSimulation().gan();
    new GattSimulation(false).carryIdle();
    new GattSimulation(true).carryIdle();
    new GattSimulation(false).initialReplies();
    new GattSimulation().cancelInitial();
    new GattSimulation().earlyQuery();
 }
 new GattSimulation().moyu("A");new GattSimulation().moyu("B");
 new GattSimulation().qiyiBattery(false);new GattSimulation().qiyiBattery(true);
  new GattSimulation().qiyi(false);new GattSimulation().qiyi(true);
 for(boolean mtu:new boolean[]{true,false})for(boolean hello:new boolean[]{true,false})
    for(boolean fast:new boolean[]{true,false})new GattSimulation().qiyiFirst(mtu,hello,fast);
 new GattSimulation().qiyiCorrection();
 for(boolean control:new boolean[]{true,false})new GattSimulation().qiyiPressure(control);
 for(int i=0;i<3;i++)new GattSimulation().timeout(i);
 new GattSimulation().race();new GattSimulation().fallback();
 System.out.println("Simulated GATT "+api+" passed");}
 System.out.println(n+" checks");
 }
}

