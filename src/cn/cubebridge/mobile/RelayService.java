// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.app.*;
import com.example.cubebridge.G2mSession;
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
    private final TurnCheck four=new TurnCheck();
    private boolean canCheckTurns(){
        return running&&ready&&cube!=null&&!solo&&!recovering&&!writing&&!gate.pending&&!waitingForQuiet
                &&"SUBSCRIBED".equals(stage);
    }
    void fourAction(String action,String stamp){
        if(!canCheckTurns())return;
        if(four.act(action,stamp,generation,cube,SystemClock.elapsedRealtime(),lastTurn)){
            if(recording!=null)recording.note(SystemClock.elapsedRealtime(),"SCREEN",
                    "result="+("stepsYes".equals(action)?"YES":"stepsNo".equals(action)?"NO":
                              "stepsBegin".equals(action)?"START":"CANCEL"));
            if("stepsYes".equals(action))trace("SCREEN_CONFIRMED_BY_USER");
            else if("stepsNo".equals(action))trace("SCREEN_FAILED_BY_USER");
            changedNow();
        }
    }
    private final Runnable waitForTurnCallback=()->{
        four.expire(SystemClock.elapsedRealtime());
        if(this.running)changed();
    };
    private void observedTurn(int face,int turn){
        if(canCheckTurns()&&four.testing()){
            four.move(cube,face,turn,SystemClock.elapsedRealtime());
            ui.removeCallbacks(waitForTurnCallback);
            if("sent".equals(four.phase()))ui.postDelayed(waitForTurnCallback,TurnCheck.RESPONSE+100);
        }
    }
    private void localCallback(){
        if(canCheckTurns()&&four.testing()){
            ui.removeCallbacks(waitForTurnCallback);
            four.delivered(SystemClock.elapsedRealtime());
        }
    }
    private void clearCheck(){
        ui.removeCallbacks(waitForTurnCallback);four.clear();
    }
    private Physical input;
    private OutputPort output;
    private HandlerThread radioThread;
    private Handler radio;
    private TurnMeter meter=new TurnMeter();
    private boolean speedChoice,fast,ganBound,ganLastBound;
    private boolean ganReuse,lastReuse,ganVerified,ganRemember,ganStale;
    private String priorMatch="",pendingRename="";
    private boolean keepName,serviceFirst,directVerified;
    private int directLayouts,discoveryRevision;
    private String directReport="",autoBase;
    private boolean triedOtherService;
    // Keep an explicitly tested service choice per route, independent of sensor data.
    private boolean preferFour(String base){
        String k=BroadcastLease.key(brand,base);
        return prefs.getBoolean(k+".auto4",false) && savedBroadcast(k)==null &&
               prefs.contains(BroadcastLease.key(brand,GanBridge.FOUR)+".layout23");
    }
    private String broadcastKey(){return BroadcastLease.key(brand,outputProfile());}
    // Never write the peer address, physical cube, display name or packets here.
    // This is one approved public manufacturer identifier per route/model.
    private byte[] savedBroadcast(String key){
        String record=prefs.getString(key,"");
        return record.isEmpty()?null:GanBridge.localAddress(record);
    }
    private boolean hasSaved(){return scTarget() && savedBroadcast(broadcastKey())!=null;}
    private void clearSaved(){
        String key=broadcastKey();
        pendingRename="";
        prefs.edit().remove(key).remove(key+".rename").apply();
    }
    // Direct discovery stores only the working layout and service preferences.
    // A query plus two Android callbacks do not establish tablet rendering.
    private boolean knownDirect(){
        return scTarget() && prefs.contains(broadcastKey()+".layout23");
    }
    private void recordDirect(){
        if(!scTarget() || directVerified || !namedAdv || ganBound || ganReuse ||
           !ganStateAsked || !ganStateSent || linkReport.stateReplyOk==0 || !linkReport.exchanged || linkReport.errors!=0 ||
           !"SUBSCRIBED".equals(stage))return;
        directVerified=true;
        String k=broadcastKey();
        SharedPreferences.Editor edit=prefs.edit().putBoolean(k+".layout23",serviceFirst);
        if(k.equals(pendingRename)) edit.putBoolean(k+".directName",true);
        if(autoBase!=null && triedOtherService){
            String preference=BroadcastLease.key(brand,autoBase)+".auto4";
            if(GanBridge.FOUR.equals(liveModel))edit.putBoolean(preference,true);
            else edit.remove(preference);
        }
        edit.apply();
        directReport="直连收到图案查询，图案和转动均有系统回执";
        count("OUT_GAN_DIRECT_OK");trace("OUT_GAN_DIRECT_OK");
    }
    private boolean hasRouteRecords(){
        if(!scTarget())return false;
        for(String p:new String[]{"B","I3","G4"})
            if(prefs.contains(BroadcastLease.key(brand,p)) ||
                    prefs.contains(BroadcastLease.key(brand,p)+".layout23"))return true;
        return false;
    }
    String forgetTicket(){
        if(!scTarget())return "";
        if(!running)return hasRouteRecords()?generation+"-all-"+brand:"";
        return canConfigure(Integer.toString(generation)) && output!=null && ganReuse
                ?generation+"-reset-"+revision+"-"+motion.subscription:"";
    }
    boolean forgetBroadcast(String ticket){
        if(ticket==null || ticket.isEmpty() || !ticket.equals(forgetTicket()))return false;
        if(!running){
            SharedPreferences.Editor edit=prefs.edit();
            for(String p:new String[]{"B","I3","G4"}){
                String k=BroadcastLease.key(brand,p);
                edit.remove(k).remove(k+".rename").remove(k+".layout23").remove(k+".directName").remove(k+".auto4");
            }
            edit.apply();changedNow();return true;
        }
        if(meter.queued!=0 || SystemClock.elapsedRealtime()-lastTurn<500)return false;
        clearSaved();trace("OUT_GAN_FORGOT");ganStale=false;reopen();return true;
    }
    boolean autoAlias(String session,String chosen){
        if(!scTarget() || !canBorrowName(session,chosen))return false;
        String key=broadcastKey();
        return hasSaved()?prefs.getBoolean(key+".rename",false):
                knownDirect() && prefs.getBoolean(key+".directName",false);
    }
    boolean allowSavedAlias(String session,String chosen,boolean value){
        if(!scTarget() || !canBorrowName(session,chosen))return false;
        String key=broadcastKey();
        // A first-run opt-in is transient until this exact model is verified.
        pendingRename=value?key:"";
        if(hasSaved())prefs.edit().putBoolean(key+".rename",value).apply();
        if(knownDirect())prefs.edit().putBoolean(key+".directName",value).apply();
        return true;
    }
    private boolean qyHistoryChoice,qyHistoryUsed;
    private long ganTicket;
    private final SessionReport linkReport=new SessionReport();
    private String previousGan="";
    private int multiPackets,extraMoves;
    private int ganControls;
    private boolean ganStateSent,ganStateAsked;
    private int ganBadLength,ganSyncs;
    // Reset on each CCCD subscription. Never retain raw frames or peer IDs.
    private int ganTurns,ganPictures,ganLevels,ganPoses,ganHistory,ganInfo,ganPowerQueries,ganRejects;
    private String ganPort="",ganMove="";
    private int ganPercent=-1;
    private void clearGanFrames(){
        ganTurns=ganPictures=ganLevels=ganPoses=ganHistory=ganInfo=ganPowerQueries=ganRejects=0;
        ganPort=ganMove="";ganPercent=-1;
    }
    private void countGanFrame(GanBridge.Notification f){
        switch(f.channel){
            case TURN:
                ganTurns++;
                ganMove="URFDLB".substring(f.value>>1,(f.value>>1)+1)+((f.value&1)==1?"′":"")+" · 步号 "+f.serial;
                break;
            case STATE:ganPictures++;break;
            case POWER:ganLevels++;ganPercent=f.value;break;
            case INFO:ganInfo++;break;
            case HISTORY:ganHistory++;break;
            case POSE:ganPoses++;break;
            default:break;
        }
    }
    private String ganLast(){
        return (ganMove.isEmpty()?"等待面转回执":"上一步 "+ganMove)
                +(ganPercent<0?"":" · 最近发送电量 "+ganPercent+"%");
    }
    private boolean ganOpeningIssue(){
        return scTarget() && !solo && "SUBSCRIBED".equals(stage) &&
                linkReport.failedGanStart(ganCommands,ganControls,ganInvalid,ganBadLength);
    }
    private String ganOpeningHelp(){
        if(!directTicket().isEmpty())return "请先保存摘要。若练习页不跟转，停手后换方式直连一次，再用魔方星球重连。";
        if(!rescueTicket().isEmpty())return "若仍不跟转，请保存摘要，停手后重开并核对本次广播。";
        return "请保存摘要，核对本轮广播和型号。若练习页已跟转，可继续观察。";
    }
    private String ganTrace(){
        if(ganRejects>0)return "发现帧与当前连接不一致，已停止发送。请断开重连。";
        if(missedScreen())return !rescueTicket().isEmpty()?
                "四步未跟转。请先保存摘要，停手后点「重开并核对广播」。":
                "四步未跟转。请保存摘要，核对型号和本次广播。";
        if(ganOpeningIssue())return "目标端的写入尚未识别。发送回执不能证明魔方星球读到了面转。";
        if(linkReport.stateReplyOk>0)return "已收到图案查询，对应回复有系统回调。请核对练习页画面。";
        if(ganStateAsked)return "已收到图案查询，尚未收到该回复的成功回调。";
        return "本次订阅尚未收到图案查询。主动图案回执不代表对方已采用。";
    }
    private long lastGanSync;
    private boolean scTarget(){
        return GanBridge.route(order,brand,app);
    }
    private String liveModel;
    private String ganMode(){
        if(!scTarget())return "auto";
        String fallback="qiyi".equals(brand) && prefs.getBoolean("scFour",false)?"gen4":"auto";
        return prefs.getString("ganMode."+brand,fallback);
    }
    private String outputProfile(){
        if(order!=3 || brand.equals(app))return profile;
        return liveModel!=null ? liveModel : MotionRoute.choose(app,profile,ganMode(),false);
    }
    private boolean turnsOnly(){return order==3 && "qiyi".equals(app) && !brand.equals(app);}
    private boolean scFour(){return scTarget() && GanBridge.FOUR.equals(outputProfile());}
    private boolean scI3(){return scTarget() && GanBridge.I3.equals(outputProfile());}
    void scMode(String mode){
        if(running || !scTarget() || !("auto".equals(mode)||"gen4".equals(mode)||"gen2".equals(mode)||"i3".equals(mode)))return;
        prefs.edit().putString("ganMode."+brand,mode).apply();
        alias="";
        changedNow();
    }
    // Read-only correction of the virtual state. No physical write or
    // calibration. Don't push a stale snapshot into an active sequence.
    boolean syncGan(String session){
        long now=SystemClock.elapsedRealtime();
        if(!scTarget() || !motionAllowed(session) || solo || output==null ||
                !"SUBSCRIBED".equals(stage) || cube==null || !ganStateSent ||
                ganOpeningIssue() || meter.queued!=0 || now-lastTurn<350 || now-lastGanSync<1500)return false;
        lastGanSync=now;
        ++ganSyncs;
        trace("OUT_GAN_MANUAL_STATE");
        output.state(cube.copy(),level);
        changedNow();
        return true;
    }
    private Handler radioHandler(){
        if(radio==null){
            radioThread=new HandlerThread("CubeBridge-GATT");
            radioThread.start();
            radio=new Handler(radioThread.getLooper());
        }
        return radio;
    }
    private OutputPort livePort(OutputPort.Listener listener){
        Handler h=radioHandler();
        return new RadioPort(h::post,ui::post,listener,
                relay->new Virtual(this,relay,3,h));
    }
    void qiyiHistory(boolean on){
        if(order!=3 || running || !"qiyi".equals(app) || brand.equals(app) || qyHistoryChoice==on)return;
        qyHistoryChoice=on;
        prefs.edit().putBoolean("qyHistory",on).apply();
        changedNow();
    }
    void speed(boolean on){
        if(order!=3 || running || speedChoice==on)return;
        speedChoice=on;
        prefs.edit().putBoolean("speed",on).apply();
        changedNow();
    }
    private OutputPort port(OutputPort.Listener listener){
        return new Virtual(this,listener,3);
    }
    private String brand="moyu",app="gan",profile="B",phase="IDLE",stage="OFF",detail="",outDetail="",alias="";
    private String selected="",resetMessage="",notice="";
    private long started,lastTurn,lastQuery,quietSince;
    private int order=3,reportOrder;
    private long pocketStamp, quietTicket;
    private boolean waitingForQuiet;
    private final ResetGate gate=new ResetGate(SystemClock.elapsedRealtime());
    private boolean running,solo,ready,seenPhone,writing,nameOkay;
    private int level=-1,turns,tx;
    private boolean recovering;
    private int linkMoves,ganCommands,ganInvalid;
    private int qyResyncs,qyUncertain,qyTurnAcks,qyRechecks;
    private int myCommands, nameEpoch, qyQueries, qyAcks, qyHello, qyOther, currentMtu;
    private WcuLink wcu=new WcuLink();
    private boolean namedAdv,leaseActive;
    private TemporaryName tempName;
    private final MotionState motion=new MotionState();
    private int promptGeneration=-1;
    boolean claimPrompt(String session){
        if(!running || solo || !ready || order!=3 || !turnsOnly()
                || promptGeneration==generation || !session.equals(Integer.toString(generation))
                || gate.pending || writing || recovering || "STARTING".equals(stage) || "OFF".equals(stage))
            return false;
        promptGeneration=generation;
        return true;
    }
    boolean motionAllowed(String session) {
        return running && ready && !recovering && !writing && !gate.pending && input!=null
             && session.equals(Integer.toString(generation));
    }
    private long nameDeadline;
    private String nameStatus="";
    private Cube cube,rawCube,baseline;
    private LocalCheck verifier;
    private final Nearby.List devices=new Nearby.List();
    private final LinkedHashMap<String,Integer> counts=new LinkedHashMap<>();
    private final ArrayDeque<String> history=new ArrayDeque<>();
    private final ArrayDeque<String> phases=new ArrayDeque<>();
    private boolean pending;
    private final Runnable update=new Runnable(){
        @Override public void run(){
            pending=false;
            if(observer==null)return;
            observer.run();
            if(running && ready && meter.tps(SystemClock.elapsedRealtime())>0 && !pending){
                pending=true;ui.postDelayed(this,fast?160:105);
            }
        }
    };
    private void saveChoice(){
        prefs.edit().putString("brand",brand).putString("app",app).putString("profile",profile).putInt("order",order).apply();
    }
    static String name(String brand){return "gan".equals(brand)?"GAN":"qiyi".equals(brand)?"奇艺":"魔域";}
    @Override public void onCreate(){
        super.onCreate();
        prefs=getSharedPreferences("settings",MODE_PRIVATE);
        speedChoice=prefs.getBoolean("speed",true);
        qyHistoryChoice=prefs.getBoolean("qyHistory",false);
        prepareTemporaryName();
        brand=prefs.getString("brand","moyu"); app=prefs.getString("app","gan");profile=prefs.getString("profile","B");
        // One-time landing for clean installs and upgrades. A live service is
        // never reconfigured when the activity is recreated or resumed.
        boolean first=!prefs.getBoolean("unifiedTwoHome",false);
        order=G2mGate.home(first,prefs.getInt("order",3));
        if(first){
            if(prefs.getInt("order",3)==2){brand="moyu";app="gan";}
            prefs.edit().putInt("order",3).putString("brand",brand).putString("app",app)
                .putBoolean("unifiedTwoHome",true).apply();
        }
        if(order==2)app="gan".equals(brand)?"moyu":"gan";
        if(!InputProfile.route(order,brand,app)){order=3;brand="moyu";app="gan";}
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH,"转译状态",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public IBinder onBind(Intent i){return binder;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null && STOP.equals(i.getAction())) {stop();return START_NOT_STICKY;}
        if(!running && pendingStops==0)stopSelf(id);
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){
        destroying=true;observer=null;end();ui.removeCallbacks(update);
        if(pendingStops==0 && radioThread!=null)radioThread.quitSafely();
        super.onDestroy();
    }
    void observe(Runnable callback){observer=callback;}
    void unobserve(Runnable callback){if(observer==callback)observer=null;}
    private void prepareTemporaryName(){
        // Private local recovery record only. Never put the original name in
        // WebView data, logs, the report, or a broadcast payload.
        final SharedPreferences saved=getSharedPreferences("name_recovery",MODE_PRIVATE);
        tempName=new TemporaryName(new TemporaryName.Host(){
            public String current(){
                try {
                    BluetoothAdapter a=getSystemService(BluetoothManager.class).getAdapter();
                    return a!=null && a.isEnabled()?a.getName():null;
                }catch(RuntimeException e){return null;}
            }
            public boolean rename(String name){
                try {
                    BluetoothAdapter a=getSystemService(BluetoothManager.class).getAdapter();
                    return a!=null && a.isEnabled() && a.setName(name);
                }catch(RuntimeException e){return false;}
            }
            public String original(){return saved.getString("original","");}
            public String leased(){return saved.getString("leased","");}
            public boolean save(String original,String leased){
                return saved.edit().putString("original",original).putString("leased",leased).commit();
            }
            public boolean clear(){return saved.edit().clear().commit();}
        });
        if(tempName.pending())restoreName();
    }
    private boolean wcuTarget(){return order==3 && "moyu".equals(app) && !solo;}
    private boolean canConfigure(String session){
        return order==3 && running && ready && !solo && !brand.equals(app) && !recovering && !writing && !gate.pending &&
                "ADVERTISING".equals(stage) && Integer.toString(generation).equals(session);
    }
    private boolean changeProfileTo(String target,String label){
        // Discard the previous subscription's identity, permission and queued
        // commands. Keep the physical link and its current cube, clock and steps.
        closeOutput();
        final int token=revision;
        ganTicket=0;ganBound=namedAdv=nameOkay=false;alias="";
        motion.unsubscribe();
        liveModel=target;
        if(scTarget()){
            directLayouts=0;keepName=false;promptGeneration=-1;pendingRename="";
        }
        profileOfReport=label;
        if(scTarget()){
            fast=speedChoice && !scFour();
        }
        stage="STARTING";
        outDetail="正在切换到 "+label+"，请稍候…";
        trace("OUTPUT_TURNS_SELECTED");
        if(leaseActive){leaseActive=false;restoreName();}
        ui.postDelayed(()->{if(token==revision)openOutput();},700);
        notifyState();changedNow();
        return true;
    }
    boolean canAssist(){return order==3 && !running;}
    byte[] checkIdentity(String ticket){
        return addressAllowed(ticket)?new Virtual(this,nullListener(),3).identity(app,outputProfile()):null;
    }
    private boolean openWindow(String ticket){
        return scTarget() && namedAdv && output!=null && ganTicket!=0 && Long.toString(ganTicket).equals(ticket)
                && canConfigure(Integer.toString(generation));
    }
    boolean addressAllowed(String ticket){
        return !ganBound && !ganReuse && openWindow(ticket);
    }
    // Native-only, one live advertisement. No observation or pairing code is
    // obtained from JavaScript. Only an enrolled helper can update a saved one.
    String buddyWindow(){
        String ticket=Long.toString(ganTicket);
        if(ganBound || !openWindow(ticket) || (ganReuse && !hasSaved()))return "";
        return ticket;
    }
    byte[] buddyIdentity(String ticket){
        if(ticket==null || ticket.isEmpty() || !ticket.equals(buddyWindow()))return null;
        return ganReuse?savedBroadcast(broadcastKey()):checkIdentity(ticket);
    }
    boolean buddyUpdate(String ticket,byte[] current,byte[] observed){
        if(!BroadcastLease.valid(current) || !BroadcastLease.valid(observed) ||
                !Arrays.equals(current,buddyIdentity(ticket)))return false;
        if(Arrays.equals(current,observed)){
            count("OUT_GAN_OBSERVED");trace("OUT_GAN_OBSERVED");return true;
        }
        output.setBroadcastIdentity(ganTicket,observed,true);
        ganRemember=true;ganTicket=0;
        trace("OUT_GAN_ASSISTED");count("OUT_GAN_ASSISTED");
        changedNow();return true;
    }
    boolean setAddress(String ticket,byte[] address){
        return setAddress(ticket,address,false);
    }
    boolean setAddress(String ticket,byte[] address,boolean remember){
        if(!addressAllowed(ticket) || !BroadcastLease.valid(address))return false;
        output.setBroadcastIdentity(ganTicket,address,remember);
        ganRemember=remember;ganStale=false;
        ganTicket=0;
        changedNow();
        return true;
    }
    boolean claimGanPrompt(String session,String suggested){
        if(promptGeneration==generation || !scTarget() || !canBorrowName(session,suggested))return false;
        promptGeneration=generation;
        return true;
    }
    private boolean missedScreen(){
        return canCheckTurns() && scTarget() && "miss".equals(four.phase());
    }
    private String rescueTicket(){
        if(!scTarget() || !namedAdv || ganBound || ganLastBound || !"SUBSCRIBED".equals(stage)
           || output==null || !motionAllowed(Integer.toString(generation)) || solo)return "";
        // An understood request cannot prove the real screen followed. An explicit
        // failure can offer review, but it must not erase an approved record.
        if(missedScreen() && !ganReuse)return "review-"+revision+"-"+four.ticket(generation);
        if(!linkReport.failedGanStart(ganCommands,ganControls,ganInvalid,ganBadLength))return "";
        return generation+"-"+revision+"-"+motion.subscription;
    }
    boolean rescueAllowed(String ticket){
        return ticket!=null && !ticket.isEmpty() && ticket.equals(rescueTicket());
    }
    boolean rescueGan(String ticket){
        // This needs a human action. Never disturb a working subscription,
        // the input connection or an in-progress turn/reset.
        if(!rescueAllowed(ticket) || meter.queued!=0 || SystemClock.elapsedRealtime()-lastTurn<500)return false;
        previousGan=(missedScreen()?"上次四步核对未跟转　":"上次核对前　")+profileOfReport+"，有效 "+ganCommands+"，未识别 "+ganInvalid+
            "，长度异常 "+ganBadLength+linkReport.priorGanCounts()+"，转动回执 "+linkMoves+"，实体累计 "+turns+" 步\n";
        trace("OUT_GAN_RECHECK");count("OUT_GAN_RECHECK");
        if(ganReuse){clearSaved();ganStale=true;}
        reopen();
        return true;
    }
    private boolean nameChoice(String session){
        return scTarget() && "NAME".equals(stage) && output==null && motionAllowed(session) && !solo;
    }
    boolean keepCurrentName(String session,String suggested){
        if(!nameChoice(session) || !alias.equals(suggested) || (leaseActive&&nameDeadline!=0))return false;
        keepName=true;trace("NAME_SKIPPED");openOutput();return true;
    }
    boolean canBorrowName(String session,String suggested){
        return (nameChoice(session) || canConfigure(session)) && !namedAdv && !tempName.pending()
                && !suggested.isEmpty() && alias.equals(suggested);
    }
    // Never drop an active or merely slow client on a timer. An explicit retry
    // is available while discoverable or after *only* unrecognised writes.
    private boolean directChoice(){
        if(!scTarget() || !namedAdv || ganBound || ganReuse || output==null || solo ||
                !motionAllowed(Integer.toString(generation)))return false;
        return canConfigure(Integer.toString(generation)) || (!missedScreen() && !rescueTicket().isEmpty());
    }
    private String otherService(){
        return GanBridge.FOUR.equals(liveModel)?autoBase:GanBridge.FOUR;
    }
    private String directModelTicket(){
        if(directLayouts!=3 || autoBase==null || triedOtherService || !directChoice())return "";
        return generation+"-switch-"+revision+"-"+motion.subscription+"-"+discoveryRevision+"-"+stage;
    }
    String directModelLabel(String ticket){
        if(ticket==null || ticket.isEmpty() || !ticket.equals(directModelTicket()))return "";
        return MotionRoute.label(app,otherService());
    }
    boolean retryDirectModel(String ticket){
        String label=directModelLabel(ticket);
        if(label.isEmpty() || meter.queued!=0 || SystemClock.elapsedRealtime()-lastTurn<500)return false;
        saveDirectAttempt();
        triedOtherService=true;
        trace("OUT_GAN_TRY_MODEL");count("OUT_GAN_TRY_MODEL");
        return changeProfileTo(otherService(),label);
    }
    private String directTicket(){
        if(directLayouts==3 || !directChoice())return "";
        return generation+"-direct-"+revision+"-"+motion.subscription+"-"+discoveryRevision+"-"+stage;
    }
    boolean directAllowed(String ticket){
        return ticket!=null && !ticket.isEmpty() && ticket.equals(directTicket());
    }
    private void saveDirectAttempt(){
        if("SUBSCRIBED".equals(stage)) previousGan="上次直连　"+profileOfReport+"，有效 "+ganCommands+
                "，未识别 "+ganInvalid+"，长度异常 "+ganBadLength+linkReport.priorGanCounts()+"，转动回执 "+linkMoves+"，实体累计 "+turns+" 步\n";
    }
    boolean retryDirect(String ticket){
        if(!directAllowed(ticket) || meter.queued!=0 || SystemClock.elapsedRealtime()-lastTurn<500)return false;
        saveDirectAttempt();
        serviceFirst=!serviceFirst;
        trace("OUT_GAN_DIRECT_RETRY");count("OUT_GAN_DIRECT_RETRY");
        reopen();return true;
    }
    void borrowName(String session,String suggested){
        if(!canBorrowName(session,suggested))return;
        try{
            if(suggested.equals(getSystemService(BluetoothManager.class).getAdapter().getName())){
                if(nameChoice(session))openOutput();else retryOutput();return;
            }
        }catch(RuntimeException unavailable){ /* The lease also checks permission. */ }
        if(!tempName.begin(alias)){
            trace("NAME_UNAVAILABLE");
            nameStatus="未能临时改名，请检查蓝牙设置。若名称已匹配，点重新开启广播。";
            if(tempName.pending())restoreName();
            changedNow();return;
        }
        leaseActive=true;
        nameDeadline=SystemClock.elapsedRealtime()+4500;
        nameStatus="正在等待系统确认蓝牙名…";
        int token=++nameEpoch;
        changedNow();
        ui.postDelayed(()->confirmName(token,session),300);
    }
    private void confirmName(int token,String session){
        if(token!=nameEpoch || !leaseActive)return;
        if(tempName.applied()){
            nameDeadline=0;
            nameStatus="已临时使用目标蓝牙名。停止转译时会尝试恢复原名。";
            if(nameChoice(session))openOutput();else if(canConfigure(session))retryOutput();
            trace("NAME_CONFIRMED");
            changedNow();
        }else if(SystemClock.elapsedRealtime()<nameDeadline){
            ui.postDelayed(()->confirmName(token,session),300);
        }else{
            leaseActive=false;
            restoreName();
            if(!tempName.pending())nameStatus="系统未确认改名，请核对蓝牙设置。";
            changedNow();
        }
    }
    void restoreName(){
        if(leaseActive && running)return;
        if(!tempName.pending())return;
        leaseActive=false;
        restoreAttempt(++nameEpoch,0);
    }
    private void restoreAttempt(int token,int attempt){
        if(token!=nameEpoch || leaseActive)return;
        if(SystemClock.elapsedRealtime()<nameDeadline && !tempName.applied()){
            nameStatus="正在等待系统完成蓝牙改名，随后将恢复原名。";
            ui.postDelayed(()->restoreAttempt(token,attempt),400);
        }else if(tempName.restore()){
            nameStatus="临时改名已结束，已恢复原名或保留你另设的名称。";
            nameDeadline=0;
        }else if(attempt<3){
            nameStatus="正在恢复原蓝牙名…";
            ui.postDelayed(()->restoreAttempt(token,attempt+1),800);
        }else{
            nameStatus="原名尚未恢复。请开启蓝牙、允许附近设备，再点恢复原名，或在设置里手动恢复。";
        }
        changed();
    }
    private void changed(){
        if(output!=null)output.refreshPermission();
        if(observer!=null && !pending){pending=true;ui.postDelayed(update,fast && running && ready?160:90);}
    }
    private void changedNow(){if(output!=null)output.refreshPermission();ui.removeCallbacks(update);pending=true;ui.post(update);}
    private void count(String e){
        Integer count=counts.get(e);
        if(count!=null){counts.put(e,count+1);return;}
        if(e!=null && counts.size()<144 && e.matches("[A-Z0-9_]{1,42}"))counts.put(e,1);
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
            .setContentTitle("CubeBridge · "+order+"×"+order+" "+(solo?"单机跟转":name(brand)+" → "+name(app)))
            .setContentText(recovering?"正在重新读取实体图案，请短暂停手":ready?("SUBSCRIBED".equals(stage)?"平板已订阅，正在转译":solo?"实体已同步，正在读转动":"实体已同步，打开控制台查看平板连接"):"正在查找或连接实体魔方")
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
        if(running||(size==2 && b.equals(a))||!InputProfile.route(size,b,a)||!("A".equals(p)||"B".equals(p)))return;
        if(!brand.equals(b)||!app.equals(a)||order!=size)packetsArmed=false;
        brand=b;app=a;profile=p;order=size;saveChoice();
        phase="IDLE";detail="";outDetail="";stage="OFF";alias="";resetMessage="";notice="";
        changedNow();
    }
    private void deviceReset(){
        qyResyncs=qyUncertain=qyTurnAcks=qyRechecks=0;
        linkReport.reset();previousGan=priorMatch=pendingRename="";multiPackets=extraMoves=0;
        keepName=directVerified=serviceFirst=false;
        directLayouts=0;directReport="";discoveryRevision++;
        autoBase=null;triedOtherService=false;
        ganReuse=lastReuse=ganStale=ganVerified=ganRemember=false;
        meter=new TurnMeter();wcu=new WcuLink();myCommands=qyHello=qyQueries=qyAcks=qyOther=currentMtu=0;
        devices.clear();selected="";ready=false;level=-1;cube=null;
        clearGanFrames();ganStateAsked=ganStateSent=false;
        ganBadLength=ganSyncs=ganControls=0;lastGanSync=ganTicket=0;ganBound=ganLastBound=false;
        clearCheck();turns=tx=linkMoves=ganCommands=ganInvalid=0; history.clear();gate.invalidate();waitingForQuiet=false;quietTicket++;writing=recovering=false;rawCube=baseline=null;
    }
    private void prepareMode(boolean local) {
        liveModel=null;
        lastClose=stopWarning=carryStyle=closeState="";my3Clock=0;
        qyHistoryUsed=qyHistoryChoice;
        solo=local;fast=order==3 && !local && speedChoice && !scFour();
        verifier=order==3 && local && !brand.equals(app)?new LocalCheck(app,outputProfile()):null;
        reportOrder=order;sourceOfReport=brand;targetOfReport=local?(brand.equals(app)?"local":"local/"+app):app;profileOfReport=order==2?"G2M":app.equals("gan")&&!brand.equals(app)?
                (scFour()?"GAN Gen4 (i4)":scI3()?"GAN Gen2 (i3)":"GAN Gen2 (iCarry)"):local||!app.equals("moyu")?"":profile;
    }
    // Session state is main-thread only. The recording is RAM-only and survives
    // service rebinds in this process until the user erases or replaces it.
    private static PacketTrace lastPackets;
    private PacketTrace recording,finishing,reportPackets;
    private boolean packetsArmed;
    boolean canArmPackets(){
        return !running && !destroying && pendingStops==0 && scTarget() &&
                (lastPackets==null || lastPackets.complete());
    }
    boolean armPackets(PacketTrace previous){
        if(!canArmPackets() || lastPackets!=previous)return false;
        packetsArmed=true;changedNow();return true;
    }
    void disarmPackets(){packetsArmed=false;changedNow();}
    boolean packetsArmed(){return packetsArmed;}
    static PacketTrace lastPackets(){return lastPackets;}
    boolean clearPackets(PacketTrace selected){
        if(selected==null || selected!=lastPackets || !selected.complete())return false;
        selected.erase();lastPackets=null;
        if(reportPackets==selected)reportPackets=null;
        changedNow();return true;
    }
    int markAttempt(){
        return recording==null || !running?0:recording.mark(SystemClock.elapsedRealtime());
    }
    String packetMode(){
        if(packetsArmed)return "armed";
        if(recording!=null)return "active";
        if(lastPackets!=null)return lastPackets.complete()?"ready":"waiting";
        return canArmPackets()?"off":"";
    }
    private void startPackets(boolean local){
        reportPackets=null;
        boolean start=packetsArmed && !local && canArmPackets();
        packetsArmed=false;
        if(!start)return;
        if(lastPackets!=null)lastPackets.erase();
        recording=reportPackets=lastPackets=new PacketTrace(started,Build.VERSION.SDK_INT,"moyu".equals(brand));
    }
    private void sealPackets(){
        if(finishing==null || pendingStops!=0)return;
        finishing.finish(SystemClock.elapsedRealtime());finishing=null;
        if(!destroying)changedNow();
    }

    private int pendingStops,waitingOutput=-1;
    private boolean destroying,manualStop;
    private String lastClose="",stopWarning="",carryStyle="",closeState="";
    private long my3Clock;
    private boolean carryRoute(){
        return scTarget() && "moyu".equals(brand) && !scFour() && !scI3();
    }
    private boolean boardChoice(){return prefs.getBoolean("my3.carry.board27",true);}
    void carryStyle(String value){
        if(running || !carryRoute() || (!"board".equals(value) && !"compat".equals(value)))return;
        prefs.edit().putBoolean("my3.carry.board27","board".equals(value)).apply();
        changedNow();
    }
    private void releaseFinished(){
        if(pendingStops>0)--pendingStops;
        if(pendingStops!=0)return;
        sealPackets();
        if(destroying){if(radioThread!=null)radioThread.quitSafely();return;}
        if(!running){stopSelf();return;}
        int token=waitingOutput;
        waitingOutput=-1;
        if(token==revision)openOutput();
    }
    private String stopResult(String code){
        String result;
        if(code.startsWith("ACK_"))result="转译已停，安卓已报告目标设备断开。";
        else if(code.startsWith("NO_ACCESS"))result="转译已停。只看到蓝牙连接，没有确认对端访问本服务。";
        else if(code.startsWith("NO_LINK"))result="转译已停。停止时没有正在使用本服务的目标设备。";
        else if(code.startsWith("TIMEOUT"))result="转译已停，目标断开未确认。请在原版 App 断开并刷新设备页。";
        else result="转译已停，目标断开未确认。请检查蓝牙权限和原版设备页。";
        if(code.endsWith("_PROFILE_LINK")){
            result=code.startsWith("ACK_")?"转译已停，安卓已报告断开，但系统仍显示该设备有连接。":
                    "转译已停，目标断开未确认，系统仍显示该设备有连接。";
            result+="请在原版 App 断开并刷新。";
        }
        if(code.contains("_CLEANUP_ERROR"))result+=" 本机清理异常，请核对蓝牙。";
        return result;
    }
    private String profileResult(String code){
        if(!code.contains("_PROFILE_"))return "";
        String detail=code.endsWith("_LINK")?"仍有连接":code.endsWith("_CLEAR")?"未见连接":
                code.endsWith("_BUSY")?"状态切换中":"读取失败";
        return "\n清理前系统 GATT 服务端  "+detail+"（同一设备，可能涉及其他应用）";
    }
    private G2mSession g2m;
    private final ArrayDeque<String> g2mLog=new ArrayDeque<>();
    private void logTwo(String line) {
        if(line.isEmpty())return;
        if(g2mLog.size()>=36)g2mLog.removeFirst();
        g2mLog.addLast(((SystemClock.elapsedRealtime()-started)/1000)+"s  "+line);
    }
    void clearG2m(String token){
        if(order!=2 || !Integer.toString(generation).equals(token))return;
        g2mLog.clear();changedNow();
    }
    private String twoName(){
        boolean gan="gan".equals(brand);
        return G2mHost.alias(G2mHost.identity(this,gan),gan);
    }
    String temporaryAliasFor(String id){
        Nearby.Row row=devices.find(id);
        if(!running || solo || order!=2 || !"SCAN".equals(phase) || row==null ||
                !row.connectable || !row.model.matches(brand,2))return "";
        String chosen=twoName();
        try { if(chosen.equals(getSystemService(BluetoothManager.class).getAdapter().getName()))return ""; }
        catch(RuntimeException denied){ /* no rename without approval */ }
        return chosen;
    }
    private void startTwo(Physical.Pick pick,String approved){
        final boolean gan="gan".equals(brand);
        final int ticket=generation;
        final byte[] id=G2mHost.identity(this,gan);
        final String name=G2mHost.alias(id,gan);
        alias=solo?"":name;
        logTwo(gan?"GAN 251 UI · G2M Bridge V1.1":"威魄 V5 AI · G2M 反向适配");
        final long until=SystemClock.elapsedRealtime()+5500;
        Runnable prepare=new Runnable(){
            @Override public void run(){
                if(!running || ticket!=generation || g2m!=null)return;
                try{
                    BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();
                    long now=SystemClock.elapsedRealtime();
                    if(pendingStops>0 || (!solo && !leaseActive && tempName.pending())){
                        if(now>=until){fail("请等待蓝牙释放并核对手机原名，再重新搜索。");return;}
                        detail="正在等待上次连接释放…";changed();ui.postDelayed(this,200);return;
                    }
                    if(!solo && !name.equals(adapter.getName())){
                        if(!leaseActive){
                            if(!name.equals(approved) || !tempName.begin(name)){
                                fail("未能临时使用 "+name+"，请检查附近设备权限，或在蓝牙设置里修改后重试。");return;
                            }
                            leaseActive=true;nameDeadline=now+4500;nameEpoch++;
                            nameStatus="正在等待手机确认临时蓝牙名…";changed();
                        }
                        if(now>=nameDeadline){fail("手机未确认临时蓝牙名，请检查蓝牙设置后重试。");return;}
                        ui.postDelayed(this,160);return;
                    }
                    if(leaseActive){
                        nameDeadline=0;
                        nameStatus="正在临时使用魔方名称，停止时会尝试恢复手机原名。";
                    }
                    nameOkay=!solo;
                    detail="正在连接所选二阶魔方…";
                    g2m=new G2mSession(getApplicationContext(),adapter,radioHandler().getLooper(),id,name,solo,gan,
                            (kind,value)->ui.post(()->{
                                if(running && ticket==generation && g2m!=null)eventTwo(kind,value);
                            }));
                    g2m.start(pick.result,pick.advertised,pick.name);
                    changedNow();
                }catch(RuntimeException denied){fail("启动二阶连接失败，请核对附近设备权限和蓝牙开关。");}
            }
        };
        prepare.run();
    }
    private void eventTwo(String type,String text){
        count("G2M_"+type);
        if("SUB".equals(type)||"UNSUB".equals(type)||"DOWN".equals(type)||"PEER".equals(type)
                ||"READY".equals(type)||"RECONNECT".equals(type))clearCheck();
        if("GAP".equals(type)||"REFRESH_CHANGED".equals(type))
            four.interrupted("二阶图案出现变化，先核对实物和原版画面。");
        if((gate.pending || waitingForQuiet) && ("MOVE".equals(type) || "GAP".equals(type) || "REFRESH_CHANGED".equals(type) ||
                "READY".equals(type) || "RECONNECT".equals(type) || "DOWN".equals(type) ||
                "UNSUB".equals(type) || "SUB".equals(type)))
            cancelReset("魔方已转动或连接有变化，请重新发起同步。");
        switch(type){
            case "SYNC_REQUEST":
                if(g2m!=null && Long.toString(g2m.stamp()).equals(text))requestReset(false);
                return;
            case "SYNC_REJECTED":
                logTwo("未识别为完整的复原请求，未写回实体。");changed();return;
            case "REFRESH_CHANGED":
                cube=Cube.fromPocket(text);history.clear();
                notice="已根据实体回读更新图案，请核对两端。";changedNow();return;
            case "SNAPSHOT":
                cube=Cube.fromPocket(text);four.snapshot(cube);history.clear();changed();return;
            case "SYNC_OK":case "SYNC_FAILED":
                if(!writing || !Long.toString(gate.id).equals(text))return;
                writing=false;
                boolean verified="SYNC_OK".equals(type) && cube!=null && cube.solved();
                resetMessage=verified?"实体回读已确认复原。":"未确认复原。请检查实体与两端图案，停手两秒后再试。";
                logTwo(resetMessage);
                count(verified?"RESET_CONFIRMED":"RESET_UNVERIFIED");
                trace(verified?"RESET_CONFIRMED":"RESET_UNVERIFIED");
                changedNow();return;
            case "GAP":
                if(!"gan".equals(brand)){recovering=true;detail="正在重读二阶图案。";}
                changed();return;
            case "MOVE":
                if(!writing && "实体回读已确认复原。".equals(resetMessage))resetMessage="";
                turns++;lastTurn=SystemClock.elapsedRealtime();meter.received(lastTurn,1);
                cube=Cube.fromPocket(text);observedTurn(-1,-1);changed();return;
            case "TX":linkMoves++;tx++;localCallback();changed();return;
            case "BATTERY":
                try{level=Integer.parseInt(text);}catch(NumberFormatException ignored){}
                changed();return;
            case "LOG":logTwo(text);changed();return;
            case "READY":
                quietSince=SystemClock.elapsedRealtime();
                ready=true;recovering=false;phase="RUN";detail="二阶跟转已就绪";
                if(!solo && stage.equals("OFF"))stage="STARTING";
                cube=Cube.fromPocket(text);
                prefs.edit().putString(Nearby.pairKey(brand,2),selected).apply();
                notice="";logTwo("实体已就绪，转动魔方可检查步数。");break;
            case "ADV":
                if(!stage.equals("SUBSCRIBED") && !stage.equals("CONNECTED"))stage="ADVERTISING";
                namedAdv=true;outDetail="";logTwo("已开启二阶广播。");break;
            case "PEER":stage="CONNECTED";logTwo("另一台设备已连接，等待订阅。");break;
            case "SUB":
                stage="SUBSCRIBED";seenPhone=true;notice="";outDetail="";
                logTwo("目标 App 已订阅。");break;
            case "UNSUB":
                stage="CONNECTED";logTwo("目标 App 已取消订阅。");break;
            case "DOWN":
                stage="STARTING";notice="实体仍连接时，可在目标 App 刷新列表后重连。";
                logTwo("另一台设备已断开，等待重新连接。");
                if(seenPhone)saveDrop("目标 App 连接已断开");break;
            case "RECONNECT":
                if(writing)cancelReset("实体连接变化，写回结果未知，请核对实物。");
                ready=false;recovering=true;phase="RECONNECT";detail="正在重连所选魔方…";
                logTwo(detail);break;
            case "ERROR":
                trace("G2M_ERROR");logTwo(text);
                if(seenPhone)saveDrop("二阶连接异常");
                fail(text);return;
            default:return;
        }
        trace("G2M_"+type);notifyState();changed();
    }
    void scan(boolean local){
        if(running || (!local && brand.equals(app)))return;
        g2mLog.clear();
        deviceReset();motion.entered("",false);counts.clear();phases.clear();seenPhone=namedAdv=false;
        if(!tempName.pending())nameStatus="";
        prepareMode(local);
        started=SystemClock.elapsedRealtime();lastTurn=lastQuery=quietSince=0;
        startPackets(local);
        running=true;stage="OFF";phase="SCAN";outDetail=detail=alias=notice=resetMessage="";
        final int session=++generation;
        try{
            foreground();
            if(!local)proposeName();
            input=new Physical(this,new Physical.Listener(){
                private boolean live(){return generation==session&&running;}
                @Override public boolean checkBeforeResync(){return live() && order==3;}
                @Override public void onIdentity(String protocol,boolean ad) {
                    if(!live())return;
                    if(recording!=null)recording.note(SystemClock.elapsedRealtime(),"INPUT_READY","advertised="+(ad?1:0));
                    motion.entered(protocol,ad);
                    trace(ad?"INPUT_ADV_ID":"INPUT_FALLBACK_ID");
                    changed();
                }
                @Override public void onHardware(String text,int flag){
                    if(!live())return;
                    motion.hardware(text,flag);changed();
                }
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
                            endInputReport();
                            if(recovering) notice="";
                            recovering=false;
                            ready=false;closeOutput();cube=rawCube=null;level=-1;my3Clock=0;
                            if(baseline!=null) resetMessage="上次校准已结束，重连后请重新核对。";
                            else if("实体回读已确认复原。".equals(resetMessage)) resetMessage="";
                            baseline=null;
                        }
                        if(writing)cancelReset("实体连接变化，写回结果未知，请核对实物。");
                        else if(gate.pending || waitingForQuiet)cancelReset("实体连接已变化，已取消同步。");
                    }
                    if(p.equals("ERROR")){fail(detail);return;}
                    notifyState();changed();
                }
                @Override public void onState(Cube s,int battery){
                    if(!live()||s==null)return;
                    if(battery>=0 && battery<=100)level=battery;
                    boolean first=!ready;
                    if(s.order!=order){fail("魔方阶数与当前模式不符。");return;}
                    if(first)quietSince=SystemClock.elapsedRealtime();
                    if(first){prefs.edit().putString(Nearby.pairKey(brand,order),selected).apply();trace("STATE_READY");notice="";}
                    ready=true;phase="RUN";rawCube=s.copy();cube=s.relativeTo(baseline);four.snapshot(cube);count("SNAPSHOT");
                    boolean resumed=recovering;
                    if(recovering){
                        recovering=false;
                        history.clear();
                        lastTurn=SystemClock.elapsedRealtime();
                        notice="已在原连接上更新图案。漏掉的动作未计入步数，请核对两端。";
                    }
                    if(verifier!=null)verifier.seed(cube,level);
                    if(!solo){
                        if((first || resumed) && output==null)prepareOutput();
                        else if(output!=null)output.state(cube.copy(),level);
                    }
                    if(first || resumed)notifyState();changed();
                }
                @Override public void onHistory(int additional){
                    if(!live() || additional<=0)return;
                    multiPackets++;extraMoves+=additional;
                    count("IN_MULTI_MOVE");
                }
                @Override public void onMove(int face,int turn,long ms){
                    if(!live()||!ready||cube==null||face<0||face>5||turn<0||turn>2)return;
                    if(gate.pending || waitingForQuiet)cancelReset("魔方已转动，请重新发起同步。");
                    else if(!writing)resetMessage="";
                    lastTurn=SystemClock.elapsedRealtime();turns+=turn==1?2:1;
                    meter.received(lastTurn,turn==1?2:1);
                    if(recording!=null)recording.note(lastTurn,"INPUT_MOVE","face="+"URFDLB".charAt(face)+
                            " quarter="+(turn+1)+" total="+turns);
                    rawCube.move(face,turn);cube.move(face,turn);observedTurn(face,turn);
                    if(history.size()==9)history.removeFirst();
                    history.addLast("URFDLB".substring(face,face+1)+(turn==1?"2":turn==2?"′":""));
                    if(verifier!=null)verifier.verify(face,turn,ms,cube);
                    if(output!=null)output.move(face,turn,ms);
                    if("moyu".equals(brand))my3Clock=Math.max(0,ms);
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
                    if("SNAPSHOT_RECHECK".equals(code)){
                        if("SUBSCRIBED".equals(stage))qyRechecks++;
                        trace("IN_"+code);
                    }
                    if("RESYNC_START".equals(code)){
                        four.interrupted("正在重读图案，请等待同步再试。");
                        recovering=true;
                        if(gate.pending || waitingForQuiet)cancelReset("实体状态正在核对，已取消复原请求。");
                        if(output!=null)output.pauseForState();
                        notice="正在原连接上重新读取三阶图案，请短暂停手。";
                        notifyState();
                    }
                    if("INPUT_SLICE".equals(code))notice="遇到未支持的中层动作，已暂停并尝试重新同步。";
                    if("STATE_MISMATCH".equals(code))notice="状态有差异，已暂停并尝试重新读取实体。";
                    if("RESET_OK".equals(code)&&writing){
                        if(output!=null)output.confirmReset();
                        writing=false;resetMessage="实体回读已确认复原。";count("RESET_CONFIRMED");trace("RESET_CONFIRMED");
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
        String target=row.model.order==2?("gan".equals(row.model.brand)?"moyu":"gan"):row.model.target(brand,app);
        if(!InputProfile.route(row.model.order,row.model.brand,target) ||
                (!solo && row.model.brand.equals(target)))return;
        if(recording!=null && (!brand.equals(row.model.brand)||order!=row.model.order||!app.equals(target))){
            recording.note(SystemClock.elapsedRealtime(),"ROUTE_CHANGE","");
            recording.finish(SystemClock.elapsedRealtime());recording=reportPackets=null;
        }
        brand=row.model.brand;order=row.model.order;app=target;
        devices.changedRoute();
        saveChoice();
        prepareMode(solo);
        if(!solo)proposeName();
        trace("SWITCH_ROUTE");
        detail="组合已切换，请核对名称和尾号，再点连接。";
        notifyState();changedNow();
    }
    void connect(String token,String approved){
        if(!running || input==null || !phase.equals("SCAN") || !selected.isEmpty())return;
        Nearby.Row row=devices.find(token);
        if(row==null || !row.connectable || !row.model.matches(brand,order))return;
        selected=row.address;phase="CONNECT";detail="正在连接所选魔方…";
        if(order==2){
            Physical.Pick pick=input.takeTwo(selected,brand);
            if(pick==null){fail("魔方信息已变化，请重新搜索。");return;}
            input=null;
            startTwo(pick,approved);return;
        }
        try{input.connect(selected,brand,order,!solo&&"moyu".equals(app));}catch(RuntimeException ex){fail("实体连接中断，请停止后重试。");}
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
            alias=order==2?twoName():port(nullListener()).suggestedName(app,outputProfile());
            BluetoothManager m=getSystemService(BluetoothManager.class);
            nameOkay=alias.equals(m.getAdapter().getName());
        }catch(RuntimeException ignored){nameOkay=false;}
    }
    private static OutputPort.Listener nullListener(){
        return new OutputPort.Listener(){
            public void onPhase(String p,String i){} public void onEvent(String e){}
            public void onReset(){} public void onQuery(){}
        };
    }
    String previewName(){
        if(alias.isEmpty())alias=order==2?twoName():port(nullListener()).suggestedName(app,outputProfile());
        return alias;
    }
    // Resolve one service before advertising. A sensor sample cannot delay it,
    // change the advertised model, or switch the characteristic during a link.
    private void prepareOutput(){openOutput();}
    private void openOutput(){
        if(order!=3||solo||!ready||!running||recovering||output!=null)return;
        if(pendingStops>0){
            waitingOutput=revision;stage="STARTING";outDetail="正在结束上一次连接…";changed();return;
        }
        waitingOutput=-1;
        if(liveModel==null){
            liveModel=MotionRoute.choose(app,profile,ganMode(),false);
            if(scTarget() && "auto".equals(ganMode())){
                autoBase=liveModel;
                if(preferFour(autoBase)){
                    liveModel=GanBridge.FOUR;fast=false;
                    trace("OUT_GAN_AUTO_MODEL");
                }
            }
            profileOfReport=MotionRoute.label(app,liveModel);
            trace("OUTPUT_TURNS_ONLY");
        }
        namedAdv=ganBound=ganReuse=ganVerified=ganRemember=directVerified=false;ganTicket=0;
        final String key=scTarget()?broadcastKey():null;
        if(key!=null){
            // Resolve the actual output profile first. Do not register or emit
            // an anonymous advertiser while a rename decision is pending.
            proposeName();
            if(!nameOkay && !keepName){
                stage="NAME";outDetail="确认名称后，再在魔方星球里搜索。";
                trace("NAME_WAIT");
                notifyState();changedNow();return;
            }
            if(directLayouts==0)serviceFirst=prefs.getBoolean(key+".layout23",false);
        }
        final int token=++revision;
        stage="STARTING";outDetail="正在建立平板端服务…";
        try {
            final boolean board=carryRoute() && boardChoice();
            carryStyle=carryRoute()?(board?"开发板顺序":"兼容补图"):"";
            if(!carryStyle.isEmpty())trace(board?"CARRY_BOARD":"CARRY_COMPAT");
            final PacketTrace runLog=recording;
            output=livePort(new OutputPort.Listener(){
                @Override public PacketTrace packetTrace(){return runLog;}
                @Override public boolean carryBoard(){return board;}
                @Override public long carryOriginMs(){return my3Clock;}
                private boolean closeStuck;
                private boolean live(){return token==revision&&running&&ready;}
                @Override public byte[] savedBroadcast(){
                    return key==null?null:RelayService.this.savedBroadcast(key);
                }
                @Override public void onSavedBroadcast(byte[] value){
                    if(!live() || key==null || !scTarget() || !key.equals(broadcastKey()))return;
                    if(value==null){
                        boolean consent=prefs.getBoolean(key+".rename",false);
                        clearSaved();
                        // A different observation must qualify all over again.
                        if(consent)pendingRename=key;
                        ganStale=true;trace("OUT_GAN_EXPIRED");
                    }
                    else if(BroadcastLease.valid(value)){
                        SharedPreferences.Editor editor=prefs.edit().putString(key,BroadcastMatch.format(value));
                        if(key.equals(pendingRename))editor.putBoolean(key+".rename",true);
                        editor.apply();pendingRename="";
                        ganStale=false;count("OUT_GAN_SAVED");trace("OUT_GAN_SAVED");
                    }
                    changed();
                }
                @Override public boolean serviceFirst(){return key!=null && RelayService.this.serviceFirst;}
                @Override public int previousLayouts(){return key==null?0:directLayouts;}
                @Override public boolean qiyiHistory(){return qyHistoryUsed;}
                @Override public boolean fastMode(){return fast;}
                @Override public void onAddressWindow(long ticket){
                    if(live()){ganTicket=ticket;changed();}
                }
                @Override public void onTraffic(int pendingTurns,int batch,long wait,long ack){
                    if(!live())return;
                    meter.output(pendingTurns,batch,wait,ack);
                    if(batch>1)count("OUT_PACKED");
                    if(wait>=200)count("OUT_WAIT_200MS");
                    if(wait>=500 && counts.getOrDefault("OUT_WAIT_500MS",0)==0)trace("OUT_WAIT_500MS");
                    if(wait>=500)count("OUT_WAIT_500MS");
                    if(ack>=120)count("OUT_CALLBACK_120MS");
                    if(pendingTurns==0 || batch>0)changed();
                }
                @Override public void onPhase(String p,String info){
                    if(!live())return;
                    if(!p.equals(stage)){clearCheck();trace("OUT_"+p);}
                    stage=p;outDetail=info==null?"":info;
                    if(!"SUBSCRIBED".equals(p))directVerified=false;
                    if("SUBSCRIBED".equals(p))seenPhone=true;
                    if(("ADVERTISING".equals(p)||"ERROR".equals(p))&&(waitingForQuiet || (gate.pending&&!gate.phone)))
                        cancelReset("平板已断开，未发送同步。");
                    if(closeStuck && "ERROR".equals(p)) {
                        closeStuck=false;
                        ui.post(()->{if(live() && "ERROR".equals(stage))retryOutput();});
                    }
                    notifyState();changed();
                }
                @Override public void onEvent(String e){
                    if(!live())return;
                    count("OUT_"+e);linkReport.event(e);
                    if(runLog!=null && ("ADV_ERROR".equals(e)||"ADV_TIMEOUT".equals(e)||"ADV_RETRY".equals(e)||
                            "TX_TIMEOUT".equals(e)||"TX_ERROR".equals(e)||"QUEUE_FULL".equals(e)||
                            "GAN_FRAME_REJECTED".equals(e)||"MTU_SMALL".equals(e)))
                        runLog.note(SystemClock.elapsedRealtime(),e,"");
                    if("UNSUBSCRIBE".equals(e)||"PEER_DOWN".equals(e))clearCheck();
                    if("TX_ERROR".equals(e)||"TX_TIMEOUT".equals(e)||"QUEUE_FULL".equals(e))
                        four.interrupted("蓝牙发送遇到异常，请等连接稳定后再试。");
                    if("GAN_EXCHANGE".equals(e) || "MY32_EXCHANGE".equals(e) || "GAN_CHECK_NEEDED".equals(e)
                        || "GAN_HISTORY_QUERY".equals(e) &&
                        counts.getOrDefault("OUT_GAN_HISTORY_QUERY",0)==1)trace("OUT_"+e);
                    if("SUBSCRIBE".equals(e)){
                        clearCheck();motion.unsubscribe();meter.subscribe();clearGanFrames();
                        if(scTarget())ganPort=scFour()?"i4 · FFF6":(scI3()?"i3":"iCarry")+" · 28BE4CB6";
                    }
                    if("GAN_POWER_QUERY".equals(e))ganPowerQueries++;
                    if("GAN_FRAME_REJECTED".equals(e)){ganRejects++;trace("OUT_"+e);}
                    if(wcuTarget()){
                        wcu.event(e,SystemClock.elapsedRealtime(),turns,linkMoves);
                        if("PREVIOUS_TX_TIMEOUT".equals(e))trace("OUT_"+e);
                        if("MY32_REQUEST".equals(e))myCommands++;
                        if("CLOSE_TIMEOUT".equals(e))closeStuck=true;
                        if(e.startsWith("PEER_STATUS_") || e.startsWith("TX_CALLBACK_") ||
                           e.startsWith("ADV_STATUS_") || "ADV_RESTART".equals(e) || "ADV_TIMEOUT".equals(e) ||
                           "ADV_RETRY".equals(e) || "SUBSCRIBE_TIMEOUT".equals(e) ||
                           "UNSUBSCRIBE".equals(e) || "PEER_REQUEST_CLOSE".equals(e) ||
                           "TX_SLOW".equals(e) || "TX_TIMEOUT".equals(e) || "CLOSE_TIMEOUT".equals(e) ||
                           "RESPONSE_FAIL".equals(e) || "LOCAL_CLOSE".equals(e) ||
                           "QUEUE_HIGH".equals(e) || ("TX_REJECT".equals(e)&&counts.getOrDefault("OUT_TX_REJECT",0)==1))
                            trace("OUT_"+e);
                    }
                    if("TX".equals(e))tx++;
                    if("ADV_OK".equals(e)||"ADV_NO_NAME".equals(e)){
                        ganBound=ganReuse=ganVerified=ganRemember=false;
                        namedAdv="ADV_OK".equals(e);
                        trace("OUT_"+e);
                    }
                    if("GAN_NAME_FIRST".equals(e) || "GAN_SERVICE_FIRST".equals(e)){
                        serviceFirst="GAN_SERVICE_FIRST".equals(e);
                        directLayouts|=serviceFirst?2:1;
                        discoveryRevision++;trace("OUT_"+e);
                    }else if("GAN_NEXT_LAYOUT".equals(e) || "GAN_DIRECT_RESUME".equals(e) ||
                            "GAN_SIZE_RETRY".equals(e)){
                        discoveryRevision++;trace("OUT_"+e);
                    }
                    if(e.startsWith("MTU_") && e.length()>4 && Character.isDigit(e.charAt(4))){
                        currentMtu=Integer.parseInt(e.substring(4));
                    }
                    if("QY_RESYNC".equals(e)){qyResyncs++;trace("OUT_"+e);}
                    if("QY_TURN_UNCERTAIN".equals(e)){qyUncertain++;trace("OUT_"+e);}
                    if("QY_EARLY_TURN".equals(e) || "QY_BACKLOG".equals(e) && counts.getOrDefault("OUT_"+e,0)==1)
                        trace("OUT_"+e);
                    if("QY_HELLO".equals(e) && ++qyHello==1)trace("OUT_QY_FIRST_HELLO");
                    if("QY_STATE_QUERY".equals(e) && ++qyQueries==1)trace("OUT_QY_FIRST_QUERY");
                    if("QY_TURN_ACK".equals(e))qyTurnAcks++;
                    if("QY_ACK".equals(e) && ++qyAcks==1)trace("OUT_QY_FIRST_ACK");
                    if("QY_REQUEST".equals(e) || "QY_SYNC_REQUEST".equals(e))qyOther++;
                    if("SUBSCRIBE".equals(e)){
                        qyResyncs=qyUncertain=qyTurnAcks=qyRechecks=myCommands=qyHello=qyQueries=qyAcks=qyOther=0;
                        if(wcuTarget())trace("OUT_SUBSCRIBE");
                        linkMoves=ganCommands=ganInvalid=ganBadLength=0;
                        ganStateSent=ganStateAsked=false;
                        ganSyncs=ganControls=0;ganLastBound=ganBound;lastReuse=ganReuse;
                        ganVerified=false;
                        directVerified=false;
                        if(scTarget()){
                            priorMatch=ganBound?"本次核对":ganReuse?"自动沿用":"默认";
                            directReport=ganBound || ganReuse ? "使用核对记录" :
                                namedAdv?"直连，待检查查询与回执":"未带建议名";
                        }
                        if("gan".equals(app))trace("OUT_GAN_SUBSCRIBE");
                    }
                    if("GAN_ADDRESS_SET".equals(e)){
                        ganBound=true;
                        ganStale=ganReuse=ganVerified=false;
                        trace("OUT_GAN_ADDRESS_SET");
                    }
                    if("GAN_REUSE".equals(e) || "GAN_RESUME".equals(e)){
                        ganBound=ganVerified=false;ganReuse=true;trace("OUT_"+e);
                    }
                    if("GAN_REUSE_OK".equals(e)){ganVerified=true;trace("OUT_"+e);}
                    if("GAN_CONTINUE".equals(e)){
                        ganBound=ganRemember=true;ganReuse=ganVerified=false;trace("OUT_"+e);
                    }
                    if("GAN_REUSE_STALE".equals(e) || "GAN_SET_FALLBACK".equals(e))trace("OUT_"+e);
                    if("GAN_ADDRESS_FAILED".equals(e))trace("OUT_GAN_ADDRESS_FAILED");
                    if("GAN_CONTROL".equals(e) && ++ganControls==1)trace("OUT_GAN_CONTROL");
                    if("GAN_STATE_REPLY_OK".equals(e) && linkReport.stateReplyOk==1)trace("OUT_GAN_STATE_REPLY_OK");
                    if("GAN_STATE_TX".equals(e)){ganStateSent=true;trace("OUT_GAN_STATE_TX");}
                    if("GAN_STATE_QUERY".equals(e) && !ganStateAsked){ganStateAsked=true;trace("OUT_GAN_STATE_QUERY");}
                    if("GAN_BAD_LENGTH".equals(e) && ++ganBadLength==1)trace("OUT_GAN_BAD_LENGTH");
                    if("GAN_BASELINE".equals(e))trace("OUT_GAN_BASELINE");
                    if("MOVE_TX".equals(e)){
                        localCallback();
                        if(++linkMoves==1)trace("OUT_FIRST_MOVE_TX");
                        if(key!=null && !directVerified)recordDirect();
                    }
                    if("GAN_REQUEST".equals(e) && ++ganCommands==1)trace("OUT_FIRST_GAN_REQUEST");
                    if("RX_INVALID".equals(e) && ++ganInvalid==1)trace("OUT_FIRST_RX_INVALID");
                    if("TX_ERROR".equals(e) || "QUEUE_FULL".equals(e) || "PEER_DOWN".equals(e))trace("OUT_"+e);
                    if(("UNSUBSCRIBE".equals(e)||"PEER_DOWN".equals(e))&&(waitingForQuiet || (gate.pending&&!gate.phone)))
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
                    if(!live()||writing||gate.pending||waitingForQuiet)return;
                    requestState(false);
                }
                @Override public void onGanFrame(GanBridge.Notification f){
                    if(live() && scTarget()){countGanFrame(f);changed();}
                }
                @Override public void onPower(){
                    if(live() && ready && !recovering && input!=null && !writing && !gate.pending &&
                       !waitingForQuiet && input.requestPower())count("POWER_REQUEST");
                }
            });
            alias=output.suggestedName(app,outputProfile());
            nameOkay=alias.equals(getSystemService(BluetoothManager.class).getAdapter().getName());
            output.start(app,outputProfile(),cube.copy(),level);
        }catch(RuntimeException e){closeOutput();stage="ERROR";outDetail="广播未能启动，请核对权限与手机支持情况。";}
        changed();
    }
    void retryOutput(){
        if("NAME".equals(stage) && scTarget()){
            if(!leaseActive && !tempName.pending())promptGeneration=-1;
            openOutput();return;
        }
        if(order!=3||!running||solo||!ready||recovering||gate.pending||writing||stage.equals("SUBSCRIBED"))return;
        reopen();
    }
    boolean canRestartWcu(String ticket){
        return order==3 && running && wcuTarget() && ready && !recovering && !writing && !gate.pending &&
                "SUBSCRIBED".equals(stage) && !ticket.isEmpty() && ticket.equals(wcu.ticket(generation,revision));
    }
    void restartWcu(String ticket){
        if(!canRestartWcu(ticket))return;
        trace("OUT_MANUAL_RESTART");count("OUT_MANUAL_RESTART");
        wcu.event("MANUAL_RESTART",SystemClock.elapsedRealtime(),turns,linkMoves);
        reopen();
    }
    private void reopen(){
        closeOutput();int token=revision;
        stage="STARTING";ui.postDelayed(()->{if(token==revision)openOutput();},700);notifyState();changed();
    }
    private void requestState(boolean manual){
        long n=SystemClock.elapsedRealtime();
        if(!ready||recovering||input==null||writing||gate.pending||waitingForQuiet||n-lastQuery<(manual?1500:4500)||n-lastTurn<(manual?200:850))return;
        lastQuery=n;input.query(!manual);count("STATE_REQUEST");changed();
    }
    private boolean canConfirm(){
        if(!running || !ready || recovering || cube==null)return false;
        return order==2 ? g2m!=null && g2m.stamp()==pocketStamp :
                rawCube!=null && input!=null && input.stable();
    }

    void requestReset(boolean manual){
        if(gate.pending || waitingForQuiet || writing)return;
        four.interrupted("复原请求中止了本轮核对。请对照两端图案，停手后重新开始。");
        if(order==2 && g2m!=null)pocketStamp=g2m.stamp();
        long clock=SystemClock.elapsedRealtime();
        long last=Math.max(lastTurn,quietSince);
        long remaining=ResetGate.QUIET-(clock-last);
        long reading=order==2 && g2m!=null ? g2m.quietDelay():0;
        remaining=Math.max(remaining,reading);
        // A restore tap often immediately follows the last turn. Defer the
        // confirmation, never the write. Further motion cancels this request.
        if((!manual || reading>0) && remaining>0 && ready && !recovering &&
                (manual || "SUBSCRIBED".equals(stage))){
            final long expected=++quietTicket;
            waitingForQuiet=true;
            resetMessage=reading>0?"正在核对上一次图案查询，请停手等待确认。":"目标 App 请求复原同步。请停手两秒，等待确认。";
            count("RESET_WAIT_QUIET");
            ui.postDelayed(()->{
                if(!waitingForQuiet || quietTicket!=expected)return;
                waitingForQuiet=false;
                if((!manual && !"SUBSCRIBED".equals(stage)) || !canConfirm()){
                    cancelReset("连接或图案已变化，请重新发起同步。");return;
                }
                requestReset(manual);
            },remaining+50);
            changedNow();return;
        }
        if(!gate.open(manual,clock,last,canConfirm(),"SUBSCRIBED".equals(stage))){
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
                "SUBSCRIBED".equals(stage),false);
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
        if(order==2)g2m.writeReset(req,pocketStamp,!gate.phone);
        else if(!input.reset()){cancelReset("实体暂时不能同步，未确认写入。");return;}
        ui.postDelayed(()->{
            if(req==gate.id&&writing)cancelReset("实体回读超时，请检查实际状态。");
        },7000);
        changedNow();
    }
    private void cancelReset(String message){
        if(order==2 && g2m!=null && !writing && (waitingForQuiet || !gate.phone) &&
           "SUBSCRIBED".equals(stage))g2m.dismissReset(pocketStamp);
        quietTicket++;waitingForQuiet=false;
        count(writing?"RESET_UNVERIFIED":"RESET_CANCELLED");
        gate.invalidate();writing=false;resetMessage=message;
        if(output!=null)output.cancelReset();changedNow();
    }
    private void closeOutput(){
        clearCheck();
        if(output!=null && ganReuse && scTarget() && "SUBSCRIBED".equals(stage) &&
                lastReuse && !ganVerified && hasSaved() &&
                linkReport.failedGanStart(ganCommands,ganControls,ganInvalid,ganBadLength)){
            clearSaved();ganStale=true;trace("OUT_GAN_EXPIRED");
        }
        revision++;waitingOutput=-1;OutputPort old=output;output=null;
        if(old!=null){
            final boolean reportStop=manualStop;
            final int token=revision,session=generation;
            final long began=SystemClock.elapsedRealtime();
            pendingStops++;
            java.util.function.Consumer<String> result=code->{
                if(reportStop && token==revision && session==generation && !running && !destroying){
                    long elapsed=Math.max(0,SystemClock.elapsedRealtime()-began);
                    trace("OUT_STOP_"+code);
                    notice=stopResult(code)+stopWarning;
                    lastClose=notice+"  "+elapsed+" ms · "+code+profileResult(code);
                    closeState=code.contains("_CLEANUP_ERROR")||code.endsWith("_PROFILE_LINK")?"warning":
                            code.startsWith("ACK_")?"ack":code.startsWith("NO_")?"idle":"warning";
                    if(observer==null)try{android.widget.Toast.makeText(this,notice,android.widget.Toast.LENGTH_LONG).show();}
                    catch(RuntimeException ignored){}
                    changedNow();
                }
                releaseFinished();
            };
            try{old.stopWithResult(result);}catch(RuntimeException error){result.accept("ERROR");}
        }
        stage="OFF";outDetail="";
    }
    private void end(){
        clearCheck();
        generation++;pendingRename="";gate.invalidate();waitingForQuiet=false;quietTicket++;rawCube=baseline=null;
        running=ready=writing=recovering=false;
        if(g2m!=null){
            G2mSession old=g2m;g2m=null;
            old.stop();
            pendingStops++;
            if(!radio.post(()->ui.post(this::releaseFinished)))releaseFinished();
        }
        if(recording!=null){
            recording.note(SystemClock.elapsedRealtime(),"STOP","inputSteps="+turns);
            finishing=recording;recording=null;
        }
        closeOutput();liveModel=null;Physical previous=input;input=null;
        sealPackets();
        if(previous!=null)try{previous.stop();}catch(RuntimeException ignored){}
        if(leaseActive || tempName.pending())restoreName();
        devices.clear();selected="";level=-1;cube=null;alias="";resetMessage="";
        stopForeground(STOP_FOREGROUND_REMOVE);
    }
    void stop(){
        if(!running){if(pendingStops==0)stopSelf();return;}
        boolean interrupted=writing;
        if(interrupted)trace("RESET_UNCONFIRMED");
        trace("STOP");
        manualStop=output!=null && order==3 && !solo;
        stopWarning=interrupted?" 复原写回结果未确认，请核对实物。":"";
        lastClose=manualStop?"转译已停，等待安卓报告目标设备断开。":"";
        closeState=manualStop?"waiting":"";
        notice=(manualStop?lastClose:"本机已停止。")+stopWarning;
        end();manualStop=false;phase="IDLE";detail="";
        // Stop can come from the notification while the activity is closed.
        if(interrupted)android.widget.Toast.makeText(this,notice,android.widget.Toast.LENGTH_LONG).show();
        if(pendingStops==0)stopSelf();
        changedNow();
    }
    private void fail(String msg){
        trace("END_ERROR");end();phase="ERROR";detail=msg;
        stopSelf();changedNow();
    }
    void refresh(){if(order==3 && running)requestState(true);changed();}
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
    private static final String LAST_DROP="two.lastDrop";
    String lastDrop(){return prefs.getString(LAST_DROP,"");}
    void clearDrop(){prefs.edit().remove(LAST_DROP).apply();changedNow();}
    private void saveDrop(String reason){
        if(order!=2 || solo)return;
        // Only the address-free summary. Never store device names, identifiers or payloads here.
        String date=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).format(new Date());
        prefs.edit().putString(LAST_DROP,date+"  "+reason+"\n"+report()).apply();
    }
    private void endInputReport(){
        if(wcuTarget())wcu.event("INPUT_CLOSED",SystemClock.elapsedRealtime(),turns,linkMoves);
    }
    String report(){
        StringBuilder s=new StringBuilder("CubeBridge Mobile 0.2.0-beta.28 · 本机诊断\n制作者：z的三次方\n");
        s.append("Android API ").append(Build.VERSION.SDK_INT).append("  蓝牙 ").append(capability(this)).append('\n');
        if(sourceOfReport==null)return s.append("还没有开始测试。\n").toString();
        s.append(reportOrder).append("×").append(reportOrder).append("  ").append(sourceOfReport).append(" → ").append(targetOfReport).append("   ").append(profileOfReport).append('\n');
        s.append("收取步数 ").append(turns).append("  通知次数 ").append(tx).append("  曾订阅 ").append(seenPhone?"是":"否").append('\n');
        s.append("复原同步　目标 App 请求 ").append(counts.getOrDefault("APP_RESET",0))
         .append(" 次，手机发起 ").append(counts.getOrDefault("PHONE_RESET",0))
         .append(" 次，实体回读确认 ").append(counts.getOrDefault("RESET_CONFIRMED",0))
         .append(" 次，取消 ").append(counts.getOrDefault("RESET_CANCELLED",0))
         .append(" 次，未确认 ").append(counts.getOrDefault("RESET_UNVERIFIED",0)).append(" 次\n");
        if(reportOrder==2){
            s.append("G2M Bridge V1.1 · 原作者 hjleva · 集成和反向适配 z的三次方\n")
             .append("转动回执 ").append(linkMoves).append("  峰值步速 ").append(meter.peakTps)
             .append("  仅面转动\n");
            for(String line:phases)s.append(line).append('\n');
            for(Map.Entry<String,Integer> e:counts.entrySet())s.append(e.getKey()).append("  ").append(e.getValue()).append('\n');
            return s.toString();
        }
        if(reportPackets!=null && reportPackets==lastPackets)s.append("逐包日志（整轮计数）  ")
            .append(reportPackets.brief()).append("\n原始字节仅在单独保存的 TXT 中。\n");
        if(!carryStyle.isEmpty())s.append("iCarry 发送方式  ").append(carryStyle).append('\n');
        if("gan".equals(targetOfReport)){
            s.append("主动读取  通知特征 ").append(counts.getOrDefault("OUT_GAN_VALUE_READ",0))
             .append(" 次，设备资料 ").append(counts.getOrDefault("OUT_GAN_DIS_READ",0)).append(" 次（本轮累计）\n");
        }
        if(!lastClose.isEmpty())s.append("停止结果  ").append(lastClose).append('\n');
        if(running&&!solo)s.append("四步核对  ").append(four.summary()).append("\n");
        s.append(meter.report(fast,targetOfReport.startsWith("local"),SystemClock.elapsedRealtime()));
        if(!targetOfReport.startsWith("local")){
            s.append("同步范围  面转动、图案与电量，不转译姿态\n");
            if(seenPhone)s.append("最近订阅 MTU ").append(currentMtu).append('\n');
            if("qiyi".equals(targetOfReport))s.append("最近订阅奇艺初始化 ").append(qyHello).append("，图案查询 ").append(qyQueries)
             .append("，确认 ").append(qyAcks).append("，其他请求 ").append(qyOther)
             .append("，未识别 ").append(ganInvalid).append("\n");
            if("qiyi".equals(targetOfReport) && seenPhone){
                s.append("奇艺最近订阅 · 逐步发送（每 90° 一包）").append(qyHistoryUsed?" · 附带历史\n":" · 仅当前步\n")
                 .append("动作回执 ").append(qyTurnAcks).append(" 次，同序号图案复核 ").append(qyRechecks).append(" 次\n")
                 .append("转动入队 ").append(meter.enqueued).append(" 步，已提交 ").append(meter.submitted)
                 .append(" 步，待发 ").append(meter.queued).append(" 步，清队未发 ").append(meter.cleared).append(" 步\n")
                 .append("转动回调成功 ").append(linkMoves).append(" 次，回调报错 ").append(qyUncertain)
                 .append(" 次，实体重新同步 ").append(qyResyncs).append(" 次\n")
                 .append("手机回调和动作回执都无法确认奇艺已记全步骤。重新同步只能更新图案，不能补齐计时记录。\n");
            }
        }
        if(!motion.protocol.isEmpty())s.append("实体协议 ").append(motion.protocol)
            .append("，标识来源 ").append(motion.advertised?"广播":"协议回退").append('\n');
        if(reportOrder==3){
            s.append("实体一次收到多步 ").append(multiPackets).append(" 包，额外还原 ").append(extraMoves).append(" 个转动事件\n");
            if(!previousGan.isEmpty())s.append(previousGan);
            if(seenPhone && ("gan".equals(targetOfReport)||"moyu".equals(targetOfReport)))s.append(linkReport.summary());
        }
        if(!targetOfReport.startsWith("local"))s.append("最近广播带建议名 ").append(namedAdv?"是":"否").append('\n');
        if(seenPhone){
            s.append("最近一次订阅，转动通知发送成功 ").append(linkMoves).append(" 次（手机系统回调）\n");
            if("gan".equals(targetOfReport))s.append("GAN 有效指令 ").append(ganCommands)
                    .append("  未识别指令 ").append(ganInvalid).append('\n');
        }
        if("gan".equals(targetOfReport)){
            if(!ganPort.isEmpty())s.append("图案问答  查询 ").append(linkReport.stateQueries)
                .append(" 次，对应回复成功回调 ").append(linkReport.stateReplyOk)
                .append(" 次（不含主动图案）\n");
            if(!ganPort.isEmpty())s.append("GAN 通知 ").append(ganPort)
                    .append("  回执  面转 ").append(ganTurns).append("  图案 ").append(ganPictures)
                    .append("  电量 ").append(ganLevels).append("  姿态 ").append(ganPoses)
                    .append("  资料 ").append(ganInfo).append("  历史 ").append(ganHistory)
                    .append("  拦截 ").append(ganRejects).append("  电量查询 ").append(ganPowerQueries)
                    .append("\n").append(ganLast()).append('\n');
                s.append("GAN 订阅 ").append(counts.getOrDefault("OUT_SUBSCRIBE",0))
             .append(" 次  长度异常 ").append(ganBadLength).append(" 次");
            if(seenPhone)s.append("  最近订阅收到图案查询 ").append(ganStateAsked?"是":"否")
             .append("  控制帧 ").append(ganControls)
             .append("  广播标识 ").append(priorMatch.isEmpty()?"默认":priorMatch)
             .append("  初始图案回执 ").append(ganStateSent?"有":"无")
             .append("  手动补发请求 ").append(ganSyncs).append(" 次");
            s.append("\n魔方星球发现方式　").append(!namedAdv?"未带建议名":serviceFirst?"服务优先":"名称优先")
                .append("，换方式 ").append(counts.getOrDefault("OUT_GAN_DIRECT_RETRY",0)+counts.getOrDefault("OUT_GAN_NEXT_LAYOUT",0))
                .append(" 次，直连恢复 ").append(counts.getOrDefault("OUT_GAN_DIRECT_RESUME",0)).append(" 次");
            if(!directReport.isEmpty())s.append("\n上次订阅　").append(directReport).append("，请在练习页核对是否跟转");
            s.append("\n常用协助　观察一致 ").append(counts.getOrDefault("OUT_GAN_OBSERVED",0))
                .append(" 次，请求更新 ").append(counts.getOrDefault("OUT_GAN_ASSISTED",0)).append(" 次");
            s.append("\n广播记忆　保存 ").append(counts.getOrDefault("OUT_GAN_SAVED",0))
                .append(" 次，载入 ").append(counts.getOrDefault("OUT_GAN_REUSE",0))
                .append(" 次，原广播恢复 ").append(counts.getOrDefault("OUT_GAN_RESUME",0))
                .append(" 次，收到查询并发出图案 ").append(counts.getOrDefault("OUT_GAN_REUSE_OK",0))
                .append(" 次，失效 ").append(counts.getOrDefault("OUT_GAN_REUSE_STALE",0)).append(" 次");
            if(seenPhone && linkReport.failedGanStart(ganCommands,ganControls,ganInvalid,ganBadLength))
                s.append(ganLastBound?"\n本次已核对广播，仍未识别目标端指令。":lastReuse?
                        "\n沿用后未识别指令，系统可能已换地址。请重新核对。":"\n目标端有写入，但未识别指令。先按提示换方式直连，仍不跟转再核对广播。");
            if(seenPhone && linkMoves>0)s.append("\n系统回执仅表示手机发送结果，请在魔方星球核对实际跟转。");
            s.append('\n');
        }
        if("moyu".equals(targetOfReport)){
            s.append(wcu.summary()).append("系统未受理通知 ").append(counts.getOrDefault("OUT_TX_REJECT",0))
              .append(" 次，回调较慢 ").append(counts.getOrDefault("OUT_TX_SLOW",0))
              .append(" 次，补发图案 ").append(counts.getOrDefault("OUT_TX_CORRECTION",0)).append(" 次\n");
        }
        if("moyu".equals(targetOfReport)) s.append("原连接重读成功 ").append(counts.getOrDefault("IN_RESYNC_OK",0))
              .append(" 次  实体链路中断 ").append(counts.getOrDefault("IN_LINK_LOST",0)).append(" 次\n");
        if(verifier!=null)s.append("本机核对 ").append(verifier.checked()).append(" 步  异常 ").append(verifier.failed()?"是":"否").append('\n');
        for(String line:phases)s.append(line).append('\n');
        for(Map.Entry<String,Integer> e:counts.entrySet())s.append(e.getKey()).append("  ").append(e.getValue()).append('\n');
        return s.toString();
    }
    JSONObject view(){
        JSONObject data=new JSONObject();
        try{
            data.put("g2mLog",order==2 && brand.equals(sourceOfReport)?String.join("\n",g2mLog):"");
            data.put("packetMode",packetMode());
            data.put("closeState",!running&&!notice.isEmpty()?closeState:"");
            data.put("carryBoard",boardChoice()).put("carryRoute",carryRoute()).put("carryStyle",running?carryStyle:"");
            data.put("scAuto",scTarget() && "auto".equals(ganMode()))
                .put("poseModel",liveModel==null?"":MotionRoute.label(app,liveModel));
            if(scTarget() && !solo && "SUBSCRIBED".equals(stage)){
                boolean issue=ganOpeningIssue();
                data.put("ganIssue",issue);
                if(issue)data.put("ganOpenTitle",linkReport.ganOpeningTitle(ganBadLength))
                        .put("ganOpenCounts",linkReport.ganOpeningCounts(ganCommands,ganInvalid,ganBadLength))
                        .put("ganOpenHelp",ganOpeningHelp());
                data.put("ganPort",ganPort).put("ganTurns",ganTurns).put("ganLevels",ganLevels)
                    .put("ganPictures",ganPictures).put("ganPoses",ganPoses)
                    .put("ganLast",ganLast()).put("ganTrace",ganTrace());
            }
            data.put("directTicket",directTicket()).put("serviceFirst",scTarget() && serviceFirst)
              .put("directKnown",knownDirect()).put("directVerified",scTarget() && directVerified)
              .put("directBoth",scTarget() && directLayouts==3);
            String discoveryTicket=directModelTicket();
            data.put("directModelTicket",discoveryTicket)
              .put("directModel",discoveryTicket.isEmpty()?"":MotionRoute.label(app,otherService()));
            data.put("ganSaved",hasSaved()).put("ganReuse",scTarget() && running && ganReuse)
              .put("ganVerified",ganVerified).put("ganRemember",ganRemember)
              .put("ganStale",ganStale && scTarget() && running).put("forgetTicket",forgetTicket());
            data.put("scI3",scI3()).put("ganControls",ganControls).put("ganBound",ganBound)
              .put("ganTicket",ganTicket!=0 && addressAllowed(Long.toString(ganTicket))?Long.toString(ganTicket):"")
              .put("scFour",scFour()).put("ganStateReplies",linkReport.stateReplyOk).put("ganStateSent",ganStateSent).put("ganStateAsked",ganStateAsked)
              .put("ganBadLength",ganBadLength).put("rescueTicket",rescueTicket())
              .put("exchange",linkReport.exchanged).put("infoSent",linkReport.infoSent)
              .put("stateSent",linkReport.stateSent).put("lateInfo",linkReport.lateInfo)
              .put("historyQueries",linkReport.historyQueries).put("extraMoves",extraMoves)
              .put("qyHistory",running?qyHistoryUsed:qyHistoryChoice)
              .put("fast",order==3 && !scFour() && (running?fast:speedChoice))
              .put("tps",meter.tps(SystemClock.elapsedRealtime())).put("peakTps",meter.peakTps)
              .put("queued",meter.queued).put("peakQueue",meter.peakQueue)
              .put("submitted",meter.submitted).put("packed",meter.packed())
              .put("waitMean",meter.waitMean()).put("waitPeak",meter.waitPeak)
              .put("ackMean",meter.ackMean()).put("ackPeak",meter.ackPeak);
            data.put("brand",brand).put("app",app).put("profile",profile).put("running",running).put("solo",solo)
              .put("phase",phase).put("stage",stage).put("detail",detail).put("outDetail",outDetail)
              .put("alias",alias).put("nameOkay",nameOkay).put("ready",ready).put("battery",level)
              .put("namedAdv",namedAdv).put("myCommands",myCommands)
              .put("qyCleared",meter.cleared).put("qyEnqueued",meter.enqueued)
              .put("qyResyncs",qyResyncs).put("qyUncertain",qyUncertain)
              .put("qyTurnAcks",qyTurnAcks).put("qyRechecks",qyRechecks)
              .put("qyHello",qyHello).put("qyQueries",qyQueries).put("qyAcks",qyAcks).put("qyOther",qyOther).put("outputMtu",currentMtu)
              .put("hasDrop",prefs.contains(LAST_DROP))
              .put("wcuTicket",wcuTarget()?wcu.ticket(generation,revision):"")
              .put("wcuBusy",wcuTarget() && wcu.busy).put("wcuDown",wcuTarget() && wcu.interrupted())
              .put("nameStatus",nameStatus).put("restorable",!leaseActive&&tempName.pending())
              .put("leased",leaseActive).put("naming",leaseActive&&nameDeadline!=0)
              .put("checked",verifier==null?-1:verifier.checked()).put("fault",verifier!=null&&verifier.failed())
              .put("turns",turns).put("tx",tx).put("moves",new JSONArray(history)).put("reset",resetMessage)
              .put("recovering",recovering).put("linkMoves",linkMoves).put("ganCommands",ganCommands).put("ganInvalid",ganInvalid)
              .put("order",order).put("fromPhone",gate.phone).put("localReset",false)
              .put("ticket",gate.id).put("approval",gate.pending).put("writing",writing).put("note",notice).put("faces",cube==null?"":cube.facelets())
              .put("solved",cube!=null&&cube.solved()).put("lastTest",sourceOfReport!=null);
            JSONArray list=new JSONArray();
            data.put("session",String.valueOf(generation));
            four.expire(SystemClock.elapsedRealtime());
            if(canCheckTurns())data.put("fourKey",four.ticket(generation)).put("fourPhase",four.phase())
                    .put("fourCount",four.done()).put("fourHint",four.prompt());
            data.put("protocol",motion.protocol).put("hardware",motion.model);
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
        return data;
    }
}
