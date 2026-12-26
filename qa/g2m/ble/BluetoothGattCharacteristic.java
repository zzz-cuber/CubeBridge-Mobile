// SPDX-License-Identifier: GPL-3.0-only
package android.bluetooth;
import java.util.UUID;

public class BluetoothGattCharacteristic {
    public final UUID id;
    public final int properties;
    byte[] val;
    public BluetoothGattDescriptor descriptor;
    public BluetoothGattCharacteristic(UUID id,int properties,int permissions) {
        this.id=id; this.properties=properties;
    }
    public UUID getUuid() { return id; }
    public int getProperties() { return properties; }
    public boolean addDescriptor(BluetoothGattDescriptor d) { d.owner=this; descriptor=d; return true; }
    public BluetoothGattDescriptor getDescriptor(UUID id) { return id.equals(descriptor.getUuid())?descriptor:null; }
    public boolean setValue(byte[] bytes) { val=bytes; return true; }
    public byte[] getValue() { return val; }
    public void setWriteType(int value) {}
}
