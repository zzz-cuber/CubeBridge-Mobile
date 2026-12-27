// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static cn.cubebridge.mobile.RelayOutbox.Kind;

/**
 * Subscription state for the three-layer peripheral. An acknowledged Android
 * notification and a request understood from the peer are independent facts.
 * Neither establishes that a move was rendered. Radio thread only.
 */
final class ThreeHandshake {
    final boolean gan,wcu;
    final OutputPort.Listener listener;
    // The first short window allows a reader already waiting for a state to go
    // first. Never wait for this timer when a turn or a request arrives.
    static final int GAN_GRACE_MS=24;
    private List<byte[]> startup;
    private byte[] initialInfo, initialState;
    private boolean heard, responded, sawUnknown;
    private boolean motion,reported,reportKnown,peerEnabled;
    boolean warming,queried,baseline;
    ThreeHandshake(boolean gan, boolean wcu,OutputPort.Listener listener) {
        this.gan=gan;this.wcu=wcu;this.listener=listener;
        reset();
    }
    void reset(){
        startup=null;initialInfo=initialState=null;
        warming=heard=responded=queried=baseline=sawUnknown=false;
        reportKnown=reported=false;
        peerEnabled=true; // source capability survives a destination reconnect
    }
    void subscribe(){reset();warming=gan;}
    void beginGan(LiveFrames frames,long now){
        warming=false;
        startup=new ArrayList<>(frames.initial(now));
        if(startup.size()!=3)throw new IllegalStateException("GAN startup");
        initialInfo=startup.get(0);initialState=startup.get(1);
    }
    boolean hasStartup(){return startup!=null;}
    List<byte[]> remaining(){
        List<byte[]> result=startup;startup=null;
        return result;
    }
    // Compare only packets generated locally by this subscription. Preserve
    // explicit duplicate requests, suppress just the matching unsolicited one.
    void reply(OutputCodec.Reply reply){
        if(startup!=null){
            for(byte[] data:reply.data)startup.removeIf(x->Arrays.equals(data,x));
        }
        if(!gan && !wcu)return;
        String prefix=gan?"GAN_":"MY32_";
        listener.onEvent(prefix+"REQUEST");
        if(reply.stateQuery){
            queried=true;listener.onEvent(prefix+"STATE_QUERY");
        }else if(reply.info)listener.onEvent(prefix+"INFO_QUERY");
        else if(reply.history)listener.onEvent(prefix+"HISTORY_QUERY");
        else if(reply.query)listener.onEvent(prefix+"POWER_QUERY");
        if(reply.sensor>=0)peerEnabled=reply.sensor==1;
        if(!reply.close && !reply.reset){
            heard=true;
            exchange();
        }
    }
    void unknown(){
        if(gan && !heard && !sawUnknown){
            sawUnknown=true;
            listener.onEvent("GAN_CHECK_NEEDED");
        }
    }
    void startupFrames(List<byte[]> frames,boolean withInfo){
        if(!wcu || frames.isEmpty())return;
        // MY32 can have returned A1 or A4 already. Match only the unsent
        // startup frames by reference, never inspect a wire byte to guess type.
        if(withInfo)initialInfo=frames.get(0);
        initialState=frames.get(withInfo?1:0);
    }
    Kind kind(byte[] bytes,OutputCodec.Reply reply){
        if(bytes==initialState || (reply!=null && reply.stateQuery))return Kind.BASE;
        if(bytes==initialInfo || (reply!=null && reply.info))return Kind.INFO;
        return Kind.REPLY;
    }
    void sourceMotion(boolean on){motion=on;}
    void infoQueued(){
        reportKnown=true;
        reported=motion && peerEnabled;
    }
    boolean needsMotionInfo(){
        return (reportKnown || (wcu && baseline)) && !reported && motion && peerEnabled;
    }
    void delivered(Kind kind){
        if(!gan && !wcu)return;
        String prefix=gan?"GAN_":"MY32_";
        if(kind==Kind.INFO)listener.onEvent(prefix+"INFO_TX");
        if(kind==Kind.CAPABILITY)listener.onEvent("MOTION_INFO_TX");
        if(kind==Kind.BASE && !baseline){
            baseline=true;
            listener.onEvent(prefix+"STATE_TX");
            exchange();
        }
    }
    private void exchange(){
        if(!responded && heard && baseline){
            responded=true;
            listener.onEvent(gan?"GAN_EXCHANGE":"MY32_EXCHANGE");
        }
    }
    // A correction discards unsent frames. The new baseline must have its
    // own completion. No old queued metadata counts as sent.
    void pause(){
        initialInfo=initialState=null;
        startup=null;
        if(!baseline)reportKnown=false;
    }
}
