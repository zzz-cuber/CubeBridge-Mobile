package android.bluetooth;
import java.util.*;
public class BluetoothGattService {
 public static final int SERVICE_TYPE_PRIMARY=0;
 public UUID id; public Map<UUID,BluetoothGattCharacteristic> chars=new LinkedHashMap<>();
 public BluetoothGattService(UUID id,int n){this.id=id;}
 public UUID getUuid(){return id;}
 public void addCharacteristic(BluetoothGattCharacteristic c){if(chars.put(c.id,c)!=null)throw new AssertionError();}
}