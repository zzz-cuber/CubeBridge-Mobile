package android.bluetooth;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class BluetoothGattCallback {public void onConnectionStateChange(BluetoothGatt g,int status,int state){}public void onMtuChanged(BluetoothGatt g,int mtu,int status){}
public void onServicesDiscovered(BluetoothGatt g,int status){}public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){}
public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int s){}
public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){}
public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] data){}}
