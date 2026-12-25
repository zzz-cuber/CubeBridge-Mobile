package android.bluetooth;
import java.util.*;
public class BluetoothGattCharacteristic {
 public static final int PROPERTY_READ=2,PROPERTY_NOTIFY=16,PROPERTY_WRITE=8,PROPERTY_WRITE_NO_RESPONSE=4,PERMISSION_READ=1,PERMISSION_WRITE=16;
 public UUID id; public int properties; public byte[] val; public Map<UUID,BluetoothGattDescriptor> desc=new LinkedHashMap<>();
 public BluetoothGattCharacteristic(UUID id,int props,int perms){this.id=id;properties=props;}
 public UUID getUuid(){return id;}
 public void addDescriptor(BluetoothGattDescriptor d){d.c=this;if(desc.put(d.id,d)!=null)throw new AssertionError();}
 public boolean setValue(byte[] value){val=value;return true;}
}