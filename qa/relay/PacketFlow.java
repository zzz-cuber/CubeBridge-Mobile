// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.os.Handler;
import android.bluetooth.*;
import java.util.*;
import java.nio.file.*;

/** End-to-end mock GATT, no radio or manufacturer application. Only synthetic input. */
final class PacketFlow {
    static int cases;
    static void check(boolean b,String reason){if(!b)throw new AssertionError("packet trace: "+reason);}
    static String hex(byte[] a){
        StringBuilder b=new StringBuilder();
        for(byte v:a)b.append(String.format(Locale.ROOT,"%02X",v&255));
        return b.toString();
    }
    static final class Rows{
        final Map<Integer,String[]> rows=new LinkedHashMap<>();
        final String text;
        int count(String kind){
            int n=0;for(String[] r:rows.values())if(r[5].equals(kind))++n;return n;
        }
        String[] ref(String[] r){return rows.get(Integer.parseInt(r[6]));}
        List<String> bytes(String event){
            List<String> data=new ArrayList<>();
            for(String[] r:rows.values())if(r[5].equals(event))data.add(r[9]);return data;
        }
        Rows(String text){
            this.text=text;
            int previous=0;
            for(String line:text.split("\n")){
                if(!Character.isDigit(line.charAt(0)))continue;
                String[] r=line.split("\t",-1);
                check(r.length==10,"schema "+line);
                int id=Integer.parseInt(r[0]),n=Integer.parseInt(r[8]);
                check(id>previous&&Long.parseLong(r[1])>=0,"order");
                check(n<=0?r[9].equals("-"):r[9].matches("[0-9A-F]+")&&r[9].length()==n*2,"length");
                if(!r[6].equals("0")){
                    String[] p=ref(r);
                    check(p!=null && p[2].equals(r[2]),"missing cross-reference");
                    if(r[5].startsWith("CALLBACK_")||r[5].equals("ACCEPT")||r[5].equals("REJECT"))
                        check(p[5].equals("NOTIFY"),"not a notification");
                    if(r[5].equals("UNKNOWN") || r[5].equals("ASK_STATE") || r[5].equals("NOTIFY"))
                        check(p[5].equals("WRITE")||p[5].equals("EXECUTE"),"not a command");
                }
                rows.put(id,r);previous=id;
            }
            check(text.endsWith("# EOF rows="+rows.size()+"\n"),"footer");
        }
    }
    static RelayFlow start(int api,String mode,boolean serviceFirst){
        return start(api,mode,serviceFirst,"moyu");
    }
    static RelayFlow start(int api,String mode,boolean serviceFirst,String brand){
        Handler.clear();
        RelayFlow f=new RelayFlow(api,brand,"gan",true,true);
        f.override=mode;f.recordPackets=true;
        DirectFlow.prepare(f,serviceFirst,false);
        check(f.str("packetMode").equals("active") && !f.app.canArmPackets(),"armed mode");
        check(!f.app.clearPackets(RelayService.lastPackets()),"erase while active");
        return f;
    }
    static Rows end(RelayFlow f){
        f.app.stop();Handler.run(2300);
        PacketTrace trace=RelayService.lastPackets();
        check(f.str("packetMode").equals("ready")&& trace!=null&&trace.complete(),"not exportable");
        String text=trace.export();
        check(!text.contains("BluetoothDevice")&&!text.contains("GAN356iCarry")&&
            !text.matches("(?s).*(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}.*"),"device field");
        Rows rows=new Rows(text);
        check(rows.count("END")==1 && rows.count("STOP")==1 && rows.count("RELEASE")>=1,"closing");
        if(!rows.bytes("WRITE").isEmpty()){
            String raw=rows.bytes("WRITE").get(0);
            if(raw.length()>10)check(!f.app.report().contains(raw)&& !f.app.view().toString().contains(raw),"raw in UI");
        }
        check(trace.export().equals(text),"unstable export");
        check(f.app.clearPackets(trace) && RelayService.lastPackets()==null && !trace.complete(),"erase");
        try{trace.export();throw new AssertionError("re-export after clear");}catch(IllegalStateException expected){}
        cases++;return rows;
    }
    static void wireEquals(RelayFlow f,Rows rows){
        List<String> sent=rows.bytes("NOTIFY"),writes=rows.bytes("WRITE");
        check(sent.size()==f.peripheral.packets.size() && writes.size()==f.receivedWrites.size(),"packet count");
        for(int i=0;i<sent.size();i++)check(sent.get(i).equals(hex(f.peripheral.packets.get(i))),"notification bytes");
        for(int i=0;i<writes.size();i++)check(writes.get(i).equals(hex(f.receivedWrites.get(i))),"write bytes");
    }
    static void save(Rows rows,String name)throws Exception{
        String dir=System.getenv("CB_SYNTHETIC_LOG_DIR");
        if(dir!=null && !dir.isEmpty())Files.write(Paths.get(dir,name+".txt"),rows.text.getBytes("UTF-8"));
    }
    static void passive(int api)throws Exception{
        RelayFlow f=start(api,"gen2",false);
        int pre=126;
        for(int i=0;i<pre;i++){
            int face=i%6,dir=(i%2)*2;
            f.cube.move(face,dir);
            for(byte[] raw:f.source.move(face,dir,f.now()))f.physical.notify(raw);
            f.run(75);
        }
        check(f.num("turns")==pre,"turns before subscription");
        f.submitted=f.completed=pre;
        check(f.app.markAttempt()==1,"mark 1");f.run(110);
        check(f.app.markAttempt()==2,"mark 2");f.run(180);
        check(f.app.markAttempt()==3,"mark 3");f.attach(true,true);
        f.burst(154,false,3);
        Rows rows=end(f);
        wireEquals(f,rows);
        check(rows.count("USER_ATTEMPT")==3 && rows.count("LINK")==1 && rows.count("SUBSCRIBE")==1,"marks and links");
        check(rows.count("WRITE")==3 && rows.count("UNKNOWN")==3 && rows.count("ASK_STATE")==0,"unknown writes");
        check(rows.count("INPUT_MOVE")==280 && rows.count("NOTIFY")==157 &&
            rows.count("ACCEPT")==157 && rows.count("CALLBACK_OK")==157 &&
            rows.text.contains("moveOK=154 stateQueries=0 stateReplyOK=0"),"all receipts");
        check(rows.text.contains("mtu=23") && rows.text.contains("kind=STATE"),"initial notification");
        check(f.app.report().contains("图案问答  查询 0 次，对应回复成功回调 0 次"),"proactive is not an answer");
        if(api==31)save(rows,"synthetic-passive");
    }
    static void known(int api,String mode,boolean serviceFirst)throws Exception{
        RelayFlow f=start(api,mode,serviceFirst);f.attach(false,true);f.burst(8,false);
        Rows rows=end(f);wireEquals(f,rows);
        check(rows.count("ASK_STATE")>=1&&rows.count("UNKNOWN")==0,"no query");
        int matches=0;
        for(String[] r:rows.rows.values()){
            if(r[5].equals("CALLBACK_OK") && r[7].startsWith("kind=STATE ") && r[7].endsWith("stateReply=1")){
                String[] n=rows.ref(r);
                for(String[] a:rows.rows.values())if(a[5].equals("ASK_STATE")&&n[6].equals(a[6]))matches++;
            }
        }
        check(matches>0 && rows.text.contains("stateReplyOK="+matches) && f.num("ganStateReplies")==matches,"state reply vs startup");
        if(api==31 && mode.equals("gen2") && !serviceFirst)save(rows,"synthetic-query");
    }
    static void otherRoutes(int api,String brand,String mode)throws Exception{
        RelayFlow f=start(api,mode,false,brand);f.attach(false,true);f.burst(6,false);
        Rows rows=end(f);wireEquals(f,rows);
        check(rows.count("ASK_STATE")>0 && rows.text.contains("source="+brand+" target=gan") &&
              rows.text.contains("moveOK=6 ") && f.num("ganStateReplies")>0,"route "+brand+" "+mode);
    }
    static void missingHistory(int api)throws Exception{
        // A request for unavailable data can return a snapshot. It does not
        // establish that the host explicitly requested the current state.
        RelayFlow f=start(api,"gen2",false);
        f.attach(true,true);
        byte[] history=new byte[20];
        history[0]=7;history[1]=(byte)255;history[2]=1;
        f.send(Wire.gan(f.displayId,false).encrypt(history));f.run(460);
        Rows rows=end(f);
        wireEquals(f,rows);
        check(rows.count("ASK_HISTORY")==1 && rows.count("ASK_STATE")==0,"history probe");
        check(rows.text.contains("stateQueries=0 stateReplyOK=0") && f.num("ganStateReplies")==0,
              "history fallback counted as a state exchange");
        if(api==31)save(rows,"synthetic-history");
    }
    static void lifecycle(int api)throws Exception{
        RelayFlow f=start(api,"gen2",false);
        BluetoothGattServer s=f.app.m.server;
        s.cb.onConnectionStateChange(f.client,133,0);f.run(20);
        // No access on a short first link. Arrival of a *different* owner later
        // must not merge their connection indices or log unrelated payloads.
        BluetoothDevice probe=new BluetoothDevice();
        s.cb.onConnectionStateChange(probe,0,2);f.run(20);
        s.cb.onConnectionStateChange(probe,19,0);f.run(30);
        s.retries=1;f.attach(false,true);
        BluetoothGattCharacteristic notify=s.svc.get(InputProfile.ganOutput(false).service)
                .chars.get(InputProfile.ganOutput(false).notify);
        BluetoothGattDescriptor d=notify.desc.get(InputProfile.CCCD);
        byte[] privateBytes=new byte[20];Arrays.fill(privateBytes,(byte)0xBC);
        s.cb.onCharacteristicWriteRequest(probe,61,f.writeToApp,false,true,0,privateBytes);
        s.cb.onCharacteristicReadRequest(f.client,62,0,notify);
        s.cb.onDescriptorReadRequest(f.client,63,0,d);
        byte[] bad={1,2,(byte)255};
        s.cb.onCharacteristicWriteRequest(f.client,64,f.writeToApp,false,false,0,bad);
        Arrays.fill(bad,(byte)0);
        f.run(20);
        s.cb.onDescriptorWriteRequest(f.client,65,d,false,true,0,new byte[]{0,0});f.run(12);
        List<byte[]> q=f.display.begin();
        check(!q.isEmpty(),"test client queries");
        for(byte[] bytes:q)f.send(bytes);
        s.cb.onDescriptorWriteRequest(f.client,66,d,false,true,0,new byte[]{1,0});f.run(520);
        byte[] request=q.get(0);
        s.cb.onCharacteristicWriteRequest(f.client,67,f.writeToApp,true,true,0,Arrays.copyOfRange(request,0,7));
        s.cb.onCharacteristicWriteRequest(f.client,68,f.writeToApp,true,true,7,Arrays.copyOfRange(request,7,20));
        s.cb.onExecuteWrite(f.client,69,true);f.run(480);
        Rows rows=end(f);
        check(rows.count("LINK")==2 && rows.count("UNCLAIMED_STATUS")==1 &&
              rows.count("SUBSCRIBE")==2 && rows.count("UNSUBSCRIBE")==1,"link epochs");
        check(rows.count("REJECT")==1 && rows.count("ACCEPT")==s.packets.size() &&
              rows.count("NOTIFY")==s.attempts.size(),"rejected vs accepted");
        check(rows.count("READ")==1 && rows.count("DESC_READ")==1 && rows.count("EXECUTE")==1,
                "read and prepare");
        check(rows.text.contains("early=1") && rows.bytes("WRITE").contains("0102FF"),"copied and queued");
        check(!rows.text.contains(hex(privateBytes)),"cross-peer leak");
        check(rows.bytes("EXECUTE").contains(hex(request)),"assembled request");
        if(api==31)save(rows,"synthetic-retry");
    }
    static void errors(int api){
        RelayFlow f=start(api,"gen2",false);f.attach(false,true);
        BluetoothGattServer s=f.peripheral;
        for(byte[] a:f.source.move(1,0,f.now()))f.physical.notify(a);
        Handler.run(2);check(s.pending,"outstanding notification");
        s.ack(f.client,143);Handler.run(2);
        s.disconnectDelay=-1;
        Rows rows=end(f);
        check(rows.count("CALLBACK_ERROR")==1 && rows.text.contains("status=143") &&
            rows.text.contains("TIMEOUT_2") && rows.count("CANCEL")==2,"callback failure and unconfirmed stop");
    }
    static void disabled(int api){
        RelayFlow f=StopFlow.create(api,false,true);f.burst(4,false);f.app.stop();Handler.run(2400);
        check(RelayService.lastPackets()==null && !f.app.report().contains("逐包日志"),"default trace");
        check(f.app.armPackets(null),"arm");
        f.app.disarmPackets();check(!f.app.packetsArmed(),"cancel");
        f.app.choose("gan","moyu","B",3);check(!f.app.armPackets(null),"not GAN");
        cases++;
    }
    static void bounded(){
        PacketTrace p=new PacketTrace(0,31,true);
        PacketTrace.Port s=p.open(1,"iCarry",true,false);
        byte[] val=new byte[]{0,1,2,3,(byte)254,(byte)255};
        s.put(2,"WRITE",0,"request=0",val);Arrays.fill(val,(byte)0);
        for(int i=0;i<PacketTrace.LIMIT+90;i++)s.event(i+3,"TEST","");
        s.put(99900,"WRITE",0,"request=9",new byte[513]);
        p.finish(99901);
        Rows rows=new Rows(p.export());
        check(rows.rows.size()==PacketTrace.LIMIT && rows.text.contains("# GAP") &&
              rows.text.contains("00010203FEFF") && rows.text.contains("oversize=1") &&
              rows.text.contains("omitted=513") && rows.count("END")==1,"bounded log");
        String old=rows.text;s.event(99902,"TEST","");check(p.export().equals(old),"late callback");
        p.erase();cases++;
    }
    public static void main(String[] args)throws Exception{
        for(int api:new int[]{26,31,33,35}){
            disabled(api);passive(api);lifecycle(api);errors(api);
            missingHistory(api);
            otherRoutes(api,"qiyi","gen2");otherRoutes(api,"moyu","gen4");
            known(api,"gen2",false);known(api,"gen2",true);known(api,"i3",false);
        }
        bounded();
        System.out.println("PacketFlow PASS: "+cases+" cases, API 26/31/33/35. Synthetic only.");
    }
}
