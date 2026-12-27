// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.Arrays;

/**
 * One user-approved public advertising identifier, never a list to try against
 * incoming packets. Only a recognized query and a completed initial state in
 * the SAME subscription can commit a choice. Owns no Android objects.
 */
final class BroadcastLease {
    static String key(String source,String profile) {
        if(!GanBridge.route(3,source,"gan") ||
                !("B".equals(profile) || GanBridge.I3.equals(profile) || GanBridge.FOUR.equals(profile)))
            throw new IllegalArgumentException("3x3 Cube Station route");
        return "ganAd22."+source+"."+profile;
    }

    static boolean valid(byte[] value){
        return value!=null && value.length==6 &&
                GanBridge.localAddress(BroadcastMatch.format(value))!=null;
    }

    private byte[] saved,selected;
    private boolean remember,confirmed,invalid,heard,query,baseline,enabled;
    BroadcastLease(byte[] previous){
        saved=valid(previous)?previous.clone():null;
    }
    byte[] start(boolean named,byte[] standard){
        selected=named && saved!=null?saved.clone():null;
        remember=false;
        enabled=selected!=null;
        resetEvidence();
        return enabled?selected.clone():standard;
    }
    void approved(byte[] value,boolean storeAfterExchange){
        if(!valid(value))throw new IllegalArgumentException("broadcast");
        if(!Arrays.equals(saved,value))saved=null;
        selected=value.clone();
        enabled=remember=storeAfterExchange;
        resetEvidence();
    }
    boolean reusable(){return enabled && selected!=null;}
    boolean restored(){return reusable() && !remember;}
    byte[] selected(){return selected==null?null:selected.clone();}
    boolean selectedRecord(){return saved!=null && Arrays.equals(selected,saved);}
    boolean failed(){return invalid && !heard;}
    boolean forgetOnDrop(){return reusable() && failed();}
    void forget(){
        saved=selected=null;
        enabled=remember=false;
        resetEvidence();
    }
    void resetEvidence(){confirmed=heard=invalid=baseline=query=false;}
    void unknown(){invalid=true;}
    void heard(boolean requested){heard=true;query|=requested;}
    void delivered(){baseline=true;}
    boolean takeSuccess(){
        if(confirmed || !reusable() || !query || !baseline)return false;
        confirmed=true;
        return true;
    }
    byte[] commit(){
        if(!confirmed || !remember || Arrays.equals(saved,selected))return null;
        saved=selected.clone();
        return saved.clone();
    }
}
