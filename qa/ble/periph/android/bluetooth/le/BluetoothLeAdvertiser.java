package android.bluetooth.le;
import java.util.ArrayDeque;
public class BluetoothLeAdvertiser {
 public AdvertiseData data,rsp; public AdvertiseCallback cb; public boolean active,delay,failSize;
 public int starts,failNext,forcedFailure,mode;
 public boolean failResponseName;
 public boolean unsupportedSet,delayUpdate;
 public int setStarts,updates,updateFailure,pauses,resumes,enableFailure;
 public boolean delayEnable,unsupportedEnable,setStopped;
 private final ArrayDeque<Runnable> switches=new ArrayDeque<>();
 void enable(AdvertisingSet set,boolean enabled,int duration,int events){
  if(unsupportedEnable)throw new UnsupportedOperationException();
  if(set!=currentSet || duration!=0 || events!=0)throw new AssertionError("invalid resume");
  if(enabled)resumes++;else pauses++;
  AdvertisingSetCallback target=setCallback;
  int status=enableFailure;
  Runnable complete=()->{
   if(status==0 && !setStopped && currentSet==set && target==setCallback)active=enabled;
   target.onAdvertisingEnabled(set,enabled,status);
  };
  if(delayEnable)switches.add(complete);else complete.run();
 }
 public void finishEnable(){switches.remove().run();}
 public AdvertisingSet currentSet;
 public AdvertisingSetCallback setCallback;
 public AdvertisingSetParameters parameters;
 private final ArrayDeque<Runnable> pendingUpdates=new ArrayDeque<>();
 private int startStatus(int requestedMode,AdvertiseData d,AdvertiseData r){
  if(active)throw new AssertionError("duplicate advertisement");
  starts++;mode=requestedMode;
  if(forcedFailure!=0)return forcedFailure;
  if(failNext!=0){int code=failNext;failNext=0;return code;}
  if((failSize&&d!=null&&d.name)||(failResponseName&&r!=null&&r.name))return 1;
  data=d;rsp=r;
  return 0;
 }
 public void startAdvertising(AdvertiseSettings settings,AdvertiseData d,AdvertiseData r,AdvertiseCallback c){
  int status=startStatus(settings.mode,d,r);
  if(status!=0){c.onStartFailure(status);return;}
  currentSet=null;setCallback=null;parameters=null;cb=c;
  if(!delay)success();
 }
 public void startAdvertisingSet(AdvertisingSetParameters p,AdvertiseData d,AdvertiseData r,
     PeriodicAdvertisingParameters periodic,AdvertiseData periodicData,AdvertisingSetCallback c){
  setStarts++;
  if(unsupportedSet)throw new UnsupportedOperationException("advertising sets unavailable");
  if(!p.isLegacy()||!p.isScannable()||!p.isConnectable()||periodic!=null||periodicData!=null)
   throw new AssertionError("expected legacy connectable and scannable set");
  int status=startStatus(p.getInterval()==AdvertisingSetParameters.INTERVAL_LOW ?
      AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY : AdvertiseSettings.ADVERTISE_MODE_BALANCED,d,r);
  if(status!=0){c.onAdvertisingSetStarted(null,0,status);return;}
  cb=null;setStopped=false;parameters=p;setCallback=c;currentSet=new AdvertisingSet(this);
  if(!delay)success();
 }
 public void success(){
  active=true;
  if(setCallback!=null)setCallback.onAdvertisingSetStarted(currentSet,parameters.getTxPowerLevel(),0);
  else cb.onStartSuccess(null);
 }
 public void stopAdvertising(AdvertiseCallback c){if(c!=null&&cb==c)active=false;}
 public void stopAdvertisingSet(AdvertisingSetCallback c){if(c!=null&&setCallback==c){active=false;setStopped=true;}}
 void updateResponse(AdvertisingSet set,AdvertiseData next){
  if(set!=currentSet||!active)throw new AssertionError("inactive advertising set");
  updates++;
  AdvertisingSetCallback target=setCallback;
  Runnable complete=()->{
   int status=updateFailure;
   if(status==0&&active&&currentSet==set)rsp=next;
   target.onScanResponseDataSet(set,status);
  };
  if(delayUpdate)pendingUpdates.add(complete);else complete.run();
 }
 void update(AdvertisingSet set,AdvertiseData next){
  if(set!=currentSet||!active)throw new AssertionError("inactive advertising set");
  updates++;
  AdvertisingSetCallback target=setCallback;
  Runnable complete=()->{
   int status=updateFailure;
   // A late platform callback still reaches the old owner, never the replacement.
   if(status==0&&active&&currentSet==set)data=next;
   target.onAdvertisingDataSet(set,status);
  };
  if(delayUpdate)pendingUpdates.add(complete);else complete.run();
 }
 public void finishUpdate(){pendingUpdates.remove().run();}
}
