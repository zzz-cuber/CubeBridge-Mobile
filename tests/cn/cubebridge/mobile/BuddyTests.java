// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.*;

public final class BuddyTests {
    static final long T=52_000_000_000L, MS=1_000_000L;
    static final String NAME="GAN356iCarry";
    static final byte[] ID={0x41,0x01,0x22,0x34,0x7b,0x6d};
    static final byte[] ADDRESS={0x42,0x25,0x67,0x21,0x61,0x33};
    static final byte[] OTHER={0x52,0x21,0x61,0x63,0x76,0x03};
    public static void main(String[] args){
        String key=BuddyProof.generate(), second=BuddyProof.generate();
        assert !key.equals(second) && key.length()==28;
        assert key.equals(BuddyProof.normalize(BuddyProof.display(key).toLowerCase(Locale.ROOT)));
        for(String v:new String[]{"",null,key.substring(0,27),key+"Z","O"+key.substring(1),
            key.substring(0,27)+(key.endsWith("2")?"3":"2")})assert BuddyProof.normalize(v).isEmpty();
        BuddyProof owner=new BuddyProof(key),peer=new BuddyProof(key),foreign=new BuddyProof(second);
        byte[] nonce=BuddyProof.challenge(),next=BuddyProof.challenge();
        assert !Arrays.equals(nonce,next);
        UUID req=owner.sign(NAME,ID,nonce,null), res=peer.sign(NAME,ID,nonce,ADDRESS);
        assert 2+16+nonce.length+3<=31 && BuddyProof.tagged(req) && BuddyProof.tagged(res);
        assert peer.matches(req,NAME,ID,nonce,null) && owner.matches(res,NAME,ID,nonce,ADDRESS);
        assert !owner.matches(res,NAME,ID,next,ADDRESS) && !foreign.matches(res,NAME,ID,nonce,ADDRESS);
        assert !owner.matches(res,NAME,ID,nonce,OTHER) && !owner.matches(res,NAME,OTHER,nonce,ADDRESS);
        assert !owner.matches(res,GanTwo.I3_NAME,ID,nonce,ADDRESS);
        assert !owner.matches(req,NAME,ID,nonce,ADDRESS) && !owner.matches(res,NAME,ID,nonce,null);
        assert !owner.matches(null,NAME,ID,nonce,null) && !owner.matches(req,NAME,null,nonce,null);
        assert !owner.matches(req,NAME,ID,new byte[6],null);
        assert BuddyObserver.nameOK("GANi4_B042") && BuddyObserver.nameOK(GanTwo.I3_NAME);
        assert !BuddyObserver.nameOK("GANi4_") && !BuddyObserver.nameOK("GANi4_A012Z");
        BuddyObserver scan=new BuddyObserver(peer,T);
        scan.ask(req,nonce,T-1,T);
        scan.ask(req,nonce,T+1,T);
        scan.observe(NAME,null,ID,ADDRESS,true,T,T);
        long now=T+600*MS;
        scan.observe(NAME,NAME,ID,ADDRESS,true,now,now);
        assert scan.result(now)==null; // old and future requests not accepted
        scan.ask(req,nonce,now,now);
        assert Arrays.equals(scan.result(now).address,ADDRESS); // primary first
        scan.observe(NAME,"owner",ID,ADDRESS,true,now,now);
        assert scan.result(now)==null && scan.wrongName;
        scan.observe(NAME,NAME,ID,ADDRESS,true,now,now);
        scan.observe(NAME,NAME,ID,OTHER,true,now,now);
        assert scan.result(now)==null && scan.conflicting;
        now+=3100*MS;
        assert scan.result(now)==null && !scan.conflicting;
        scan.ask(req,nonce,now,now);
        scan.observe(NAME,NAME,ID,ADDRESS,false,now,now);
        assert scan.result(now)==null;
        now+=600*MS;
        scan.observe(NAME,NAME,ID,ADDRESS,false,now,now);
        assert scan.result(now)==null;
        scan.service(OTHER,false,now,now);
        scan.service(ADDRESS,true,now,now);
        assert scan.result(now)==null; // wrong address and wrong model
        scan.service(ADDRESS,false,now,now);
        assert scan.result(now)!=null;
        scan.ask(owner.sign(NAME,ID,next,null),next,now,now);
        assert scan.result(now)==null && scan.conflicting;
        peer.destroy();owner.destroy();foreign.destroy();
        System.out.println("Enrolled helper: entry, scope, freshness, cache mismatch, ambiguity and service checks PASS");
    }
}
