// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

/**
 * Read-only per-subscription evidence. A write from a client, a notification
 * completion and a rendered move are separate events. No addresses or frames.
 */
final class SessionReport {
    int infoQueries,stateQueries,powerQueries,historyQueries,infoSent,stateSent;
    int unknownBeforeFirst,errors,lateInfo,stateReplyOk;
    boolean moved,exchanged;
    void reset(){
        infoQueries=stateQueries=powerQueries=historyQueries=infoSent=stateSent=0;
        unknownBeforeFirst=errors=lateInfo=stateReplyOk=0;
        moved=exchanged=false;
    }
    void event(String e){
        switch(e){
            case "SUBSCRIBE":reset();break;
            case "GAN_INFO_QUERY":case "MY32_INFO_QUERY":infoQueries++;break;
            case "GAN_STATE_QUERY":case "MY32_STATE_QUERY":stateQueries++;break;
            case "GAN_POWER_QUERY":case "MY32_POWER_QUERY":powerQueries++;break;
            case "GAN_HISTORY_QUERY":case "MY32_HISTORY_QUERY":historyQueries++;break;
            case "GAN_STATE_REPLY_OK":stateReplyOk++;break;
            case "GAN_INFO_TX":case "MY32_INFO_TX":infoSent++;break;
            case "GAN_STATE_TX":case "MY32_STATE_TX":stateSent++;break;
            case "GAN_EXCHANGE":case "MY32_EXCHANGE":exchanged=true;break;
            case "MOTION_INFO_TX":lateInfo++;break;
            case "TX_ERROR":case "TX_TIMEOUT":case "QUEUE_FULL":errors++;break;
            case "MOVE_TX":moved=true;break;
            case "RX_INVALID":if(!moved)unknownBeforeFirst++;break;
            default:break;
        }
    }
    boolean failedGanStart(int known,int controls,int unknown,int badLength){
        return !exchanged && known==0 && controls==0 && (unknown>0 || badLength>0);
    }
    String ganOpeningTitle(int badLength){
        if(unknownBeforeFirst>0)return "首步回执前有写入未识别";
        if(badLength>0)return "目标端写入长度异常";
        return "目标端写入未识别";
    }
    String ganOpeningCounts(int known,int unknown,int badLength){
        return "有效指令 "+known+" · 图案查询 "+stateQueries+" 次\n未识别 "+unknown+
                " 条（首步回执前 "+unknownBeforeFirst+" 条）"+(badLength>0?" · 长度异常 "+badLength+" 次":"");
    }
    String priorGanCounts(){
        return "，首步回执前未识别 "+unknownBeforeFirst+"，图案查询 "+stateQueries;
    }
    String summary(){
        return "最近订阅查询　设备 "+infoQueries+" / 图案 "+stateQueries+" / 电量 "+powerQueries+
            " / 历史 "+historyQueries+"，首次转动回执前未识别 "+unknownBeforeFirst+" 条\n"+
            "手机收到系统回执　设备信息 "+infoSent+" 次，初始图案 "+(stateSent>0?"有":"无")+
            "，发送异常 "+errors+" 次\n"+
            "识别到请求且已发图案 "+(exchanged?"是":"否")+"，不代表目标 App 已显示\n";
    }
}
