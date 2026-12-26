// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

public final class G2mGateTests {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        for(int previous:new int[]{-1,0,2,3,4}){
            check(G2mGate.home(true,previous)==3);
            check(G2mGate.home(false,previous)==(previous==2?2:3));
        }
        String id="02:01:00:11:ac:9d";
        check(G2mGate.borrowed(id,"WCU_MY32_AC9D"));
        check(G2mGate.borrowed(id,"WCU_MY22_AC9D"));
        for(String name:new String[]{null,"","Phone","WCU_MY22_FF12","WCU_MY32_AC9D_other","GAN251Ui_AC9D"})
            check(!G2mGate.borrowed(id,name));
        check(!G2mGate.borrowed(null,"WCU_MY32_AC9D") && !G2mGate.borrowed("AC:9D","WCU_MY22_AC9D"));
        System.out.println("G2mGateTests PASS: three-layer first launch, later saved order and legacy name ownership");
    }
}