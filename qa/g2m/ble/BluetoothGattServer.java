// SPDX-License-Identifier: GPL-3.0-only
package android.bluetooth;
import java.util.*;

public class BluetoothGattServer {
    public final BluetoothGattServerCallback cb;
    public int response=-1,reject;
    public boolean pending,closed,cancelled;
    public final List<byte[]> sent=new ArrayList<>();
    private final Map<UUID,BluetoothGattService> services=new HashMap<>();
    public BluetoothGattServer(BluetoothGattServerCallback cb) { this.cb=cb; }
    public boolean addService(BluetoothGattService s) {
        if (closed || services.put(s.id,s)!=null) throw new AssertionError("duplicate service");
        cb.onServiceAdded(0,s);
        return true;
    }
    public BluetoothGattService getService(UUID uuid) { return services.get(uuid); }
    public boolean sendResponse(BluetoothDevice d,int req,int status,int off,byte[] data) {
        response=status;
        return !closed;
    }
    public void cancelConnection(BluetoothDevice d) { cancelled=true; }
    public void clearServices() { services.clear(); }
    public void close() { closed=true; }
    public int notifyCharacteristicChanged(BluetoothDevice d,BluetoothGattCharacteristic c,boolean confirm,byte[] value) {
        if (closed || pending || confirm || (c.properties&16)==0 || value.length!=20)
            throw new AssertionError("overlap or invalid notification");
        if (reject>0) { reject--; return 5; }
        pending=true;
        sent.add(value.clone());
        return 0;
    }
    public boolean notifyCharacteristicChanged(BluetoothDevice d,BluetoothGattCharacteristic c,boolean confirm) {
        return notifyCharacteristicChanged(d,c,confirm,c.getValue())==0;
    }
    public void ack(BluetoothDevice d,int status) {
        if (!pending) throw new AssertionError("notification not submitted");
        pending=false;
        cb.onNotificationSent(d,status);
    }
}
