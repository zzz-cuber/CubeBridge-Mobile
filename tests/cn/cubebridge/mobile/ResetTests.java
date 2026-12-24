// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import static cn.cubebridge.mobile.ResetGate.Action.*;

public final class ResetTests {
    public static void main(String[] args) {
        ResetGate g=new ResetGate(0);
        assert !g.open(true,1999,0,true,false);
        assert !g.open(false,3000,0,true,false);
        assert !g.open(true,3000,0,false,true);
        assert g.open(true,3000,0,true,false);
        assert !g.open(false,3001,0,true,true);
        assert g.answer(true,"1",3100,true,false,false)==IGNORE;
        assert g.answer(true,"2",3900,true,false,false)==IGNORE;
        assert g.answer(true,"1",4000,true,false,false)==WRITE;
        assert g.answer(true,"1",4100,true,false,false)==IGNORE;
        assert g.open(true,5000,0,true,false);
        assert g.answer(false,"3",5200,true,false,false)==CANCEL;
        assert g.open(true,6000,0,true,false);
        assert g.answer(true,"5",21000,true,false,false)==CANCEL;
        assert g.open(false,22000,0,true,true);
        assert g.answer(true,"7",23000,true,false,false)==CANCEL;
        assert g.open(true,24000,0,true,false);
        assert g.answer(true,"9",25000,false,false,false)==CANCEL;
        assert g.open(false,26000,0,true,true);
        assert g.answer(true,"11",27000,true,true,true)==LOCAL;
        assert g.open(true,28000,0,true,false);
        g.invalidate(); // turning / stopping / switching physical links
        assert g.answer(true,"13",29000,true,false,false)==IGNORE;
        assert g.open(false,30000,0,true,true);
        assert g.answer(true,"15",31000,true,true,false)==WRITE;
        System.out.println("ResetTests PASS: phone/tablet origin, quiet time, cancellation, duplicate, stale, timeout, link change, local only");
    }
}
