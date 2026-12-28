// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Target command -> service consent -> physical write -> fresh state -> target.
 * The virtual clock and both GATT roles belong to RelayFlow. No vendor app or
 * physical device is involved. No reset is permitted without a matching ticket. */
final class ControlFlow {
    private static void trial(int api,String from,String to,String model,boolean failure) {
        RelayFlow f=new RelayFlow(api,from,to,false,api>=33);
        f.override=model;
        f.boot();f.run(1900);f.named();f.attach();
        f.burst(1,false);
        f.run(16500);
        int power=f.powerReads,states=f.stateReads;
        for(int i=0;i<5;i++)f.send(f.display.batteryRequest());
        f.run(650);
        if(to.equals("qiyi") || from.equals("qiyi"))
            f.check(f.stateReads==states+1,"combined state and power");
        else f.check(f.powerReads==power+1 && states==f.stateReads,"separate battery poll");
        f.run(4600);
        states=f.stateReads;
        f.send(f.display.stateRequest());f.run(800);
        f.check(f.stateReads==states+1 && !f.yes("approval") && !f.yes("solved"),"state read only");
        if(to.equals("moyu")){
            f.send(f.display.requestGyro(false));f.send(f.display.requestGyro(true));f.run(250);
            f.check(f.physicalResets==0 && !f.yes("approval"),"AC must not reset");
        }
        InputCodec remote=new InputCodec(to,f.displayVersion,f.displayId,false);
        remote.begin();
        for(byte[] frame:f.peripheral.packets)remote.feed(frame);
        byte[] reset=remote.reset();
        f.check(reset!=null,"no reset command");
        f.run(950);
        f.send(reset);f.run(500);
        f.check(f.yes("approval") && !f.yes("fromPhone"),"no target prompt");
        String rejected=f.field("ticket").toString();
        f.app.sync(false,rejected);f.run(500);
        f.check(!f.yes("approval") && f.physicalResets==0 && !f.yes("solved"),"decline");
        f.burst(2,false);
        f.send(reset);f.run(50);
        f.check(!f.yes("approval") && f.physicalResets==0,"quiet delay");
        f.burst(2,false);f.run(1200);
        f.check(!f.yes("approval") && f.physicalResets==0,"motion cancels pending prompt");
        f.send(reset);f.run(50);
        String key=f.field("ticket").toString();
        f.check(f.yes("approval") && !key.equals(rejected),"renewed approval");
        f.app.sync(true,key);f.run(455);
        f.app.sync(true,rejected);f.run(30);
        f.send(reset);
        f.check(f.yes("approval") && f.physicalResets==0,"old ticket or premature tap");
        f.permitReset=true;f.simulateFailure=failure;
        f.check(f.display.reset()!=null,"arm reader for verified new baseline");
        f.display.stateRequest(); // wait for a state. Do not send a second command.
        int n=f.num("turns");
        f.app.sync(true,key);f.app.sync(true,key);f.run(failure?5200:1200);
        f.check(f.physicalResets==1 && f.num("turns")==n,"one write, no synthetic move");
        if(failure){
            f.check(f.verifiedReads==0 && !f.app.report().contains("RESET_CONFIRMED"),"false confirmation");
        }else{
            f.check(f.source.solved() && f.yes("solved") && f.target.solved() &&
                    f.verifiedReads==1 && !f.yes("writing"),"missing end-to-end confirmation");
            f.burst(36,false);
        }
        f.finish();
    }
    private static void pocket(boolean gan,boolean solo){
        com.example.cubebridge.G2mSession.allowed=true;
        String from=gan?"gan":"moyu",to=gan?"moyu":"gan";
        RelayFlow f=new RelayFlow(33,from,to,false,false);
        f.app.onCreate();f.app.choose(from,to,"B",2);f.app.scan(solo);
        android.bluetooth.le.ScanResult ad=new android.bluetooth.le.ScanResult();
        ad.r.name=gan?"GAN251Ui_2713":"WCU_MY22_2713";
        ad.d.address=gan?"C1:16:17:03:27:13":"CF:30:16:01:27:13";
        android.bluetooth.le.BluetoothLeScanner.active.onScanResult(0,ad);
        org.json.JSONArray list=(org.json.JSONArray)f.field("devices");
        String choice=(String)((org.json.JSONObject)list.get(0)).get("id");
        f.app.connect(choice,f.app.temporaryAliasFor(choice));f.run(1000);
        com.example.cubebridge.G2mSession radio=com.example.cubebridge.G2mSession.instance;
        f.check(radio!=null && !radio.stopped,"pocket link");
        String solved="UUUURRRRFFFFDDDDLLLLBBBB";
        String scrambled="UUUUBBRRRRFFDDDDFFLLLLBB";
        radio.emit("READY",scrambled);
        if(!solo){radio.emit("ADV","");radio.emit("SUB","");}
        f.run(100);
        f.check(f.yes("ready") && !f.yes("solved"),"unsolved pocket");
        if(!solo){
            radio.emit("SYNC_REQUEST",""+radio.stamp());f.run(200);
            f.check(!f.yes("approval"),"quiet period on first connect");
            radio.emit("MOVE",scrambled);f.run(2300);
            f.check(!f.yes("approval") && radio.writes==0,"motion before quiet");
            radio.delay=1150;radio.emit("SYNC_REQUEST",""+radio.stamp());f.run(710);
            f.check(!f.yes("approval"),"pending read cancelled by target reset");
            radio.delay=0;f.run(540);
            f.check(f.yes("approval") && !f.yes("fromPhone"),"pocket target confirmation");
            String stale=f.field("ticket").toString();
            radio.emit("DOWN","");f.run(500);f.app.sync(true,stale);
            f.check(!f.yes("approval") && radio.writes==0,"disconnected ticket");
            radio.emit("SUB","");f.run(10);
            radio.emit("SYNC_REQUEST",""+radio.stamp());f.run(15400);
            f.check(!f.yes("approval") && radio.writes==0,"expired pocket ticket");
            radio.emit("SYNC_REQUEST",""+radio.stamp());
        }else{
            f.run(2200);f.app.requestReset(true);
        }
        f.run(500);
        String current=f.field("ticket").toString();
        f.check(f.yes("approval") && f.yes("fromPhone")==solo,"pocket prompt");
        f.app.sync(true,current);f.app.sync(true,current);f.run(400);
        f.check(f.yes("writing") && radio.writes==1 && radio.external!=solo,"pocket write once");
        radio.emit("SYNC_OK",""+(radio.id-1));f.run(10);
        f.check(f.yes("writing") && !f.yes("solved"),"old success ignored");
        radio.emit("SNAPSHOT",solved);radio.emit("SYNC_OK",""+radio.id);f.run(50);
        f.check(f.yes("solved") && !f.yes("writing") && f.str("reset").contains("已确认") &&
                f.num("turns")== (solo?0:1),"pocket verified diagram");
        f.app.stop();f.run(900);
        f.check(radio.stopped,"pocket stop");f.app.onDestroy();android.os.Handler.clear();
        com.example.cubebridge.G2mSession.allowed=false;
    }

    static void verify(){
        for(boolean gan:new boolean[]{false,true})for(boolean solo:new boolean[]{false,true})pocket(gan,solo);
        System.out.println("2x2 controller PASS: both G2M directions, host and solo, approval, quiet, expiry and stale events.");
        int n=0;
        String[] brands={"qiyi","moyu","gan"};
        for(int api:new int[]{26,33})for(String to:brands)for(String from:brands)if(!from.equals(to))
            for(String mode:to.equals("gan")?new String[]{"gen2","i3","gen4"}:new String[]{"auto"})
                for(boolean failure:new boolean[]{false,true}){
                    trial(api,from,to,mode,failure);n++;
                }
        System.out.println("Target controls: "+n+" sessions, six routes, positive and negative readback, API 26/33.");
    }
}
