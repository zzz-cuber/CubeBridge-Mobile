// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Main-thread ownership of an explicit in-app launch. No device identifiers. */
final class G2mGate {
    private boolean requested;
    private Object owner;
    private long settlingUntil;
    boolean unavailable(long now){return requested || owner!=null || now<settlingUntil;}
    boolean request(long now){
        if(unavailable(now))return false;
        requested=true;
        return true;
    }
    void cancel(){requested=false;}
    boolean attach(Object activity){
        if(!requested || owner!=null || activity==null)return false;
        requested=false;
        owner=activity;
        return true;
    }
    boolean owns(Object activity){return owner!=null && activity==owner;}
    void detach(Object activity,long now){
        if(!owns(activity))return;
        owner=null;
        settlingUntil=now+1000;
    }
    static boolean borrowed(String storedId,String name){
        if(storedId==null || name==null || !storedId.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))return false;
        String suffix=storedId.substring(12).replace(":","").toUpperCase(java.util.Locale.ROOT);
        return name.equals("WCU_MY22_"+suffix) || name.equals("WCU_MY32_"+suffix);
    }
}
