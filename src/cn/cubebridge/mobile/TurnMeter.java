// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Input is counted for the cube session. Queue and callback timings belong to
 * one subscription. All readings use the phone clock, never the cube clock. */
final class TurnMeter {
    private final long[] recent=new long[256];
    private int begin,count;
    int peakTps,queued,peakQueue;
    long enqueued,cleared,submitted,packets,waitPeak=-1,ackPeak=-1;
    private long waiting,acks,ackSum;
    void subscribe(){
        queued=peakQueue=0;
        enqueued=cleared=submitted=packets=waiting=acks=ackSum=0;
        waitPeak=ackPeak=-1;
    }
    int tps(long now){
        while(count>0 && now-recent[begin]>=1000){
            count--;begin=(begin+1)%recent.length;
        }
        return count;
    }
    void received(long now,int steps){
        tps(now);
        for(int i=0;i<steps;i++){
            if(count==recent.length){count--;begin=(begin+1)%recent.length;}
            recent[(begin+count++)%recent.length]=now;
        }
        peakTps=Math.max(peakTps,count);
    }
    void output(int pending,int batch,long waitMs,long callbackMs){
        // The radio reports a queue insertion, removal on submission, or
        // an explicit clear. A callback alone never advances the queue.
        if(batch==0 && callbackMs<0){
            if(pending>queued)enqueued+=pending-queued;
            else cleared+=queued-pending;
        }
        queued=pending;
        peakQueue=Math.max(peakQueue,pending);
        if(batch>0){
            submitted+=batch;packets++;
            waiting+=waitMs;
            waitPeak=Math.max(waitPeak,waitMs);
        }
        if(callbackMs>=0){
            acks++;ackSum+=callbackMs;ackPeak=Math.max(ackPeak,callbackMs);
        }
    }
    long packed(){return submitted-packets;}
    long waitMean(){return packets==0?-1:(waiting+packets/2)/packets;}
    long ackMean(){return acks==0?-1:(ackSum+acks/2)/acks;}
    private static String ms(long t){return t<0?"暂无":t+" ms";}
    String report(boolean fast,boolean solo,long now){
        return "手机近一秒收取 "+tps(now)+" 步，峰值 "+peakTps+" 步（含补步）\n"+
            (solo?"":(fast?"极速":"标准")+"模式 · 最近一次订阅\n"+
             "转动已提交 "+submitted+" 步 / "+packets+" 包，合并节省 "+packed()+" 包\n"+
             "待提交 "+queued+" 步，峰值 "+peakQueue+" 步\n"+
             "每包最早一步排队 平均 "+ms(waitMean())+"，峰值 "+ms(waitPeak)+"\n"+
             "手机通知回调 平均 "+ms(ackMean())+"，峰值 "+ms(ackPeak)+"（不含目标 App 显示耗时）\n");
    }
}
