// SPDX-License-Identifier: GPL-3.0-only
package android.content;

public class Context {
    public final android.bluetooth.BluetoothManager manager = new android.bluetooth.BluetoothManager();
    public Object getSystemService(String id) { return manager; }
}
