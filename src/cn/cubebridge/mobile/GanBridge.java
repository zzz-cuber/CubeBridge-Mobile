// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile beta.15 · 2026-12-26 · z的三次方.
// Android adaptation of the subscription / startup order in CadenAlgo/moyuconnectgan,
// src/GanBridgeProbe/Program.cs (8082e366). Separation of input and emulation
// follows Alex-Beng/GAN proxy. No Windows binaries, address discovery or key search.
package cn.cubebridge.mobile;

/** Output model is independent of source brand. The handshake owns the baseline. */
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
    // Inspect only notifications produced by our own active encoder. No peer
    // data, address probing, or alternative identities. Keep only non-sensitive
    // fields, so the UI never receives a payload or a Bluetooth identifier.
    enum Channel { TURN, STATE, POWER, INFO, HISTORY, CONTROL, POSE }
    static final class Notification {
        final Channel channel;
        final int serial,value;
        Notification(Channel channel,int serial,int value){
            this.channel=channel;this.serial=serial;this.value=value;
        }
        boolean matches(int requested,int previous,boolean modern){
            if(channel==Channel.POSE)return false;
            if(channel!=Channel.TURN)return requested<0;
            return requested==value && previous>=0 && serial==((previous+1)&(modern?65535:255));
        }
    }
    static Notification inspect(byte[] raw,boolean modern){
        if(raw==null || raw.length!=20)return null;
        if(!modern){
            int serial=Wire.get(raw,4,8);
            switch(Wire.get(raw,0,4)){
                case 1:return new Notification(Channel.POSE,-1,-1);
                case 2:
                    for(int slot=0;slot<7;slot++)
                        if(Wire.get(raw,12+slot*5,5)>=12)return null;
                    return new Notification(Channel.TURN,serial,Wire.get(raw,12,5));
                case 4:return new Notification(Channel.STATE,serial,-1);
                case 5:return Wire.get(raw,104,1)==0?new Notification(Channel.INFO,-1,-1):null;
                case 6:case 7:return new Notification(Channel.HISTORY,-1,-1);
                case 9:return (raw[1]&255)<=100?new Notification(Channel.POWER,-1,raw[1]&255):null;
                default:return null; // Includes orientation. Never route it as a move.
            }
        }
        int size=raw[1]&255;
        if(size<1 || size>16)return null;
        switch(raw[0]&255){
            case 1:
                int code=raw[8]&255;
                if(size!=7 || (code&128)!=0)return null;
                int face;
                switch(code&63){
                    case 2:face=0;break;case 32:face=1;break;case 8:face=2;break;
                    case 1:face=3;break;case 16:face=4;break;case 4:face=5;break;
                    default:return null;
                }
                return new Notification(Channel.TURN,(raw[6]&255)|((raw[7]&255)<<8),2*face+(code>>>6));
            case 0xec:return new Notification(Channel.POSE,-1,-1);
            case 0xed:return size==14?new Notification(Channel.STATE,(raw[2]&255)|((raw[3]&255)<<8),-1):null;
            case 0xef:return size==2 && (raw[3]&255)<=100?new Notification(Channel.POWER,-1,raw[3]&255):null;
            case 0xd1:return new Notification(Channel.HISTORY,-1,-1);
            case 0xd2:return new Notification(Channel.CONTROL,-1,-1);
            case 0xff:case 0xfe:case 0xfd:case 0xfc:case 0xfa:case 0xf6:case 0xf5:
                return new Notification(Channel.INFO,-1,-1);
            default:return null;
        }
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
}
