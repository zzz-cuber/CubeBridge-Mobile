package android.bluetooth.le;
public class BluetoothLeAdvertiser {
 public AdvertiseData data,rsp; public AdvertiseCallback cb; public boolean active,delay,failSize;
 public int starts,failNext,forcedFailure,mode;
 public boolean failResponseName;
 public void startAdvertising(AdvertiseSettings settings,AdvertiseData d,AdvertiseData r,AdvertiseCallback c){
 if(active)throw new AssertionError("duplicate advertisement");
 starts++;mode=settings.mode;
 if(forcedFailure!=0){c.onStartFailure(forcedFailure);return;}
 if(failNext!=0){int code=failNext;failNext=0;c.onStartFailure(code);return;}
 if((failSize&&d.name)||(failResponseName&&r.name)){c.onStartFailure(1);return;}
 data=d;rsp=r;cb=c;if(!delay)success();}
 public void success(){active=true;cb.onStartSuccess(null);}
 public void stopAdvertising(AdvertiseCallback c){if(cb==c)active=false;}
}
