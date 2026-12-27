// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.*;

public final class BroadcastLeaseTests {
    static byte[] id(int tail){return new byte[]{0x41,0x32,0x23,0x11,0x12,(byte)tail};}
    static void different(byte[] a,byte[] b){assert !Arrays.equals(a,b);}
    public static void main(String[] args){
        Set<String> slots=new HashSet<>();
        for(String brand:new String[]{"qiyi","moyu"})for(String model:new String[]{"G4","I3","B"})
            assert slots.add(BroadcastLease.key(brand,model));
        try{BroadcastLease.key("gan","B");throw new AssertionError();}catch(IllegalArgumentException expected){}
        try{BroadcastLease.key("qiyi","MY22");throw new AssertionError();}catch(IllegalArgumentException expected){}
        for(byte[] invalid:new byte[][]{null,new byte[0],new byte[5],new byte[6],new byte[7],
                    {2,0,0,0,0,0},{-1,-1,-1,-1,-1,-1}}){
            assert !BroadcastLease.valid(invalid);
            assert Arrays.equals(new BroadcastLease(invalid).start(true,id(1)),id(1));
        }
        BroadcastLease m=new BroadcastLease(null);
        assert Arrays.equals(m.start(true,id(1)),id(1));
        assert !m.restored()&&!m.reusable();
        m.heard(true);m.delivered();
        assert !m.takeSuccess() && m.commit()==null;
        byte[] observation=id(2);
        m.approved(observation,true);
        observation[0]++;
        assert !m.takeSuccess() && m.commit()==null;
        m.delivered();m.heard(false);
        assert !m.takeSuccess() && m.commit()==null;
        m.resetEvidence();m.heard(true);
        assert !m.takeSuccess() && m.commit()==null;
        m.delivered();
        assert m.takeSuccess()&&!m.takeSuccess();
        byte[] saved=m.commit();
        assert Arrays.equals(saved,id(2))&&m.commit()==null;
        saved[0]++;
        assert Arrays.equals(m.start(false,id(1)),id(1)) && !m.reusable();
        byte[] a=m.start(true,id(1));
        assert m.restored()&&Arrays.equals(a,id(2));
        a[0]++;
        assert Arrays.equals(m.selected(),id(2))&&!m.forgetOnDrop();
        m.unknown();assert m.forgetOnDrop();
        m.heard(false);assert !m.forgetOnDrop();
        m.resetEvidence();m.delivered();m.heard(true);
        assert m.takeSuccess() && m.commit()==null;
        // Removing a superseded slot must also remove its in-process copy.
        m.approved(id(3),true);m.delivered();
        assert !m.takeSuccess();
        assert Arrays.equals(m.start(true,id(1)),id(1)) && !m.restored();
        m.approved(id(4),false);m.delivered();m.heard(true);
        assert !m.takeSuccess() && !m.reusable() && m.commit()==null;
        m.approved(id(5),true);m.unknown();
        assert m.forgetOnDrop();
        m.forget();assert !m.reusable()&&!m.forgetOnDrop()&&m.selected()==null;
        System.out.println("Public broadcast records: isolation, one subscription, expiry, consent, opt-out PASS");
    }
}
