package cn.cubebridge.mobile;
import android.content.Context;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import java.util.*;

public class FakeGatt implements Physical.Listener {
    void marker(int mode){
       input.scan();
       ScanResult ad=new ScanResult();
       ad.r.fields.val=new byte[]{0,0,0x20,0x34,0x12,1,0x16,0x30,(byte)0xcf};
       if(mode==1){BluetoothLeScanner.active.onScanResult(0,ad);ad.r.fields.val=null;}
       if(mode==2)ad.r.fields.val=new byte[8];
       ad.r.name="WCU_MY22_1234";
       BluetoothLeScanner.active.onScanResult(0,ad);
       input.connect(address,"moyu",2);
       ck(events.equals(Arrays.asList(mode==2?"MY22_FIELD_UNKNOWN":"MY22_FIELD_20")),"marker only");
       input.stop();
    }
    String phase,address;
    int moves,states,reconnects,found,battery;
    final ArrayList<String> events=new ArrayList<>();
    final Physical input=new Physical(new Context(),this);
    byte[] id;
    Cube displayed;
    BluetoothGatt g;
    Frames peripheral;
    InputCodec reader;
    static int checks=0;
    void ck(boolean v,String note){checks++;if(!v)throw new AssertionError(note+" phases="+phase+" events="+events);}
    public void onPhase(String p,String i){phase=p;if("RECONNECT".equals(p))reconnects++;}
    public void onState(Cube c,int n){states++;displayed=c.copy();battery=n;}
    public void onMove(int f,int t,long ms){displayed.move(f,t);moves++;}
    public void onBattery(int n){battery=n;}
    public void onFound(String a,Nearby model,int r,boolean ok){ck(ok,"connectable");found++;address=a;}
    public void onEvent(String s){events.add(s);}
    void answer(){
       byte[] op = g.active;ck(op!=null,"expected request");
       if(peripheral instanceof TwoWire){
          TwoWire cube=(TwoWire)peripheral;
          byte[] request=cube.request(op);
          int cmd=request[0]&255;
          if(cube.gan && cmd==0xd1){g.done();return;} // optional read with no history
          if(cube.gan && cmd==0xdd)cmd=request[3]&255;
          ck(cube.gan?(cmd==0xdf || cmd==0xed || cmd==0xef):(cmd==0xa1 || cmd==0xa3 || cmd==0xa4),"2x2 read-only request");
          byte[] data=cmd==0xdf||cmd==0xa1?cube.info():cmd==0xef||cmd==0xa4?cube.power():cube.snapshot();
          g.done();g.notify(data);return;
       }
       OutputCodec.Reply result=((OutputCodec)peripheral).command(op,SystemClock.elapsedRealtime());
       ck(!result.reset&&!result.close&&!result.ignored,"no mutating commands");
       g.done();
       for(byte[] data:result.data)g.notify(data);
    }
    void start(int sdk) { start(sdk,false); }
    void start(int sdk,boolean wcu) {
       Build.VERSION.SDK_INT=sdk;
       input.scan();
       ScanResult ad=new ScanResult();ad.r.name="GAN251Ui_TEST";ad.d.address="C0:00:00:01:02:03";
       BluetoothLeScanner.active.onScanResult(0,ad);
       ck(found==1,"GAN 251 identified");input.connect(address,"gan",2,wcu);
       g=BluetoothGatt.latest;
       id=Wire.mac(address);
       peripheral=new TwoWire("gan",id,new Cube(2),79);
       reader=new InputCodec("gan",4,id,false,2);
       g.cb.onConnectionStateChange(g,0,2);
       if(!g.discovered)g.cb.onMtuChanged(g,247,0);
       ck(g.discovered,"service discovery");g.cb.onServicesDiscovered(g,0);
       ck(g.subscribed && g.active==null,"subscription");g.cb.onDescriptorWrite(g,g.service.nt.d,0);
       ck("SYNC".equals(phase),"sync begins");
       int n=0;
       while(g.active!=null && ++n<9)answer();
       ck("RUN".equals(phase)&&states==1&&battery==79,"ready");
       for(int i=0;i<22;i++) {
          g.notify(peripheral.move(i%3,i%2*2,i*162L).get(0));
          Handler.tick(162);
       }
       ck(moves==22 && reconnects==0,"first 22 moves");
    }
    void gap(int sdk) {
       start(sdk);
       int opens=BluetoothGatt.opens;
       byte[] stale=peripheral.snapshot();
       peripheral.move(1,2,4000);
       g.notify(peripheral.move(2,0,4100).get(0));
       for(int i=0;i<32 && g.active==null&&!g.closed;i++)Handler.tick(100);
       ck(!g.closed&&!g.disconnected&&reconnects==0,"gap must not tear down GATT");
       for(int i=0;i<2;i++){
          ck(g.active!=null && (Wire.gan251(id).decrypt(g.active)[0]&255)==0xd1,"history request first");
          g.done();Handler.tick(350);
       }
       ck(Arrays.equals(g.active,reader.stateRequest()),"read only state requested after history");
       g.notify(stale);
       ck(states==1&&!g.closed,"reject stale snapshot on gap");
       answer();
       ck("RUN".equals(phase)&&moves==22&&states==2,"fresh baseline, no phantom move");
       g.notify(peripheral.move(0,2,4200).get(0));
       ck(moves==23 && opens==BluetoothGatt.opens && !g.closed,"next move resumes");
       ck(reader.feed(peripheral.snapshot()).state.facelets().equals(displayed.facelets()),"matches actual cube after recovery");
       input.stop();Handler.tick(30000);
       ck(g.closed&&g.disconnected&&opens==BluetoothGatt.opens,"stop cancels stale operations");
       System.out.println("GAN251 GAP API "+sdk+" OK "+events);
    }
    void quietWcu(int sdk){
       start(sdk,true);
       int reads=0;
       for(int i=0;i<720;i++){
           Handler.tick(200);
           if(g.active!=null){
               if(Arrays.equals(g.active,reader.stateRequest()))reads++;
               answer();
           }
       }
       ck(reads>=8 && states==1 && moves==22 && !g.closed,"background checks must not echo A3 to iPad");
       ck(Collections.frequency(events,"QUIET_MATCH")==reads,"quiet checks recorded");
       Handler.tick(700);input.query(true);answer();
       ck(states==1,"peer A3 already answered from cache");
       Handler.tick(700);input.query();answer();
       ck(states==2,"manual state refresh reaches iPad");
       peripheral.move(0,0,160000);
       for(int i=0;i<150&&states==2&&!g.closed;i++){
           Handler.tick(200);if(g.active!=null)answer();
       }
       ck(states==3 && events.contains("RESYNC_OK") && moves==22 && !g.closed,
            "missing turn on idle read still restores absolute state");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"current after idle recovery");
       input.stop();
       System.out.println("GAN251 -> MY22 API "+sdk+" idle checks="+reads+" no echoes; manual and recovery snapshots delivered");
    }
    void idle(int sdk){
       start(sdk);int opens=BluetoothGatt.opens,reads=0;
       for(int i=0;i<100;i++){
           Handler.tick(200);
           if(g.active!=null){
               ck(Arrays.equals(g.active,reader.stateRequest())||Arrays.equals(g.active,reader.batteryRequest()),"only state or battery");reads++;
               answer();
           }
       }
       ck(moves==22&&reconnects==0&&!g.closed,"uninterrupted idle");
       g.cb.onConnectionStateChange(g,133,0);
       ck(g.closed&&g.disconnected&&"RECONNECT".equals(phase),"real loss retries");
       input.stop();Handler.tick(30000);
       ck(BluetoothGatt.opens==opens,"stop cancel retry");
       System.out.println("GAN251 IDLE API "+sdk+" OK polls="+reads+" events="+events);
    }
    void racingRead(int sdk){
       start(sdk); Handler.tick(700);
       int opens=BluetoothGatt.opens;
       input.query(); ck(Arrays.equals(g.active,reader.stateRequest()), "manual read accepted");
       byte[] step=peripheral.move(2,2,5000).get(0);
       answer();
       ck(!g.closed && moves==22 && states==1, "leading snapshot held");
       Handler.tick(120); g.notify(step); Handler.tick(1050);
       ck(!g.closed && moves==23 && reconnects==0 && g.active==null, "overtaken turn applied once");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"leading snapshot agrees");
       input.stop();g.notify(step);g.cb.onConnectionStateChange(g,133,0);Handler.tick(30000);
       ck(BluetoothGatt.opens==opens&&moves==23&&reconnects==0,"callbacks after explicit stop rejected");
       System.out.println("GAN251 LEADING SNAPSHOT API "+sdk+" OK "+events);
    }
    void timeout(int sdk){
       start(sdk);
       int initial=BluetoothGatt.opens;
       byte[] damaged=Pocket.ganMove(1,0,23,4100);
       damaged[18]^=1;
       g.notify(new byte[3]);g.notify(Wire.gan251(id).encrypt(damaged));
       ck(events.contains("GAN251_SIZE")&&events.contains("GAN251_CRC") &&
          !events.contains("RESYNC_START")&&!g.closed, "noise must not cancel a connection");
       for(int i=0;i<25;i++){
          Handler.tick(200);
          if(g.active!=null)answer();
       }
       g.notify(peripheral.move(1,0,6000).get(0));
       ck(moves==23 && !g.closed && !events.contains("RESYNC_START"),"valid turn after invalid frame");
       for(int i=0;i<20;i++)peripheral.move(i%3,i%2*2,7000+i*50);
       g.notify(peripheral.move(0,0,8300).get(0));
       int reads=0;
       for(int i=0;i<55;i++){
          if(g.active!=null){
             ck(Arrays.equals(g.active,reader.stateRequest()),"recovery sends only read");
             g.done();reads++;
          }
          ck(!input.reset(),"reset prohibited while resync");
          Handler.tick(100);
       }
       ck(reads==4&&!g.closed&&events.contains("RESYNC_WAIT"),"missing snapshots keep subscription, got "+reads);
       g.notify(peripheral.snapshot());
       ck(states==2&&moves==23&&!g.closed&&events.contains("RESYNC_OK"),"late baseline resumes");
       g.cb.onConnectionStateChange(g,133,0);
       for(int delay:new int[]{1000,2000,4000,8000}){
          BluetoothGatt previous=g;
          Handler.tick(delay-101);ck(g==BluetoothGatt.latest,"backoff "+delay);
          Handler.tick(101);g=BluetoothGatt.latest;
          ck(g!=previous,"fresh link requested after "+delay);
          g.cb.onConnectionStateChange(g,0,2);ck(g.discovered,"direct discovery");
          g.cb.onServicesDiscovered(g,0);g.cb.onDescriptorWrite(g,g.service.nt.d,0);
          while(g.active!=null)answer();
          ck("RUN".equals(phase),"recovered link");
          g.cb.onConnectionStateChange(g,8,0);
       }
       Handler.tick(60000);
       ck(BluetoothGatt.opens-initial==4&&reconnects==4&&"ERROR".equals(phase)&&events.contains("RETRY_LIMIT"),"no infinite retry");
       input.stop();
       System.out.println("GAN251 RESUME API "+sdk+" OK silent reads and four bounded retries on real disconnect");
    }
    int poses;
    public void onPose(Attitude a){poses++;}
    void periodic(int sdk){
       start(sdk,true);
       Wire.Codec wire=Wire.gan251(id);
       byte[] pose=wire.encrypt(Pocket.ganRecord(0xec,127,255,0,0,0,0,0,0));
       byte[] noise=Pocket.ganRecord(0xec,127,255,0,0,0,0,0,0);
       noise[19]^=1;
       byte[] bad=wire.encrypt(noise);
       int initial=BluetoothGatt.opens;
       for(int i=1;i<=2970;i++){
          Handler.tick(200);
          if(g.active!=null)answer();
          if(i%25==0)g.notify(bad);
          if(i<=1795)g.notify(pose);
          if(i<=457)g.notify(peripheral.move(i%3,0,i*200+4000).get(0));
       }
       ck(initial==BluetoothGatt.opens && reconnects==0 && moves==479 && poses==1795 &&
            !events.contains("RESYNC_START")&&Collections.frequency(events,"GAN251_CRC")==118,
            "594s of repeated sensor failures must not induce a resync");
       ck(states==1&&!g.closed,"checks stay local");
       input.stop();
       System.out.println("GAN251 PERIODIC API "+sdk+" OK simulated 594s, 457 turns, 1795 poses and 118 malformed notifications");
    }
    void reset251(int sdk){
       start(sdk,true);
       Handler.tick(1500);answer();Handler.tick(650);
       ck(input.reset() && g.active!=null && TwoWire.validReset(((TwoWire)peripheral).request(g.active)),
               "only explicit reset is mutating");
       ck(!input.reset(),"busy reset cannot repeat");
       g.done();
       g.notify(((TwoWire)peripheral).record(0xd2,1));
       ck(!events.contains("RESET_OK"),"reset ack alone is insufficient");
       Handler.tick(400);
       ck(Arrays.equals(g.active,reader.stateRequest()),"read back after reset");
       peripheral=new TwoWire("gan",id,new Cube(2),72);
       answer();
       ck(events.contains("RESET_OK")&&states==2&&displayed.solved()&&!g.closed,"verified solved state");
       input.stop();
    }
    void history251(int sdk){
       start(sdk,true);
       int initial=BluetoothGatt.opens;
       peripheral.move(0,0,4100);
       g.notify(peripheral.move(1,2,4200).get(0));
       byte[] command=Wire.gan251(id).decrypt(g.active);
       ck((command[0]&255)==0xd1 && command[2]==23 && command[4]==2,"short aligned history window");
       g.done();
       g.notify(Wire.gan251(id).encrypt(Pocket.ganRecord(0xd1,23,0x20)));
       ck(events.contains("GAN251_HISTORY_OK") && states==1 && moves==24 && !g.closed &&
              initial==BluetoothGatt.opens,"two turns recovered without resync");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"history matches real state");
       input.stop();
    }
    void moyu22(int sdk){
       Build.VERSION.SDK_INT=sdk;
       input.scan();ScanResult ad=new ScanResult();ad.r.name="WCU_MY22_BB66";ad.d.address="CF:30:16:20:BB:66";
       BluetoothLeScanner.active.onScanResult(0,ad);
       input.connect(address,"moyu",2);
       g=BluetoothGatt.latest;
       id=InputProfile.fallback("moyu",ad.r.name,address);
       TwoWire src=new TwoWire("moyu",id,new Cube(2),72);
       peripheral=src;
       g.cb.onConnectionStateChange(g,0,2);g.cb.onServicesDiscovered(g,0);
       g.cb.onDescriptorWrite(g,g.service.nt.d,0);
       while(g.active!=null)answer();
       ck("RUN".equals(phase)&&states==1&&displayed.solved()&&battery==72,"MY22 initial");
       for(int i=0;i<300;i++){
           byte[] packet=src.move(i%3,(i%2)*2,i*90L).get(0);
           if(i%6==5)g.notify(packet);
       }
       ck(moves==300&&states==1,"MY22 six-turn recovery and wrap");
       Handler.tick(1500);answer();Handler.tick(800);ck(!input.reset()&&g.active==null,"no unverified MY22 write");
       g.notify(new byte[12]);ck(events.contains("MY22_SIZE")&&!g.closed,"MY22 bad aux length");
       input.query();answer();
       ck(states==2&&moves==300&&reconnects==0,"MY22 consistent state");
       input.stop();
    }
    void missingLast(int sdk){
       start(sdk);
       int initial=BluetoothGatt.opens;
       peripheral.move(2,0,4000);
       int polls=0;
       for(int i=0;i<100&&states==1&&!g.closed;i++){
          Handler.tick(100);
          if(g.active!=null){
             ck(polls==0?Arrays.equals(g.active,reader.stateRequest()):
                     (Wire.gan251(id).decrypt(g.active)[0]&255)==0xd1,"idle state then last-turn query"); polls++;
             answer();
          }
       }
       ck(polls==2&&states==2&&moves==22&&initial==BluetoothGatt.opens&&!g.closed,"last missing turn recovered in place");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"last missing turn final state");
       input.stop();
       System.out.println("GAN251 LOST LAST MOVE API "+sdk+" OK "+events);
    }
    void gan3Start(int sdk,boolean wcu,int gen) {
       Build.VERSION.SDK_INT=sdk;
       input.scan();
       ScanResult ad=new ScanResult();ad.r.name="GAN356iCarry";ad.d.address="C0:00:00:01:02:03";
       BluetoothLeScanner.active.onScanResult(0,ad);
       if(wcu)input.connect(address,"gan",3,true);else input.connect(address,"gan",3);
       g=BluetoothGatt.latest;g.gan2=gen==2;
       id=Wire.mac(address);
       reader=new InputCodec("gan",gen,id,false);
       peripheral=new OutputCodec("gan",id,new Cube(),74);
       g.cb.onConnectionStateChange(g,0,2);
       g.cb.onMtuChanged(g,247,0);g.cb.onServicesDiscovered(g,0);
       g.cb.onDescriptorWrite(g,g.service.nt.d,0);
       while(g.active!=null) {if(gen==2)answer();else g.done();}
       if(gen==2)ck("RUN".equals(phase)&&states==1,"3x3 baseline");
    }
    void gan3Run(int sdk){
       gan3Start(sdk,true,2);
       int opens=BluetoothGatt.opens;
       for(int i=0;i<800;i++){
          g.notify(peripheral.move(i%6,i%2*2,i*155L).get(0));
          Handler.tick(155);
          ck(g.active==null&&!g.closed,"no power reads during burst");
       }
       Handler.tick(1800);
       ck(Arrays.equals(g.active,reader.batteryRequest()),"power after quiet interval");answer();
       input.query();
       byte[] step=peripheral.move(1,0,125000).get(0);
       answer();Handler.tick(120);g.notify(step);Handler.tick(1500);
       ck(moves==801&&states==1&&!g.closed&&!events.contains("RESYNC_START"),"leading query agrees with delayed turn");
       byte[] old=peripheral.snapshot();
       for(int i=0;i<8;i++)step=peripheral.move(i%6,2,126600+i*100L).get(0);
       g.notify(step);
       ck(events.contains("RESYNC_START") && Arrays.equals(g.active,reader.stateRequest())&&!input.reset(),"3x3 gap requests only state");
       g.notify(old);ck(states==1,"stale state after gap rejected");
       answer();g.notify(step);
       ck(states==2&&moves==801&&events.contains("RESYNC_OK"),"same connection, no invented turns");
       g.notify(peripheral.move(0,2,128000).get(0));
       ck(moves==802&&reconnects==0&&BluetoothGatt.opens==opens&&!g.closed,"turns resume without reconnect");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"3x3 after recovery");
       Handler.tick(1800);answer();Handler.tick(1200);
       ck(input.reset(),"explicit reset accepted");
       g.notify(new byte[4]);
       ck(g.closed&&events.contains("RESET_FAILED")&&reconnects==1,"do not recover across a reset");
       input.stop();
       System.out.println("GAN 3x3 to WCU API "+sdk+" 800 turns, 120 s power deferral, racing state, gap and reset OK");
    }
    byte[] record4(int op,byte[] payload) {
       byte[] frame=new byte[20];frame[0]=(byte)op;frame[1]=(byte)payload.length;
       System.arraycopy(payload,0,frame,2,payload.length);
       int crc=Wire.ccitt(frame,0,18);frame[18]=(byte)crc;frame[19]=(byte)(crc>>>8);
       return Wire.gan(id,false).encrypt(frame);
    }
    void historyTimeout(int sdk){
       gan3Start(sdk,true,4);
       byte[] state=new byte[16];state[0]=(byte)254;
       for(int i=0;i<7;i++)Wire.put(state,16+i*3,3,i);
       for(int i=0;i<11;i++)Wire.put(state,53+i*4,4,i);
       byte[] old=record4(0xed,state);
       g.notify(old);
       g.notify(record4(1,new byte[]{1,0,0,0,1,1,32}));
       int attempts=0;
       for(int i=0;i<30&&!events.contains("RESYNC_START")&&!g.closed;i++){
          if(g.active!=null){g.done();attempts++;}
          Handler.tick(100);
       }
       ck(attempts==4&&events.contains("HISTORY_TIMEOUT")&&Arrays.equals(g.active,reader.stateRequest()),"history timeout falls back to state");
       g.done();g.notify(old);ck(states==1,"reject pre-wrap state");
       state[0]=2;state[1]=1;g.notify(record4(0xed,state));
       g.notify(record4(1,new byte[]{3,0,0,0,3,1,32}));
       ck(states==2&&moves==1&&!g.closed&&reconnects==0,"history fallback resumes");
       g.notify(record4(0xea,new byte[]{1}));
       ck(g.closed&&reconnects==1&&events.contains("DEVICE_DISCONNECT"),"real device disconnect");
       input.stop();
       System.out.println("GAN 3x3 Gen4 API "+sdk+" history timeout and wrap OK");
    }
    void gan3Boundary(int sdk,boolean wcu){
       gan3Start(sdk,wcu,2);
       g.notify(new byte[2]);
       int reads=0;
       for(int i=0;i<56&&!g.closed;i++){
          if(g.active!=null){ck(Arrays.equals(g.active,reader.stateRequest()),"state-only recovery");g.done();reads++;}
          Handler.tick(100);
       }
       ck(reads==3&&events.contains("RESYNC_TIMEOUT")&&g.closed&&reconnects==1,"in-place recovery with bounded retries");
       input.stop();
    }
    public static void main(String[] args){for(int sdk:new int[]{26,33,35}){
       FastInput.test(sdk);
       new FakeGatt().gan3Run(sdk);new FakeGatt().historyTimeout(sdk);
       new FakeGatt().gan3Boundary(sdk,true);new FakeGatt().gan3Boundary(sdk,false);
       new FakeGatt().reset251(sdk);new FakeGatt().moyu22(sdk);new FakeGatt().periodic(sdk);new FakeGatt().history251(sdk);
       new FakeGatt().quietWcu(sdk);new FakeGatt().idle(sdk);new FakeGatt().gap(sdk);new FakeGatt().racingRead(sdk);new FakeGatt().timeout(sdk);new FakeGatt().missingLast(sdk);for(int i=0;i<3;i++)new FakeGatt().marker(i);}System.out.println("Central "+checks+" checks");}
}

