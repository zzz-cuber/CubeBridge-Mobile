package android.bluetooth;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class BluetoothGattCharacteristic {public static final int PROPERTY_WRITE_NO_RESPONSE=4, PROPERTY_WRITE=8, PROPERTY_NOTIFY=16, PROPERTY_INDICATE=32, WRITE_TYPE_DEFAULT=2, WRITE_TYPE_NO_RESPONSE=1;private byte[] val;public BluetoothGattDescriptor d=new BluetoothGattDescriptor();
 public BluetoothGattDescriptor getDescriptor(UUID id){return d;}public int getProperties(){return 24;}
 public boolean setValue(byte[] b){val=b;return true;}public byte[] getValue(){return val;}
 public void setWriteType(int t){} }

