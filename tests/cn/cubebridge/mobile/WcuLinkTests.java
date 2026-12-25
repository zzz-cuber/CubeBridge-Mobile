// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

public final class WcuLinkTests {
    public static void main(String[] args) {
        WcuLink link=new WcuLink();
        link.event("PEER_DOWN",120,0,0);
        assert !link.interrupted() && link.ticket(1,1).isEmpty();
        link.event("SUBSCRIBE",1000,23,0);
        String first=link.ticket(1,1);
        assert !first.isEmpty() && !first.equals(link.ticket(1,2)) && !first.equals(link.ticket(2,1));
        link.event("TX_REJECT",1010,24,0);assert link.busy;
        link.event("TX",1050,24,0);assert !link.busy;
        link.event("MOVE_TX",1050,24,0);
        link.event("TX_SLOW",3550,29,1);assert link.busy;
        link.event("TX_TIMEOUT",7050,40,1);
        link.event("TX_ERROR",7050,40,1);
        link.event("LOCAL_CLOSE",7050,40,1);
        link.event("PEER_STATUS_0",7100,40,1);
        link.event("PEER_DOWN",7100,40,1);
        assert link.interrupted() && !link.busy && link.ticket(1,1).isEmpty();
        assert link.summary().contains("回调超时") && link.summary().contains("持续 6 秒");
        assert link.summary().contains("实体 17 步") && link.summary().contains("距上次成功 6050 毫秒");
        link.event("SUBSCRIBE",12000,51,0);
        assert !link.ticket(1,1).equals(first) && !link.interrupted();
        link.event("PEER_REQUEST_CLOSE",13000,51,0);
        link.event("LOCAL_CLOSE",13000,51,0);
        link.event("PEER_STATUS_8",13000,51,0);
        link.event("PEER_DOWN",13000,51,0);
        assert link.summary().contains("WCU 发来断开指令");
        link.event("SUBSCRIBE",14000,51,0);
        link.event("UNSUBSCRIBE",15000,51,0);
        link.event("PEER_DOWN",15100,51,0);
        assert link.summary().contains("中断 3 次") && link.summary().contains("对端取消订阅");
        link.event("SUBSCRIBE",16000,51,0);
        link.event("MANUAL_RESTART",17000,51,0);
        assert link.summary().contains("中断 3 次") && link.summary().contains("手动重开");
        link.event("SUBSCRIBE",18000,51,0);
        link.event("INPUT_CLOSED",19000,51,0);
        assert link.summary().contains("实体连接中断");
        link.event("SUBSCRIBE",20000,51,0);
        link.event("MY22_REQUEST",20400,51,0);
        link.event("TX",20450,51,0);
        link.event("PEER_STATUS_8",22000,52,0);
        link.event("PEER_DOWN",22000,52,0);
        assert link.summary().contains("收到蓝牙断开回调") && link.summary().contains("中断 5 次");
        assert link.summary().contains("距最后通知 1550 毫秒") && link.summary().contains("距最后有效指令 1600 毫秒");
        System.out.println("WCU subscription diagnostics, timeout and confirmation ticket tests PASS");
    }
}
