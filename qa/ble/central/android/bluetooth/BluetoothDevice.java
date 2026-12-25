package android.bluetooth;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class BluetoothDevice {public static final int TRANSPORT_LE=2, PHY_LE_1M_MASK=1;public String address="CF:30:16:00:11:11";public String getName(){return null;} public String getAddress(){return address;}
public BluetoothGatt connectGatt(Context ctx,boolean auto,BluetoothGattCallback cb,int trans,int phy,Handler h) {
 if(auto||trans!=2||h==null)throw new AssertionError();return new BluetoothGatt(cb);
}}

