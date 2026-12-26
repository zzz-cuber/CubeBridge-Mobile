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
    private WebView web;
    private boolean bound,loaded,here,asking,local;
    private String suggestion="",health="",cachedCap="",cachedAlias="";
    private long nextCheck;
    private final Runnable redraw=this::render;
    private final ServiceConnection link=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){
            service=((RelayService.Access)b).service();
            service.observe(redraw); render();
        }
        public void onServiceDisconnected(ComponentName n){
            service=null;toast("转译服务已断开，请重新打开应用。");
        }
    };

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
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
            @Override public void onPageFinished(WebView w,String u){loaded=true;render();}
        });
        web.addJavascriptInterface(new Actions(),"Native");
        android.widget.FrameLayout base=new android.widget.FrameLayout(this);
        base.addView(web);
        if(Build.VERSION.SDK_INT>=35){
            base.setOnApplyWindowInsetsListener((v,i)->{
                android.graphics.Insets inset=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(inset.left,inset.top,inset.right,inset.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        setContentView(base);
        try {
            String html=asset("index.html").replace("/*STYLE*/",asset("style.css")).replace("/*SCRIPT*/",asset("panel.js"));
            web.loadDataWithBaseURL("https://appassets.androidplatform.net/",html,"text/html","UTF-8",null);
        }catch(IOException e){toast("安装包资源缺失，请重新安装。");finish();return;}
        bound=bindService(new Intent(this,RelayService.class),link,BIND_AUTO_CREATE);
    }
    private String asset(String file)throws IOException{
        try(InputStream in=getAssets().open(file);ByteArrayOutputStream b=new ByteArrayOutputStream()){
            byte[] bytes=new byte[4096];int n;while((n=in.read(bytes))>0)b.write(bytes,0,n);
            return new String(b.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    @Override protected void onResume(){super.onResume();here=true;nextCheck=0;render();}
    @Override protected void onPause(){here=false;super.onPause();}
    @Override protected void onDestroy(){
        loaded=here=false;
        if(service!=null)service.unobserve(redraw);
        if(bound)unbindService(link);
        if(web!=null){
            web.removeJavascriptInterface("Native");
            ((ViewGroup)web.getParent()).removeView(web);web.destroy();web=null;
        }
        super.onDestroy();
    }
    private void render(){
        if(!here||!loaded||service==null||web==null)return;
        try{
            JSONObject v=service.view();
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
                boolean match=suggestion.equals(cachedAlias);
                v.put("match",match).put("suggestion",suggestion);
            }else suggestion="";
            String permissionHint="";
            if(cap.equals("PERMISSION"))permissionHint=Build.VERSION.SDK_INT>=31 ?
                    "搜索前需允许“附近设备”。可点右上角检查权限。" :
                    "搜索前需允许定位权限并打开定位开关。可点右上角检查权限。";
            else if(Build.VERSION.SDK_INT>=31 && needAlias && !permitted(Manifest.permission.BLUETOOTH_ADVERTISE))
                permissionHint="对外广播还需授予附近设备权限。可点右上角检查权限。";
            v.put("cap",cap).put("permissionHint",permissionHint).put("health",health);
            String json=JSONObject.quote(v.toString()).replace("\u2028","\\u2028").replace("\u2029","\\u2029");
            web.evaluateJavascript("window.update && window.update(JSON.parse("+json+"))",null);
            if(!isFinishing() && !isDestroyed() && service.claimPrompt(v.optString("session")))
                compatibility(v);
        }catch(Exception e){toast("暂时无法更新画面，请回到应用重试。");}
    }
    private void compatibility(JSONObject v) {
        final RelayService owner=service;
        final String session=v.optString("session"),chosen=suggestion;
        JSONObject device=v.optJSONObject("selected");
        String model=device==null?"":device.optString("name");
        // The identification affects only wording. Capability comes from live packets.
        boolean i4=model.matches("(?i)^GAN[ _-]?i4(?:[_ -].*)?$") ||
                v.optString("hardware").matches("(?i)^GAN[ _-]?i4(?:[_ -].*)?$");
        String title=(i4?"GAN i4":"GAN 三阶")+" → 奇艺 Smart Player Pro";
        String message="默认转译时，奇艺 Smart Player Pro 无法显示魔方的陀螺仪状态。各面转动仍可同步，整体转动魔方时画面不会随之转向。\n\n"+
            "收到实体姿态数据后，可以在「空间姿态」里单独试发。奇艺是否显示仍需实测。";
        boolean offer=owner.canBorrowName(session,chosen) && !v.optBoolean("match");
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(title);
        if(offer) {
            message+="\n\n搜不到设备时，可在此临时将手机蓝牙名改为 "+chosen+" 并重新广播。附近设备可见，部分系统也会更改手机设备名。原名仅保存在本机，停止转译时尝试恢复。";
            dialog.setNegativeButton("保持原名",null).setPositiveButton("临时改名并广播",(d,w)->{
                if(here && service==owner) {nextCheck=0;owner.borrowName(session,chosen);}
            });
        } else dialog.setPositiveButton("知道了",null);
        dialog.setMessage(message).show();
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    private boolean permitted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private void scan(boolean only,boolean mayAsk){scanOrOpen(only,mayAsk,false);}
    private void scanOrOpen(boolean only,boolean mayAsk,boolean g2m){
        if(service==null||asking||isFinishing()||isDestroyed())return;
        if(G2mHost.busy()){toast("请先退出 G2M，等蓝牙释放后再试。");return;}
        if(g2m && !service.idleForTwoShortcut()){
            toast("请先停止 CubeBridge，等蓝牙释放和原名恢复后再进入。");return;
        }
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
            if(!g2m && Build.VERSION.SDK_INT>=33&&!permitted(Manifest.permission.POST_NOTIFICATIONS))
                required.add(Manifest.permission.POST_NOTIFICATIONS);
            asking=true;requestPermissions(required.toArray(new String[0]),g2m?92:91);return;
        }
        String cap=RelayService.capability(this);
        if(cap.equals("OFF")){toast("请先开启蓝牙，再点搜索。");settings(false);return;}
        if(cap.equals("NONE")||cap.equals("PERMISSION")){toast("无法访问手机蓝牙，请检查系统权限。");return;}
        if(Build.VERSION.SDK_INT<31 && Settings.Secure.getInt(getContentResolver(),Settings.Secure.LOCATION_MODE,0)==0){
            toast("旧版安卓请先打开定位开关，再搜索蓝牙。");return;
        }
        if(!only&&cap.equals("SCAN_ONLY")){toast("手机未提供广播能力，可先用单机验转。");render();return;}
        if(!G2mHost.restoreName(this)){
            toast("正在核对 G2M 的原蓝牙名，请保持蓝牙开启，稍后再试。");return;
        }
        if(g2m){
            if(service.idleForTwoShortcut())G2mHost.launch(this);
        }else service.scan(only);
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] g){
        super.onRequestPermissionsResult(req,p,g);
        if(req==91 || req==92){
            if(!asking||service==null){asking=false;toast("授权已返回，请再次点击原来的测试方式。");return;}
            asking=false;nextCheck=0;scanOrOpen(local,false,req==92);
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
    private void enterG2m(){
        if(asking || !service.idleForTwoShortcut()){
            toast("请先选择二阶，等待蓝牙释放和手机原名恢复。");return;
        }
        new AlertDialog.Builder(this).setTitle("G2M Bridge V1.1")
            .setMessage("原作者 hjleva  ·  已获授权集成\n\n先复原 GAN 251 UI，在下一页点「启动桥接」。附近有多只魔方时，用「选择 GAN 魔方」。\n\n原版会尝试临时更改手机蓝牙名。请等识别为 WCU_MY22 后，再在另一台设备的 WCU CUBE 里连接。\n\n退出前请点「停止桥接」，再按系统返回。日志可能包含蓝牙地址，分享前请遮挡。")
            .setNegativeButton("取消",null)
            .setPositiveButton("进入 G2M",(d,w)->{if(here)scanOrOpen(false,true,true);}).show();
    }
    private void about(){
        String signer=installedSigner();
        String status=RELEASE_CERT.equals(signer)?"与制作者「z的三次方」的发布证书一致":
            signer.matches("[0-9a-f]{64}")?"与原发布证书不同，可能是自行编译或第三方修改的版本":"无法核对签名";
        String value="Android 版移植与开发\nz的三次方（GitHub · zzz-cuber）\n"+
            "CubeBridge Mobile "+installedVersion()+"\n\n"+
            "G2M Bridge V1.1 原作者 hjleva\nhttps://github.com/hjleva/G2M-Bridge\n经作者授权集成为独立板块。\n\n"+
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
        final String[] files={"THIRD_PARTY_NOTICES.md","GPL-3.0.txt","gan2x2ui.txt","smartcube-web-bluetooth.txt","G2M-Bridge.txt","Kotlin-Apache-2.0.txt"};
        final String[] names={"来源、署名与修改说明","GNU GPL v3","gan2x2ui · MIT","smartcube-web-bluetooth · MIT","G2M Bridge V1.1 · hjleva","Kotlin · Apache 2.0"};
        new AlertDialog.Builder(this).setTitle("开源许可").setItems(names,(d,i)->{
            try{
                new AlertDialog.Builder(this).setTitle(names[i]).setMessage(asset(files[i]))
                    .setNegativeButton("返回",(dd,w)->licenses()).setPositiveButton("关闭",null).show();
            }catch(IOException e){toast("未能读取许可，请查看项目主页。");}
        }).setPositiveButton("关闭",null).show();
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
    private void command(String action,String argument){
        if(service==null||!here||isFinishing()||isDestroyed())return;
        switch(action){
            case "g2m":enterG2m();break;
            case "my22gan":
                if(asking)break;
                if(service.selectMy22Gan())scan(false,true);
                else toast("请先选择二阶，并等待上次连接释放。");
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
            case "connect":service.connect(argument);break;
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
            case "center":service.center(argument);break;
            case "sensor":service.sensor(argument);break;
            case "pocketOn":service.pocketKeep(argument,true);break;
            case "pocketOff":service.pocketKeep(argument,false);break;
            case "poseOff":service.forwardPose(argument,false);break;
            case "poseOn":{
                final RelayService owner=service;
                if(!owner.canRelayPose(argument))break;
                final long subscribed=owner.poseSubscription();
                new AlertDialog.Builder(this).setTitle("试发实体姿态？")
                    .setMessage("只发本次连接中实际收到的姿态。原厂 App 可能忽略、方向不准或断开，建议只在练习页测试。重连后自动关闭。")
                    .setNegativeButton("取消",null).setPositiveButton("开始试发",(d,w)->{
                        if(here && service==owner && owner.poseSubscription()==subscribed)
                             owner.forwardPose(argument,true);
                    }).show();
                break;
            }
            case "marker":service.switchMarker(argument);break;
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
            case "report":report();break;
            case "viewDrop":
            case "copyDrop":
            case "clearDrop":dropAction(action);break;
            case "about":about();break;
            case "settings":settings(false);break;
            case "permissions":settings(true);break;
            case "copy":if(!suggestion.isEmpty())copy(suggestion,"已复制建议名称。");break;
            case "self":health=SelfCheck.run();render();break;
            default:break;
        }
    }
    private final class Actions {
        @JavascriptInterface public void send(String action,String argument){
            if(action==null||argument==null||action.length()>22||argument.length()>64)return;
            runOnUiThread(()->{try{command(action,argument);}catch(RuntimeException e){toast("操作未完成，请检查蓝牙、权限和当前连接。");}});
        }
    }
}
