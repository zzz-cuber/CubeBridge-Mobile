// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import org.json.*;
import java.util.*;

/** One virtual clock for the application, physical GATT and peripheral GATT.
 * Uses production RelayService, Physical, Virtual and RadioPort. All devices,
 * addresses and events here are synthetic; no vendor app runs on this JVM. */
final class RelayFlow {
    final RelayService app=new RelayService();
    final BluetoothDevice client=new BluetoothDevice();
    final String from,to;
    final boolean hasSensor,fast;
    final int api;
    BluetoothGatt physical;
    BluetoothGattServer peripheral;
    BluetoothGattCharacteristic writeToApp;
    LiveFrames source;
    InputCodec display;
    byte[] displayId;
    int displayVersion, physicalResets, powerReads, stateReads, verifiedReads;
    boolean permitReset, simulateFailure;
    QiyiTiming timer;
    int seen,orientations,replies,submitted,completed;
    String override="auto";
    boolean forceOff, qyHistory;
    long ackAt=-1;
    Cube cube=new Cube(),target=new Cube();
    final ArrayDeque<Integer> fifo=new ArrayDeque<>();
    static int sessions,steps,reconnects,poses,changes,realignments;
    RelayFlow(int api,String from,String to,boolean sensor,boolean fast){
        this.api=api;this.from=from;this.to=to;this.hasSensor=sensor;this.fast=fast;
    }
    void check(boolean b,String description){
        if(!b)throw new AssertionError(api+" "+from+" -> "+to+" sensor="+hasSensor+" fast="+fast+
            " "+description+" t="+now()+" generated="+submitted+" decoded="+completed+
            "\n"+app.report());
    }
    static long now(){return SystemClock.elapsedRealtime();}
    Object field(String key){return app.view().get(key);}
    String str(String key){return (String)field(key);}
    int num(String key){return ((Number)field(key)).intValue();}
    boolean yes(String key){return Boolean.TRUE.equals(field(key));}
    void send(byte[] request) {
        peripheral.cb.onCharacteristicWriteRequest(client,++replies,writeToApp,false,true,0,request);
        Handler.run(0);
        check(peripheral.response==0,"write failed");
    }
    void read(byte[] bytes){
        if(timer!=null)timer.accept(bytes);
        InputCodec.Batch b=display.feed(bytes);
        if(b.state!=null)target=b.state.copy();
        if(b.resetConfirmed)verifiedReads++;
        if(b.pose!=null){orientations++;poses++;}
        for(InputCodec.Move m:b.moves){
            int key=m.face*2+m.turn/2;
            Integer want=fifo.poll();
            check(want!=null&&want==key,"out of order "+want+" vs "+key);
            completed++;steps++;target.move(m.face,m.turn);
        }
        for(byte[] reply:b.writes)send(reply);
    }
    void serveInput(){
        for(int i=0;physical!=null&&!physical.closed&&physical.active!=null;i++){
            check(i<30,"input write loop");
            OutputCodec.Reply response=source.command(physical.active,now());
            check((!response.reset || permitReset) && !response.close,"unexpected physical operation");
            if(response.reset){
                physicalResets++;
                permitReset=false;
                if(!simulateFailure){
                    cube=new Cube();
                    source.state(cube,73);
                    source.forgetHistory();
                }
            }else if(response.query){
                if(response.stateQuery || from.equals("qiyi"))stateReads++;
                else powerReads++;
            }
            physical.done();
            for(byte[] f:response.data)physical.notify(f);
            Handler.run(0);
        }
    }
    // Deliver accepted packets in order, even when Android's callback is late.
    void run(int ms){
        long end=now()+ms;
        do {
            Handler.run(0);serveInput();
            BluetoothGattServer s=peripheral;
            if(s!=null&&!s.closed&&s.pending){
                if(ackAt<0)ackAt=now()+(timer==null?(seen%31==4?82:6+seen%7):timer.delay(s.packets.get(seen)));
                if(now()>=ackAt) {
                    check(s.packets.size()==seen+1,"overlap");
                    byte[] frame=s.packets.get(seen++);
                    s.ack(client,0);
                    ackAt=-1;Handler.run(0);
                    read(frame);continue;
                }
            }
            if(now()>=end)return;
            Handler.run(Math.min(end-now(),4));
        }while(true);
    }
    void boot(){
        Build.VERSION.SDK_INT=api;
        app.onCreate();
        check(num("order")==3&&yes("autoMotion") && (yes("scFour")?!yes("fast"):yes("fast")),"initial mode");
        check(!yes("qyHistory"),"default history must be off");
        app.choose(from,to,"B",3);app.speed(fast);
        if (to.equals("qiyi")) {
            app.qiyiHistory(qyHistory);
            check(yes("qyHistory")==qyHistory &&
                  app.getSharedPreferences("settings",0).getBoolean("qyHistory",false)==qyHistory,
                  "timing choice persisted");
        } else {
            app.qiyiHistory(true);
            check(!yes("qyHistory"),"unrelated route changed QiYi settings");
        }
        if(!"auto".equals(override))app.scMode(override);
        if(forceOff)app.automaticMotion(false);
        app.scan(false);
        app.qiyiHistory(!qyHistory);
        check(yes("qyHistory")==qyHistory,"setting locked while scanning");
        ScanResult ad=new ScanResult();
        String model="B";
        if(from.equals("gan")){
            ad.r.name="GANi4_2713";ad.d.address="C1:16:17:03:27:13";model="G4";
        }else if(from.equals("moyu")){
            ad.r.name="WCU_MY32_2713";ad.d.address="CF:30:16:01:27:13";
        }else{
            ad.r.name=hasSensor?"XMD-TornadoV4-i-2713":"QY-QYSC-S-2713";
            ad.d.address=hasSensor?"CC:A6:00:00:27:13":"CC:A3:00:00:27:13";
        }
        byte[] id=Wire.mac(ad.d.address);
        source=Frames.output(from,model,id,cube.copy(),73);
        if(source instanceof MoyuBridge)((MoyuBridge)source).sourceMotion(hasSensor);
        source.newSession();
        // The synthetic GAN driver arms its live stream in initial(). Real
        // queries below still have to fetch the starting state over GATT.
        if(from.equals("gan"))source.initial(now());
        BluetoothLeScanner.active.onScanResult(0,ad);
        JSONArray rows=(JSONArray)field("devices");
        check(rows.size()==1,"scan result");
        String token=(String)((JSONObject)rows.get(0)).get("id");
        app.connect(token,"");
        Handler.run(210);
        physical=BluetoothGatt.latest;
        check(physical!=null&&!physical.closed,"central link");
        if(from.equals("qiyi"))physical.service.wr=physical.service.nt;
        physical.cb.onConnectionStateChange(physical,0,2);
        physical.cb.onMtuChanged(physical,247,0);
        physical.cb.onServicesDiscovered(physical,0);
        physical.cb.onDescriptorWrite(physical,physical.service.nt.d,0);
        run(40);
        check(yes("ready")&&"RUN".equals(str("phase")),"no initial state");
        check(yes("detecting")==(!to.equals("qiyi") && !forceOff && "auto".equals(override)),"unexpected pose probe");
    }
    void pose(int i){
        double a=i*0.025;
        byte[] raw=new byte[20];raw[0]=(byte)0xab;
        double[] values={Math.cos(a),Math.sin(a)*.6,Math.sin(a)*.8,0};
        for(int k=0;k<4;k++){
            int n=(int)Math.round(values[k]*1073741824.0);
            for(int j=0;j<4;j++)raw[1+k*4+j]=(byte)(n>>>(8*j));
        }
        Attitude sample=Attitude.moyu(raw);
        byte[] f=from.equals("qiyi")?Wire.qySensor(sample.qiyiFrame(i%100,now()*8/5,76)):source.pose(sample,now());
        check(f!=null,"source not ready for sample");
        physical.notify(f);
    }
    void named(){
        check("ADVERTISING".equals(str("stage")) || (to.equals("gan") && "NAME".equals(str("stage"))),"broadcast inactive "+str("outDetail"));
        String name=str("alias");
        check(name.length()>5,"no advertised name");
        if(!yes("namedAdv")){
            app.borrowName(str("session"),name);run(2000);
        }
        check(yes("namedAdv")&&app.m.adapter.name.equals(name),"temporary name");
        if(to.equals("gan")){
            String window=str("ganTicket");
            check(!window.isEmpty()&&app.checkIdentity(window)!=null,"broadcast verification unavailable");
            check(app.setAddress(window,Wire.mac("F2:22:34:15:66:44")),"broadcast update");
            run(10);
            check(yes("ganBound"),"broadcast not updated");
            check(!app.setAddress(window,Wire.mac("F2:22:34:15:66:43")),"reused expired window");
            realignments++;
        }
    }
    void attach(){attach(false);}
    void attach(boolean badStart){attach(badStart,false);}
    void attach(boolean badStart,boolean publicFields){
        BluetoothLeAdvertiser adv=app.m.adapter.radio;
        check(adv.active,"missing advertisement");
        AdvertiseData ad=adv.data.company>=0?adv.data:adv.rsp;
        byte[] id;
        InputProfile type;
        if(publicFields){
            DirectFlow d=DirectFlow.scan(app.m.adapter.name,adv.data,adv.rsp);
            check(d!=null,"missing scanner fields");
            id=d.id;type=d.profile;
        }else{
            id=InputProfile.advertised(to,ad.company,ad.payload);
            check(id!=null,"missing display identifier");
            InputProfile[] types=InputProfile.profiles(to);
            type=types[yes("scFour")?0:types.length-1];
        }
        peripheral=app.m.server;
        seen=peripheral.packets.size();ackAt=-1;
        BluetoothGattService s=peripheral.svc.get(type.service);
        writeToApp=s.chars.get(type.write);
        BluetoothGattDescriptor subscription=s.chars.get(type.notify).desc.get(InputProfile.CCCD);
        displayId=id.clone();displayVersion=type.generation;
        display=new InputCodec(to,type.generation,id,false);
        peripheral.cb.onConnectionStateChange(client,0,2);run(1);
        peripheral.cb.onMtuChanged(client,185);run(1);
        peripheral.cb.onDescriptorWriteRequest(client,1,subscription,false,true,0,new byte[]{1,0});run(2);
        check(yes("ready")&&"SUBSCRIBED".equals(str("stage")),"subscription");
        if(badStart){
            byte[] unsupported=new byte[20];unsupported[0]=0x7e;
            for(int i=0;i<3;i++)send(Wire.gan(id,false).encrypt(unsupported));
            run(200);
            check(num("ganCommands")==0 && num("ganInvalid")==3 && !yes("exchange"),"unknown client state");
            return;
        }
        for(byte[] op:display.begin())send(op);
        run(1250);
        check(display.ready()&&cube.facelets().equals(target.facelets()),"initial pattern");
        check(num("ganInvalid")==0,"unrecognized commands");
        if(!to.equals("qiyi"))check(yes("exchange") && num("stateSent")==1,"bidirectional exchange missing");
        check(to.equals("gan")?yes("ganStateAsked"):num(to.equals("moyu")?"myCommands":"qyHello")>0,"initial query");
    }
    void burst(int n,boolean gyro){
        int baseline=orientations;
        for(int i=0;i<n;i++){
            int k=(submitted*5+submitted/9)%12;
            int face=k/2,direction=(k%2)*2;
            cube.move(face,direction);
            fifo.add(k);submitted++;
            for(byte[] f:source.move(face,direction,now()))physical.notify(f);
            if(gyro)pose(i+8);
            run(25);
            if(gyro)pose(i+9);
            run(25);
        }
        run(1350);
        check(yes("ready")&&!physical.closed&&!physical.disconnected,"physical lost");
        check("SUBSCRIBED".equals(str("stage"))&&!peripheral.cancel,"target lost");
        check(num("turns")==submitted,"local steps");
        check(fifo.isEmpty()&&submitted==completed,"turns still missing");
        check(cube.facelets().equals(str("faces"))&&cube.facelets().equals(target.facelets()),"pattern");
        check(gyro&&!to.equals("qiyi")?orientations>baseline:orientations==baseline,"pose delivery");
        check(num("ganInvalid")==0,"bad target commands");
    }
    void exercise(){
        boot();
        if(hasSensor)pose(1);
        run(1550);
        check(yes("motionSupported")== (!to.equals("qiyi")&&(hasSensor||to.equals("moyu"))),"selected profile");
        named();attach();burst(330,hasSensor);
        peripheral.cb.onConnectionStateChange(client,0,0);run(750);
        check(yes("ready")&&num("turns")==330,"lost physical during target disconnect");
        check(!yes("ganBound"),"old address retained");
        named();attach();burst(35,hasSensor);reconnects++;
        finish();
    }
    void finish(){
        app.stop();run(900);
        check(physical.closed&&peripheral.closed&&!app.m.adapter.radio.active,"radio leak");
        check(app.m.adapter.name.equals("owner"),"name not restored");
        app.onDestroy();Handler.clear();sessions++;
    }
    void lateSensor(){
        boot();
        // No sample arrives in the 1.4 s observation period.
        run(1800);
        check(yes("motionSupported")==to.equals("moyu"),"advertised unsupported pose");
        named();attach();burst(9,false);
        pose(5);run(350);
        if(to.equals("qiyi")){
            check(num("poseCount")==0 && !yes("poseWanted") && str("modelTicket").isEmpty() &&
                    str("alias").startsWith("QY-QYSC-S-"),"QiYi late sample must not change model");
            app.forwardPose(str("session"),true);app.sensor(str("session"));run(300);
            burst(40,true);
            check(orientations==0 && !yes("forwardPose") && !yes("sensorOn"),"QiYi is turns-only");
            finish();return;
        }
        check(num("poseCount")>0,"late sample not observed");
        String ticket=str("modelTicket");
        if(to.equals("moyu")){
            check(ticket.isEmpty(),"MY32 must keep profile");
            burst(40,true);
            send(display.requestGyro(false));run(240);
            check(yes("targetPoseOff"),"target pose-off");
            int before=orientations;
            burst(15,false);pose(45);run(180);
            check(before==orientations,"target disabled pose");
            send(display.requestGyro(true));run(240);
            check(!yes("targetPoseOff"),"target pose-on");
            burst(50,true);
            String reconnect=str("wcuTicket");
            check(app.canRestartWcu(reconnect),"restart only target");
            app.restartWcu(reconnect);run(1200);
            check(!app.canRestartWcu(reconnect),"old restart ticket");
            check(!physical.closed&&num("turns")==submitted,"restart lost input");
            named();attach();burst(12,true);reconnects++;
        }else{
            check(!ticket.isEmpty()&&!yes("motionSupported")&&orientations==0,"late sensor choices");
            String old=str("alias");
            check(app.changeProfile(ticket),"switch on");
            changes++;
            check(!app.changeProfile(ticket),"stale profile ticket");
            run(1500);
            check(!physical.closed&&num("turns")==submitted&&peripheral.closed,"must preserve physical");
            check(yes("motionSupported")&&!str("alias").equals(old),"updated model");
            named();attach();burst(123,true);
            String session=str("session");
            app.forwardPose(session,false);run(180);
            int before=orientations;
            pose(9);run(160);
            check(orientations==before&&!yes("forwardPose"),"manual pause");
            app.forwardPose(session,true);run(180);burst(14,true);
            check(!app.changeProfile(ticket),"old switch callback");
            check(app.changeProfile(str("modelTicket")),"switch off");
            changes++;
            run(1500);
            check(!physical.closed&&str("alias").equals(old),"ordinary profile not restored");
            named();attach();before=orientations;
            pose(12);run(200);burst(48,false);
            check(orientations==before&&!yes("motionSupported"),"sent pose to non-gyro model");
        }
        finish();
    }
    void configured(String profile,boolean userOff){
        override=profile;forceOff=userOff;
        boot();
        if(hasSensor)pose(1);
        run(1600);
        boolean g4="gen4".equals(profile), i3="i3".equals(profile);
        check(yes("scFour")==g4 && yes("scI3")==i3,"profile changed");
        check(yes("fast")==(!g4&&fast),"wrong speed");
        check(yes("autoMotion")==(!userOff || to.equals("qiyi")),"forgot pose option");
        named();attach();
        boolean transmit=(g4||i3||to.equals("moyu"))&&hasSensor&&!userOff;
        burst(180,transmit);
        int before=orientations;
        if(hasSensor)pose(2);
        run(400);
        if(!transmit)check(orientations==before,"unexpected pose");
        check(str("modelTicket").isEmpty() || "auto".equals(profile),"override allows accidental model change");
        finish();
    }
    // Reproduce the diagnostic signature (0 valid commands, 3 unknown).
    // Simulate a user's explicit choice to verify the current advertisement.
    void retryOnlyTarget(){
        boot();
        if(hasSensor)pose(1);
        run(1560);
        String name=str("alias"), session=str("session");
        check(!app.claimGanPrompt("old",name) && app.claimGanPrompt(session,name)
              && !app.claimGanPrompt(session,name),"once per selected physical cube");
        app.borrowName(session,name);run(1600);
        check(yes("namedAdv") && !yes("ganBound"),"need a user-approved name first");
        attach(true);
        String ticket=str("rescueTicket");
        check(!ticket.isEmpty() && !app.rescueGan("stale"),"guard retry");
        for(int i=0;i<8;i++){
            int code=(i*5)%12;
            cube.move(code/2,code%2*2);fifo.add(code);submitted++;
            for(byte[] frame:source.move(code/2,code%2*2,now()))physical.notify(frame);
            run(50);
        }
        check(!app.rescueGan(ticket),"cannot interrupt movement");
        run(1000);
        check(num("linkMoves")==8 && !yes("exchange") && app.rescueGan(ticket),"no preemptive success");
        BluetoothGatt original=physical;
        run(1300);
        check(peripheral.closed && physical==original && !physical.closed && !physical.disconnected &&
              yes("ready") && num("turns")==8 && cube.facelets().equals(str("faces")),"lost physical state");
        check(str("stage").equals("ADVERTISING") && !app.rescueGan(ticket),"stale click rejected");
        named();attach();
        check(str("rescueTicket").isEmpty() && yes("ganBound") && yes("exchange") &&
              !app.rescueGan(ticket) && num("turns")==8,"do not disturb valid session");
        burst(150,hasSensor);
        String summary=app.report();
        check(summary.contains("上次核对前") && summary.contains("未识别 3") && summary.contains("本次核对") &&
              summary.contains("识别到请求且已发图案 是") && !summary.contains("F2:22:"),"local retry summary");
        finish();
    }
    void sustained(){
        boot();
        if(hasSensor)pose(1);
        run(1550);named();attach();
        burst(1801,hasSensor); // past seven 8-bit wraps, incl. the first turn after a solve
        for(int i=0;i<6;i++){
            run(29800);send(display.batteryRequest());run(200);
            check(!physical.closed&&"SUBSCRIBED".equals(str("stage")),"dropped while idle");
        }
        check(physical.balanced>0,"boost not released");
        burst(1201,hasSensor);
        // New central GATT after loss. A pending notification on an old
        // server and a stale input callback must not contaminate the new one.
        BluetoothGatt previous=physical;
        BluetoothGattServer old=peripheral;
        send(display.stateRequest());
        previous.cb.onConnectionStateChange(previous,133,0);
        run(1200);
        check(old.closed&&previous.closed&&!yes("ready"),"source loss not cleaned up");
        physical=BluetoothGatt.latest;
        check(physical!=previous&&!physical.closed,"central not reopened");
        source.newSession();
        if(from.equals("gan"))source.initial(now());
        if(from.equals("qiyi"))physical.service.wr=physical.service.nt;
        physical.cb.onConnectionStateChange(physical,0,2);
        physical.cb.onMtuChanged(physical,247,0);
        physical.cb.onServicesDiscovered(physical,0);
        physical.cb.onDescriptorWrite(physical,physical.service.nt.d,0);
        run(180);
        if(hasSensor)pose(8);
        run(1800);named();attach();
        old.cb.onNotificationSent(client,5);
        old.cb.onConnectionStateChange(client,0,0);
        previous.cb.onConnectionStateChange(previous,133,0);
        run(100);burst(113,hasSensor);
        check(physical.boosted>0,"new session did not request priority");
        finish();
    }
    // Start with the same application preferences but entirely new service,
    // Bluetooth stack, input and client objects (cold process on the same phone).
    RelayFlow cold(){
        RelayFlow next=new RelayFlow(api,from,to,hasSensor,true);
        next.override=override;
        for(String name:new String[]{"peripheral","settings"})
            next.app.getSharedPreferences(name,0).putAll(app.getSharedPreferences(name,0));
        return next;
    }
    String model(){return yes("scFour")?"G4":yes("scI3")?"I3":"B";}
    String memory(){return BroadcastLease.key(from,model());}
    void readyForName(){
        boot();
        if(hasSensor)pose(1);
        run(1650);
        check("NAME".equals(str("stage"))&&!yes("namedAdv")&&!app.m.adapter.radio.active &&
            app.m.adapter.radio.starts==0,"offer name before first packet, got "+str("stage"));
        check(!yes("ganReuse"),"must not reuse on anonymous advertisement");
    }
    void applyName(){
        String name=str("alias");
        app.borrowName(str("session"),name);
        run(1600);
        check(yes("namedAdv")&&name.equals(app.m.adapter.name),"named broadcast");
    }
    static final String observed="42:19:7C:32:0F:A1";
    void checkOverAir(String expected){
        BluetoothLeAdvertiser adv=app.m.adapter.radio;
        check(adv.active && Arrays.equals(GanBridge.manufacturer(Wire.mac(expected)),adv.data.payload),
                "manufacturer record");
        check(!app.report().contains(observed) && !app.view().toString().contains(observed),"private broadcast in UI or logs");
    }
    void verifyAgain(String actual,boolean memory){
        String ticket=str("ganTicket");
        check(!ticket.isEmpty() && app.checkIdentity(ticket)!=null,"no manual ticket");
        check(!app.setAddress(ticket,Wire.mac("02:00:00:00:00:00"),memory),"placeholder accepted");
        check(!app.setAddress("expired",Wire.mac(actual),memory),"old dialog");
        check(app.setAddress(ticket,Wire.mac(actual),memory),"manual update");
        run(10);
        check(yes("ganBound") && !yes("ganSaved") && !yes("ganVerified"),"premature save before query");
        checkOverAir(actual);
    }
    void rememberFlow(){
        readyForName();applyName();
        String profile=model(),slot=memory();
        verifyAgain(observed,true);attach();
        check(yes("ganVerified") && yes("ganSaved") && !yes("ganReuse"),"first confirmed query not saved");
        check(observed.equals(app.getSharedPreferences("settings",0).getString(slot,"")),"wrong slot");
        check(app.report().contains("广播记忆　保存 1 次"),"saved counter missing");
        burst(40,hasSensor);
        BluetoothLeAdvertiser adv=app.m.adapter.radio;
        AdvertisingSet retained=adv.currentSet;
        int starts=adv.starts;
        check(!adv.active && retained!=null && adv.pauses==1,"set not parked");
        peripheral.cb.onConnectionStateChange(client,0,0);run(720);
        check(adv.active && adv.currentSet==retained && adv.starts==starts && adv.resumes==1,"set changed at reconnect");
        check(yes("ganReuse") && !yes("ganVerified") && str("ganTicket").isEmpty(),"resume marked as verified");
        String forget=str("forgetTicket");
        check(!forget.isEmpty(),"missing manual fallback");
        checkOverAir(observed);
        attach();check(yes("ganVerified") && !app.forgetBroadcast(forget),"old delete after reconnect");
        burst(48,hasSensor);
        check(app.report().contains("自动沿用"),"missing resume evidence");
        finish();
        RelayFlow next=cold();
        next.readyForName();
        next.check(next.yes("ganSaved") && profile.equals(next.model()),"same route after restart");
        next.check(!next.app.autoAlias(next.str("session"),next.str("alias")),"no implied name consent");
        next.check(next.app.allowSavedAlias(next.str("session"),next.str("alias"),true),"save opt-in");
        next.applyName();next.checkOverAir(observed);
        next.check(next.yes("ganReuse")&&!next.yes("ganVerified"),"cold reused record must be pending");
        next.attach();next.burst(36,hasSensor);
        next.check(next.yes("ganVerified")&&next.str("rescueTicket").isEmpty(),"cold exchange failed");
        next.finish();

        // A replacement controller can reject the previous choice. Only an
        // explicit action or a failed link ending may restart the advertiser.
        RelayFlow rotated=next.cold();
        rotated.readyForName();
        rotated.check(rotated.app.autoAlias(rotated.str("session"),rotated.str("alias")),"opted in alias missing");
        rotated.applyName();rotated.checkOverAir(observed);
        rotated.attach(true);
        rotated.check(!rotated.yes("ganVerified") && !rotated.str("rescueTicket").isEmpty() &&
                !rotated.peripheral.closed && !rotated.physical.closed,"failed reuse must not disconnect automatically");
        if(api==26 || api==33){
            String ticket=rotated.str("rescueTicket");
            rotated.check(rotated.app.rescueGan(ticket) && !rotated.app.rescueGan(ticket),"reuse recheck guard");
            rotated.run(1250);
        }else{
            rotated.peripheral.cb.onConnectionStateChange(rotated.client,0,0);
            rotated.run(780);
        }
        rotated.check(!rotated.yes("ganSaved")&&!rotated.yes("ganReuse")&&!rotated.physical.closed,"expired record survived");
        rotated.verifyAgain("55:2A:97:83:15:0C",true);rotated.attach();rotated.burst(23,hasSensor);
        rotated.check(rotated.yes("ganVerified")&&rotated.yes("ganSaved"),"replacement not remembered");
        rotated.finish();

        RelayFlow clear=rotated.cold();
        clear.readyForName();clear.applyName();clear.checkOverAir("55:2A:97:83:15:0C");
        String retry=clear.str("forgetTicket");
        clear.check(!clear.app.forgetBroadcast("bad")&&clear.app.forgetBroadcast(retry),"manual return to fresh broadcast");
        clear.run(1200);
        clear.check(!clear.yes("ganSaved")&&!clear.str("ganTicket").isEmpty()&&!clear.app.forgetBroadcast(retry),"manual restart");
        clear.verifyAgain(observed,false);clear.attach();clear.burst(8,hasSensor);
        clear.check(!clear.yes("ganSaved")&&!clear.yes("ganRemember"),"one-time saved");
        clear.finish();

        RelayFlow idle=rotated.cold();
        idle.app.onCreate();
        String removeTicket=idle.str("forgetTicket");
        idle.check(!removeTicket.isEmpty() && idle.app.forgetBroadcast(removeTicket) && !idle.app.forgetBroadcast(removeTicket) &&
                !idle.app.getSharedPreferences("settings",0).contains(slot),"idle erase");
        idle.app.onDestroy();Handler.clear();
    }
    public static void main(String[] args){
        if(args.length==0 || args[0].equals("controls")){
            ControlFlow.verify();
            if(args.length>0)return;
        }
        if(args.length==0 || args[0].equals("direct")){
            DirectFlow.verify();
            if(args.length>0)return;
        }
        if(args.length==0 || args[0].equals("buddy")){
            BuddyFlow.verify();
            if(args.length>0)return;
        }
        if(args.length==0 || args[0].equals("remember")){
            for(int api:new int[]{26,31,33,35})for(String src:new String[]{"qiyi","moyu"})
                for(String mode:new String[]{"gen2","i3","gen4"}){
                    RelayFlow flow=new RelayFlow(api,src,"gan",!mode.equals("gen2"),true);
                    flow.override=mode;flow.rememberFlow();
                }
            System.out.println("24 remembered route/model/API cases: cold start, retained set, stale, recovery, erase and opt-out PASS");
            if(args.length>0)return;
        }
        if(args.length==0 || args[0].equals("retry")){
            for(int api:new int[]{26,31,33,35})for(String src:new String[]{"qiyi","moyu"})
                for(boolean gyro:new boolean[]{false,true})new RelayFlow(api,src,"gan",gyro,true).retryOnlyTarget();
            System.out.println("16 user-confirmed target-only recoveries, 8+150 live steps each");
            if(args.length>0)return;
        }
        QiyiTiming.verify();
        if(args.length>0 && args[0].equals("timing"))return;
        String[] types={"gan","qiyi","moyu"};
        for(int api:new int[]{26,33,35})for(String from:types)for(String to:types)if(!to.equals(from))
            for(boolean gyro:new boolean[]{false,true})for(boolean fast:new boolean[]{true,false})
                new RelayFlow(api,from,to,gyro,fast).exercise();
        for(int api:new int[]{26,33,35})for(String from:types)for(String to:types)if(!to.equals(from))
            new RelayFlow(api,from,to,true,true).lateSensor();
        for(int api:new int[]{26,33,35})for(String from:types)for(String to:types)if(!to.equals(from)){
            new RelayFlow(api,from,to,true,true).configured("auto",true);
            if(to.equals("gan"))for(String profile:new String[]{"gen2","i3","gen4"})
                for(boolean sensor:new boolean[]{false,true})
                    new RelayFlow(api,from,to,sensor,true).configured(profile,false);
        }
        for(String from:types)for(String to:types)if(!to.equals(from))
            for(boolean gyro:new boolean[]{false,true})new RelayFlow(31,from,to,gyro,true).sustained();
        System.out.printf(Locale.ROOT,"Service flow PASS: %d sessions, %d host reconnections, %d steps, %d poses, %d profile switches, %d GAN updates%n",
                sessions,reconnects,steps,poses,changes,realignments);
    }
}
