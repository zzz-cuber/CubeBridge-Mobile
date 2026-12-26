// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Connection-local observations, never a list of model capabilities. */
final class MotionState {
    String protocol="", model="", status="";
    int flag=-1,samples,sent;
    boolean advertised, requested, forwarding, paused;
    long last=-1,paint=-1,subscription;
    private Attitude origin, latest;
    void entered(String family,boolean fromAdvertisement){
        protocol=family;
        advertised=fromAdvertisement;
        model=status="";
        samples=sent=0;
        last=paint=-1;
        flag=-1;
        origin=latest=null;
        requested=forwarding=paused=false;
    }
    void hardware(String value,int gyro){
        if(value!=null)model=value;
        if(gyro==0 || gyro==1)flag=gyro;
    }
    boolean observe(Attitude a,long now){
        if(a==null)return false;
        if(origin==null)origin=a;
        latest=a;
        samples++;
        last=now;
        if(paint>=0 && now-paint<200)return false;
        paint=now;
        return true;
    }
    boolean fresh(long now){return last>=0 && now>=last && now-last<2500;}
    Attitude recent(long now){return last>=0 && now>=last && now-last<=MotionRoute.MAX_AGE ? latest : null;}
    int angle(){
        if(origin==null || latest==null)return -1;
        double d=origin.w*latest.w+origin.x*latest.x+origin.y*latest.y+origin.z*latest.z;
        return (int)Math.round(Math.toDegrees(2*Math.acos(Math.min(1,Math.abs(d)))));
    }
    void center(){origin=latest;}
    void unsubscribe(){subscription++;forwarding=paused=false;sent=0;}
    String description(){
        if(samples>0)return "已收到姿态";
        if(flag==1)return "设备报告支持，等待姿态";
        if(flag==0)return "设备报告当前不支持";
        return "尚未检测到姿态";
    }
}
