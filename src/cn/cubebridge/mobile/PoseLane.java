// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/**
 * A single real sample, never a FIFO. Used only on the BLE sender looper.
 * The caller always services turns, protocol replies and state first.
 */
final class PoseLane {
    private Attitude pending;
    private long observed, next, interval;
    private int failures;
    private boolean allowed;
    long offered, replaced, expired;
    boolean timer;
    void reset(){
        pending=null;
        observed=next=offered=replaced=expired=0;
        failures=0;
        interval=40;
        allowed=true;
        timer=false;
    }
    void enable(boolean on){
        allowed=on;
        if(!on)clear();
    }
    boolean paused(){return failures>=3;}
    void clear(){pending=null;}
    void offer(Attitude sample,long time){
        if(sample==null){clear();return;}
        if(!allowed || paused())return;
        ++offered;
        if(pending!=null)++replaced;
        pending=sample; observed=time;
    }
    long delay(long time,long canSend){
        if(pending==null)return -1;
        if(time<observed || time-observed>MotionRoute.MAX_AGE){
            ++expired;clear();return -1;
        }
        return Math.max(0,Math.max(next,canSend)-time);
    }
    Attitude take(long time){
        Attitude value=pending;
        pending=null;
        next=time+interval;
        return value;
    }
    // Cap at 25 Hz in light traffic. When Android slows down reserve
    // air time for turns, without holding a single turn to fill a batch.
    void timing(long ackMs,boolean congested){
        long target=Math.max(40,Math.min(220,ackMs*4));
        if(congested)target=Math.max(160,target);
        interval=target>=interval?target:Math.max(target,interval-5);
    }
    void success(){failures=0;}
    void failed(long time){
        ++failures;
        next=time+400*failures;
        clear();
    }
}
