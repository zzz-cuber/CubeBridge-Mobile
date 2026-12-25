package android.bluetooth;
public class BluetoothManager {
 public BluetoothAdapter adapter=new BluetoothAdapter(); public BluetoothGattServer server;
 public BluetoothAdapter getAdapter(){return adapter;}
 public BluetoothGattServer openGattServer(android.content.Context c,BluetoothGattServerCallback cb){server=new BluetoothGattServer(cb);return server;}
}