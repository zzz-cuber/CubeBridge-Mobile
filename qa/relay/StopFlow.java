// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.*;
import android.content.Intent;
import android.os.Handler;
import java.util.Arrays;

/** Simulates Android callbacks. No claim about the original app or a physical radio. */
final class StopFlow {
    private static int cases;
    static RelayFlow create(int api,boolean compat,boolean subscribe){
        Handler.clear();
        RelayFlow f=new RelayFlow(api,"moyu","gan",true,true);
        f.override="gen2";
        if(compat)f.app.getSharedPreferences("settings",0).edit().putBoolean("my3.carry.board27",false).apply();
        DirectFlow.prepare(f,false,false);
        f.check(f.yes("carryRoute") && f.yes("carryBoard")!=compat,"route or saved mode");
        f.app.carryStyle(compat?"board":"compat");
        f.check(f.yes("carryBoard")!=compat,"live switch");
        if(subscribe)f.attach(false,true);
        else f.peripheral=f.app.m.server;
        return f;
    }
    static void done(RelayFlow f,String expected,int requests){
        Handler.run(2400);
        f.check(!f.yes("running") && f.physical.closed && f.peripheral.closed &&
                !f.app.m.adapter.radio.active && f.app.m.adapter.name.equals("owner"),"radio release");
        f.check(f.peripheral.cancelCalls==requests && f.peripheral.closeCalls==1,"cancel/close count");
        f.check(f.app.report().contains("OUT_STOP_"+expected) && f.app.report().contains("停止结果") &&
                !f.str("note").contains("等待安卓") && f.app.stopCount>=1,"missing final state "+expected);
        if(requests>0)f.check(f.peripheral.cancelled==f.client && f.app.m.checked==f.client &&
            f.app.m.queries==1 && f.app.report().contains("清理前系统 GATT"),"wrong owner or missing profile");
        else f.check(f.app.m.queries==0,"queried an unrelated device");
        if(expected.startsWith("ACK"))f.check(f.str("note").contains("安卓已报告"),"missing event");
        else f.check(!f.str("note").contains("安卓已报告"),"false success");
        f.app.onDestroy();Handler.clear();++cases;
    }
    static void acknowledged(int api,boolean notification){
        RelayFlow f=create(api,false,true);
        f.peripheral.disconnectDelay=-1;
        f.burst(4,true);
        int packets=f.peripheral.packets.size(),stops=f.app.stopCount;
        if(notification){
            f.app.onStartCommand(new Intent(f.app,RelayService.class).setAction("cn.cubebridge.mobile.STOP"),0,2);
        }else f.app.stop();
        f.app.stop();Handler.run(0);
        f.check(!f.yes("running") && f.str("note").contains("等待安卓") && f.physical.closed &&
                !f.app.m.adapter.radio.active && !f.peripheral.closed && f.peripheral.cancelCalls==1 &&
                f.app.stopCount==stops,"premature completion");
        f.peripheral.cb.onConnectionStateChange(new BluetoothDevice(),0,0);
        f.peripheral.cb.onConnectionStateChange(f.client,0,2);
        f.peripheral.cb.onCharacteristicWriteRequest(f.client,100,f.writeToApp,false,true,0,new byte[20]);
        Handler.run(599);
        f.check(!f.peripheral.closed && f.peripheral.cancelCalls==1 && !f.app.m.adapter.radio.active &&
                f.peripheral.packets.size()==packets,"unrelated callback or post-stop traffic");
        if(notification){
            Handler.run(1);
            f.check(!f.peripheral.closed && f.peripheral.cancelCalls==2,"no retry");
        }
        int status=notification?19:0;
        f.peripheral.cb.onConnectionStateChange(f.client,status,0);
        f.peripheral.cb.onConnectionStateChange(f.client,status,0);
        Handler.run(0);
        f.check(f.peripheral.closed && f.app.stopCount==stops+1,"delayed teardown");
        done(f,notification?"ACK_19_2":"ACK_0_1",notification?2:1);
    }
    static void timeout(int api,boolean rejected){
        RelayFlow f=create(api,false,true);
        f.peripheral.disconnectDelay=2250;
        if(rejected)f.peripheral.failRequests=2;
        f.app.stop();Handler.run(1799);
        f.check(f.peripheral.cancelCalls==2 && !f.peripheral.closed,"timeout boundary");
        Handler.run(1);
        f.check(f.str("note").contains("未确认") && f.peripheral.closed,"silent stack");
        String note=f.str("note");
        f.peripheral.cb.onConnectionStateChange(f.client,0,0);
        Handler.run(3000);
        f.check(note.equals(f.str("note")),"late callback changed outcome");
        done(f,rejected?"REQUEST_ERROR_2":"TIMEOUT_2",2);
    }
    static void owner(int api,boolean connected){
        RelayFlow f=create(api,false,false);
        if(connected){
            f.peripheral.cb.onConnectionStateChange(f.client,0,2);Handler.run(1);
            f.check("CONNECTED".equals(f.str("stage")),"link only");
        }
        f.app.stop();
        done(f,connected?"NO_ACCESS_0":"NO_LINK_0",0);
    }
    static void errors(int api){
        RelayFlow f=create(api,false,true);
        f.peripheral.failRequests=1;f.peripheral.failClose=true;
        f.app.stop();Handler.run(629);
        f.check(!f.peripheral.closed,"early close on request error");
        Handler.run(1);f.check(f.str("note").contains("清理异常"),"hidden cleanup failure");
        done(f,"ACK_0_2_CLEANUP_ERROR",2);
    }
    static void interrupt(int api,boolean destroy){
        RelayFlow f=create(api,false,true);
        for(byte[] frame:f.source.move(2,0,RelayFlow.now()))f.physical.notify(frame);
        Handler.run(0);
        f.check(f.peripheral.pending,"expected pending notification");
        int packets=f.peripheral.packets.size();
        if(destroy)f.app.onDestroy();else f.app.stop();
        Handler.run(0);
        f.peripheral.ack(f.client,0);Handler.run(31);
        f.check(f.peripheral.closed && f.peripheral.packets.size()==packets && !f.app.m.adapter.radio.active,
                "notification resumed after stop");
        if(destroy){Handler.clear();++cases;}
        else done(f,"ACK_0_1",1);
    }
    static void restart(int api){
        RelayFlow f=create(api,false,true);
        f.peripheral.disconnectDelay=800;
        int stops=f.app.stopCount;
        f.check(f.app.releaseForSearch(f.str("session")),"stop and search");
        f.app.scan(false);Handler.run(2700);
        f.check(f.yes("running") && f.str("phase").equals("SCAN") && !f.app.report().contains("OUT_STOP_") &&
                !f.str("note").contains("已停") && f.peripheral.closed && f.app.stopCount==stops,
                "old close overwrote next scan");
        f.app.stop();f.app.onDestroy();Handler.clear();++cases;
    }
    static void mode(int api,boolean compat){
        RelayFlow f=create(api,compat,true);
        f.check(f.num("ganPictures")==(compat?1:2) && f.num("ganPoses")==0 &&
                f.str("carryStyle").equals(compat?"兼容补图":"开发板顺序"),"initial notifications");
        BluetoothGattCharacteristic value=null;
        for(BluetoothGattService s:f.peripheral.svc.values())for(BluetoothGattCharacteristic c:s.chars.values())
            if(c.getUuid().toString().toLowerCase(java.util.Locale.ROOT).startsWith("28be4cb6"))value=c;
        f.check(value!=null,"notification value");
        f.peripheral.cb.onCharacteristicReadRequest(f.client,41,0,value);Handler.run(1);
        f.check(f.peripheral.response==0 && f.peripheral.data.length==20 &&
                Arrays.equals(f.peripheral.data,new byte[20])!=compat && f.app.report().contains("通知特征 1 次"),
                "read value must not emit a notification");
        f.peripheral.cb.onCharacteristicReadRequest(f.client,42,5,value);Handler.run(1);
        f.check(f.peripheral.data.length==15 && f.app.report().contains("通知特征 1 次"),"offset read");
        f.burst(6,true);int n=f.num("ganPictures");f.run(4000);
        f.check(f.num("ganPictures")==n+(compat?1:0),"unexpected idle state");
        f.check(f.app.syncGan(f.str("session")),"manual correction unavailable");
        f.run(600);f.check(f.num("ganPictures")==n+(compat?2:1),"manual correction");
        f.app.stop();Handler.run(50);
        f.app.carryStyle(compat?"board":"compat");
        f.check(f.yes("carryBoard")==compat,"setting switch");
        f.app.scMode("i3");f.app.carryStyle(compat?"compat":"board");
        f.check(!f.yes("carryRoute") && f.yes("carryBoard")==compat,"i3 isolation");
        f.app.scMode("gen4");f.check(!f.yes("carryRoute"),"i4 isolation");
        done(f,"ACK_0_1",1);
    }
    static void profile(int api,int state){
        RelayFlow f=create(api,false,true);
        f.app.m.state=state;
        f.app.stop();Handler.run(32);
        String part=state<0?"读取失败":state==2?"仍有连接":"状态切换中";
        f.check(f.app.report().contains(part),"missing OS profile result");
        if(state==2)f.check("warning".equals(f.str("closeState")) && f.str("note").contains("仍显示"),"concealed other link");
        done(f,"ACK_0_1",1);
    }
    static void subscription(int api){
        RelayFlow f=create(api,false,true);
        f.burst(3,false);
        BluetoothGattDescriptor toggle=null;
        for(BluetoothGattService s:f.peripheral.svc.values())for(BluetoothGattCharacteristic c:s.chars.values())
            if(c.desc.containsKey(InputProfile.CCCD))toggle=c.desc.get(InputProfile.CCCD);
        f.check(toggle!=null,"CCCD");
        f.peripheral.cb.onDescriptorWriteRequest(f.client,210,toggle,false,true,0,new byte[]{0,0});
        f.run(120);
        int delivered=f.seen;
        // This receiver deliberately retains its previous serial, including
        // when it ignores the repeated baseline on resubscription.
        for(int k:new int[]{2,5,8}){
            if(k==8){
                f.check(f.seen==delivered,"notification while unsubscribed");
                f.peripheral.cb.onDescriptorWriteRequest(f.client,211,toggle,false,true,0,new byte[]{1,0});
                f.run(300);
            }
            f.cube.move(k/2,(k%2)*2);f.fifo.add(k);f.submitted++;
            for(byte[] packet:f.source.move(k/2,(k%2)*2,RelayFlow.now()))f.physical.notify(packet);
            f.run(210);
        }
        f.check(f.fifo.isEmpty() && f.completed==6 && f.target.facelets().equals(f.cube.facelets()),
                "retained receiver lost the two turns made while notifications were disabled");
        f.peripheral.cb.onConnectionStateChange(f.client,0,0);f.run(850);
        f.attach(false,true);
        // The first new packet may contain only the new move, never the previous owner's turns.
        f.burst(1,false);
        byte[] latest=f.peripheral.packets.get(f.seen-1);
        byte[] frame=Wire.gan(f.displayId,false).decrypt(latest.clone());
        f.check(Wire.get(frame,0,4)==2,"missing new turn");
        for(int pos=1;pos<7;pos++)f.check(Wire.get(frame,12+5*pos,5)==Wire.get(frame,12,5),"old peer history");
        f.app.stop();done(f,"ACK_0_1",1);
    }
    static void verify(){
        for(int api:new int[]{26,31,33,35}){
            for(boolean b:new boolean[]{false,true}){
                acknowledged(api,b);timeout(api,b);owner(api,b);interrupt(api,b);mode(api,b);
            }
            restart(api);errors(api);subscription(api);
            for(int state:new int[]{-1,2,3})profile(api,state);
        }
        System.out.println("Relay stop and iCarry modes: "+cases+" cases across API 26/31/33/35 OK");
    }
    public static void main(String[] args){verify();}
}
