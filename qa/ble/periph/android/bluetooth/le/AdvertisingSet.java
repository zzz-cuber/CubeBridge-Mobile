package android.bluetooth.le;
public final class AdvertisingSet {
 private final BluetoothLeAdvertiser radio;
 AdvertisingSet(BluetoothLeAdvertiser radio){this.radio=radio;}
 public void enableAdvertising(boolean on,int duration,int events){radio.enable(this,on,duration,events);}
 public void setScanResponseData(AdvertiseData data){radio.updateResponse(this,data);}
 public void setAdvertisingData(AdvertiseData data){radio.update(this,data);}
}
