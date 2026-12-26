// SPDX-License-Identifier: GPL-3.0-only
package android.bluetooth;
import java.util.UUID;

public class BluetoothGattDescriptor {
    public static final byte[] ENABLE_NOTIFICATION_VALUE={1,0}, DISABLE_NOTIFICATION_VALUE={0,0}, ENABLE_INDICATION_VALUE={2,0};
    private final UUID id;
    private byte[] value;
    BluetoothGattCharacteristic owner;
    public BluetoothGattDescriptor(UUID id,int permissions) { this.id=id; }
    public UUID getUuid() { return id; }
    public BluetoothGattCharacteristic getCharacteristic() { return owner; }
    public boolean setValue(byte[] bytes) { value=bytes; return true; }
    public byte[] getValue() { return value; }
}
