// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/** View-level rendering and dispatch checks. Uses only synthetic JSON. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={26,29,31,35,36})
@LooperMode(LooperMode.Mode.PAUSED)
public class NativePanelTest {
    ActivityController<Activity> owner;
    NativePanel panel;
    List<String> events=new ArrayList<>();
    JSONObject v;
    @Before public void boot()throws Exception{
        owner=Robolectric.buildActivity(Activity.class).setup();
        panel=new NativePanel(owner.get(),(a,s)->events.add(a+"="+s));
        owner.get().setContentView(panel);
        v=new JSONObject().put("brand","gan").put("app","moyu").put("order",3).put("profile","B")
            .put("cap","ON").put("phase","IDLE").put("session","9").put("stage","OFF");
        paint();
    }
    @After public void close(){
        panel.dismissPrompt();owner.pause().stop().destroy();
    }
    private static void waitFor(int millis){
        shadowOf(Looper.getMainLooper()).idleFor(millis,TimeUnit.MILLISECONDS);
    }
    private void paint(){
        panel.render(v);
        panel.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),
                      View.MeasureSpec.makeMeasureSpec(568,View.MeasureSpec.EXACTLY));
        panel.layout(0,0,320,568);
    }
    private TextView find(View p,String value){return find(p,value,false);}
    private TextView find(View p,String value,boolean requireButton){
        if(p==null||p.getVisibility()!=View.VISIBLE)return null;
        if(p instanceof TextView t&&(!requireButton||p instanceof Button)&&t.getText().toString().contains(value))return t;
        if(p instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){
            TextView found=find(group.getChildAt(i),value,requireButton);
            if(found!=null)return found;
        }
        return null;
    }
    private void click(String name,String expected){
        TextView view=find(panel,name,true);assertNotNull(name,view);assertTrue(name,view.isEnabled());
        assertTrue(view.isAttachedToWindow());assertTrue(view.performClick());
        assertEquals(Collections.singletonList(expected),events);events.clear();
    }
    private void active()throws Exception{
        v.put("running",true).put("ready",true).put("phase","RUN").put("stage","SUBSCRIBED")
         .put("faces","UUUUUUUUURRRRRRRRRFFFFFFFFFDDDDDDDDDLLLLLLLLLBBBBBBBBB")
         .put("canMini",true).put("fourKey","9-1").put("fourPhase","idle").put("fourCount",0);
        paint();
    }
    @Test public void routesAndPermissions()throws Exception{
        click("双机转译","start=");click("单机跟转","solo=");click("二阶","select=gan|moyu|B|2");
        click("Smart Player","select=gan|qiyi|B|3");click("恢复常规","viewRegular=");
        v.put("cap","PERMISSION").put("order",2).put("permissionHint","需要附近设备");paint();
        assertNull(find(panel,"奇艺"));assertNotNull(find(panel,"hjleva"));assertNotNull(find(panel,"需要附近设备"));
        click("检查权限","permissions=");click("魔域","select=moyu|gan|B|2");
        v.put("cap","OFF");paint();click("开启蓝牙","settings=");
        v.put("cap","SCAN_ONLY");paint();assertNotNull(find(panel,"本机仅支持扫描"));
        v.put("cap","ON").put("order",3).put("app","gan");paint();assertNull(find(panel,"双机转译"));
    }
    @Test public void scanDoesNotShiftOnRssi()throws Exception{
        JSONObject d=new JSONObject().put("available",true).put("id","9-8").put("brand","gan")
            .put("name","GANi4_DEMO").put("order",3).put("tail","DEMO").put("rssi",-90);
        v.put("phase","SCAN").put("running",true).put("devices",new JSONArray().put(d));paint();
        TextView old=find(panel,"GANi4_DEMO");assertNotNull(old);
        d.put("rssi",-40);paint();assertSame(old,find(panel,"GANi4_DEMO"));
        click("GANi4_DEMO","connect=9-8");
        d.put("id","9-9").put("brand","qiyi").put("name","QY-QYSC-S-DEMO");paint();
        old.performClick();assertTrue(events.isEmpty());click("QY-QYSC-S-DEMO","nearby=9-9");
        d.put("available",false);paint();assertFalse(find(panel,"QY-QYSC-S-DEMO").isEnabled());
    }
    @Test public void subscriptionAndPip()throws Exception{
        active();click("打开小窗","mini=9");click("在练习页核对四步","stepsBegin=9-1");
        v.put("fourPhase","move").put("fourHint","现在拧 R").put("fourKey","9-2");paint();
        TextView stop=find(panel,"结束核对");assertNotNull(stop);
        for(int n=0;n<80;n++){v.put("turns",n);paint();}
        assertSame(stop,find(panel,"结束核对"));assertTrue(events.isEmpty());click("结束核对","stepsStop=9-2");
        v.put("fourPhase","ask").put("fourKey","9-3");paint();stop.performClick();assertTrue(events.isEmpty());
        click("每步一致","stepsYes=9-3");click("没有跟转","stepsNo=9-3");
        v.remove("fourKey");v.put("stage","ADVERTISING");paint();assertNull(find(panel,"每步一致"));
        v.put("alias","WCU_MY32_1122").put("namedAdv",false);paint();
        assertNotNull(find(panel,"本次广播未带名称"));assertNotNull(find(panel,"建议蓝牙名"));
        v.put("namedAdv",true);paint();assertNotNull(find(panel,"广播已带名称"));
        assertNull(find(panel,"本次广播未带名称"));v.put("namedAdv",false);
        v.put("stage","NAME").put("suggestion","GAN356iCarry");paint();
        click("临时改名并广播","tempName=9");click("保持原名","keepName=9");
        for(String k:new String[]{"writing","approval","recovering"}){
            v.put(k,true);paint();assertNull(find(panel,"打开小窗"));assertNull(find(panel,"断开并换一只"));v.put(k,false);
        }
    }
    @Test public void openingWarningAndLateQuery()throws Exception{
        v.put("brand","moyu").put("app","gan").put("ganStateSent",true).put("ganIssue",true)
         .put("ganOpenTitle","首步回执前有写入未识别").put("ganOpenCounts","未识别 2 条")
         .put("ganOpenHelp","请先保存摘要。").put("rescueTicket","review").put("directTicket","try");
        active();
        assertNotNull(find(panel,"首步回执前"));assertNull(find(panel,"补发当前图案"));
        TextView retry=find(panel,"换方式直连",true);
        assertNotNull(retry);assertNotNull(find(panel,"未识别 2 条"));
        v.put("ganOpenCounts","未识别 4 条");paint();
        assertSame(retry,find(panel,"换方式直连",true));assertNotNull(find(panel,"未识别 4 条"));
        click("查看连接摘要","report=");click("换方式直连","retryDirect=try");
        click("重开并核对广播","rescueGan=review");
        v.put("ganIssue",false).put("directTicket","").put("rescueTicket","");paint();
        assertNull(find(panel,"首步回执前"));retry.performClick();assertTrue(events.isEmpty());
        click("补发当前图案","syncGan=9");
    }
    @Test public void approvalRequiresFreshTap()throws Exception{
        active();click("复原同步","reset=");
        v.put("approval",true).put("ticket",45).put("fromPhone",false);paint();
        AlertDialog first=ShadowAlertDialog.getLatestAlertDialog();assertTrue(first.isShowing());
        Button approval=first.getButton(AlertDialog.BUTTON_POSITIVE);assertFalse(approval.isEnabled());
        waitFor(300);v.put("ticket",46);paint();
        AlertDialog second=ShadowAlertDialog.getLatestAlertDialog();assertNotSame(first,second);
        assertFalse(first.isShowing());assertTrue(second.isShowing());waitFor(300);
        assertFalse(approval.isEnabled());assertFalse(second.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        assertTrue(events.isEmpty());waitFor(300);assertTrue(second.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        second.getButton(AlertDialog.BUTTON_POSITIVE).performClick();waitFor(20);
        assertEquals(Collections.singletonList("approve=46"),events);events.clear();
        v.put("approval",false).put("reset","确认超时，未执行同步。");paint();assertFalse(second.isShowing());
        assertNotEquals(0xff087553,find(panel,"确认超时").getCurrentTextColor());
        v.put("reset","实体回读已确认复原。");paint();
        assertEquals(0xff087553,find(panel,"实体回读已确认复原").getCurrentTextColor());
        v.put("approval",true).put("ticket",47);paint();ShadowAlertDialog.getLatestAlertDialog().cancel();waitFor(30);
        assertEquals(Collections.singletonList("reject=47"),events);
    }
    @Test public void carrySelectionAndDisconnect()throws Exception{
        v.put("brand","moyu").put("app","gan").put("carryRoute",true).put("carryBoard",true);
        paint();
        click("兼容补图","carryStyle=compat");
        v.put("carryBoard",false);paint();assertNotNull(find(panel,"2.5 秒"));
        click("开发板顺序","carryStyle=board");
        v.put("carryBoard",true).put("carryStyle","开发板顺序").put("ganPort","iCarry · 28BE4CB6");
        active();
        assertNull(find(panel,"兼容补图",true));
        assertNotNull(find(panel,"开发板顺序"));
        click("停止转译","stop=");
        v.put("running",false).put("ready",false).put("stage","OFF").put("phase","IDLE")
            .put("lastTest",true).put("note","转译已停，等待安卓报告目标设备断开。");paint();
        assertNotNull(find(panel,"等待安卓"));
        v.put("note","转译已停，目标断开未确认。请在原版 App 断开并刷新设备页。");paint();
        assertNotNull(find(panel,"未确认"));assertNull(find(panel,"等待安卓"));
        click("查看连接摘要","report=");
        v.put("carryRoute",false).put("scFour",true).put("note","");paint();
        assertNull(find(panel,"兼容补图",true));
    }
    @Test public void optionalPacketLog()throws Exception{
        v.put("brand","moyu").put("app","gan").put("packetMode","off");paint();
        click("逐包日志","packets=");assertNull(find(panel,"标记连接尝试"));
        v.put("packetMode","armed");paint();click("取消记录","packets=");
        v.put("packetMode","active");active();
        click("标记连接尝试","markAttempt=");click("查看计数","packets=");
        v.put("packetMode","waiting").put("running",false).put("stage","OFF");paint();
        assertNotNull(find(panel,"等待断开结果"));assertNull(find(panel,"保存逐包日志"));
        v.put("packetMode","ready");paint();click("保存逐包日志","packets=");
    }
    @Test public void feedbackRecovery()throws Exception{
        v.put("lastTest",true).put("hasDrop",true).put("restorable",true);paint();
        click("恢复原蓝牙名","restoreName=");click("查看上次断连","viewDrop=");click("查看连接摘要","report=");
        v.put("checkingOffline",true).put("health","自检中");paint();assertNotNull(find(panel,"自检中"));
        v.put("checkingOffline",false).put("health","通过");paint();click("离线自检","self=");
    }
}
