// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.Random;

public final class BroadcastMatchTests {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError(n);n++;}
    public static void main(String[] args){
        byte[] id=Wire.mac("D8:80:70:AF:23:99");
        byte[] address=Wire.mac("41:DD:21:43:25:EE");
        check(BroadcastMatch.tag(id).equals("AF2399"));
        check(BroadcastMatch.format(address).equals("41:DD:21:43:25:EE"));
        byte[] adv=GanBridge.manufacturer(id);
        for(String name:new String[]{OutputCodec.GAN_NAME,GanTwo.I3_NAME,"GANi4_2399"})
            check(Arrays.equals(id,BroadcastMatch.virtualId(name,adv)));
        for(String name:new String[]{null,"GANi4_239A","GANi4_","WCU_MY32_2399","GAN251Ui_2399",""})
            check(BroadcastMatch.virtualId(name,adv)==null);
        for(int i=0;i<12;i++){
            if(i!=9)check(BroadcastMatch.virtualId(GanTwo.I3_NAME,Arrays.copyOf(adv,i))==null);
            if(i!=10)check(BroadcastMatch.decode(id,new byte[i])==null);
        }
        for(int i=0;i<3;i++){
            byte[] bad=adv.clone();bad[i]=1;
            check(BroadcastMatch.virtualId(GanTwo.I3_NAME,bad)==null);
        }
        for(String v:new String[]{"00:00:00:00:00:00","02:00:00:00:00:00","FF:FF:FF:FF:FF:FF"})
            check(BroadcastMatch.decode(id,BroadcastMatch.encode(id,Wire.mac(v)))==null);
        check(!BroadcastMatch.fresh(3,2,6));check(!BroadcastMatch.fresh(3,5,4));
        check(BroadcastMatch.fresh(3,4,5));check(!BroadcastMatch.fresh(3,4,3000000004L));
        check(BroadcastMatch.decode(id,null)==null);
        String name="GANi4_2399";
        byte[] revised=GanBridge.manufacturer(address);
        check(BroadcastMatch.readback(name,address,name,address.clone(),revised));
        check(!BroadcastMatch.readback(name,address,name,id,revised));
        check(!BroadcastMatch.readback(name,address,GanTwo.I3_NAME,address,revised));
        check(!BroadcastMatch.readback(name,address,name,address,adv));
        check(!BroadcastMatch.readback(name,address,name,address,null));
        check(!BroadcastMatch.readback(name,new byte[6],name,new byte[6],new byte[9]));
        check(!BroadcastMatch.readback(name,null,name,null,revised));
        check(!BroadcastMatch.readback(null,address,null,address,revised));
        for(int i=0;i<9;i++){
            byte[] wrong=revised.clone();wrong[i]^=1;check(!BroadcastMatch.readback(name,address,name,address,wrong));
        }
        Random random=new Random(8195);
        for(int i=0;i<1000;i++){
            random.nextBytes(id);id[0]|=(byte)192;random.nextBytes(address);
            byte[] data=BroadcastMatch.encode(id,address);
            check(data.length+18+3<=31);
            check(Arrays.equals(address,BroadcastMatch.decode(id,data)));
            for(int j=2;j<6;j++){
                byte[] other=id.clone();other[j]^=1;
                check(BroadcastMatch.decode(other,data)==null);
            }
            check(Arrays.equals(id,BroadcastMatch.virtualId("GANi4_"+BroadcastMatch.tag(id).substring(2),GanBridge.manufacturer(id))));
        }
        System.out.println("BroadcastMatch PASS: "+n+" checks");
    }
}
