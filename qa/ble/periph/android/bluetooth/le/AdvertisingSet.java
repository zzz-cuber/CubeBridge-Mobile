package android.bluetooth.le;
public final class AdvertisingSet {
 private final BluetoothLeAdvertiser radio;
 AdvertisingSet(BluetoothLeAdvertiser radio){this.radio=radio;}
 public void setAdvertisingData(AdvertiseData data){radio.update(this,data);}
}
