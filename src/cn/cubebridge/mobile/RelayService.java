// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import org.json.*;
import java.util.*;

public final class RelayService extends Service {
    private static final String CH="relay_1", STOP="cn.cubebridge.mobile.STOP";
    private static final int NOTIFY=68;
    final class Access extends Binder { RelayService service(){ return RelayService.this; } }
    private final Access binder=new Access();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Runnable observer;
    private SharedPreferences prefs;
    private int generation,revision;
    private Physical input;
    private Virtual output;
    private String brand="moyu",app="gan",profile="B",phase="IDLE",stage="OFF",detail="",outDetail="",alias="";
    private String selected="",resetMessage="",notice="";
    private long started,lastTurn,lastQuery;
    private int order=3,reportOrder;
    private final ResetGate gate=new ResetGate(SystemClock.elapsedRealtime());
    private boolean running,solo,ready,seenPhone,writing,nameOkay;
    private int level=-1,turns,tx;
    private boolean recovering;
    private int linkMoves,ganCommands,ganInvalid;
    private Cube cube,rawCube,baseline;
    private LocalCheck verifier;
    private final Nearby.List devices=new Nearby.List();
    private final LinkedHashMap<String,Integer> counts=new LinkedHashMap<>();
    private final ArrayDeque<String> history=new ArrayDeque<>();
    private final ArrayDeque<String> phases=new ArrayDeque<>();
    private boolean pending;
    private final Runnable update=()->{pending=false;if(observer!=null)observer.run();};
    private void saveChoice(){
        prefs.edit().putString("brand",brand).putString("app",app).putString("profile",profile).putInt("order",order).apply();
    }
    static String name(String brand){return "gan".equals(brand)?"GAN":"qiyi".equals(brand)?"奇艺":"魔域";}
    @Override public void onCreate(){
        super.onCreate();
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        brand=prefs.getString("brand","moyu"); app=prefs.getString("app","gan");profile=prefs.getString("profile","B");
        order=prefs.getInt("order",3);
        if(!InputProfile.route(order,brand,app)){order=3;brand="moyu";app="gan";}
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH,"转译状态",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public IBinder onBind(Intent i){return binder;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null && STOP.equals(i.getAction())) {stop();return START_NOT_STICKY;}
        if(!running)stopSelf(id);
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){observer=null;end();super.onDestroy();}
    void observe(Runnable callback){observer=callback;}
    void unobserve(Runnable callback){if(observer==callback)observer=null;}
    private void changed(){if(observer!=null && !pending) {pending=true;ui.postDelayed(update,90);}}
    private void changedNow(){ui.removeCallbacks(update);pending=true;ui.post(update);}
    private void count(String e){
        if(e!=null && e.matches("[A-Z0-9_]{1,42}") && (counts.size()<90||counts.containsKey(e)))
            counts.put(e,counts.getOrDefault(e,0)+1);
    }
    private void trace(String s){
        if(phases.size()>=34)phases.removeFirst();
        phases.addLast(((SystemClock.elapsedRealtime()-started)/1000)+"s  "+s);
    }
    private Notification notification(){
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,RelayService.class).setAction(STOP),flags);
        return new Notification.Builder(this,CH).setSmallIcon(R.drawable.status)
            .setContentTitle("CubeBridge · "+order+"×"+order+" "+(solo?"单机验转":name(brand)+" → "+name(app)))
            .setContentText(ready?("SUBSCRIBED".equals(stage)?"平板已订阅，正在转译":solo?"实体已同步，正在读转动":"实体已同步，打开控制台查看平板连接"):"正在查找或连接实体魔方")
            .setContentIntent(open).addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,R.drawable.status),"停止",stop).build())
            .setOnlyAlertOnce(true).setOngoing(true).build();
    }
    private void notifyState(){
        if(running)try {getSystemService(NotificationManager.class).notify(NOTIFY,notification());}catch(RuntimeException ignored){}
    }
    private void foreground(){
        startForegroundService(new Intent(this,RelayService.class));
        if(Build.VERSION.SDK_INT>=29) startForeground(NOTIFY,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(NOTIFY,notification());
    }
    void choose(String b,String a,String p,int size){
        if(running||!InputProfile.route(size,b,a)||!("A".equals(p)||"B".equals(p)))return;
        brand=b;app=a;profile=p;order=size;saveChoice();
        phase="IDLE";detail="";outDetail="";stage="OFF";alias="";resetMessage="";notice="";
        changedNow();
    }
    private void deviceReset(){
        devices.clear();selected="";ready=false;level=-1;cube=null;
        turns=tx=linkMoves=ganCommands=ganInvalid=0; history.clear();gate.invalidate();writing=recovering=false;rawCube=baseline=null;
    }
    private void prepareMode(boolean local) {
        solo=local;
        verifier=local && !brand.equals(app)?new LocalCheck(app):null;
        reportOrder=order;sourceOfReport=brand;targetOfReport=local?(brand.equals(app)?"local":"local/"+app):app;profileOfReport=local||!app.equals("moyu")?"":profile;
    }
    void scan(boolean local){
        if(running || (!local && brand.equals(app)))return;
        deviceReset();counts.clear();phases.clear();seenPhone=false;
        prepareMode(local);
        started=SystemClock.elapsedRealtime();lastTurn=lastQuery=0;
        running=true;stage="OFF";phase="SCAN";outDetail=detail=alias=notice=resetMessage="";
        final int session=++generation;
        try{
            foreground();
            if(!local)proposeName();
            input=new Physical(this,new Physical.Listener(){
                private boolean live(){return generation==session&&running;}
                @Override public void onFound(String addr,Nearby model,int rssi,boolean connectable){
                    if(!live()||!phase.equals("SCAN")||!BluetoothAdapter.checkBluetoothAddress(addr))return;
                    devices.update(addr,model,rssi,connectable);changed();
                }
                @Override public void onPhase(String p,String info){
                    if(!live())return;
                    if(!phase.equals(p))trace("IN_"+p);
                    phase=p;detail=info==null?"":info;
                    if(!p.equals("RUN")){
                        if(ready){
                            if(recovering) notice="";
                            recovering=false;
                            ready=false;closeOutput();cube=rawCube=null;level=-1;
                            if(baseline!=null) resetMessage="上次校准已结束，重连后请重新核对。";
                            else if("实体回读已确认复原。".equals(resetMessage)) resetMessage="";
                            baseline=null;
                        }
                        if(writing)cancelReset("实体连接变化，写回结果未知，请核对实物。");
                        else if(gate.pending)cancelReset("实体连接已变化，已取消同步。");
                    }
                    if(p.equals("ERROR")){fail(detail);return;}
                    notifyState();changed();
                }
                @Override public void onState(Cube s,int battery){
                    if(!live()||s==null)return;
                    if(battery>=0 && battery<=100)level=battery;
                    boolean first=!ready;
                    if(s.order!=order){fail("魔方阶数与当前模式不符。");return;}
                    if(first){prefs.edit().putString(Nearby.pairKey(brand,order),selected).apply();trace("STATE_READY");notice="";}
                    ready=true;phase="RUN";rawCube=s.copy();cube=s.relativeTo(baseline);count("SNAPSHOT");
                    if(recovering){
                        recovering=false;
                        history.clear();
                        lastTurn=SystemClock.elapsedRealtime();
                        notice="已在原连接上更新图案。漏掉的动作未计入步数，请核对两端。";
                    }
                    if(verifier!=null)verifier.seed(cube,level);
                    if(!solo){
                        if(first && output==null)openOutput();
                        else if(output!=null)output.state(cube.copy(),level);
                    }
                    if(first)notifyState();changed();
                }
                @Override public void onMove(int face,int turn,long ms){
                    if(!live()||!ready||cube==null||face<0||face>5||turn<0||turn>2)return;
                    if(gate.pending)cancelReset("魔方已转动，请重新发起同步。");
                    else if(!writing)resetMessage="";
                    lastTurn=SystemClock.elapsedRealtime();turns+=turn==1?2:1;
                    rawCube.move(face,turn);cube.move(face,turn);
                    if(history.size()==9)history.removeFirst();
                    history.addLast("URFDLB".substring(face,face+1)+(turn==1?"2":turn==2?"′":""));
                    if(verifier!=null)verifier.verify(face,turn,ms,cube);
                    if(output!=null)output.move(face,turn,ms);
                    changed();
                }
                @Override public void onBattery(int n){
                    if(!live()||n<0||n>100)return;
                    level=n;if(output!=null)output.battery(n);changed();
                }
                @Override public void onEvent(String code){
                    if(!live())return;count("IN_"+code);
                    if(code.startsWith("GATT_STATUS_") || code.startsWith("SILENT_SEC_") ||
                            code.endsWith("_TIMEOUT") || code.startsWith("RESYNC_") ||
                            code.equals("LINK_LOST") || code.equals("DEVICE_DISCONNECT") ||
                            code.equals("INPUT_DESYNC") || code.equals("STATE_MISMATCH") ||
                            code.equals("STATE_AHEAD") || code.equals("RETRY_LIMIT"))trace("IN_"+code);
                    if("RESYNC_START".equals(code)){
                        recovering=true;
                        if(gate.pending)cancelReset("实体状态正在核对，已取消复原请求。");
                        if(output!=null)output.pauseForState();
                        notice="正在原连接上重新读取二阶图案，请短暂停手。";
                    }
                    if("INPUT_SLICE".equals(code))notice="遇到未支持的中层动作，已暂停并尝试重新同步。";
                    if("STATE_MISMATCH".equals(code))notice="状态有差异，已暂停并尝试重新读取实体。";
                    if("RESET_OK".equals(code)&&writing){
                        if(output!=null)output.confirmReset();
                        writing=false;resetMessage="实体回读已确认复原。";trace("RESET_CONFIRMED");
                    }else if("RESET_FAILED".equals(code)&&writing)cancelReset("回读未确认，请先核对实物。");
                    changed();
                }
            });
            trace(local?"SCAN_ONLY":"SCAN_RELAY");
            input.scan();
        }catch(RuntimeException ex){fail("无法启动蓝牙，请检查附近设备权限、蓝牙开关及系统设置。");}
        changedNow();
    }
    // Changing a route only changes the labels. It never opens a GATT connection.
    void selectNearby(String token) {
        if(!running || !phase.equals("SCAN") || !selected.isEmpty())return;
        Nearby.Row row=devices.find(token);
        if(row==null || !row.connectable || row.model.matches(brand,order))return;
        String target=row.model.target(brand,app);
        if(!InputProfile.route(row.model.order,row.model.brand,target) ||
                (!solo && row.model.brand.equals(target)))return;
        brand=row.model.brand;order=row.model.order;app=target;
        devices.changedRoute();
        saveChoice();
        prepareMode(solo);
        if(!solo)proposeName();
        trace("SWITCH_ROUTE");
        detail="组合已切换，请核对名称和尾号，再点连接。";
        notifyState();changedNow();
    }
    void connect(String token){
        if(!running || input==null || !phase.equals("SCAN") || !selected.isEmpty())return;
        Nearby.Row row=devices.find(token);
        if(row==null || !row.connectable || !row.model.matches(brand,order))return;
        selected=row.address;phase="CONNECT";detail="正在连接所选魔方…";
        try{input.connect(selected,brand,order);}catch(RuntimeException ex){fail("实体连接中断，请停止后重试。");}
        changedNow();
    }
    boolean soloMode(){return solo;}
    boolean releaseForSearch(String session) {
        if(!running || gate.pending || writing || !Integer.toString(generation).equals(session))return false;
        // Stop old GATT, queued reconnects and advertising before checking permissions again.
        stop();
        return true;
    }

    private void proposeName(){
        try{
            alias=new Virtual(this,nullListener(),order).suggestedName(app,profile);
            BluetoothManager m=getSystemService(BluetoothManager.class);
            nameOkay=alias.equals(m.getAdapter().getName());
        }catch(RuntimeException ignored){nameOkay=false;}
    }
    private static Virtual.Listener nullListener(){
        return new Virtual.Listener(){
            public void onPhase(String p,String i){} public void onEvent(String e){}
            public void onReset(){} public void onQuery(){}
        };
    }
    String previewName(){
        if(alias.isEmpty())alias=new Virtual(this,nullListener(),order).suggestedName(app,profile);
        return alias;
    }
    private void openOutput(){
        if(solo||!ready||!running||output!=null)return;
        final int token=++revision;
        stage="STARTING";outDetail="正在建立平板端服务…";
        try {
            output=new Virtual(this,new Virtual.Listener(){
                private boolean live(){return token==revision&&running&&ready;}
                @Override public void onPhase(String p,String info){
                    if(!live())return;
                    if(!p.equals(stage))trace("OUT_"+p);
                    stage=p;outDetail=info==null?"":info;
                    if("SUBSCRIBED".equals(p))seenPhone=true;
                    if(("ADVERTISING".equals(p)||"ERROR".equals(p))&&gate.pending&&!gate.phone)
                        cancelReset("平板已断开，未发送同步。");
                    notifyState();changed();
                }
                @Override public void onEvent(String e){
                    if(!live())return;
                    count("OUT_"+e);
                    if("TX".equals(e))tx++;
                    if("SUBSCRIBE".equals(e))linkMoves=ganCommands=ganInvalid=0;
                    if("MOVE_TX".equals(e) && ++linkMoves==1)trace("OUT_FIRST_MOVE_TX");
                    if("GAN_REQUEST".equals(e) && ++ganCommands==1)trace("OUT_FIRST_GAN_REQUEST");
                    if("RX_INVALID".equals(e) && ++ganInvalid==1)trace("OUT_FIRST_RX_INVALID");
                    if("TX_ERROR".equals(e) || "QUEUE_FULL".equals(e) || "PEER_DOWN".equals(e))trace("OUT_"+e);
                    if(("UNSUBSCRIBE".equals(e)||"PEER_DOWN".equals(e))&&gate.pending&&!gate.phone)
                        cancelReset("平板已断开，未发送同步。");
                    changed();
                }
                @Override public void onReset(){
                    if(!live())return;
                    if(writing || gate.pending) {
                        if(output!=null)output.cancelReset();
                        return;
                    }
                    requestReset(false);
                }
                @Override public void onQuery(){
                    if(!live()||writing||gate.pending)return;
                    requestState(false);
                }
            },order);
            alias=output.suggestedName(app,profile);
            nameOkay=alias.equals(getSystemService(BluetoothManager.class).getAdapter().getName());
            output.start(app,profile,cube.copy(),level);
        }catch(RuntimeException e){closeOutput();stage="ERROR";outDetail="广播未能启动，请核对权限与手机支持情况。";}
        changed();
    }
    void retryOutput(){
        if(!running||solo||!ready||recovering||gate.pending||writing||stage.equals("SUBSCRIBED"))return;
        closeOutput();int token=revision;
        stage="STARTING";ui.postDelayed(()->{if(token==revision)openOutput();},700);changed();
    }
    private void requestState(boolean manual){
        long n=SystemClock.elapsedRealtime();
        if(!ready||recovering||input==null||writing||gate.pending||n-lastQuery<(manual?1500:4500)||n-lastTurn<(manual?200:850))return;
        lastQuery=n;input.query();count("STATE_REQUEST");changed();
    }
    private boolean sessionOnly(){return order==2 && "moyu".equals(brand);}
    private boolean canConfirm(){return running && ready && cube!=null && rawCube!=null && input!=null && input.stable();}

    void requestReset(boolean manual){
        if(gate.pending||writing)return;
        long clock=SystemClock.elapsedRealtime();
        if(!gate.open(manual,clock,lastTurn,canConfirm(),"SUBSCRIBED".equals(stage))){
            cancelReset("请等待实体同步，停手两秒后再点复原同步。");return;
        }
        final long req=gate.id;
        count(manual?"PHONE_RESET":"APP_RESET");
        resetMessage="请确认六面都已复原。";
        ui.postDelayed(()->{
            if(gate.pending && gate.id==req)cancelReset("确认超时，未执行同步。");
        },ResetGate.TIMEOUT);
        changedNow();
    }
    void sync(boolean yes,String ticket){
        ResetGate.Action action=gate.answer(yes,ticket,SystemClock.elapsedRealtime(),canConfirm(),
                "SUBSCRIBED".equals(stage),sessionOnly());
        if(action==ResetGate.Action.IGNORE)return;
        if(action==ResetGate.Action.CANCEL){cancelReset("已取消，未执行同步。");return;}
        if(action==ResetGate.Action.LOCAL){
            baseline=rawCube.copy();
            cube=rawCube.relativeTo(baseline);
            if(verifier!=null)verifier.seed(cube,level);
            if(output!=null){output.confirmReset();output.state(cube.copy(),level);}
            resetMessage="本次连接已校准。未写入魔方，重连后请重新核对。";
            count("SESSION_CALIBRATED");trace("SESSION_CALIBRATED");changedNow();
            return;
        }
        writing=true;long req=gate.id;
        resetMessage="已请求写回，等待实体读回确认…";
        if(!input.reset()){cancelReset("实体暂时不能同步，未确认写入。");return;}
        ui.postDelayed(()->{
            if(req==gate.id&&writing)cancelReset("实体回读超时，请检查实际状态。");
        },7000);
        changedNow();
    }
    private void cancelReset(String message){
        gate.invalidate();writing=false;resetMessage=message;
        if(output!=null)output.cancelReset();changedNow();
    }
    private void closeOutput(){
        revision++;Virtual old=output;output=null;
        if(old!=null)try{old.stop();}catch(RuntimeException ignored){}
        stage="OFF";outDetail="";
    }
    private void end(){
        generation++;gate.invalidate();rawCube=baseline=null;
        running=ready=writing=recovering=false;
        closeOutput();Physical previous=input;input=null;
        if(previous!=null)try{previous.stop();}catch(RuntimeException ignored){}
        devices.clear();selected="";level=-1;cube=null;alias="";resetMessage="";
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    void stop(){
        if(!running){stopSelf();return;}
        boolean interrupted=writing;
        if(interrupted)trace("RESET_UNCONFIRMED");
        trace("STOP");
        end();phase="IDLE";detail="";
        notice=interrupted?"已断开，复原写回结果未确认。请重新连接并核对实物。":"已停止并释放蓝牙连接。";
        // Stop can come from the notification while the activity is closed.
        if(interrupted)android.widget.Toast.makeText(this,notice,android.widget.Toast.LENGTH_LONG).show();
        stopSelf();changedNow();
    }
    private void fail(String msg){
        trace("END_ERROR");end();phase="ERROR";detail=msg;
        stopSelf();changedNow();
    }
    void refresh(){if(running)requestState(true);changed();}
    private String sourceOfReport, targetOfReport, profileOfReport;
    static String capability(Context context){
        try{
            BluetoothManager manager=context.getSystemService(BluetoothManager.class);
            BluetoothAdapter a=manager==null?null:manager.getAdapter();
            if(a==null)return "NONE";
            if(Build.VERSION.SDK_INT>=31 && (context.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=0 ||
                    context.checkSelfPermission("android.permission.BLUETOOTH_SCAN")!=0))return "PERMISSION";
            if(Build.VERSION.SDK_INT<31 && context.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")!=0)return "PERMISSION";
            if(!a.isEnabled())return "OFF";
            return a.getBluetoothLeAdvertiser()==null?"SCAN_ONLY":"ON";
        }catch(RuntimeException e){return "PERMISSION";}
    }
    String report(){
        StringBuilder s=new StringBuilder("CubeBridge Mobile 0.2.0-beta.3 · 本机诊断\n制作者：z的三次方\n");
        s.append("Android API ").append(Build.VERSION.SDK_INT).append("  蓝牙 ").append(capability(this)).append('\n');
        if(sourceOfReport==null)return s.append("还没有开始测试。\n").toString();
        s.append(reportOrder).append("×").append(reportOrder).append("  ").append(sourceOfReport).append(" → ").append(targetOfReport).append("   ").append(profileOfReport).append('\n');
        s.append("收取步数 ").append(turns).append("  通知次数 ").append(tx).append("  曾订阅 ").append(seenPhone?"是":"否").append('\n');
        if(seenPhone){
            s.append("最近一次订阅，转动通知发送成功 ").append(linkMoves).append(" 次（手机系统回调）\n");
            if(reportOrder==3 && "gan".equals(targetOfReport))s.append("GAN 有效指令 ").append(ganCommands)
                    .append("  未识别指令 ").append(ganInvalid).append('\n');
        }
        if(reportOrder==2) s.append("原连接重读成功 ").append(counts.getOrDefault("IN_RESYNC_OK",0))
              .append(" 次  实体链路中断 ").append(counts.getOrDefault("IN_LINK_LOST",0)).append(" 次\n");
        if(verifier!=null)s.append("本机核对 ").append(verifier.checked()).append(" 步  异常 ").append(verifier.failed()?"是":"否").append('\n');
        for(String line:phases)s.append(line).append('\n');
        for(Map.Entry<String,Integer> e:counts.entrySet())s.append(e.getKey()).append("  ").append(e.getValue()).append('\n');
        return s.toString();
    }
    String view(){
        JSONObject data=new JSONObject();
        try{
            data.put("brand",brand).put("app",app).put("profile",profile).put("running",running).put("solo",solo)
              .put("phase",phase).put("stage",stage).put("detail",detail).put("outDetail",outDetail)
              .put("alias",alias).put("nameOkay",nameOkay).put("ready",ready).put("battery",level)
              .put("checked",verifier==null?-1:verifier.checked()).put("fault",verifier!=null&&verifier.failed())
              .put("turns",turns).put("tx",tx).put("moves",new JSONArray(history)).put("reset",resetMessage)
              .put("recovering",recovering).put("linkMoves",linkMoves).put("ganCommands",ganCommands).put("ganInvalid",ganInvalid)
              .put("order",order).put("fromPhone",gate.phone).put("localReset",sessionOnly())
              .put("ticket",gate.id).put("approval",gate.pending).put("writing",writing).put("note",notice).put("faces",cube==null?"":cube.facelets())
              .put("solved",cube!=null&&cube.solved()).put("lastTest",sourceOfReport!=null);
            JSONArray list=new JSONArray();
            data.put("session",String.valueOf(generation));
            if(phase.equals("SCAN")){
                for(Nearby.Row row:devices.rows.values()){
                    Nearby d=row.model;
                    list.put(new JSONObject().put("id",devices.token(row)).put("name",d.name)
                        .put("brand",d.brand).put("order",d.order).put("tail",devices.displayTail(row))
                        .put("rssi",row.rssi).put("known",row.address.equals(prefs.getString(d.pairKey(),"")))
                        .put("available",row.connectable).put("target",d.target(brand,app)));
                }
            }
            Nearby.Row chosen=devices.rows.get(selected);
            if(chosen!=null)data.put("selected",new JSONObject().put("name",chosen.model.name).put("tail",devices.displayTail(chosen)));
            data.put("devices",list);
        }catch(JSONException ignored){}
        return data.toString();
    }
}
