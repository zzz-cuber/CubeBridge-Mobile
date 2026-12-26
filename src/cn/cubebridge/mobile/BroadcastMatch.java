// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.Locale;

/** Public BLE metadata, in display order. Never infer an address from received commands. */
final class BroadcastMatch {
    static final int COMPANY=0x0101;
    // Android separates the company ID and the payload. Keep these fields
    // identical for ordinary advertisements, split responses and offline tests.
    static int company(String app){
        if("gan".equals(app))return COMPANY;
        if("moyu".equals(app))return 0;
        if("qiyi".equals(app))return 0x0504;
        throw new IllegalArgumentException("unknown profile");
    }
    static byte[] manufacturer(String app,byte[] id){
        byte[] data=GanBridge.manufacturer(id);
        if("gan".equals(app))return data;
        if("qiyi".equals(app))return Arrays.copyOfRange(data,3,9);
        if(!"moyu".equals(app))throw new IllegalArgumentException("unknown profile");
        data[2]=0x30;
        return data;
    }
    static final String SERVICE="6939057d-e19e-4273-ae2d-46119ca752da";
    static boolean fresh(long start,long sample,long now) {
        return start>0 && sample>=start && sample<=now && now-sample<3_000_000_000L;
    }
    static String format(byte[] id){
        return String.format(Locale.US,"%02X:%02X:%02X:%02X:%02X:%02X",id[0],id[1],id[2],id[3],id[4],id[5]);
    }
    static String tag(byte[] id){return format(id).substring(9).replace(":","");}
    static byte[] virtualId(String name,byte[] data) {
        if(name==null||data==null||data.length!=9||data[0]!=0||data[1]!=0||data[2]!=0)return null;
        byte[] id=InputProfile.advertised("gan",COMPANY,data);
        if(id==null || (id[0]&192)!=192 || GanBridge.localAddress(format(id))==null)return null;
        return OutputCodec.GAN_NAME.equals(name)||GanTwo.I3_NAME.equals(name)||
               ("GANi4_"+tag(id).substring(2)).equals(name)?id:null;
    }
    // After the user confirms on the phone, match only the selected device.
    // A random BLE address need not have the same prefix as our initial ID.
    static boolean readback(String expectedName,byte[] selected,String seenName,byte[] observed,byte[] data){
        return expectedName!=null && !expectedName.isEmpty() && expectedName.equals(seenName) &&
            selected!=null && selected.length==6 && Arrays.equals(selected,observed) &&
            GanBridge.localAddress(format(selected))!=null && Arrays.equals(GanBridge.manufacturer(selected),data);
    }
    // 18 bytes for the service-data field header and UUID + 10 data + up to 3 flags.
    // The prefix is a routing hint only. Require visual confirmation on both screens.
    static byte[] encode(byte[] id,byte[] address){
        if(id==null||id.length!=6||address==null||address.length!=6)throw new IllegalArgumentException();
        byte[] data=new byte[10];
        System.arraycopy(id,2,data,0,4);
        System.arraycopy(address,0,data,4,6);
        return data;
    }
    static byte[] decode(byte[] expected,byte[] data){
        if(expected==null||expected.length!=6||data==null||data.length!=10)return null;
        for(int i=0;i<4;i++)if(expected[i+2]!=data[i])return null;
        return GanBridge.localAddress(format(Arrays.copyOfRange(data,4,10)));
    }
}
