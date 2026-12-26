// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/** G2M Bridge V1.1 by hjleva. Keep its virtual WCU ID on upgrade. */
final class G2mHost {
    private static final String ORIGINAL="originalBluetoothName";
    private G2mHost(){}

    static byte[] identity(Context context, boolean ganInput){
        SharedPreferences prefs=context.getSharedPreferences("bridge",Context.MODE_PRIVATE);
        String key=ganInput?"mac":"gan251";
        String old=prefs.getString(key,"");
        if(old!=null && old.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))return Wire.mac(old);
        byte[] mac=new byte[6];
        new java.security.SecureRandom().nextBytes(mac);
        mac[0]=ganInput?(byte)((mac[0]&0xfc)|2):(byte)(mac[0]|0xc0);
        StringBuilder hex=new StringBuilder();
        for(byte b:mac){
            if(hex.length()>0)hex.append(':');
            hex.append(String.format(Locale.ROOT,"%02X",b&255));
        }
        prefs.edit().putString(key,hex.toString()).apply();
        return mac;
    }
    static String alias(byte[] id,boolean ganInput){
        return (ganInput?"WCU_MY22_":"GAN251Ui_")+String.format(Locale.ROOT,"%02X%02X",id[4]&255,id[5]&255);
    }
    // Upstream stores the adapter name and its own six-byte virtual ID in this private file.
    // Keep the backup if the platform is still applying the asynchronous rename. Do not
    // override an unrelated name set by the user. Nothing here is sent to the WebView.
    public static boolean restoreName(Context context){
        SharedPreferences prefs=context.getSharedPreferences("bridge",Context.MODE_PRIVATE);
        String name=prefs.getString(ORIGINAL,null);
        if(name==null)return true;
        try{
            BluetoothAdapter a=context.getSystemService(BluetoothManager.class).getAdapter();
            String current=a==null || !a.isEnabled()?null:a.getName();
            if(current==null || current.isEmpty())return false;
            if(!current.equals(name) && G2mGate.borrowed(prefs.getString("mac",null),current)){
                if(!a.setName(name) || !name.equals(a.getName()))return false;
            }
            prefs.edit().remove(ORIGINAL).apply();
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
}
