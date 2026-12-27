// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.*;
import android.bluetooth.le.*;
import java.util.*;

/**
 * A synthetic scanner that sees the two public BLE records. No OS address,
 * platform-specific private API, relay settings, pre-installed helper or
 * verification ticket is available to this reader. This is NOT Cube Station.
 */
final class DirectFlow {
    final InputProfile profile;
    final byte[] id;
    private DirectFlow(InputProfile p,byte[] i){profile=p;id=i;}
    static DirectFlow scan(String label,AdvertiseData primary,AdvertiseData response){
        if(primary==null || response==null || label==null || primary.name==response.name ||
                (primary.svc==null)==(response.svc==null) ||
                primary.size(label)+3>31 || response.size(label)>31)return null;
        AdvertiseData ad=primary.name?primary:response;
        if(ad.company<0 || ad.payload==null)return null;
        byte[] manufacturer=new byte[ad.payload.length+2];
        manufacturer[0]=(byte)ad.company;
        manufacturer[1]=(byte)(ad.company>>>8);
        System.arraycopy(ad.payload,0,manufacturer,2,ad.payload.length);
        byte[] visible=publicId(label,manufacturer);
        if(visible==null)return null;
        UUID uuid=primary.svc!=null?primary.svc.id:response.svc.id;
        for(InputProfile p:InputProfile.profiles("gan")){
            if(uuid.equals(p.service) && (p.generation==4)==label.startsWith("GANi4_"))
                return new DirectFlow(p,visible);
        }
        return null;
    }
    static byte[] publicId(String label,byte[] md){
        if(label==null || !(label.equals("GAN356iCarry") || label.startsWith("GANi3") ||
                label.startsWith("GANi4_")))return null;
        if(md==null || md.length!=11 || md[0]!=1)return null;
        byte[] v=new byte[6];
        for(int n=0;n<6;n++)v[n]=md[10-n];
        if(label.startsWith("GANi4_") && !label.equals(String.format(Locale.ROOT,
                "GANi4_%02X%02X",v[4]&255,v[5]&255)))return null;
        return v;
    }
    static boolean direct(RelayFlow f){
        return !f.yes("ganBound") && !f.yes("ganReuse") && !f.yes("ganSaved") && !f.yes("ganVerified");
    }
    static void prepare(RelayFlow f,boolean service,boolean consent){
        f.readyForName();
        String session=f.str("session"),name=f.str("alias");
        f.check(!f.app.autoAlias(session,name) && !f.yes("directKnown"),"initial consent");
        if(consent)f.check(f.app.allowSavedAlias(session,name,true),"opt in");
        f.applyName();
        BluetoothLeAdvertiser adv=f.app.m.adapter.radio;
        String first=f.str("directTicket");
        f.check(adv.starts==1 && adv.data.name && adv.rsp.svc!=null && adv.data.payload!=null &&
                !first.isEmpty() && !f.app.retryDirect("expired"),"name first");
        if(service){
            BluetoothGatt input=f.physical;
            f.check(f.app.retryDirect(first),"one retry");
            f.run(1350);
            f.check(f.physical==input && !input.closed && adv.data.svc!=null && adv.rsp.name &&
                    f.yes("directBoth") && f.str("directTicket").isEmpty() && !f.app.retryDirect(first),
                    "one service retry only");
        }
        f.check(direct(f) && f.yes("serviceFirst")==service && !f.yes("directVerified"),"no stored identity");
        f.check(scan(name,adv.data,null)==null && scan("owner",adv.data,adv.rsp)==null &&
                publicId(name,new byte[8])==null,"missing payload/stale name");
    }
    static void run(RelayFlow f,boolean service){
        boolean consent=f.hasSensor;
        prepare(f,service,consent);
        BluetoothLeAdvertiser radio=f.app.m.adapter.radio;
        AdvertisingSet retained=radio.currentSet;
        int starts=radio.starts;
        String ticket=f.str("directTicket");
        f.attach(false,true);
        f.check(!f.app.retryDirect(ticket) && !f.yes("directKnown") && !f.yes("directVerified"),
                "state only cannot confirm movement");
        for(int code:new int[]{2,0,1,3}){
            f.cube.move(code/2,(code%2)*2);f.fifo.add(code);f.submitted++;
            for(byte[] packet:f.source.move(code/2,(code%2)*2,f.now()))f.physical.notify(packet);
            f.run(1000);
            f.check(f.fifo.isEmpty() && f.submitted==f.completed &&
                    f.cube.facelets().equals(f.target.facelets()),"single turn mismatch");
        }
        f.check(f.yes("directKnown") && f.yes("directVerified") && direct(f) &&
                !f.app.getSharedPreferences("settings",0).contains(f.memory()),"layout only, no address");
        boolean gyro=f.hasSensor && !f.override.equals("gen2");
        f.burst(240,gyro);
        f.peripheral.cb.onConnectionStateChange(f.client,0,0);f.run(800);
        f.check(retained!=null && retained==radio.currentSet && radio.active &&
                starts==radio.starts && radio.resumes==1 && direct(f),"same direct advertisement");
        f.check(!f.yes("directVerified"),"old confirmation expired on disconnect");
        f.attach(false,true);f.burst(12,gyro);
        f.check(f.yes("directVerified") && f.app.report().contains("OUT_GAN_DIRECT_OK"),"second exchange");
        f.finish();
        RelayFlow cold=f.cold();
        cold.readyForName();
        cold.check(cold.yes("directKnown") && direct(cold) &&
                cold.app.autoAlias(cold.str("session"),cold.str("alias"))==consent,"opt in only");
        cold.applyName();
        cold.check(cold.yes("serviceFirst")==service && cold.app.m.adapter.radio.starts==1,"layout after restart");
        cold.attach(false,true);cold.burst(16,gyro);cold.finish();
        String forget=cold.app.forgetTicket();
        cold.check(!forget.isEmpty() && cold.app.forgetBroadcast(forget) && cold.app.forgetTicket().isEmpty(),
                "clear direct record");
        RelayFlow clear=cold.cold();
        clear.readyForName();
        clear.check(!clear.yes("directKnown")&&!clear.app.autoAlias(clear.str("session"),clear.str("alias")),
                "no consent or layout after clear");
        clear.applyName();clear.attach(false,true);clear.finish();
    }
    static RelayFlow sample(){return new RelayFlow(33,"qiyi","gan",false,true);}
    static void invalid(boolean manual){
        RelayFlow f=sample();prepare(f,false,true);
        f.attach(true,true);
        String ticket=f.str("directTicket");
        f.check(!ticket.isEmpty() && !f.yes("directKnown"),"invalid only");
        for(byte[] packet:f.source.move(0,0,f.now()))f.physical.notify(packet);
        f.cube.move(0,0);f.fifo.add(0);f.submitted++;
        f.run(60);f.check(!f.app.retryDirect(ticket),"busy");
        f.run(1800);
        f.check(!f.yes("directKnown") && !f.yes("directVerified") &&
                f.str("stage").equals("SUBSCRIBED"),"local callbacks are not a valid command");
        if(manual)f.check(f.app.retryDirect(ticket),"manual retry");
        else f.peripheral.cb.onConnectionStateChange(f.client,0,0);
        f.run(1450);
        f.check(!f.physical.closed && f.num("turns")==1 && f.yes("serviceFirst") && f.yes("directBoth") &&
                !f.app.retryDirect(ticket) && !f.yes("directKnown"),"second layout preserves input");
        f.attach(false,true);f.burst(24,false);f.finish();
    }
    static void optOut(){
        RelayFlow f=sample();f.readyForName();
        String name=f.str("alias"),session=f.str("session");
        f.check(!f.app.keepCurrentName("stale",name)&&!f.app.keepCurrentName(session,"stale") &&
                f.app.keepCurrentName(session,name),"explicit decline");
        f.run(1600);
        f.check(!f.yes("namedAdv") && f.app.m.adapter.name.equals("owner") &&
                f.str("directTicket").isEmpty() && !f.app.keepCurrentName(session,name),"no rename");
        f.applyName();f.attach(false,true);f.burst(12,false);f.finish();
    }
    static void size(){
        RelayFlow f=sample();f.readyForName();
        BluetoothLeAdvertiser adv=f.app.m.adapter.radio;
        adv.failSize=true;
        f.applyName();
        f.check(f.yes("serviceFirst") && adv.starts==2 && adv.rsp.name,"retry with scan response");
        f.attach(false,true);f.burst(12,false);f.finish();
    }
    static void alternateService(int sdk,String src,boolean sensor){
        RelayFlow f=new RelayFlow(sdk,src,"gan",sensor,true);
        prepare(f,true,false);
        BluetoothGatt input=f.physical;
        String before=f.str("alias"),ticket=f.str("directModelTicket");
        f.check(f.str("directModel").contains("i4") && !ticket.isEmpty(),"opposite service");
        f.attach(true,true);
        f.check(!f.app.retryDirectModel(ticket),"stale advertising ticket");
        f.peripheral.cb.onConnectionStateChange(f.client,0,0);f.run(950);
        f.check(f.yes("serviceFirst") && f.yes("directBoth") && f.str("directTicket").isEmpty(),
                "do not alternate back after both were tried");
        f.attach(true,true);
        ticket=f.str("directModelTicket");
        for(byte[] packet:f.source.move(0,0,f.now()))f.physical.notify(packet);
        f.cube.move(0,0);f.fifo.add(0);f.submitted++;
        f.run(120);
        f.check(!f.app.retryDirectModel(ticket),"no retry during motion");
        f.run(1550);
        f.check(f.app.retryDirectModel(ticket) && !f.app.retryDirectModel(ticket),"single action");
        f.run(1200);
        f.check(f.str("stage").equals("NAME") && f.str("alias").startsWith("GANi4_") &&
                f.app.m.adapter.name.equals("owner") && !f.yes("fast") &&
                !f.yes("directKnown") && f.physical==input && !input.closed && f.num("turns")==1,
                "new service and privacy, input preserved");
        f.applyName();
        f.attach(false,true);
        f.check(f.str("directModelTicket").isEmpty()&&!f.yes("directKnown"),"no success on query only");
        f.burst(32,sensor);
        f.check(f.yes("directKnown")&&f.yes("directVerified"),"new service proof");
        f.finish();
        RelayFlow manual=f.cold();
        manual.override="gen2";manual.readyForName();
        manual.check(manual.model().equals("B"),"explicit profile preserved");
        manual.applyName();manual.attach(false,true);manual.finish();
        RelayFlow cold=f.cold();cold.readyForName();
        cold.check(cold.model().equals("G4")&&cold.yes("directKnown")&&!cold.yes("fast"),"working automatic choice");
        cold.applyName();
        cold.check(cold.app.retryDirect(cold.str("directTicket")),"second layout");cold.run(1200);
        String back=cold.str("directModelTicket");
        cold.check(!back.isEmpty() && cold.app.retryDirectModel(back),"return to original service");
        cold.run(1200);
        cold.check(before.equals(cold.str("alias"))&&cold.yes("fast"),"original profile and speed");
        cold.applyName();cold.attach(false,true);cold.burst(18,sensor);cold.finish();
        RelayFlow base=cold.cold();base.readyForName();
        base.check(before.equals(base.str("alias")),"no sticky fallback");
        base.applyName();base.attach(false,true);base.finish();
    }
    static void lateSwitch(){
        RelayFlow f=sample();prepare(f,true,false);
        BluetoothLeAdvertiser adv=f.app.m.adapter.radio;
        adv.delayEnable=true;f.attach(false,true);
        f.peripheral.cb.onConnectionStateChange(f.client,0,0);f.run(300);
        f.check(f.str("stage").equals("STARTING"),"pause is still pending");
        adv.finishEnable();f.run(5);
        f.check(adv.resumes==1,"resume after delayed pause");
        adv.finishEnable();f.run(20);
        f.check(adv.active && f.str("stage").equals("ADVERTISING"),"delayed resume");
        adv.delayEnable=false;f.attach(false,true);f.burst(8,false);f.finish();
    }
    static void delayedHelper(){
        RelayFlow f=sample();prepare(f,true,false);
        BluetoothLeAdvertiser adv=f.app.m.adapter.radio;
        adv.delayUpdate=true;
        f.check(f.app.setAddress(f.str("ganTicket"),Wire.mac(f.observed),true),"update scan response");
        f.run(10);
        adv.setCallback.onAdvertisingDataSet(adv.currentSet,0);f.run(10);
        f.check(!f.yes("ganBound"),"wrong callback accepted");
        adv.finishUpdate();f.run(20);
        f.check(f.yes("ganBound") && Arrays.equals(adv.rsp.payload,GanBridge.manufacturer(Wire.mac(f.observed))),
                "separate response callback");
        f.attach();f.burst(8,false);f.finish();
    }
    static void verify(){
        int count=0,before=RelayFlow.steps;
        for(int sdk:new int[]{26,31,33,35})for(String src:new String[]{"qiyi","moyu"})
            for(boolean sensor:new boolean[]{false,true})for(String mode:new String[]{"auto","gen2","i3","gen4"})
                for(boolean service:new boolean[]{false,true}){
                    RelayFlow f=new RelayFlow(sdk,src,"gan",sensor,true);
                    f.override=mode;
                    run(f,service);count++;
                }
        System.out.println("Direct public-field reader: "+count+" fresh + "+count+" resume + "+count+
            " cold sessions, "+(RelayFlow.steps-before)+" verified turns, no helper. Simulation only.");
        invalid(true);invalid(false);optOut();size();lateSwitch();delayedHelper();
        int old=RelayFlow.steps;
        for(int sdk:new int[]{26,31,33,35})for(String src:new String[]{"qiyi","moyu"})
            for(boolean sensor:new boolean[]{false,true})alternateService(sdk,src,sensor);
        System.out.println("16 automatic profile changes and returns, "+(RelayFlow.steps-old)+
            " verified turns, manual choice, stale tickets, no duplicate discovery, delayed callbacks PASS");
        System.out.println("Direct consent, opt-out, size fallback, invalid-only, manual and natural retry PASS");
    }
}
