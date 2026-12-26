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
        // A second subscription must not erase the record from the previous 413 s.
        WcuLink replay=new WcuLink();
        replay.event("SUBSCRIBE",0,0,0);
        replay.event("MY22_MTU_517",0,0,0);
        replay.event("MY22_STATE_QUERY",100,0,0);
        replay.event("MY22_BASE_PENDING",101,0,0);
        assert replay.pocketSeen && !replay.pocketReady;
        replay.event("MY22_BASE_READY",355,0,0);
        replay.event("MY22_MERGED",400,0,0);
        replay.event("MY22_REQUEST",387589,236,236);
        replay.event("MOVE_TX",400846,248,248);
        replay.event("MY22_POSE_TX",411932,248,248);
        replay.event("PEER_STATUS_0",413000,248,248);
        replay.event("PEER_DOWN",413000,248,248);
        replay.event("SUBSCRIBE",480000,252,0);
        assert !replay.pocketReady && replay.pocketMerged==0 && !replay.interrupted();
        String past=replay.summary();
        for(String part:new String[]{"回调 0","413 秒","中断 1 次","实体 248 步","成功 248 次",
                "12154 毫秒","1068 毫秒","25411 毫秒","MTU 517","合并 1 帧","图案确认 完成"})
            assert past.contains(part):past;
        WcuLink pocket=new WcuLink();
        pocket.event("SUBSCRIBE",1000,29,0);
        pocket.event("MY22_MTU_23",1000,29,0);
        pocket.event("MY22_STATE_QUERY",1150,29,0);
        pocket.event("MY22_POSE_TX",1600,29,0);
        pocket.event("MY22_IDLE_TX",30500,29,0);
        assert pocket.recent(30600).contains("距最后姿态 100 毫秒");
        pocket.event("MY22_AC_OFF",30600,29,0);
        pocket.event("PEER_STATUS_8",31000,29,0);
        pocket.event("PEER_DOWN",31000,29,0);
        String last=pocket.summary();
        assert last.contains("持续 30 秒") && last.contains("实体 0 步") && last.contains("MTU 23");
        assert last.contains("空闲补帧 1") && last.contains("实时姿态 1") && last.contains("姿态开关 关");
        assert last.contains("距最后通知 500 毫秒") && last.contains("回调 8");
        pocket.event("SUBSCRIBE",32000,29,0);
        assert !pocket.pocketOff && pocket.pocketLive==0 && pocket.pocketIdle==0 && pocket.summary().contains("持续 30 秒");
        pocket.event("MY22_FEED_TIMEOUT",38000,29,0);
        pocket.event("TX_TIMEOUT",38000,29,0);
        pocket.event("PEER_DOWN",38100,29,0);
        assert pocket.summary().contains("二阶姿态通知回调超时");
        System.out.println("WCU subscription diagnostics, timeout and confirmation ticket tests PASS");
    }
}
