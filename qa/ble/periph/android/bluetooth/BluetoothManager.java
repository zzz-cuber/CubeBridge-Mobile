package android.bluetooth;
public class BluetoothManager {
 public BluetoothAdapter adapter=new BluetoothAdapter(); public BluetoothGattServer server;
 public int state,queries;
 public BluetoothDevice checked;
 public int getConnectionState(BluetoothDevice d,int profile){
  if(profile!=BluetoothProfile.GATT_SERVER || d==null)throw new AssertionError("unexpected owner query");
  ++queries;checked=d;
  if(state<0)throw new SecurityException("permission changed");
  return state;
 }
 public BluetoothAdapter getAdapter(){return adapter;}
 public BluetoothGattServer openGattServer(android.content.Context c,BluetoothGattServerCallback cb){server=new BluetoothGattServer(cb);return server;}
}