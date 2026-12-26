// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

public final class G2mGateTests {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        Object a=new Object(),b=new Object();
        G2mGate gate=new G2mGate();
        check(!gate.attach(a) && !gate.unavailable(0));
        check(gate.request(10) && !gate.request(10));
        gate.cancel();
        check(!gate.attach(a));
        for(int i=1;i<=100;i++){
            long t=i*2000;
            check(gate.request(t) && !gate.attach(null));
            check(gate.attach(a) && gate.owns(a) && !gate.owns(b));
            check(!gate.request(t) && !gate.attach(b));
            gate.detach(b,t);
            check(gate.owns(a) && gate.unavailable(t));
            gate.detach(a,t);
            check(!gate.owns(a) && !gate.request(t+999) && !gate.unavailable(t+1000));
        }
        String id="02:01:00:11:ac:9d";
        check(G2mGate.borrowed(id,"WCU_MY32_AC9D"));
        check(G2mGate.borrowed(id,"WCU_MY22_AC9D"));
        for(String name:new String[]{null,"","Phone","WCU_MY22_FF12","WCU_MY32_AC9D_other","GAN251Ui_AC9D"})
            check(!G2mGate.borrowed(id,name));
        check(!G2mGate.borrowed(null,"WCU_MY32_AC9D") && !G2mGate.borrowed("AC:9D","WCU_MY22_AC9D"));
        System.out.println("G2mGateTests PASS: 100 handoffs, stale entry, cancellation and virtual name ownership");
    }
}