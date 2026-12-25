package android.bluetooth;
import java.util.*;
public class BluetoothGattDescriptor {
 public static final int PERMISSION_READ=1,PERMISSION_WRITE=16;
 public UUID id; public BluetoothGattCharacteristic c;
 public BluetoothGattDescriptor(UUID id,int p){this.id=id;} public UUID getUuid(){return id;} public BluetoothGattCharacteristic getCharacteristic(){return c;}
}