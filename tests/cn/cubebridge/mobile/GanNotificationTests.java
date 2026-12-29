// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.List;

public final class GanNotificationTests {
    private static int tests;
    private static void check(boolean ok){
        ++tests;
        if(!ok)throw new AssertionError("notification check "+tests);
    }
    private static GanBridge.Notification read(LiveFrames enc,boolean modern,byte[] packet){
        return modern?((GanFour)enc).inspectOutput(packet):((GanTwo)enc).inspectOutput(packet);
    }
    private static void exercise(String profile){
        boolean modern="G4".equals(profile);
        LiveFrames out=GanBridge.make(profile,new byte[]{(byte)193,8,2,1,9,8},new Cube(),73);
        InputProfile ids=InputProfile.ganOutput(modern);
        check(ids.notify.toString().equals(modern?"0000fff6-0000-1000-8000-00805f9b34fb":
            "28be4cb6-cd67-11e9-a32f-2a2ae2dbcce4"));
        check(ids.write.toString().equals(modern?"0000fff5-0000-1000-8000-00805f9b34fb":
            "28be4a4a-cd67-11e9-a32f-2a2ae2dbcce4"));
        int mask=modern?65535:255;
        int seq=0;
        for(int iteration=0;iteration<2;iteration++){
            out.newSession();
            List<byte[]> base=out.initial(100);
            check(base.size()==3);
            GanBridge.Notification info=read(out,modern,base.get(0));
            GanBridge.Notification state=read(out,modern,base.get(1));
            GanBridge.Notification power=read(out,modern,base.get(2));
            check(info.channel==GanBridge.Channel.INFO && !info.matches(0,0,modern));
            check(state.channel==GanBridge.Channel.STATE && state.serial==seq && !state.matches(2,seq,modern));
            check(power.channel==GanBridge.Channel.POWER && power.value==73 && !power.matches(5,seq,modern));
            for(int i=0;i<(modern?25000:600);++i){
                int face=(i/3)%6,turn=i%3;
                List<byte[]> frames=out.move(face,turn,1000L+50L*i);
                check(frames.size()==(turn==1?2:1));
                for(byte[] packet:frames){
                    int action=face*2+(turn==2?1:0);
                    GanBridge.Notification observed=read(out,modern,packet);
                    check(observed.channel==GanBridge.Channel.TURN && observed.matches(action,seq,modern));
                    check(!observed.matches(-1,seq,modern) && !observed.matches(action^1,seq,modern));
                    check(!observed.matches(action,-1,modern) && !observed.matches(action,(seq+1)&mask,modern));
                    seq=(seq+1)&mask;
                    check(observed.serial==seq && observed.value==action);
                }
                if(i%71==0){
                    check(read(out,modern,out.power()).value==73);
                    check(read(out,modern,out.snapshot()).serial==seq);
                }
            }
        }
    }
    public static void main(String[] args){
        for(String p:new String[]{"B","I3","G4"})exercise(p);
        for(boolean modern:new boolean[]{false,true}){
            check(GanBridge.inspect(new byte[19],modern)==null);
            check(GanBridge.inspect(new byte[21],modern)==null);
            byte[] raw=new byte[20];
            raw[0]=(byte)(modern?0xec:0x10);raw[1]=10;
            GanBridge.Notification orientation=GanBridge.inspect(raw,modern);
            check(orientation.channel==GanBridge.Channel.POSE && !orientation.matches(-1,0,modern));
            for(int i=0;i<12;i++)check(!orientation.matches(i,0,modern));
            raw[0]=(byte)(modern?0xef:0x90);raw[1]=(byte)(modern?2:101);raw[3]=101;
            check(GanBridge.inspect(raw,modern)==null);
            raw[0]=(byte)(modern?1:0x20);raw[1]=7;raw[8]=3;
            if(!modern)Wire.put(raw,12+5*6,5,12);
            check(GanBridge.inspect(raw,modern)==null);
        }
        System.out.println("GAN output classification PASS: "+tests+" checks, all face directions, half turns, 8/16-bit wrap, stale, power, pose, invalid frames.");
    }
}
