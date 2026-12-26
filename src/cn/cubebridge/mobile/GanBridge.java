// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile beta.15 · 2026-12-26 · z的三次方.
// Android adaptation of the subscription / startup order in CadenAlgo/moyuconnectgan,
// src/GanBridgeProbe/Program.cs (8082e366). Separation of input and emulation
// follows Alex-Beng/GAN proxy. No Windows binaries, address discovery or key search.
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Output model is independent of source brand. Own exactly one subscription baseline. */
final class GanBridge {
    static final String I3="I3", FOUR="G4";
    static boolean route(int order,String source,String dest) {
        return order==3 && "gan".equals(dest) && ("moyu".equals(source)||"qiyi".equals(source));
    }
    static String select(String mode) {
        return "gen4".equals(mode)?FOUR:"i3".equals(mode)?I3:"B";
    }
    static LiveFrames make(String model,byte[] id,Cube cube,int level) {
        return FOUR.equals(model)?new GanFour(id,cube,level):new GanTwo(id,cube,level,I3.equals(model));
    }
    static LiveFrames withIdentity(LiveFrames from,byte[] id) {
        // Recreate only BEFORE a client claims the service. The last real
        // position/level, including turns while the dialog was open, must survive.
        if(from.ready())throw new IllegalStateException("subscription active");
        if(from instanceof GanTwo)return ((GanTwo)from).withIdentity(id);
        if(from instanceof GanFour)return ((GanFour)from).withIdentity(id);
        throw new IllegalArgumentException("not a GAN output");
    }
    static byte[] localAddress(String input) {
        if(input==null)return null;
        String s=input.trim().replace('-',':');
        if(!s.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}"))return null;
        if(s.equals("00:00:00:00:00:00") || s.equals("02:00:00:00:00:00") ||
                s.equalsIgnoreCase("ff:ff:ff:ff:ff:ff"))return null;
        return Wire.mac(s);
    }
    static byte[] manufacturer(byte[] id){
        if(id==null||id.length!=6)throw new IllegalArgumentException("BLE identifier");
        byte[] data=new byte[9];
        for(int i=0;i<6;i++)data[8-i]=id[i];
        return data;
    }

    private List<byte[]> initial;
    private byte[] baseline;
    boolean sent;
    void reset(){initial=null;baseline=null;sent=false;}
    void begin(LiveFrames frames,long time){
        initial=new ArrayList<>(frames.initial(time));
        if(initial.size()!=3)throw new IllegalStateException("startup sequence");
        baseline=initial.get(1);
    }
    // Early reads take priority. Suppress only byte-identical startup duplicates.
    void answer(OutputCodec.Reply reply){
        if(initial==null)return;
        for(byte[] b:reply.data){
            // Only the first matching reply replaces the startup packet. A
            // second read must not delay confirmation of the first delivery.
            if(initial.removeIf(x->Arrays.equals(x,b)) && Arrays.equals(b,baseline))baseline=b;
        }
    }
    List<byte[]> remaining(){
        List<byte[]> unsent=initial;
        initial=null;
        return unsent;
    }
    boolean delivered(byte[] frame){
        if(frame==null || frame!=baseline || sent)return false;
        sent=true;baseline=null;
        return true;
    }
}
