package android.bluetooth.le;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class BluetoothLeScanner {
 public static ScanCallback active;
 public void startScan(List<?> f,ScanSettings s, ScanCallback cb){if(active!=null)throw new AssertionError();active=cb;}
 public void stopScan(ScanCallback cb){if(active!=cb)throw new AssertionError();active=null;}
}
