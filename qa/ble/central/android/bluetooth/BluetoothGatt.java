package android.bluetooth;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class BluetoothGatt {public static final int GATT_SUCCESS=0;public static BluetoothGatt latest;
public static int opens;public final BluetoothGattCallback cb; public boolean closed,disconnected,discovered,subscribed;public byte[] active;
public BluetoothGatt(BluetoothGattCallback callback){latest=this;opens++;cb=callback;}
public BluetoothGattService service=new BluetoothGattService();
public boolean gan2;
public BluetoothGattService getService(UUID id){
 if(gan2)return id.toString().startsWith("6e400001")?service:null;
 return (id.toString().endsWith("b0")||id.toString().startsWith("00000010")||id.toString().startsWith("0000fff0"))?service:null;}
public void disconnect(){disconnected=true;}
public void close(){closed=true;}
public static final int CONNECTION_PRIORITY_HIGH=1,CONNECTION_PRIORITY_BALANCED=0;
public int boosted,balanced;
public boolean denyPriority;
public boolean requestConnectionPriority(int v){
 if(v==1)boosted++;else if(v==0)balanced++;else throw new AssertionError("priority");
 return !denyPriority;
}
public boolean requestMtu(int n){return true;}
public boolean discoverServices(){discovered=true;return true;}
public boolean setCharacteristicNotification(BluetoothGattCharacteristic c,boolean en){return c==service.nt && en;}
public int writeDescriptor(BluetoothGattDescriptor d,byte[] data){subscribed=true;return 0;}
public boolean writeDescriptor(BluetoothGattDescriptor d){subscribed=true;return true;}
public int writeCharacteristic(BluetoothGattCharacteristic c,byte[] data,int type){
 if(!subscribed||closed||active!=null||c!=service.wr)throw new AssertionError("write order");
 active=data;return 0;}
public boolean writeCharacteristic(BluetoothGattCharacteristic c){return writeCharacteristic(c,c.getValue(),0)==0;}
public void done(){if(active==null)throw new AssertionError();active=null;cb.onCharacteristicWrite(this,service.wr,0);}
public void notify(byte[] b){if(Build.VERSION.SDK_INT>=33)cb.onCharacteristicChanged(this,service.nt,b);
 else{service.nt.setValue(b);cb.onCharacteristicChanged(this,service.nt);}}
}



