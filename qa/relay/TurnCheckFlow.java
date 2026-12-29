// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Real codec/GATT test doubles for the deliberately passive practice observer.
 * No recordings, phones, original clients or online rooms are used. */
final class TurnCheckFlow {
    private static final int[] F={1,0,0,1},T={0,0,2,2};
    static void require(boolean good,String problem){
        if(!good)throw new AssertionError(problem);
    }
    static void guards(){
        TurnCheck test=new TurnCheck();
        Cube pattern=new Cube();
        long now=2000;
        String first=test.ticket(1);
        require(!test.act("stepsBegin",first,2,pattern,now,0),"stale session");
        require(test.act("stepsBegin",first,1,pattern,now,now-280)&&"retry".equals(test.phase()),"quiet period");
        require(!test.act("stepsBegin",first,1,pattern,now,0),"replayed start");
        test.act("stepsBegin",test.ticket(1),1,pattern,now,0);
        test.move(pattern,0,0,now);
        require("retry".equals(test.phase()),"wrong move");
        test.act("stepsBegin",test.ticket(1),1,pattern,now,0);
        test.move(pattern,1,0,now);
        require("retry".equals(test.phase()),"wrong pattern");
        test.act("stepsBegin",test.ticket(1),1,pattern,now,0);
        test.delivered(now+1);
        require("retry".equals(test.phase()),"unsolicited notification");
        for(int testCase=0;testCase<7;testCase++){
            Cube c=new Cube();c.move(2,0);c.move(5,2);
            test.clear();
            require(test.act("stepsBegin",test.ticket(3),3,c,now,0),"scrambled start");
            String ticket=test.ticket(3);
            test.snapshot(c.copy());c.move(1,0);test.move(c,1,0,now);
            require("sent".equals(test.phase())&&test.done()==0,"not delivered yet");
            require(!test.act("stepsYes",ticket,3,c,now,0),"premature confirm");
            switch(testCase){
                case 0:test.expire(now+TurnCheck.RESPONSE);break;
                case 1:test.delivered(now+TurnCheck.RESPONSE);break;
                case 2:test.move(c,0,0,now+1);break;
                case 3:test.interrupted("sync");break;
                case 4:test.snapshot(new Cube());break;
                case 5:test.delivered(now+1);test.delivered(now+2);break;
                case 6:
                    require(test.act("stepsStop",test.ticket(3),3,c,now+2,0),"stop");
                    test.delivered(now+3);require("idle".equals(test.phase()),"stop must stay idle");continue;
            }
            require("retry".equals(test.phase()),"lost/out-of-order notification "+testCase);
            require(!test.act("stepsYes",test.ticket(3),3,c,now,0),"wrong success");
        }
    }
    private static void trial(int api,String from,String to,String mode){
        RelayFlow f=new RelayFlow(api,from,to,false,api>=33);
        f.override=mode;f.boot();f.run(1900);f.named();
        f.check(f.field("fourKey")==null,"no target yet");
        f.attach();f.burst(1,false);f.run(1300);
        String original=f.str("faces");
        f.check(!f.yes("solved"),"non-solved baseline");
        String stamped="";
        for(int cycle=0;cycle<4;cycle++){
            f.run(1300);
            int before=f.submitted;
            String key=f.str("fourKey");
            f.check(key!=null,"not available");
            f.app.fourAction("stepsBegin",key);f.run(120);
            f.check("move".equals(f.str("fourPhase"))&&before==f.num("turns"),"passive start");
            f.app.fourAction("stepsYes",key);f.run(55);
            f.check("move".equals(f.str("fourPhase")),"ignore stale success");
            for(int i=0;i<4;i++){
                int face=F[i],turn=T[i];
                f.fifo.add(face*2+turn/2);f.submitted++;f.cube.move(face,turn);
                for(byte[] frame:f.source.move(face,turn,RelayFlow.now()))f.physical.notify(frame);
                f.run(500);
                f.check(f.num("fourCount")==i+1&&f.num("turns")==before+i+1,"wrong count "+i);
                f.check(f.fifo.isEmpty()&&f.target.facelets().equals(f.cube.facelets()),"remote simulator mismatch "+i);
                f.check((i==3?"ask":"move").equals(f.str("fourPhase")),"auto accept "+i);
            }
            f.check(f.str("faces").equals(original)&&f.app.report().contains("等待人工对照"),"missing explicit confirmation");
            if(cycle==2){
                String stale=f.str("fourKey");
                f.run(2100);f.app.requestReset(true);f.run(510);
                f.check(f.yes("approval")&&f.field("fourKey")==null,"reset must hide the previous result");
                f.run(15600);f.app.fourAction("stepsYes",stale);
                f.check(!f.yes("approval")&&f.physicalResets==0&&"retry".equals(f.str("fourPhase"))&&
                    f.str("reset").contains("超时")&&!f.str("fourHint").contains("等回读"),"expiry after reset");
                f.app.fourAction("stepsBegin",f.str("fourKey"));f.run(100);
                f.check("move".equals(f.str("fourPhase")),"fresh attempt after expiration");
                f.app.fourAction("stepsStop",f.str("fourKey"));f.run(50);
                continue;
            }
            if(cycle==3){
                String stale=f.str("fourKey");
                f.peripheral.cb.onConnectionStateChange(f.client,0,0);f.run(350);
                f.app.fourAction("stepsYes",stale);
                f.check(f.field("fourKey")==null&&!f.app.report().contains("使用者确认练习页四步一致"),"old target can confirm");
                break;
            }
            boolean yes=cycle==1;
            if(yes)f.app.fourAction("stepsYes",stamped);
            f.check("ask".equals(f.str("fourPhase")),"old attempt was accepted");
            stamped=f.str("fourKey");
            f.app.fourAction(yes?"stepsYes":"stepsNo",stamped);f.run(35);
            f.app.fourAction(yes?"stepsNo":"stepsYes",stamped);f.run(35);
            f.check((yes?"match":"miss").equals(f.str("fourPhase")),"wrong user response");
            f.check(f.app.report().contains(yes?"使用者确认练习页四步一致":"使用者反馈练习页未跟转"),"diagnostic");
            f.check(f.submitted==f.completed&&f.physicalResets==0,"no fabricated packets");
        }
        f.finish();
    }
    private static void two(boolean gan,boolean solo){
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
        Cube c=Cube.fromPocket("UUUUBBRRRRFFDDDDFFLLLLBB");
        radio.emit("READY",c.facelets());f.run(100);
        f.check(f.field("fourKey")==null,"before pocket subscription");
        if(!solo){
            radio.emit("ADV","");radio.emit("SUB","");f.run(1100);
            f.app.fourAction("stepsBegin",f.str("fourKey"));
            for(int i=0;i<4;i++){
                c.move(F[i],T[i]);radio.emit("MOVE",c.facelets());f.run(75);
                f.check("sent".equals(f.str("fourPhase"))&&f.num("fourCount")==i,"pocket await");
                radio.emit("GYRO_TX","");f.run(25);
                f.check("sent".equals(f.str("fourPhase")),"pose not turn");
                radio.emit("TX","");f.run(300);f.check(f.num("fourCount")==i+1,"pocket callback");
            }
            f.check("ask".equals(f.str("fourPhase")),"pocket user check");
            f.app.fourAction("stepsYes",f.str("fourKey"));
            f.check("match".equals(f.str("fourPhase"))&&radio.writes==0,"passive check");
            radio.emit("DOWN","");f.run(450);f.check(f.field("fourKey")==null,"disconnect");
        }else f.check(f.field("fourKey")==null,"solo has no receiver");
        f.app.stop();f.run(900);f.app.onDestroy();android.os.Handler.clear();
        com.example.cubebridge.G2mSession.allowed=false;
    }
    private static void userReportedMiss(int api,boolean reopen){
        RelayFlow f=new RelayFlow(api,"moyu","gan",true,true);
        f.boot();f.run(500);f.applyName();f.attach(false,true);f.run(1200);
        f.check(f.str("rescueTicket").isEmpty(),"no automatic reconfiguration");
        f.app.fourAction("stepsBegin",f.str("fourKey"));
        for(int i=0;i<4;i++){
            f.fifo.add(F[i]*2+T[i]/2);f.submitted++;f.cube.move(F[i],T[i]);
            for(byte[] frame:f.source.move(F[i],T[i],RelayFlow.now()))f.physical.notify(frame);
            for(int k=0;k<50;k++){f.pose(k);f.run(16);}
            f.check(f.num("ganTurns")==i+1 && f.num("ganPoses")==0,"turn classification");
        }
        f.check(f.yes("exchange")&&f.str("rescueTicket").isEmpty(),"successful protocol, unconfirmed UI");
        f.app.fourAction("stepsNo",f.str("fourKey"));f.run(1000);
        String ticket=f.str("rescueTicket");
        f.check(!ticket.isEmpty() && f.app.rescueAllowed(ticket) && f.str("ganTrace").contains("未跟转"),"explicit screen feedback");
        if(reopen){
            android.bluetooth.BluetoothGatt before=f.physical;
            f.check(f.app.rescueGan(ticket),"reopen only output");
            f.run(2000);
            f.check("ADVERTISING".equals(f.str("stage")) && f.physical==before && !before.closed &&
                f.num("turns")==4 && f.app.report().contains("上次四步核对未跟转"),"no source disconnect");
        }else f.app.fourAction("stepsBegin",f.str("fourKey"));
        f.check(!f.app.rescueAllowed(ticket) && f.physicalResets==0,"expired review");
        f.finish();
    }
    // A subscriber can receive our callbacks without a single recognised write.
    // A late query must clear the notice and invalidate every old retry action.
    private static void opening(){
        RelayFlow f=new RelayFlow(31,"moyu","gan",true,true);
        DirectFlow.prepare(f,false,false);
        f.attach(true,true);f.run(1800);
        String retry=f.str("directTicket"),review=f.str("rescueTicket");
        f.check(f.yes("ganIssue") && f.str("ganOpenTitle").contains("首步回执前") &&
                f.str("ganOpenCounts").contains("图案查询 0") && f.str("ganOpenHelp").contains("换方式直连") &&
                !retry.isEmpty() && !review.isEmpty(),"surface opening problem before a turn");
        f.check(!f.app.syncGan(f.str("session")) && !f.physical.closed,"no unsolicited resync");
        for(byte[] op:f.display.begin())f.send(op);
        f.run(1500);
        f.check(f.yes("exchange") && f.yes("ganStateAsked") && !f.yes("ganIssue") &&
                !f.app.retryDirect(retry) && !f.app.rescueGan(review),"late query cancels issue");
        f.burst(6,false,3);
        f.check(f.num("ganTurns")==6 && !f.yes("ganIssue") && f.num("ganPoses")==0,"movement after recovery");
        f.finish();
        SessionReport r=new SessionReport();
        f.check(!r.failedGanStart(0,0,0,0),"passive subscription");
        f.check(r.failedGanStart(0,0,0,1) && r.ganOpeningTitle(1).contains("长度异常"),"wrong length");
        r.event("MOVE_TX");r.event("RX_INVALID");
        f.check(r.unknownBeforeFirst==0&&!r.ganOpeningTitle(0).contains("首步"),"late unrecognised write");
        r.event("SUBSCRIBE");r.event("RX_INVALID");r.event("RX_INVALID");
        f.check(r.ganOpeningCounts(0,2,0).contains("首步回执前 2 条")&&!r.failedGanStart(0,1,2,0),"control clears warning");
        r.event("GAN_STATE_QUERY");r.event("GAN_EXCHANGE");
        f.check(!r.failedGanStart(0,0,2,0)&&r.priorGanCounts().contains("图案查询 1"),"query count");
        r.event("SUBSCRIBE");
        f.check(r.unknownBeforeFirst==0&&!r.exchanged&&r.stateQueries==0,"reset evidence per subscription");
    }
    static void verify(){
        opening();
        for(int api:new int[]{26,33,35})for(boolean reopen:new boolean[]{false,true})userReportedMiss(api,reopen);
        guards();int n=0;
        for(boolean gan:new boolean[]{true,false})for(boolean solo:new boolean[]{true,false})two(gan,solo);
        String[] brands={"moyu","gan","qiyi"};
        for(int api:new int[]{26,33,35})for(String from:brands)for(String to:brands)if(!from.equals(to))
            for(String mode:to.equals("gan")?new String[]{"gen2","i3","gen4"}:new String[]{"auto"}){
                trial(api,from,to,mode);n++;
            }
        System.out.println("Passive checks PASS: "+n+" three-layer sessions, "+(n*4)+" actual-codec sequences, 2 pocket controller directions, solo, stale events, timeout, unexpected turn, pending read and disconnect.");
    }
}
