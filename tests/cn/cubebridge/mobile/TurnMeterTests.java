// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

public final class TurnMeterTests {
    private static void check(boolean result){if(!result)throw new AssertionError();}
    public static void main(String[] args){
        TurnMeter m=new TurnMeter();
        check(m.tps(0)==0 && m.waitMean()==-1 && m.ackMean()==-1);
        for(int i=0;i<2600;i++){
            m.received(i*50,1);
            check(m.tps(i*50)==Math.min(i+1,20));
        }
        check(m.tps(130000)==19 && m.peakTps==20);
        m.received(130000,4);
        check(m.tps(130000)==23 && m.peakTps==23);
        check(m.tps(130999)==4 && m.tps(131000)==0);
        m.output(5,0,-1,-1);
        m.output(2,3,95,-1);
        check(m.packets==1 && m.waitMean()==95 && m.ackMean()==-1);
        m.output(2,0,-1,123);
        m.output(0,2,10,-1);
        m.output(0,0,-1,50);
        check(m.queued==0 && m.peakQueue==5 && m.submitted==5 && m.packets==2 && m.packed()==3);
        check(m.waitMean()==53 && m.waitPeak==95 && m.ackMean()==87 && m.ackPeak==123);
        check(m.report(true,false,131000).contains("5 步 / 2 包"));
        check(!m.report(true,true,131000).contains("订阅"));
        check(m.enqueued==5 && m.cleared==0);
        m.output(1,0,-1,-1);
        m.output(2,0,-1,-1);
        m.output(0,0,-1,-1);
        check(m.enqueued==7 && m.cleared==2 && m.submitted==5);
        m.subscribe();
        check(m.enqueued==0 && m.cleared==0);
        check(m.peakTps==23 && m.peakQueue==0 && m.submitted==0 && m.packed()==0);
        check(m.waitMean()==-1 && m.waitPeak==-1 && m.ackMean()==-1 && m.ackPeak==-1);
        System.out.println("TurnMeterTests PASS: 2600 steps, moving second, queue and callback statistics");
    }
}
