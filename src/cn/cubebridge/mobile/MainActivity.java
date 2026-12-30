// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class MainActivity extends Activity {
    private RelayService service;
    private BroadcastDialog broadcast;
    private BuddySetup buddy;
    private BuddyRadio radio;
    private String activeCheck="",buddyText="";
    private boolean manualCheck;
    private final Handler screen=new Handler(Looper.getMainLooper());
    private void stopBuddy(){
        if(radio!=null)radio.close();
        radio=null;activeCheck=buddyText="";
    }
    private void requestBuddy(){
        if(asking || !here || service==null)return;
        stopBuddy();manualCheck=false;
        if(buddy.role()==BuddySetup.HELPER && service.canAssist()){
            String[] needed=Build.VERSION.SDK_INT>=31?
                    new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_ADVERTISE}:new String[]{Manifest.permission.ACCESS_FINE_LOCATION};
            for(String p:needed)if(!permitted(p)){
                asking=true;requestPermissions(needed,93);return;
            }
        }
        render();
    }
    private String buddyScope(RelayService owner){
        if(!here || service!=owner || asking || manualCheck || buddy==null)return "";
        if(buddy.role()==BuddySetup.HELPER && owner.canAssist())return "helper";
        if(buddy.role()!=BuddySetup.RELAY)return "";
        return owner.buddyWindow();
    }
    private void syncBuddy(JSONObject v) throws org.json.JSONException {
        final RelayService owner=service;
        final String token=buddyScope(owner);
        if(!activeCheck.equals(token)){
            stopBuddy();
            if(!token.isEmpty()){
                activeCheck=token;
                boolean helper=token.equals("helper");
                try{
                    byte[] identifier=helper?null:owner.buddyIdentity(token);
                    if(helper || identifier!=null){
                        BluetoothAdapter a=getSystemService(BluetoothManager.class).getAdapter();
                        final BuddyRadio.Host callbacks=new BuddyRadio.Host(){
                            public boolean current(){return activeCheck.equals(token) && token.equals(buddyScope(owner));}
                            public void progress(String text){
                                if(!current())return;
                                buddyText=text;
                                screen.post(redraw);
                            }
                            public boolean apply(byte[] observation){
                                return current() && !helper && owner.buddyUpdate(token,identifier,observation);
                            }
                        };
                        if(!cachedCap.equals("ON") || (Build.VERSION.SDK_INT>=31 &&
                                !permitted(Manifest.permission.BLUETOOTH_ADVERTISE)) ||
                                (Build.VERSION.SDK_INT<31 && Settings.Secure.getInt(getContentResolver(),
                                    Settings.Secure.LOCATION_MODE,0)==0)){
                            buddyText="请打开蓝牙并允许附近设备权限。旧版安卓还需开启定位，完成后点「再试一次」。";
                        }else{
                            radio=new BuddyRadio(a,callbacks,buddy.code(),helper?null:owner.previewName(),identifier);
                            radio.start();
                        }
                    }
                }catch(RuntimeException unavailable){buddyText="常用协助不可用，请手动核对。";}
            }
        }
        v.put("buddyRole",buddy.role()).put("buddyText",buddyText)
            .put("buddyWaiting",radio!=null && radio.waiting());
    }
    private void forgetBroadcast(String ticket){
        RelayService owner=service;
        if(ticket.isEmpty() || !ticket.equals(owner.forgetTicket()))return;
        boolean active=owner.view().optBoolean("running");
        new AlertDialog.Builder(this).setTitle(active?"改用新广播？":"清除此路线的广播记忆？")
            .setMessage(active?"清除当前虚拟型号的记录，保留实物连接、图案和步数。重开后可重新核对。":
                "删除当前品牌转魔方星球的直连偏好、核对记录和自动改名选择。常用协助设备可单独解除。")
            .setPositiveButton(active?"重开并核对":"清除记录",(d,w)->{
                if(!here || service!=owner)return;
                String session=owner.view().optString("session"),name=suggestion;
                if(!owner.forgetBroadcast(ticket)){toast("连接已变化或仍在转动，请停手后再试。");return;}
                if(active && buddy.role()!=BuddySetup.RELAY)awaitCheck(owner,session,name);
                if(!active)toast("已清除当前路线的广播记忆。");
            }).setNegativeButton("取消",null).show();
    }

    private RelayService checkOwner;
    private String checkSession="", checkName="";
    private long checkDeadline;
    private void endCheck(){if(broadcast!=null){broadcast.close();broadcast=null;}}
    private android.widget.FrameLayout base;
    private CubeMiniView miniView;
    private boolean small,supportsMini;
    private boolean canShowMini(JSONObject v){
        return supportsMini && v.optBoolean("running") && v.optBoolean("ready")
            && !v.optBoolean("writing") && !v.optBoolean("approval") && !v.optBoolean("recovering");
    }
    private void minimize(String session){
        if(small || !here || service==null)return;
        JSONObject v=service.view();
        if(!canShowMini(v) || !session.equals(v.optString("session")))return;
        try{
            miniView.update(v);
            showSmall(true);
            PictureInPictureParams params=new PictureInPictureParams.Builder()
                .setAspectRatio(new android.util.Rational(320,156)).build();
            if(enterPictureInPictureMode(params))return;
        }catch(RuntimeException ignored){}
        showSmall(false);
        toast("系统未允许画中画。可直接切换到其他 App，通知栏会保留连接。");
    }
    private void showSmall(boolean value){
        small=value;
        if(miniView==null)return;
        if(value)miniView.bringToFront();
        miniView.setVisibility(value?View.VISIBLE:View.GONE);
        if(!value)render();
    }
    @Override public void onPictureInPictureModeChanged(boolean active,android.content.res.Configuration config){
        super.onPictureInPictureModeChanged(active,config);showSmall(active);
    }
    private WebView web;
    private boolean bound,loaded,here,asking,local,checkingOffline;
    private String suggestion="",health="",cachedCap="",cachedAlias="";
    private long nextCheck;
    private final Runnable redraw=this::render;
    private final ServiceConnection link=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){
            service=((RelayService.Access)b).service();
            service.observe(redraw); render();
        }
        public void onServiceDisconnected(ComponentName n){
            stopBuddy();endCheck();service=null;toast("转译服务已断开，请重新打开应用。");
        }
    };

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        Object state=getLastNonConfigurationInstance();
        if(state instanceof PacketTrace)saveTarget=(PacketTrace)state;
        buddy=new BuddySetup(this,()->here && service!=null && service.canAssist(),this::requestBuddy);
        base=new android.widget.FrameLayout(this);
        supportsMini=getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        miniView=new CubeMiniView(this);
        miniView.setVisibility(View.GONE);base.addView(miniView,-1,-1);
        if(Build.VERSION.SDK_INT>=35){
            base.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets inset=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(inset.left,inset.top,inset.right,inset.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(base);
        if(getPreferences(MODE_PRIVATE).getBoolean("nativePanel",false))useNative(false);
        else {
            try{openPanel();}
            catch(IOException|RuntimeException|LinkageError unavailable){useNative(true);}
        }
        bound=bindService(new Intent(this,RelayService.class),link,BIND_AUTO_CREATE);
    }
    private NativePanel nativeUI;
    private void openPanel()throws IOException{
        web=new WebView(this);
        web.setBackgroundColor(0xfff4f6fa);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowContentAccess(false);s.setAllowFileAccess(false);
        s.setBlockNetworkLoads(true);s.setSupportMultipleWindows(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageFinished(WebView w,String u){
                if(web!=w||isDestroyed())return;
                w.evaluateJavascript("typeof window.update==='function'",value->{
                    if(web!=w||isDestroyed())return;
                    if(!"true".equals(value)){useNative(true);return;}
                    loaded=true;render();
                });
            }
            @Override public boolean onRenderProcessGone(WebView w,RenderProcessGoneDetail detail){
                if(web==w&&!isDestroyed())useNative(true);
                return true;
            }
        });
        web.addJavascriptInterface(new Actions(),"Native");
        base.addView(web,0,new android.widget.FrameLayout.LayoutParams(-1,-1));
        String panel=getPreferences(MODE_PRIVATE).getBoolean("fullPanel",false)?"full":"simple";
        String html=asset("index.html").replace("/*PANEL*/",panel)
                .replace("/*STYLE*/",asset("style.css")).replace("/*SCRIPT*/",asset("panel.js"));
        web.loadDataWithBaseURL("https://appassets.androidplatform.net/",html,"text/html","UTF-8",null);
    }
    private void discardWeb(){
        WebView old=web;
        web=null;
        if(old==null)return;
        if(old.getParent() instanceof ViewGroup)((ViewGroup)old.getParent()).removeView(old);
        old.destroy();
    }
    private void useNative(boolean automatic){
        if(nativeUI!=null||isDestroyed()||isFinishing())return;
        getPreferences(MODE_PRIVATE).edit().putBoolean("nativePanel",true).apply();
        discardWeb();
        nativeUI=new NativePanel(this,this::safeCommand);
        base.addView(nativeUI,0,new android.widget.FrameLayout.LayoutParams(-1,-1));
        loaded=true;
        if(automatic)toast("系统网页组件不可用，已切换到原生简易界面。");
        render();
    }
    private String asset(String file)throws IOException{
        try(InputStream in=getAssets().open(file);ByteArrayOutputStream b=new ByteArrayOutputStream()){
            byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))>0)b.write(bytes,0,n);
            return new String(b.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    @Override protected void onResume(){super.onResume();here=true;nextCheck=0;render();}
    @Override protected void onPause(){
        here=false;checkOwner=null;manualCheck=false;stopBuddy();endCheck();
        super.onPause();
    }
    @Override protected void onDestroy(){
        stopBuddy();screen.removeCallbacksAndMessages(null);endCheck();loaded=here=false;

        if(service!=null)service.unobserve(redraw);
        if(bound)unbindService(link);
        discardWeb();
        if(nativeUI!=null)nativeUI.dismissPrompt();
        nativeUI=null;
        super.onDestroy();
    }
    private void render(){
        if(!loaded||service==null||(web==null&&nativeUI==null) || (!here&&!small))return;
        try{
            JSONObject v=service.view();
            if(small)miniView.update(v);
            if(small||!here)return;
            v.put("canMini",supportsMini);
            if(SystemClock.elapsedRealtime()>=nextCheck) {
                cachedCap=RelayService.capability(this);cachedAlias="";
                if(cachedCap.equals("ON")||cachedCap.equals("SCAN_ONLY")){
                    try {cachedAlias=getSystemService(BluetoothManager.class).getAdapter().getName();}catch(RuntimeException ignore){}
                }
                nextCheck=SystemClock.elapsedRealtime()+3500;
            }
            String cap=cachedCap;
            boolean needAlias=!v.getString("brand").equals(v.getString("app"))&&!(v.getBoolean("running")&&v.getBoolean("solo"));
            if(needAlias){
                suggestion=v.optString("alias","");
                if(suggestion.isEmpty())suggestion=service.previewName();
                boolean match="NAME".equals(v.optString("stage"))?v.optBoolean("nameOkay"):suggestion.equals(cachedAlias);
                v.put("match",match).put("suggestion",suggestion);
            }else suggestion="";
            String permissionHint="";
            if(cap.equals("PERMISSION"))permissionHint=Build.VERSION.SDK_INT>=31 ?
                    "搜索前需允许“附近设备”。可点右上角检查权限。" :
                    "搜索前需允许定位权限并打开定位开关。可点右上角检查权限。";
            else if(Build.VERSION.SDK_INT>=31 && needAlias && !permitted(Manifest.permission.BLUETOOTH_ADVERTISE))
                permissionHint="对外广播还需授予附近设备权限。可点右上角检查权限。";
            v.put("cap",cap).put("permissionHint",permissionHint).put("health",health).put("checkingOffline",checkingOffline);
            if(!v.optBoolean("running") && buddy.role()==BuddySetup.RELAY)manualCheck=false;
            syncBuddy(v);
            if(nativeUI!=null)nativeUI.render(v);
            else {
                String json=JSONObject.quote(v.toString()).replace("\u2028","\\u2028").replace("\u2029","\\u2029");
                web.evaluateJavascript("window.update && window.update(JSON.parse("+json+"))",null);
            }
            if(!isFinishing() && !isDestroyed()){
                if(service.claimPrompt(v.optString("session")))compatibility(v);
                else ganSetup(v);
            }
        }catch(Exception e){toast("暂时无法更新画面，请回到应用重试。");}
    }
    private void awaitCheck(RelayService owner,String session,String name){
        checkOwner=owner;checkSession=session;checkName=name;
        checkDeadline=SystemClock.elapsedRealtime()+15000;
    }
    private void openCheck(String ticket){
        if(!here || service==null || !service.addressAllowed(ticket))return;
        manualCheck=true;stopBuddy();endCheck();
        checkOwner=null;
        final RelayService owner=service;
        broadcast=new BroadcastDialog(this,owner,ticket,()->{
            if(here && service==owner)addressDialog(ticket);
        });
        broadcast.show();
    }
    private void ganSetup(JSONObject v){
        final RelayService owner=service;
        final String session=v.optString("session"),chosen=suggestion;
        if(checkOwner!=null){
            String phase=v.optString("stage");
            if(owner!=checkOwner || !checkSession.equals(session) || !checkName.equals(chosen) ||
                    !v.optBoolean("running") || SystemClock.elapsedRealtime()>checkDeadline ||
                    "SUBSCRIBED".equals(phase) || "CONNECTED".equals(phase) || "ERROR".equals(phase)){
                checkOwner=null;
            }else if(!v.optString("ganTicket").isEmpty()){
                openCheck(v.optString("ganTicket"));return;
            }
        }
        if(v.optBoolean("match") || chosen.isEmpty() || !owner.claimGanPrompt(session,chosen))return;
        if(owner.autoAlias(session,chosen)){
            nextCheck=0;owner.borrowName(session,chosen);return;
        }
        boolean known=v.optBoolean("ganSaved"),paired=buddy.role()==BuddySetup.RELAY;
        android.widget.CheckBox auto=new android.widget.CheckBox(this);
        auto.setText("验证通过后，下次自动临时改名");
        auto.setSaveEnabled(false);
        String tip=known?"先用上次核对过的广播。":paired?"已设置常用协助，协助设备可以自动复查。":
                "先直接连接。安卓和 iPad 上只需打开魔方星球，搜到此名称后在练习页试转。";
        AlertDialog.Builder prompt=new AlertDialog.Builder(this).setTitle("用 "+chosen+" 连接魔方星球")
            .setMessage(tip+"\n\n允许临时更改手机蓝牙名？附近设备可见，部分系统也会更改设备名。原名只保存在本机，停止转译时会尝试恢复。")
            .setView(auto)
            .setNegativeButton("保持原名",(d,w)->{
                if(here && service==owner)owner.keepCurrentName(session,chosen);
            })
            .setPositiveButton("临时改名并广播",(d,w)->{
                if(here && service==owner && owner.canBorrowName(session,chosen)){
                    owner.allowSavedAlias(session,chosen,auto.isChecked());
                    nextCheck=0;owner.borrowName(session,chosen);
                }
            });
        // Dismissing the prompt grants no permission and sends no packet.
        // Both choices remain available on the relay screen.
        prompt.show();
    }
    private void retryDirect(String ticket){
        final RelayService owner=service;
        if(!owner.directAllowed(ticket))return;
        new AlertDialog.Builder(this).setTitle("换一种广播方式？")
            .setMessage("先停手并退出练习或对战。只重开魔方星球这一端，保留实体连接、图案和步数。请在安卓或 iPad 的魔方星球中重新搜索并连接。\n\n这会调整名称和服务的发送顺序。若目标 App 使用不同的蓝牙标识，仍可能需要安卓协助。")
            .setNegativeButton("取消",null).setPositiveButton("换方式直连",(d,w)->{
                if(!here || service!=owner)return;
                if(!owner.retryDirect(ticket)){toast("连接已变化或仍在转动，请停手后再试。");return;}
                checkOwner=null;
            }).show();
    }
    private void retryDirectModel(String ticket){
        final RelayService owner=service;
        String label=owner.directModelLabel(ticket);
        if(label.isEmpty())return;
        new AlertDialog.Builder(this).setTitle("换成 "+label+" 直连？")
            .setMessage("先退出练习或对战并停手。手机会切换模拟型号和蓝牙服务，保留实体连接与步数。按提示使用新名称，再回魔方星球刷新并重新连接。\n\n收到图案查询、图案和转动回执后会记住这次选择。停止后可清除。")
            .setNegativeButton("取消",null).setPositiveButton("切换型号",(d,w)->{
                if(!here || service!=owner)return;
                if(!owner.retryDirectModel(ticket)){toast("连接已变化或仍在转动，请停手后再试。");return;}
                checkOwner=null;nextCheck=0;
            }).show();
    }
    private void retryGanCheck(String ticket){
        final RelayService owner=service;
        if(!owner.rescueAllowed(ticket))return;
        final String chosen=suggestion,session=owner.view().optString("session");
        new AlertDialog.Builder(this).setTitle("只重开魔方星球这一端？")
            .setMessage("请停手，先退出魔方星球的练习或对战页，避免自动重连。中转端会断开目标 App，保留实体魔方连接、步数和图案。\n\n"+
                (buddy.role()==BuddySetup.RELAY?"重新广播后，请在常用协助设备打开三阶首页。复查通过后再回魔方星球连接。":
                    "准备好另一台装有同版 CubeBridge 的安卓设备。重新广播后会打开核对页，完成后再回魔方星球连接。"))
            .setNegativeButton("取消",null).setPositiveButton("重开并核对",(d,w)->{
                if(!here || service!=owner)return;
                if(!owner.rescueGan(ticket)){toast("连接已变化或仍有动作，请停手后再试。");return;}
                if(buddy.role()!=BuddySetup.RELAY)awaitCheck(owner,session,chosen);
            }).show();
    }
    private void compatibility(JSONObject v) {
        final RelayService owner=service;
        final String session=v.optString("session"),chosen=suggestion;
        if(v.optBoolean("match") || !owner.canBorrowName(session,chosen))return;
        new AlertDialog.Builder(this).setTitle("在奇艺中查找魔方")
                .setMessage("如搜不到 "+chosen+"，可临时用它作为手机蓝牙名并重新广播。附近设备可见，部分系统也会更改设备名。原名仅保存在本机，停止转译时尝试恢复。")
                .setNegativeButton("保持原名",null).setPositiveButton("临时改名并广播",(d,w)->{
                    if(here && service==owner) {nextCheck=0;owner.borrowName(session,chosen);}
                }).show();
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private boolean permitted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private void scan(boolean only,boolean mayAsk){
        if(service==null||asking||isFinishing()||isDestroyed())return;
        local=only;
        ArrayList<String> required=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31){
            required.add(Manifest.permission.BLUETOOTH_SCAN);
            required.add(Manifest.permission.BLUETOOTH_CONNECT);
            if(!only)required.add(Manifest.permission.BLUETOOTH_ADVERTISE);
        }else required.add(Manifest.permission.ACCESS_FINE_LOCATION);
        required.removeIf(this::permitted);
        if(!required.isEmpty()){
            if(!mayAsk){
                toast(Build.VERSION.SDK_INT>=31?"需要允许附近设备权限。":"旧版安卓搜索蓝牙需要定位权限。");
                render();return;
            }
            if(Build.VERSION.SDK_INT>=33&&!permitted(Manifest.permission.POST_NOTIFICATIONS))
                required.add(Manifest.permission.POST_NOTIFICATIONS);
            asking=true;requestPermissions(required.toArray(new String[0]),91);return;
        }
        String cap=RelayService.capability(this);
        if(cap.equals("OFF")){toast("请先开启蓝牙，再点搜索。");settings(false);return;}
        if(cap.equals("NONE")||cap.equals("PERMISSION")){toast("无法访问手机蓝牙，请检查系统权限。");return;}
        if(Build.VERSION.SDK_INT<31 && Settings.Secure.getInt(getContentResolver(),Settings.Secure.LOCATION_MODE,0)==0){
            toast("旧版安卓请先打开定位开关，再搜索蓝牙。");return;
        }
        if(!only&&cap.equals("SCAN_ONLY")){toast("手机未提供广播能力，可先用单机跟转。");render();return;}
        if(!G2mHost.restoreName(this)){
            toast("正在核对 G2M 的原蓝牙名，请保持蓝牙开启，稍后再试。");return;
        }
        stopBuddy();manualCheck=false;
        service.scan(only);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){
        super.onRequestPermissionsResult(req,p,g);
        if(req==93){asking=false;nextCheck=0;render();return;}
        if(req==92){
            boolean pending=asking;
            asking=false;nextCheck=0;
            if(pending && service!=null && service.canAssist() && !isFinishing() && !isDestroyed())assist(false);
            return;
        }
        if(req==91){
            if(!asking||service==null){asking=false;toast("授权已返回，请再次点击原来的测试方式。");return;}
            asking=false;nextCheck=0;scan(local,false);
        }
    }
    private void settings(boolean app){
        try{startActivity(app?new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:"+getPackageName())):new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));}
        catch(RuntimeException e){toast("请手动打开系统设置。");}
    }
    private void copy(String text,String result){
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("CubeBridge",text));
        toast(result);
    }
    private static final String ORIGIN="https://github.com/zzz-cuber/CubeBridge-Mobile";
    // A public certificate fingerprint for comparison only. Never gate access to forks.
    private static final String RELEASE_CERT="3c5b0e67d4153d125849384a3b8829c05ce40144cf829f579e8903c64fa1beb7";
    @SuppressWarnings("deprecation")
    private String installedVersion(){
        try{
            android.content.pm.PackageInfo p=getPackageManager().getPackageInfo(getPackageName(),0);
            long build=Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
            return p.versionName+"（构建 "+build+"）";
        }catch(PackageManager.NameNotFoundException ignored){return "版本信息不可用";}
    }
    @SuppressWarnings("deprecation")
    private String installedSigner(){
        try{
            PackageManager pm=getPackageManager();
            android.content.pm.Signature[] signatures;
            if(Build.VERSION.SDK_INT>=28){
                android.content.pm.PackageInfo p=pm.getPackageInfo(getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
                signatures=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
            }else{
                signatures=pm.getPackageInfo(getPackageName(),PackageManager.GET_SIGNATURES).signatures;
            }
            if(signatures==null||signatures.length!=1)return "未能读取唯一签名证书";
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
            StringBuilder out=new StringBuilder();
            for(byte b:digest)out.append(String.format(Locale.ROOT,"%02x",b&255));
            return out.toString();
        }catch(Exception ignored){return "未能读取证书，请以独立核验结果为准";}
    }
    private void connectPicked(String id){
        final RelayService owner=service;
        String alias=owner.temporaryAliasFor(id);
        if(alias.isEmpty()){owner.connect(id,"");return;}
        new AlertDialog.Builder(this).setTitle("临时使用二阶魔方的蓝牙名？")
            .setMessage("连接期间，这部手机的蓝牙名会临时改成 "+alias+"，方便另一台设备找到它。附近设备可见，部分系统也会改变手机设备名。停止转译时会尝试恢复原名。")
            .setNegativeButton("取消",null)
            .setPositiveButton("临时改名并连接",(dialog,which)->{
                if(here && service==owner){nextCheck=0;owner.connect(id,alias);}
            }).show();
    }
    private void about(){
        String signer=installedSigner();
        String status=RELEASE_CERT.equals(signer)?"与制作者「z的三次方」的发布证书一致":
            signer.matches("[0-9a-f]{64}")?"与原发布证书不同，可能是自行编译或第三方修改的版本":"无法核对签名";
        String value="Android 版移植与开发\nz的三次方（GitHub · zzz-cuber）\n"+
            "CubeBridge Mobile "+installedVersion()+"\n\n"+
            "三阶转魔域参考 hjleva 的 G2M，转奇艺移植 Alex Beng 的模拟器，结合 z的三次方的 qybridge。三阶适配与界面由 z的三次方制作。\n\n设备与网络\n这台安卓设备负责蓝牙转译，不使用网络。请在另一台设备上打开原厂 App，先到练习页核对跟转。房间是否允许使用请向主办方确认。\n\n"+
            "三阶转魔方星球参考与移植\nbazingamc、douduidou、Alex Beng、CadenAlgo\n详见开源许可中的来源与修改说明。\n\n"+
            "G2M Bridge V1.1 原作者 hjleva\nhttps://github.com/hjleva/G2M-Bridge\n经授权用于二阶转译。界面集成及魔域转 GAN 反向适配由 z的三次方制作。\n\n"+
            "CubeBridge 主程序基于 CubeBridge3 项目，遵循 GNU GPL v3（GPL-3.0-only）。第三方模块见来源与许可。\n\n"+
            "欢迎魔友分享与改进。请保留原有版权、署名和许可信息。发布修改版时，请注明修改内容、日期和实际发布者，请勿冒充原作者发布。\n\n"+
            "原始发布地址\n"+ORIGIN+"\n\n"+
            "本机签名核对\n"+status+"\n\n"+
            "签名证书 SHA-256\n"+signer+
            "\n\n如安装包来源不明，请到项目发布页独立核对 APK 文件摘要。";
        new AlertDialog.Builder(this).setTitle("关于 CubeBridge Mobile")
            .setMessage(value)
            .setPositiveButton("关闭",null)
            .setNegativeButton("复制来源",(d,w)->copy(value,"已复制项目地址与签名信息"))
            .setNeutralButton("开源许可",(d,w)->licenses()).show();
    }
    private void licenses(){
        final String[] files={"THIRD_PARTY_NOTICES.md","GPL-3.0.txt","gan2x2ui.txt","smartcube-web-bluetooth.txt","G2M-Bridge.txt","Kotlin-Apache-2.0.txt","Alex-Beng-MIT.txt"};
        final String[] names={"来源、署名与修改说明","GNU GPL v3","gan2x2ui · MIT","smartcube-web-bluetooth · MIT","G2M Bridge V1.1 · hjleva","Kotlin · Apache 2.0","GAN · Alex Beng · MIT"};
        new AlertDialog.Builder(this).setTitle("开源许可").setItems(names,(d,i)->{
            try{
                new AlertDialog.Builder(this).setTitle(names[i]).setMessage(asset(files[i]))
                    .setNegativeButton("返回",(dd,w)->licenses()).setPositiveButton("关闭",null).show();
            }catch(IOException e){toast("未能读取许可，请查看项目主页。");}
        }).setPositiveButton("关闭",null).show();
    }
    private static final int SAVE_GATT=281;
    private PacketTrace saveTarget;
    private boolean writingTrace;

    // No raw payload enters the JavaScript bridge. UI strings can only request
    // these native confirmation dialogs. The user selects the destination.
    private void confirmTrace(RelayService owner,PacketTrace old){
        if(!owner.canArmPackets())return;
        new AlertDialog.Builder(this).setTitle("只记录下一轮双机转译？")
            .setMessage("用于三阶转魔方星球。记录中继收到的原始写入、订阅、读取与回复、通知字节、系统回调和实体转动步骤。不会记录其他应用的通信。\n\n"+
                    "原始字节可能包含设备标识。请在私人环境测试，避免公开上传。内容暂存在内存，停止转译后手动保存 TXT。进程退出或重启会丢失未保存的记录。"+
                    (old==null?"":"\n\n开始新一轮时将替换上次内存里的记录。"))
            .setPositiveButton("仅下一轮",(d,w)->{
                if(here && service==owner && !writingTrace && saveTarget==null && owner.armPackets(old))
                    toast("已准备。请点「双机转译」。");
                else toast("连接状态已变化，请重新确认。");
            }).setNegativeButton("取消",null).show();
    }
    private void packetDialog(){
        if(writingTrace || saveTarget!=null){toast("正在保存逐包日志。");return;}
        final RelayService owner=service;
        final PacketTrace selected=RelayService.lastPackets();
        if(owner.packetsArmed()){
            new AlertDialog.Builder(this).setTitle("即将记录一次")
                .setMessage("点「双机转译」开始记录。切换品牌、阶数或启动单机跟转会取消本次准备。")
                .setPositiveButton("保留",null).setNegativeButton("取消记录",(d,w)->owner.disarmPackets()).show();
        }else if(selected!=null && selected.complete()){
            AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("逐包日志 · 上次已记录")
                .setMessage(selected.brief()+"\n\n仅存内存。请选择本机文件夹保存 TXT。数据可能含设备信息，请私下发送。清除记录不会删除已导出的文件。")
                .setPositiveButton("保存 TXT",(d,w)->chooseTraceFile(selected))
                .setNegativeButton("清除",(d,w)->new AlertDialog.Builder(this)
                    .setTitle("清除这份内存记录？").setMessage("清除后无法恢复。已经保存的文件会保留。")
                    .setPositiveButton("确认清除",(a,b)->{
                        if(service==owner && owner.clearPackets(selected))toast("已清除内存记录。");
                    }).setNegativeButton("取消",null).show());
            if(owner.canArmPackets())dialog.setNeutralButton("再录一轮",(d,w)->confirmTrace(owner,selected));
            dialog.show();
        }else if(selected!=null){
            new AlertDialog.Builder(this).setTitle("本轮逐包日志")
                .setMessage(selected.brief()+"\n\n停手后点「停止转译」，约两秒后可保存 TXT。")
                .setPositiveButton("知道了",null).show();
        }else confirmTrace(owner,null);
    }
    private void chooseTraceFile(PacketTrace selected){
        if(writingTrace||saveTarget!=null||selected!=RelayService.lastPackets()||!selected.complete())return;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"CubeBridge-GATT-beta28.txt");
        try{saveTarget=selected;startActivityForResult(intent,SAVE_GATT);}
        catch(RuntimeException unavailable){saveTarget=null;toast("系统文件选择器不可用，请启用文件管理后重试。");}
    }
    @Override public Object onRetainNonConfigurationInstance(){return saveTarget;}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=SAVE_GATT)return;
        final PacketTrace selected=saveTarget;saveTarget=null;
        if(result!=RESULT_OK)return;
        final Uri file=data==null?null:data.getData();
        if(selected==null || selected!=RelayService.lastPackets() || !selected.complete() ||
                file==null || !"content".equals(file.getScheme())){
            toast("记录或文件位置已变更，未保存。");return;
        }
        writingTrace=true;
        new Thread(()->{
            try{
                final String report=selected.export();
                try(OutputStream stream=getContentResolver().openOutputStream(file,"w")){
                    if(stream==null)throw new IOException();
                    stream.write(report.getBytes(StandardCharsets.UTF_8));
                }
                runOnUiThread(()->savedTrace(file));
            }catch(IOException|RuntimeException e){
                runOnUiThread(()->{writingTrace=false;
                    if(!isDestroyed())toast("未能写完日志。请先保留记录，换本机文件夹重新保存。");});
            }
        },"CubeBridge-Save-GATT").start();
    }
    private void savedTrace(Uri file){
        writingTrace=false;
        if(isFinishing()||isDestroyed())return;
        new AlertDialog.Builder(this).setTitle("TXT 已保存")
            .setMessage("可在聊天中直接添加这份文件。不含账号栏或手机名称栏，原始字节仍可能含设备标识。请勿发到公开群。")
            .setNegativeButton("完成",null)
            .setPositiveButton("选择分享方式",(d,w)->{
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM,file)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(ClipData.newRawUri("CubeBridge",file));
                try{startActivity(Intent.createChooser(send,"私下分享逐包日志"));}
                catch(RuntimeException unavailable){toast("请从刚才保存的位置选择文件。");}
            }).show();
    }

    private void report(){
        final String value=service.report()+"本机自检  "+(health.isEmpty()?"未测":health)+"\n";
        new AlertDialog.Builder(this).setTitle("本次连接摘要")
            .setMessage("只含版本、阶段和统计。发送前可核对下方文字。\n\n"+value)
            .setPositiveButton("选择分享方式",(d,w)->{
                Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT,"CubeBridge 测试反馈").putExtra(Intent.EXTRA_TEXT,value);
                try{startActivity(Intent.createChooser(send,"分享连接摘要"));}catch(RuntimeException ex){toast("请改用复制摘要。");}
            }).setNeutralButton("复制摘要",(d,w)->copy(value,"已复制摘要")).setNegativeButton("关闭",null).show();
    }
    // Keep the saved diagnostic in native code. A fresh disconnection can replace
    // it while the user is reading the dialog or confirming deletion.
    private void dropAction(String action) {
        final RelayService owner=service;
        final String saved=owner.lastDrop();
        if(saved.isEmpty()){toast("暂无二阶断开摘要。");render();return;}
        if("copyDrop".equals(action)){
            copy(saved,"已复制上次二阶断开摘要。");
        }else if("clearDrop".equals(action)){
            new AlertDialog.Builder(this).setTitle("清除上次二阶断开摘要？")
                .setMessage("将删除本机保存的这条记录，不会中断当前转译。")
                .setNegativeButton("取消",null).setPositiveButton("清除",(d,w)->{
                    if(!here || service!=owner || isFinishing() || isDestroyed())return;
                    if(saved.equals(owner.lastDrop())){
                        owner.clearDrop();
                        toast(owner.lastDrop().isEmpty()?"已清除断开摘要。":"未能清除摘要，请重试。");
                    }else toast("记录已更新，请先核对新摘要。");
                    render();
                }).show();
        }else{
            new AlertDialog.Builder(this).setTitle("上次二阶断开摘要")
                .setMessage(saved)
                .setNegativeButton("关闭",null)
                .setPositiveButton("复制摘要",(d,w)->copy(saved,"已复制上次二阶断开摘要。")).show();
        }
    }
    private void assist(boolean mayAsk){
        if(service==null || asking || !service.canAssist())return;
        ArrayList<String> needed=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31){
            needed.add(Manifest.permission.BLUETOOTH_SCAN);
            needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            needed.add(Manifest.permission.BLUETOOTH_ADVERTISE);
        }else needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        needed.removeIf(this::permitted);
        if(!needed.isEmpty()){
            if(!mayAsk){toast("请允许附近设备权限。旧版安卓需要定位权限。");return;}
            asking=true;requestPermissions(needed.toArray(new String[0]),92);return;
        }
        if(Build.VERSION.SDK_INT<31 && Settings.Secure.getInt(getContentResolver(),Settings.Secure.LOCATION_MODE,0)==0){
            toast("旧版安卓请打开定位开关后再试。");return;
        }
        endCheck();
        manualCheck=true;stopBuddy();
        broadcast=new BroadcastDialog(this,service,null,null);
        broadcast.show();
    }
    private void addressDialog(String ticket){
        if(!service.addressAllowed(ticket)){toast("广播已变化，请重新核对。");return;}
        android.widget.EditText input=new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setHint("XX:XX:XX:XX:XX:XX");
        android.widget.CheckBox remember=BroadcastDialog.rememberBox(this);
        android.widget.LinearLayout fields=new android.widget.LinearLayout(this);
        fields.setOrientation(android.widget.LinearLayout.VERTICAL);
        fields.addView(input);fields.addView(remember);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("核对本次广播（可选）")
            .setMessage("仅在魔方星球已连接但不跟转时尝试。请用另一台安卓设备扫描 "+service.previewName()+"，确认是这部中转手机当前的广播。只扫描，先别连接。\n\n仅填本次扫描显示的中转手机广播地址。请勿填实体魔方、系统设置或其他设备的地址。无法确认时请跳过。\n\n不更改系统地址，不记入摘要。取消勾选则仅本次有效。")
            .setView(fields).setNegativeButton("跳过",null).setPositiveButton("使用",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
            byte[] address=GanBridge.localAddress(input.getText().toString());
            if(address==null){input.setError("请核对六组十六进制数及分隔符");return;}
            if(!here || service==null || !service.setAddress(ticket,address,remember.isChecked()))toast("当前广播已变化，未更新。");
            dialog.dismiss();
        }));
        dialog.show();
    }
    private void command(String action,String argument){
        // The WebView has already switched in place. Even if the service is still
        // binding, remember only the layout. Do not request a new relay session.
        if("panel".equals(action)){
            if("simple".equals(argument)||"full".equals(argument))
                getPreferences(MODE_PRIVATE).edit().putBoolean("fullPanel","full".equals(argument)).apply();
            return;
        }
        if(service==null||!here||small||isFinishing()||isDestroyed())return;
        switch(action){
            case "viewSimple":
                if(web!=null)useNative(false);
                break;
            case "viewRegular":
                if(nativeUI!=null&&!service.view().optBoolean("running")){
                    getPreferences(MODE_PRIVATE).edit().putBoolean("nativePanel",false).apply();
                    recreate();
                }
                break;
            case "mini":minimize(argument);break;
            case "stepsBegin":case "stepsYes":case "stepsNo":case "stepsStop":
                service.fourAction(action,argument);break;
            case "clearG2m":service.clearG2m(argument);break;
            case "assistGan":assist(true);break;
            case "ganAddress":openCheck(argument);break;
            case "forgetGan":forgetBroadcast(argument);break;
            case "buddySetup":if(service.canAssist()){manualCheck=true;stopBuddy();buddy.show();render();}break;
            case "buddyRetry":if(!activeCheck.isEmpty()){nextCheck=0;requestBuddy();}break;
            case "rescueGan":retryGanCheck(argument);break;
            case "retryDirect":retryDirect(argument);break;
            case "retryDirectModel":retryDirectModel(argument);break;
            case "keepName":service.keepCurrentName(argument,suggestion);break;
            case "carryStyle":service.carryStyle(argument);render();break;
            case "scMode":
                if ("gen2".equals(argument)||"gen4".equals(argument)||"i3".equals(argument)||"auto".equals(argument)){
                    service.scMode(argument);nextCheck=0;render();
                }
                break;
            case "syncGan":
                toast(service.syncGan(argument)?"已请求补发当前图案，请在魔方星球核对。":"请确认已订阅，停手两秒后再试。");
                break;
            case "qyHistory":
                if("on".equals(argument)||"off".equals(argument))service.qiyiHistory("on".equals(argument));
                break;
            case "speed":
                if("fast".equals(argument)||"normal".equals(argument))service.speed("fast".equals(argument));
                break;
            case "select":
                String[] s=argument.split("\\|",-1);if(s.length==4 && ("2".equals(s[3])||"3".equals(s[3])))
                    service.choose(s[0],s[1],s[2],Integer.parseInt(s[3]));
                break;
            case "start":scan(false,true);break;
            case "solo":scan(true,true);break;
            case "nearby":service.selectNearby(argument);break;
            case "connect":connectPicked(argument);break;
            case "replace":
                boolean solo=service.soloMode();
                if(!asking && service.releaseForSearch(argument))scan(solo,true);
                break;
            case "stop":service.stop();break;
            case "retry":service.retryOutput();break;
            case "restartWcu":{
                final RelayService owner=service;
                if(!owner.canRestartWcu(argument))break;
                new AlertDialog.Builder(this).setTitle("只重开 WCU 广播？")
                    .setMessage("当前 WCU 连接会断开，实体魔方和手机步数会保留。请先暂停练习，等广播恢复后，在 WCU CUBE 里重新连接。")
                    .setNegativeButton("取消",null)
                    .setPositiveButton("重开广播",(dialog,which)->{
                        if(here && service==owner)owner.restartWcu(argument);
                    }).show();
                break;
            }
            case "restoreName":service.restoreName();nextCheck=0;render();break;
            case "tempName":{
                final RelayService owner=service;
                final String chosen=suggestion;
                if(!owner.canBorrowName(argument,chosen))break;
                new AlertDialog.Builder(this).setTitle("临时更改这部手机的蓝牙名？")
                    .setMessage("将系统蓝牙名临时改为 "+chosen+
                        " 并自动重开广播，附近设备可见。部分系统也会修改手机设备名。\n\n原名仅保存在本机，停止转译时尝试恢复。若系统中断应用，重开后请核对原名。")
                    .setNegativeButton("取消",null)
                    .setPositiveButton("临时改名并广播",(dialog,which)->{
                        if(here && service==owner){nextCheck=0;owner.borrowName(argument,chosen);}
                    }).show();
                break;
            }
            case "refresh":service.refresh();break;
            case "reset":service.requestReset(true);break;
            case "reject":service.sync(false,argument);break;
            case "approve":service.sync(true,argument);break;
            case "packets":packetDialog();break;
            case "markAttempt":{
                int mark=service.markAttempt();
                if(mark>0)toast("已标记第 "+mark+" 次尝试。请在魔方星球点连接。");
                break;
            }
            case "report":report();break;
            case "viewDrop":
            case "copyDrop":
            case "clearDrop":dropAction(action);break;
            case "about":about();break;
            case "settings":settings(false);break;
            case "permissions":settings(true);break;
            case "copy":if(!suggestion.isEmpty())copy(suggestion,"已复制建议名称。");break;
            case "self":{
                if(checkingOffline)break;
                checkingOffline=true;health="正在离线自检…";render();
                Thread check=new Thread(()->{
                    String result;
                    try{result=SelfCheck.run();}
                    catch(RuntimeException e){result="离线自检未完成，请稍后再试。";}
                    final String value=result;
                    runOnUiThread(()->{
                        if(isDestroyed() || isFinishing())return;
                        checkingOffline=false;health=value;render();
                    });
                },"CubeBridge-SelfCheck");
                check.setPriority(Thread.MIN_PRIORITY);check.start();break;
            }
            default:break;
        }
    }
    private void safeCommand(String action,String argument){
        try{command(action,argument);}
        catch(RuntimeException failure){toast("操作未完成，请检查蓝牙、权限和当前连接。");}
    }
    private final class Actions {
        @JavascriptInterface public void send(String action,String argument){
            if(action==null||argument==null||action.length()>22||argument.length()>64)return;
            runOnUiThread(()->{if(web!=null)safeCommand(action,argument);});
        }
    }
}
