// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** A small, address-free record of the most recent MY22 / MY32 subscription loss.
 * Service events and clock readings are serialized on the Android main thread. */
final class WcuLink {
    private long since=-1, lastSent=-1, lastNotification=-1, lastCommand=-1;
    private int subscription, startMoves, breaks;
    private String reason="", last="";
    boolean busy;
    int pocketLive,pocketIdle,pocketMerged;
    boolean pocketReady;
    boolean pocketSeen,pocketOff,pocketPaused;
    private String pocketMtu="", pocketControl="";
    private long lastPocket=-1;

    private String pocketStats(long now){
        if(pocketMtu.isEmpty())return "";
        return "，MY22 MTU "+pocketMtu+"，状态查询 "+(pocketSeen?"有":"无")+
              "，姿态开关 "+pocketControl+"，图案确认 "+(pocketReady?"完成":"等待")+"，合并 "+pocketMerged+" 帧，实时姿态 "+pocketLive+" 帧，空闲补帧 "+pocketIdle+
              (lastPocket<0?"":"，距最后姿态 "+(now-lastPocket)+" 毫秒")+(pocketPaused?"，保活已暂停":"");
    }

    String ticket(int session,int revision) {
        return since<0 ? "" : session+"-"+revision+"-"+subscription;
    }

    void event(String e,long now,int moves,int delivered) {
        if ("SUBSCRIBE".equals(e)) {
            subscription++;
            since=now; lastSent=lastNotification=lastCommand=-1; startMoves=moves;
            reason=""; busy=false;
            pocketReady=false;pocketLive=pocketIdle=pocketMerged=0;lastPocket=-1;
            pocketMtu="";pocketControl="未收到";
            pocketSeen=pocketOff=pocketPaused=false;
            return;
        }
        if (since<0) return;
        if ("MOVE_TX".equals(e)) lastSent=now;
        if(e.startsWith("MY22_MTU_"))pocketMtu=e.substring("MY22_MTU_".length());
        if("MY22_AC_OFF".equals(e)){pocketOff=true;pocketControl="关";}
        if("MY22_AC_ON".equals(e)){pocketOff=false;pocketControl="开";}
        if("MY22_STATE_QUERY".equals(e))pocketSeen=true;
        if("MY22_BASE_PENDING".equals(e))pocketReady=false;
        if("MY22_BASE_READY".equals(e))pocketReady=true;
        if("MY22_MERGED".equals(e))pocketMerged++;
        if("MY22_FEED_PAUSED".equals(e))pocketPaused=true;
        if("MY22_POSE_TX".equals(e)){pocketLive++;lastPocket=now;}
        if("MY22_IDLE_TX".equals(e)){pocketIdle++;lastPocket=now;}
        if ("TX".equals(e) || "MY22_POSE_TX".equals(e) || "MY22_IDLE_TX".equals(e) || "POSE_TX".equals(e)) {
            busy=false;lastNotification=now;
        }
        if ("MY22_REQUEST".equals(e) || "MY32_REQUEST".equals(e)) lastCommand=now;
        if ("TX_SLOW".equals(e) || "TX_REJECT".equals(e) || "QUEUE_HIGH".equals(e)) busy=true;
        if ("PEER_REQUEST_CLOSE".equals(e)) reason="WCU 发来断开指令";
        else if ("QUEUE_FULL".equals(e)) reason="待发队列已满";
        else if ("MY22_FEED_TIMEOUT".equals(e)) reason="二阶姿态通知回调超时";
        else if ("PREVIOUS_TX_TIMEOUT".equals(e)) reason="上次订阅仍有未完成的通知";
        else if ("TX_TIMEOUT".equals(e) && reason.isEmpty()) reason="等待系统通知回调超时";
        else if ("RESPONSE_FAIL".equals(e)) reason="蓝牙应答失败";
        else if ("TX_ERROR".equals(e) && reason.isEmpty()) reason="通知连续失败";
        else if ("LOCAL_CLOSE".equals(e) && reason.isEmpty()) reason="手机停止本次连接";
        else if ("UNSUBSCRIBE".equals(e)) reason="对端取消订阅";
        else if ("MANUAL_RESTART".equals(e)) reason="手动重开 WCU 广播";
        else if ("INPUT_CLOSED".equals(e)) reason="实体连接中断，手机停止广播";
        else if ("SERVER_ERROR".equals(e) && reason.isEmpty()) reason="手机蓝牙服务异常";
        else if (e.startsWith("PEER_STATUS_") && reason.isEmpty()) reason="收到蓝牙断开回调 "+e.substring(12);
        if ("UNSUBSCRIBE".equals(e) || "PEER_DOWN".equals(e) || "SERVER_ERROR".equals(e) ||
                "INPUT_CLOSED".equals(e) || "MANUAL_RESTART".equals(e)) {
            if (!"MANUAL_RESTART".equals(e)) breaks++;
            last=(reason.isEmpty()?"蓝牙连接结束":reason)+"，订阅持续 "+(now-since)/1000+
                 " 秒，实体 "+(moves-startMoves)+" 步，转动通知成功 "+delivered+" 次，"+
                 (lastSent<0?"尚无成功转动通知":"距上次成功 "+(now-lastSent)+" 毫秒")+
                 (lastNotification<0?"":"，距最后通知 "+(now-lastNotification)+" 毫秒")+
                 (lastCommand<0?"":"，距最后有效指令 "+(now-lastCommand)+" 毫秒")+pocketStats(now);
            since=lastSent=-1;pocketReady=false;
            busy=false;
        }
    }
    String recent(long now){
        if(since<0)return "";
        String stats=pocketStats(now);
        return stats.isEmpty()?"":"本次订阅 "+(now-since)/1000+" 秒"+stats+"\n";
    }
    boolean interrupted() { return breaks>0 && since<0; }
    String summary() {
        return "WCU 订阅 "+subscription+" 次，中断 "+breaks+" 次\n"+
               (last.isEmpty()?"":"上次订阅结束情况　"+last+"\n");
    }
}
