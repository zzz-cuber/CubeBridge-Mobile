// SPDX-License-Identifier: GPL-3.0-only
package android.bluetooth;
import java.util.*;

public class BluetoothGattService {
    public final UUID id;
    private final Map<UUID,BluetoothGattCharacteristic> fields = new LinkedHashMap<>();
    public BluetoothGattService(UUID id,int type) { this.id=id; }
    public UUID getUuid() { return id; }
    public List<BluetoothGattCharacteristic> getCharacteristics() { return new ArrayList<>(fields.values()); }
    public boolean addCharacteristic(BluetoothGattCharacteristic c) { return fields.put(c.id,c)==null; }
    public BluetoothGattCharacteristic getCharacteristic(UUID id) { return fields.get(id); }
}
