package android.bluetooth;
public class BluetoothGattServerCallback {
 public void onServiceAdded(int status,BluetoothGattService service){}
 public void onConnectionStateChange(BluetoothDevice device,int status,int state){}
 public void onMtuChanged(BluetoothDevice d,int mtu){}
 public void onCharacteristicReadRequest(BluetoothDevice d,int req,int off,BluetoothGattCharacteristic c){}
 public void onDescriptorReadRequest(BluetoothDevice d,int req,int off,BluetoothGattDescriptor desc){}
 public void onDescriptorWriteRequest(BluetoothDevice d,int req,BluetoothGattDescriptor desc,boolean prepare,boolean response,int off,byte[] data){}
 public void onCharacteristicWriteRequest(BluetoothDevice d,int req,BluetoothGattCharacteristic c,boolean prepare,boolean response,int off,byte[] data){}
 public void onExecuteWrite(BluetoothDevice d,int req,boolean execute){}
 public void onNotificationSent(BluetoothDevice d,int status){}
}