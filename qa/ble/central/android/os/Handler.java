package android.os;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class Handler {public static Map<Runnable,Long> tasks = new LinkedHashMap<>();
public Handler(Looper looper){}
public boolean postDelayed(Runnable r,long delay){tasks.put(r,SystemClock.t+delay);return true;}
public void removeCallbacks(Runnable r){tasks.remove(r);}
public void removeCallbacksAndMessages(Object token){tasks.clear();}
public static void tick(long dt) {
 long end = SystemClock.t+dt;
 for(;;){
  long min=end+1; Runnable target=null;
  for(Map.Entry<Runnable,Long> entry:tasks.entrySet())if(entry.getValue()<min){min=entry.getValue();target=entry.getKey();}
  if(target==null)break;
  tasks.remove(target);SystemClock.t=min;target.run();
 }
 SystemClock.t=end;
}}
