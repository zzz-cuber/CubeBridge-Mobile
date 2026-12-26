// SPDX-License-Identifier: GPL-3.0-only
package android.bluetooth;
import java.util.*;

public class BluetoothGatt {
    public static BluetoothGatt latest;
    public boolean subscribed,closed,discovered;
    public byte[] active;
    public final BluetoothGattCallback cb;
    public BluetoothDevice device;
    public BluetoothGattService service;
    public BluetoothGattCharacteristic rx,tx;
    public BluetoothGatt(BluetoothGattCallback cb) { latest=this; this.cb=cb; }
    public BluetoothDevice getDevice() { return device; }
    public List<BluetoothGattService> getServices() { return List.of(service); }
    public BluetoothGattService getService(UUID uuid) { return service.id.equals(uuid)?service:null; }
    public boolean discoverServices() { return discovered=true; }
    public boolean setCharacteristicNotification(BluetoothGattCharacteristic c,boolean enabled) { return c==rx && enabled; }
    public boolean writeDescriptor(BluetoothGattDescriptor d) { return writeDescriptor(d,d.getValue())==0; }
    public int writeDescriptor(BluetoothGattDescriptor d,byte[] data) {
        if (closed || d!=rx.descriptor || data[0]!=1) throw new AssertionError("bad CCCD");
        subscribed=true;
        return 0;
    }
    public int writeCharacteristic(BluetoothGattCharacteristic c,byte[] data,int type) {
        if (!subscribed || closed || c!=tx || active!=null || data.length!=20) throw new AssertionError("write order");
        active=data;
        return 0;
    }
    public boolean writeCharacteristic(BluetoothGattCharacteristic c) { return writeCharacteristic(c,c.getValue(),2)==0; }
    public void done() { active=null; cb.onCharacteristicWrite(this,tx,0); }
    public void feed(byte[] data) {
        if (android.os.Build.VERSION.SDK_INT>=33) cb.onCharacteristicChanged(this,rx,data);
        else { rx.setValue(data); cb.onCharacteristicChanged(this,rx); }
    }
    public void close() { closed=true; }
    public void disconnect() {}
}
