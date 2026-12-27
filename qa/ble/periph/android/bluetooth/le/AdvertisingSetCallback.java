package android.bluetooth.le;
public abstract class AdvertisingSetCallback {
 public static final int ADVERTISE_SUCCESS=0, ADVERTISE_FAILED_DATA_TOO_LARGE=1,
     ADVERTISE_FAILED_TOO_MANY_ADVERTISERS=2, ADVERTISE_FAILED_ALREADY_STARTED=3,
     ADVERTISE_FAILED_INTERNAL_ERROR=4, ADVERTISE_FAILED_FEATURE_UNSUPPORTED=5;
 public void onAdvertisingSetStarted(AdvertisingSet set,int txPower,int status){}
 public void onAdvertisingEnabled(AdvertisingSet set,boolean on,int status){}
 public void onScanResponseDataSet(AdvertisingSet set,int status){}
 public void onAdvertisingDataSet(AdvertisingSet set,int status){}
}
