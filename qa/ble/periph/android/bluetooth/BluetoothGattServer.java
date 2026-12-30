package android.bluetooth;
import java.util.*;
public class BluetoothGattServer {public List<Long> times=new ArrayList<>();
 // Attempts include Android rejecting the call before it owns the notification.
 // Only accepted calls enter packets and receive an onNotificationSent callback.
 public final List<Long> attempts=new ArrayList<>();
 public BluetoothGattServerCallback cb; public int response=-1,retries=0;public byte[] data; public boolean cancel,closed,pending,paused,throwOnNotify;
 public Map<UUID,BluetoothGattService> svc=new LinkedHashMap<>(); public List<byte[]> packets=new ArrayList<>();
 public BluetoothGattServer(BluetoothGattServerCallback cb){this.cb=cb;}
 public boolean addService(BluetoothGattService s){if(closed||svc.put(s.id,s)!=null)throw new AssertionError();if(!paused)cb.onServiceAdded(0,s);return true;}
 public boolean sendResponse(BluetoothDevice d,int r,int status,int off,byte[] data){this.response=status;this.data=data;return !closed;}
 public void clearServices(){svc.clear();}
 public int cancelCalls,closeCalls,failRequests;
 public long disconnectDelay=-1;
 public boolean failClose;
 public BluetoothDevice cancelled;
 public void cancelConnection(BluetoothDevice d){
  cancel=true;++cancelCalls;cancelled=d;
  if(cancelCalls<=failRequests)throw new SecurityException("simulated disconnect failure");
  if(disconnectDelay>=0)new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
    ()->cb.onConnectionStateChange(d,0,0),disconnectDelay);
 }
 public void close(){
  ++closeCalls;closed=true;
  if(failClose)throw new IllegalStateException("simulated close failure");
 }
 public int notifyCharacteristicChanged(BluetoothDevice d,BluetoothGattCharacteristic c,boolean confirm,byte[] value){
 if(closed||pending||d==null||confirm||(c.properties&16)==0)throw new AssertionError("notification overlap or invalid context");
 long now=android.os.SystemClock.elapsedRealtime();
 if(throwOnNotify)throw new IllegalStateException("simulated vendor failure");
 attempts.add(now);
 if(retries>0){retries--;return 5;}
 times.add(now);packets.add(value.clone());pending=true;return 0;}
 public boolean notifyCharacteristicChanged(BluetoothDevice d,BluetoothGattCharacteristic c,boolean confirm){return notifyCharacteristicChanged(d,c,confirm,c.val)==0;}
 public void ack(BluetoothDevice d,int status){if(!pending)throw new AssertionError("missing notification");pending=false;cb.onNotificationSent(d,status);}
}
