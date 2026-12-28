// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;

public final class MotionRouteTests {
    private static int count;
    private static void check(boolean b){if(!b)throw new AssertionError("motion "+count);count++;}
    public static void main(String[] args){
        byte[] example=Wire.mac("C1:01:23:45:67:89");
        for(String dst:new String[]{"gan","qiyi","moyu"}){
            String no=MotionRoute.choose(dst,"B","auto",false);
            String yes=MotionRoute.choose(dst,"B","auto",true);
            check(MotionRoute.supports(dst,yes)==!dst.equals("qiyi"));
            check(MotionRoute.needsSamples(dst,"auto")==!dst.equals("qiyi"));
            check(MotionRoute.alternative(dst,yes,"auto",false)==null);
            if(dst.equals("qiyi")){
                check("B".equals(no) && no.equals(yes));
                check(!MotionRoute.supports(dst,"XMD") && MotionRoute.alternative(dst,"XMD","auto",true)==null);
                check("奇艺 SC".equals(MotionRoute.label(dst,yes)));
            }else if(!dst.equals("moyu")){
                check(!MotionRoute.supports(dst,no));
                check(MotionRoute.alternative(dst,no,"auto",false)==null);
                check(MotionRoute.alternative(dst,yes,"auto",true).equals(no));
                check(MotionRoute.alternative(dst,no,"auto",true).equals(yes));
            }else{
                check("B".equals(yes) && "B".equals(no));
                check(MotionRoute.alternative(dst,yes,"auto",true)==null);
                check("A".equals(MotionRoute.choose(dst,"A","auto",true)));
            }
            byte[] payload=BroadcastMatch.manufacturer(dst,example);
            check(Arrays.equals(example,InputProfile.advertised(dst,BroadcastMatch.company(dst),payload)));
        }
        for(String manual:new String[]{"gen2","i3","gen4"}){
            check(!MotionRoute.needsSamples("gan",manual));
            String m=MotionRoute.choose("gan","A",manual,true);
            check(m.equals(MotionRoute.choose("gan","A",manual,false)));
            check(MotionRoute.alternative("gan",m,manual,true)==null);
        }
        byte[] reading=new byte[20];reading[0]=(byte)0xab;reading[4]=64;
        Attitude pose=Attitude.moyu(reading);
        check(pose!=null);
        MotionState state=new MotionState();
        state.entered("GAN Gen4",true);
        state.hardware("i4",1);
        check(state.recent(3)==null);
        check(state.observe(pose,100));
        check(state.recent(250)==pose && state.recent(251)==null && state.recent(99)==null);
        check(state.fresh(2550) && !state.fresh(2600));
        state.entered("MY33",false);check(state.recent(120)==null && state.samples==0);
        PoseLane lane=new PoseLane();
        lane.reset();
        lane.offer(pose,100);lane.offer(pose,110);
        check(lane.replaced==1 && lane.delay(110,200)==90 && lane.take(135)==pose);
        lane.offer(pose,141);
        check(lane.delay(141,0)==34);
        lane.offer(pose,144);
        check(lane.delay(295,0)<0 && lane.expired==1);
        lane.enable(false);lane.offer(pose,300);lane.enable(true);
        check(lane.delay(302,0)<0);
        lane.failed(300);lane.failed(400);check(!lane.paused());
        lane.success();lane.failed(500);check(!lane.paused());
        lane.failed(540);lane.failed(580);check(lane.paused());
        lane.reset();check(!lane.paused() && lane.delay(690,0)<0);
        System.out.println("Motion profiles PASS: "+count+" automatic, manual, late-sensor, freshness and backoff checks");
    }
}
