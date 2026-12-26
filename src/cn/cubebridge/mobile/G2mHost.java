// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

/** Host-only lifecycle boundary. G2M does not share the CubeBridge input/output pipeline. */
public final class G2mHost {
    private static final G2mGate gate=new G2mGate();
    private static final String ORIGINAL="originalBluetoothName";
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final Runnable cancel=gate::cancel;
    private G2mHost(){}

    static boolean busy(){return gate.unavailable(SystemClock.elapsedRealtime());}

    static void launch(Activity host){
        if(!gate.request(SystemClock.elapsedRealtime()))return;
        try{
            main.postDelayed(cancel,10000);
            host.startActivity(new Intent().setClassName(host,"com.example.cubebridge.MainActivity"));
        }catch(RuntimeException ex){
            main.removeCallbacks(cancel);gate.cancel();
            throw ex;
        }
    }
    public static boolean attach(Activity owner){
        if(!gate.attach(owner))return false;
        main.removeCallbacks(cancel);
        if(!"ON".equals(RelayService.capability(owner))){
            Toast.makeText(owner,"请确认蓝牙和附近设备权限后重新进入。",Toast.LENGTH_LONG).show();
            gate.detach(owner,SystemClock.elapsedRealtime());
            return false;
        }
        return true;
    }
    public static boolean owns(Activity owner){return gate.owns(owner);}
    public static void detach(Activity owner){
        if(!gate.owns(owner))return;
        gate.detach(owner,SystemClock.elapsedRealtime());
        final Context app=owner.getApplicationContext();
        main.postDelayed(()->{
            if(!busy() && !restoreName(app))
                Toast.makeText(app,"G2M 尚未确认蓝牙名已恢复。请检查蓝牙名称和附近设备权限。",Toast.LENGTH_LONG).show();
        },1200);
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
