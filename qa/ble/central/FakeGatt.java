package cn.cubebridge.mobile;
import android.content.Context;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import java.util.*;

public class FakeGatt implements Physical.Listener {
    String phase,address;
    int moves,states,reconnects,found,battery;
    final ArrayList<String> events=new ArrayList<>();
    final Physical input=new Physical(new Context(),this);
    byte[] id;
    Cube displayed;
    BluetoothGatt g;
    OutputCodec peripheral;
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
       OutputCodec.Reply result=peripheral.command(op,SystemClock.elapsedRealtime());
       ck(!result.reset&&!result.close&&!result.ignored,"no mutating commands");
       g.done();
       for(byte[] data:result.data)g.notify(data);
    }
    void start(int sdk) {
       Build.VERSION.SDK_INT=sdk;
       input.scan();
       ScanResult ad=new ScanResult();ad.r.name="GAN251Ui_TEST";ad.d.address="C0:00:00:01:02:03";
       BluetoothLeScanner.active.onScanResult(0,ad);
       ck(found==1,"GAN 251 identified");input.connect(address,"gan",2);
       g=BluetoothGatt.latest;
       id=Wire.mac(address);
       peripheral=new OutputCodec("gan",id,new Cube(2),79);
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
       ck(Arrays.equals(g.active,reader.stateRequest()),"read only state requested");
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
       Handler.tick(120); g.notify(step); Handler.tick(1300);
       ck(!g.closed && moves==23 && reconnects==0 && g.active==null, "overtaken turn applied once");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"leading snapshot agrees");
       input.stop();g.notify(step);g.cb.onConnectionStateChange(g,133,0);Handler.tick(30000);
       ck(BluetoothGatt.opens==opens&&moves==23&&reconnects==0,"callbacks after explicit stop rejected");
       System.out.println("GAN251 LEADING SNAPSHOT API "+sdk+" OK "+events);
    }
    void timeout(int sdk){
       start(sdk);
       int initial=BluetoothGatt.opens;
       g.notify(new byte[3]);
       int reads=0;
       for(int i=0;i<56 && !g.closed;i++){
          if(g.active!=null) {
             ck(Arrays.equals(g.active,reader.stateRequest()),"recovery sends only read");
             g.done();reads++;
          }
          ck(!input.reset(),"reset prohibited while resync");
          Handler.tick(100);
       }
       ck(reads==3 && g.closed&&events.contains("RESYNC_TIMEOUT"),"three bounded read attempts before reconnect, got "+reads);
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
       System.out.println("GAN251 TIMEOUT API "+sdk+" OK three reads then 4 bounded retries");
    }
    void missingLast(int sdk){
       start(sdk);
       int initial=BluetoothGatt.opens;
       peripheral.move(2,0,4000);
       int polls=0;
       for(int i=0;i<100&&states==1&&!g.closed;i++){
          Handler.tick(100);
          if(g.active!=null){
             ck(Arrays.equals(g.active,reader.stateRequest()),"idle state query"); polls++;
             answer();
          }
       }
       ck(polls==2&&states==2&&moves==22&&initial==BluetoothGatt.opens&&!g.closed,"last missing turn recovered in place");
       ck(displayed.facelets().equals(reader.feed(peripheral.snapshot()).state.facelets()),"last missing turn final state");
       input.stop();
       System.out.println("GAN251 LOST LAST MOVE API "+sdk+" OK "+events);
    }
    public static void main(String[] args){for(int sdk:new int[]{26,33,35}){new FakeGatt().idle(sdk);new FakeGatt().gap(sdk);new FakeGatt().racingRead(sdk);new FakeGatt().timeout(sdk);new FakeGatt().missingLast(sdk);}System.out.println("Central "+checks+" checks");}
}

