// SPDX-License-Identifier: GPL-3.0-only
package android.bluetooth.le;

public class BluetoothLeAdvertiser {
    public AdvertiseData data,rsp;
    private AdvertiseCallback active;
    public void startAdvertising(AdvertiseSettings settings,AdvertiseData data,AdvertiseData scan,AdvertiseCallback cb) {
        if (active!=null) throw new AssertionError("overlap in advertising");
        this.data=data; this.rsp=scan; active=cb; cb.onStartSuccess(settings);
    }
    public void stopAdvertising(AdvertiseCallback cb) { if (active==cb) active=null; }
    public boolean advertising() { return active!=null; }
}
