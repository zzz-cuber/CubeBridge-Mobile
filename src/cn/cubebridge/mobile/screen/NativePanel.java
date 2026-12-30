// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Fully local fallback for phones where Android System WebView cannot start.
 * This is a second view of the very same service. It never opens a BLE device,
 * replays a command or stores its own copy of a session.
 */
final class NativePanel extends ScrollView {
    private static final int INK=0xff112a4c,GRAY=0xff47607b,BLUE=0xff185ade,
        PALE=0xffe5efff,WHITE=0xffffffff,WARN=0xff9a4600,GREEN=0xff087553;
    private static final String[] BRANDS={"gan","moyu","qiyi"};
    private final Activity activity;
    private final BiConsumer<String,String> send;
    private final LinearLayout box;
    private String layout="",approvalId="",contextKey="";
    private AlertDialog approval;
    private CubeMiniView diagram;
    private TextView note,detail,secondary,buddy,live,opening;
    private int sequence;
    private JSONObject current;
    NativePanel(Activity a,BiConsumer<String,String> actions){
        super(a);activity=a;send=actions;setFillViewport(true);setBackgroundColor(0xfff4f7fc);
        box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16),dp(12),dp(16),dp(28));addView(box,-1,-2);
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable round(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private void add(LinearLayout parent,View child,int h,int top){
        boolean across=parent.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(across?0:-1,h<0?h:dp(h),across?1:0);
        params.topMargin=dp(top);
        if(across&&parent.getChildCount()>0)params.leftMargin=dp(6);
        parent.addView(child,params);
    }
    private LinearLayout row(){
        LinearLayout r=new LinearLayout(activity);r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);add(box,r,-2,0);return r;
    }
    private TextView label(LinearLayout parent,String text,int size,int color,boolean bold,int margin){
        TextView l=new TextView(activity);l.setTextSize(size);l.setTextColor(color);
        if(bold)l.setTypeface(Typeface.DEFAULT_BOLD);
        l.setLineSpacing(dp(2),1f);
        add(parent,l,-2,margin);display(l,text);return l;
    }
    private static void display(TextView label,String text){
        if(label==null)return;
        if(!text.contentEquals(label.getText()))label.setText(text);
        int visibility=text.isEmpty()?GONE:VISIBLE;
        if(label.getVisibility()!=visibility)label.setVisibility(visibility);
    }
    private void h(String text){label(box,text,15,INK,true,14);}
    private TextView hint(String text){return label(box,text,13,GRAY,false,6);}
    private Button button(LinearLayout row,String text,boolean active,String action,String arg){
        Button b=new Button(activity);b.setText(text);b.setAllCaps(false);
        b.setTextSize(14);b.setTypeface(Typeface.DEFAULT_BOLD);b.setElevation(0);
        b.setStateListAnimator(null);b.setPadding(dp(6),dp(9),dp(6),dp(9));
        b.setMinimumHeight(dp(46));b.setMinHeight(dp(46));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setTextColor(active?WHITE:BLUE);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(active?0x50ffffff:0x32094bcf),
                round(active?BLUE:PALE,12),null));
        int seq=sequence;
        b.setOnClickListener(v->{if(seq==sequence&&v.isAttachedToWindow())send.accept(action,arg);});
        add(row,b,-2,7);
        return b;
    }
    private Button action(String text,String cmd,String arg){return button(box,text,false,cmd,arg);}
    private void option(String label,String command,String key){
        String ticket=current.optString(key);
        if(!ticket.isEmpty())action(label,command,ticket);
    }
    private static String target(String a){
        return "gan".equals(a)?"魔方星球":"qiyi".equals(a)?"Smart Player Pro":"WCU CUBE";
    }
    private String route(int size,String b,String a,String p){
        if(size==2){
            if("qiyi".equals(b))b="moyu".equals(a)?"gan":"moyu";
            a="gan".equals(b)?"moyu":"gan";
        }
        return b+"|"+a+"|"+p+"|"+size;
    }
    private String signature(JSONObject v){
        // Counters, RSSI, facelets and real-time diagnostics change frequently.
        // Do not tear down controls or interrupt a tap while any of those change.
        StringBuilder key=new StringBuilder();
        for(String k:KEYS)key.append(v.optString(k)).append('\n');
        JSONArray list=v.optJSONArray("devices");
        if("SCAN".equals(v.optString("phase"))&&list!=null)for(int i=0;i<list.length();i++){
            JSONObject d=list.optJSONObject(i);
            if(d!=null)key.append(d.optString("id")).append(':').append(d.optBoolean("available")).append('/');
        }
        return key.toString();
    }
    private static final String[] KEYS=("brand app order profile session phase running stage alias namedAdv "+
        "solo cap permissionHint ready writing approval recovering match suggestion restorable leased naming "+
        "ganIssue ganOpenTitle ganOpenHelp canMini ganTicket directTicket directModelTicket rescueTicket wcuTicket forgetTicket "+
        "fourPhase fourKey fourCount fourHint health hasDrop lastTest poseModel scAuto scFour scI3 carryRoute carryBoard carryStyle "+
        "checkingOffline nameStatus buddyRole buddyWaiting canReset packetMode").split(" ");
    void render(JSONObject v){
        current=v;
        String next=signature(v);
        if(!layout.equals(next)){
            String key=v.optString("phase")+"|"+v.optString("session");
            boolean resetScroll=!contextKey.equals(key);
            contextKey=key;sequence++;box.removeAllViews();
            diagram=null;note=detail=secondary=buddy=live=opening=null;
            build(v);layout=next;
            if(resetScroll)scrollTo(0,0);
        }
        display(note,v.optString("note"));
        display(detail,v.optString("detail"));
        String port=v.optString("ganPort");
        display(secondary,v.optString("outDetail")+(port.isEmpty()?"":"\n"+port+(v.optString("carryStyle").isEmpty()?"":" · "+v.optString("carryStyle"))+" · 手机发送回执\n面转 "+
            v.optInt("ganTurns")+"　图案 "+v.optInt("ganPictures")+"　电量 "+v.optInt("ganLevels")+
            "　姿态 "+v.optInt("ganPoses")+"\n"+v.optString("ganLast")+"\n"+v.optString("ganTrace")));
        display(opening,v.optString("ganOpenCounts")+"\n"+v.optString("ganOpenHelp"));
        display(buddy,v.optString("buddyText"));
        String reset=v.optString("reset");
        if(live!=null)live.setTextColor("实体回读已确认复原。".equals(reset)?GREEN:WARN);
        display(live,reset);
        if(diagram!=null)diagram.update(v);
        syncDialog(v);
    }
    private void build(JSONObject v){
        boolean running=v.optBoolean("running"),solo=v.optBoolean("solo")&&running;
        String b=v.optString("brand"),a=v.optString("app"),p=v.optString("profile");
        String session=v.optString("session"),cap=v.optString("cap"),stage=v.optString("stage");
        int size=v.optInt("order",3);
        boolean two=size==2,ready=v.optBoolean("ready"),scanning="SCAN".equals(v.optString("phase"));
        boolean locked=v.optBoolean("writing")||v.optBoolean("approval")||v.optBoolean("recovering");
        boolean issue=running&&ready&&!solo&&!two&&"gan".equals(a)&&"SUBSCRIBED".equals(stage)&&v.optBoolean("ganIssue");
        LinearLayout title=row();
        label(title,"CubeBridge",20,INK,true,4);
        String bt="ON".equals(cap)?"蓝牙已开":"OFF".equals(cap)?"开启蓝牙":"SCAN_ONLY".equals(cap)?"仅支持扫描":"检查权限";
        button(title,bt,false,"OFF".equals(cap)?"settings":"permissions","");
        label(box,"原生简易界面   /   "+(two?"二阶":"三阶")+"   ·   beta.27",12,GRAY,false,2);
        String to=solo?"本机跟转":b.equals(a)?"同品牌直连":target(a);
        LinearLayout hero=new LinearLayout(activity);hero.setOrientation(LinearLayout.VERTICAL);
        hero.setBackground(round(INK,16));hero.setPadding(dp(14),dp(11),dp(14),dp(11));add(box,hero,-2,11);
        label(hero,RelayService.name(b)+"  →  "+to,20,WHITE,true,0);
        label(hero,solo?"仅本机显示，不对外广播。":b.equals(a)?"原版 App 可直接连同品牌魔方。":
            issue?v.optString("ganOpenTitle"):
            "SUBSCRIBED".equals(stage)?"对端已订阅，请在原版练习页确认跟转。":
            "ADVERTISING".equals(stage)?(!two&&!v.optBoolean("namedAdv")?"正在广播，设备名称可能不显示。":"正在广播，请用另一台设备在原版 App 里连接。"):
            "CONNECTED".equals(stage)?"对端已连接，等它订阅转动。":
            "本机连实体，另一台设备打开原版 App。",13,0xffdfeeff,false,4);
        if(!running)hint(v.optString("permissionHint").replace("右上角","上方"));
        if(!running&&"SCAN_ONLY".equals(cap))hint("本机仅支持扫描，请换另一台支持蓝牙广播的安卓机做中转。");
        detail=hint("");note=label(box,"",14,WARN,true,8);
        if(!running){
            LinearLayout sizes=row();
            button(sizes,"三阶",!two,"select",route(3,b,a,p));
            button(sizes,"二阶",two,"select",route(2,b,a,p));
            h("01   手上的魔方");
            LinearLayout choices=row();
            for(String which:BRANDS)if(!(two&&"qiyi".equals(which)))
                button(choices,RelayService.name(which),b.equals(which),"select",route(size,which,a,p));
            if(two){
                hint(("gan".equals(b)?"GAN 251 UI 连接前请先六面复原。":"魔域 MY22 二阶。")+"目标为 "+target(a)+"。");
                hint("G2M Bridge V1.1  ·  原作者 hjleva");
            }else{
                h("02   想连接的 App");
                LinearLayout apps=row();
                for(String which:BRANDS)
                    button(apps,target(which),a.equals(which),"select",route(3,b,which,p));
        if(!a.equals(b))hint("本版只同步面转动，整颗魔方翻转时画面不会跟着转。");
            }
            if(!a.equals(b))button(box,"双机转译",true,"start","");
            action("单机跟转 · 仅看实物","solo","");
            if(!two&&!b.equals(a)&&"moyu".equals(a)){
                h("魔域连接方案");LinearLayout options=row();
                button(options,"B 默认","B".equals(p),"select",route(3,b,a,"B"));
                button(options,"A 对照","A".equals(p),"select",route(3,b,a,"A"));
            }
            if(!two&&!b.equals(a)&&"gan".equals(a)){
                h("魔方星球连接");LinearLayout options=row();
                boolean auto=v.optBoolean("scAuto");
                button(options,"自动",auto,"scMode","auto");
                button(options,"iCarry",!auto&&!v.optBoolean("scFour")&&!v.optBoolean("scI3"),"scMode","gen2");
                button(options,"i3",!auto&&v.optBoolean("scI3"),"scMode","i3");
                button(options,"i4",!auto&&v.optBoolean("scFour"),"scMode","gen4");
                if(v.optBoolean("carryRoute")){
                    h("iCarry 发送方式");
                    LinearLayout style=row();
                    button(style,"开发板顺序",v.optBoolean("carryBoard"),"carryStyle","board");
                    button(style,"兼容补图",!v.optBoolean("carryBoard"),"carryStyle","compat");
                    hint(v.optBoolean("carryBoard")?"按开发板顺序发送，不自动补图。无需开发板。":"沿用上版，停手 2.5 秒后按需补图。");
                }
                option("忘记上次广播核对","forgetGan","forgetTicket");
            }
        }else{
            if(scanning){
                h("选择自己的魔方");
                hint(two&&"gan".equals(b)?"先将 GAN 251 UI 六面复原，再转动唤醒。":"转动唤醒，核对名称和尾号后点选。");
                devices(v,size,b);
            }else if(ready){
                diagram=new CubeMiniView(activity);add(box,diagram,136,10);
            }
            if(!solo&&!scanning&&(ready||!"OFF".equals(stage))){
                String alias=v.optString("alias");
                if(alias.isEmpty())alias=v.optString("suggestion");
                boolean inAir="ADVERTISING".equals(stage)||"CONNECTED".equals(stage)||"SUBSCRIBED".equals(stage);
                boolean withName=inAir&&v.optBoolean("namedAdv");
                if(!alias.isEmpty())label(box,(withName?"广播已带名称   ":"建议蓝牙名   ")+alias,16,INK,true,11);
                if("ADVERTISING".equals(stage)&&!two&&!withName)
                    label(box,"本次广播未带名称。若找不到魔方，可确认临时改名并重开广播。",13,WARN,true,5);
                if(issue){
                    opening=label(box,"",14,WARN,false,10);
                    action("查看连接摘要","report","");
                    if(!locked)output(v,stage,session);
                }
                secondary=hint("");
                if(!locked&&!two&&ready&&!"SUBSCRIBED".equals(stage))output(v,stage,session);
            }
            if(ready&&!locked){
                check(v);
                if(v.optBoolean("canMini"))action("打开小窗","mini",session);
                if(!issue&&!solo&&!two&&"SUBSCRIBED".equals(stage))output(v,stage,session);
            }
            live=label(box,"",14,GREEN,true,8);
            if(ready&&!locked){
                hint("复原同步会写回芯片。仅在实物已复原、停手两秒后使用。");
                LinearLayout sync=row();
                if(!two)button(sync,"刷新图案",false,"refresh","");
                if(v.optBoolean("canReset",true))button(sync,"复原同步",false,"reset","");
            }
            if(!scanning&&!locked)action("断开并换一只","replace",session);
            Button end=action(scanning?"取消搜索":"停止转译","stop","");
            end.setTextColor(0xffba352e);end.setBackground(round(0xffffe9e7,12));
        }
        hint(v.optString("nameStatus"));
        if(v.optBoolean("restorable"))action("恢复原蓝牙名","restoreName","");
        if(!two){
            buddy=hint("");
            if(!running){
                action("协助手机核对广播","assistGan","");
                action("设置常用协助设备","buddySetup","");
            }
            if(v.optInt("buddyRole")>0&&!v.optBoolean("buddyWaiting"))action("重试协助","buddyRetry","");
        }
        if(!issue&&(running||v.optBoolean("lastTest")))action("查看连接摘要","report","");
        switch(v.optString("packetMode")){
            case "off":action("逐包日志","packets","");break;
            case "armed":hint("仅下一轮双机转译会记录。");action("取消记录","packets","");break;
            case "active":
                hint("逐包记录中，停止转译后可保存。");
                action("标记连接尝试","markAttempt","");action("查看计数","packets","");break;
            case "waiting":hint("正在收尾，等待断开结果。");break;
            case "ready":hint("上次逐包日志仅存内存。");action("保存逐包日志","packets","");break;
        }
        if(v.optBoolean("hasDrop"))action("查看上次断连","viewDrop","");
        if(!running){
            if(!v.optBoolean("checkingOffline"))action("离线自检","self","");
            hint(v.optString("health"));action("恢复常规界面","viewRegular","");
        }
        action("关于、来源与许可","about","");
        label(box,"制作者：z的三次方  ·  0.2.0-beta.28",12,GRAY,false,14).setGravity(Gravity.CENTER);
    }
    private void devices(JSONObject v,int size,String brand){
        JSONArray list=v.optJSONArray("devices");
        if(list==null||list.length()==0){hint("正在搜索附近的智能魔方…");return;}
        for(int i=0;i<list.length();i++){
            JSONObject d=list.optJSONObject(i);
            if(d==null)continue;
            boolean match=brand.equals(d.optString("brand"))&&size==d.optInt("order");
            boolean ok=d.optBoolean("available");
            String line=d.optString("name")+"  ·  "+d.optString("tail")+"\n"+
                RelayService.name(d.optString("brand"))+(d.optInt("order")==2?"二阶":"三阶")+
                (!ok?"  暂不可连":!match?"  切换组合":d.optBoolean("known")?"  上次连接":"  点此连接");
            Button choice=button(box,line,ok&&match,match?"connect":"nearby",d.optString("id"));
            choice.setEnabled(ok);if(!ok)choice.setAlpha(.55f);
        }
    }
    private void output(JSONObject v,String stage,String session){
        boolean wait="NAME".equals(stage),adv="ADVERTISING".equals(stage),sub="SUBSCRIBED".equals(stage);
        if((adv||wait)&&!v.optBoolean("naming")){
            if(!v.optBoolean("leased")&&!v.optBoolean("restorable")&&!v.optBoolean("namedAdv")&&
                    (wait||!v.optBoolean("match"))&&!v.optString("suggestion").isEmpty())
                button(box,wait?"临时改名并广播":"临时改名并重新广播",true,"tempName",session);
            if(wait)action("保持原名","keepName",session);
            if(adv)option("核对本次广播","ganAddress","ganTicket");
        }
        if("ERROR".equals(stage))action("重试广播","retry","");
        if(adv||sub){
            option("换方式直连","retryDirect","directTicket");
            option("换到 "+v.optString("directModel")+" 试连","retryDirectModel","directModelTicket");
        }
        if(sub){
            option("重开并核对广播","rescueGan","rescueTicket");
            option("只重开 WCU 广播","restartWcu","wcuTicket");
            if("gan".equals(v.optString("app"))&&!v.optBoolean("ganIssue")&&v.optBoolean("ganStateSent"))action("补发当前图案","syncGan",session);
        }
    }
    private void check(JSONObject v){
        String stamp=v.optString("fourKey"),phase=v.optString("fourPhase");
        if(stamp.isEmpty())return;
        boolean active="move".equals(phase)||"sent".equals(phase)||"ask".equals(phase);
        if(active)h("练习页核对   "+v.optInt("fourCount")+" / 4     R   U   U′   R′");
        label(box,v.optString("fourHint"),14,"match".equals(phase)?GREEN:
            ("miss".equals(phase)||"retry".equals(phase))?WARN:INK,true,8);
        if(!active)button(box,"idle".equals(phase)?"在练习页核对四步":"重新核对四步",true,"stepsBegin",stamp);
        if("ask".equals(phase)){
            LinearLayout choices=row();
            button(choices,"每步一致",true,"stepsYes",stamp);
            button(choices,"没有跟转",false,"stepsNo",stamp);
        }
        if(active)action("结束核对","stepsStop",stamp);
    }
    private void syncDialog(JSONObject v){
        String token=v.optBoolean("approval")&&!v.optBoolean("writing")&&v.optLong("ticket")>0?v.optString("ticket"):"";
        if(token.equals(approvalId))return;
        dismissPrompt();approvalId=token;
        if(token.isEmpty()||activity.isFinishing()||activity.isDestroyed())return;
        AlertDialog dialog=new AlertDialog.Builder(activity)
            .setTitle(v.optBoolean("fromPhone")?"确认复原同步？":target(v.optString("app"))+" 请求复原同步")
            .setMessage("请核对实物六面已经复原。确认后会写回魔方芯片并回读状态，请保持魔方静止。15 秒内未确认将取消。")
            .setNegativeButton("取消",(d,w)->send.accept("reject",token))
            .setOnCancelListener(d->send.accept("reject",token))
            .setPositiveButton("已复原，写回实物",(d,w)->send.accept("approve",token)).create();
        approval=dialog;dialog.show();
        Button confirm=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        confirm.setEnabled(false);
        confirm.postDelayed(()->{
            if(dialog==approval&&dialog.isShowing()&&token.equals(approvalId))confirm.setEnabled(true);
        },550);
    }
    void dismissPrompt(){
        if(approval!=null)approval.dismiss();
        approval=null;approvalId="";
    }
    @Override protected void onDetachedFromWindow(){dismissPrompt();super.onDetachedFromWindow();}
}
