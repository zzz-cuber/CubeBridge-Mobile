# SPDX-License-Identifier: GPL-3.0-only
"""Compile unmodified Android bridge services on a deterministic in-memory radio."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[2]
jdk = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(os.environ['JAVA_HOME'])/'bin'
central, peripheral = (root/'qa'/'ble'/part/'android' for part in ('central','periph'))
stubs = {}


def load(tree):
    for file in tree.rglob('*.java'):
        stubs['android.' + '.'.join(file.relative_to(tree).with_suffix('').parts)] = file.read_text(encoding='utf-8-sig')


def add(name, body):
    stubs[name] = "package " + name.rsplit('.', 1)[0] + ";\n" + body + "\n"


def extend(name, methods):
    head, tail = stubs[name].rsplit("}", 1)
    stubs[name] = head + "\n" + methods + "\n}\n" + tail


load(central)
load(peripheral)
# Both ends share an adapter. Central writes and external notifications must
# not share callback state. Reuse the same fakes as the two isolated BLE tests.
for name in ('BluetoothDevice', 'BluetoothGatt'):
    stubs['android.bluetooth.'+name] = (central/'bluetooth'/(name+'.java')).read_text(encoding='utf-8-sig')
extend("android.bluetooth.BluetoothGatt", """
    public static final int GATT_READ_NOT_PERMITTED=2, GATT_WRITE_NOT_PERMITTED=3,
        GATT_REQUEST_NOT_SUPPORTED=6, GATT_INVALID_OFFSET=7, GATT_INVALID_ATTRIBUTE_LENGTH=13;
""")
extend("android.bluetooth.BluetoothAdapter", """
    public android.bluetooth.le.BluetoothLeScanner getBluetoothLeScanner(){
        return new android.bluetooth.le.BluetoothLeScanner();
    }
    public boolean setName(String n){name=n;return true;}
    public static boolean checkBluetoothAddress(String a){return a!=null && a.length()==17;}
""")
extend("android.bluetooth.BluetoothGattService", """
    public BluetoothGattCharacteristic nt,wr;
    public BluetoothGattService(){
        nt = new BluetoothGattCharacteristic(null,24,0);
        wr = new BluetoothGattCharacteristic(null,24,0);
    }
    public BluetoothGattCharacteristic getCharacteristic(UUID id){
        if (this.id!=null) return chars.get(id);
        String s=id.toString();
        return s.endsWith("b1") || s.startsWith("0000fff6") || s.startsWith("28be4cb6") ? nt:wr;
    }
""")
extend("android.bluetooth.BluetoothGattCharacteristic", """
    public static final int PROPERTY_INDICATE=32, WRITE_TYPE_DEFAULT=2, WRITE_TYPE_NO_RESPONSE=1;
    public BluetoothGattDescriptor d=new BluetoothGattDescriptor(null,0);
    public BluetoothGattDescriptor getDescriptor(UUID id){return desc.getOrDefault(id,d);}
    public int getProperties(){return properties;}
    public byte[] getValue(){return val;}
    public void setWriteType(int type){}
""")
extend("android.bluetooth.BluetoothGattDescriptor", """
    public static final byte[] ENABLE_NOTIFICATION_VALUE={1,0}, ENABLE_INDICATION_VALUE={2,0};
    public boolean setValue(byte[] v){return true;}
""")
add("android.os.Handler","""
import java.util.PriorityQueue;
public class Handler {
    static class Task implements Comparable<Task> {
        Handler h; long t, order; Runnable r;
        public int compareTo(Task b){
            int v=Long.compare(t,b.t);
            return v==0?Long.compare(order,b.order):v;
        }
    }
    static long serial;
    static final PriorityQueue<Task> tasks=new PriorityQueue<>();
    public Handler(Looper l){}
    public Looper getLooper(){return Looper.getMainLooper();}
    public boolean post(Runnable r){return postDelayed(r,0);}
    public boolean postDelayed(Runnable r,long delay){
        Task a=new Task();
        a.t=SystemClock.now+delay;a.order=++serial;a.r=r;a.h=this;
        return tasks.add(a);
    }
    public void removeCallbacks(Runnable r){tasks.removeIf(a->a.h==this && r==a.r);}
    public void removeCallbacksAndMessages(Object o){tasks.removeIf(a->a.h==this);}
    public static void clear(){tasks.clear();}
    public static void run(long ms){
        long end=SystemClock.now+ms; int n=0;
        while(!tasks.isEmpty() && tasks.peek().t<=end){
            if(++n>50000)throw new AssertionError("handler did not drain");
            Task next=tasks.poll();SystemClock.now=next.t;next.r.run();
        }
        SystemClock.now=end;
    }
}""")
add("android.os.HandlerThread","""public class HandlerThread {
    public HandlerThread(String name){} public void start(){}
    public Looper getLooper(){return Looper.getMainLooper();}
    public boolean quitSafely(){return true;}
}""")
add("android.os.IBinder","public interface IBinder {}")
add("android.os.Binder","public class Binder implements IBinder {}")
add("android.content.SharedPreferences","""
public class SharedPreferences extends java.util.HashMap<String,Object> {
    public String getString(String k,String def){return (String)getOrDefault(k,def);}
    public boolean getBoolean(String k,boolean def){return (Boolean)getOrDefault(k,def);}
    public long getLong(String k,long def){return (Long)getOrDefault(k,def);}
    public int getInt(String k,int def){return (Integer)getOrDefault(k,def);}
    public boolean contains(String k){return containsKey(k);}
    public Editor edit(){return new Editor();}
    public final class Editor {
        public Editor putString(String k,String v){put(k,v);return this;}
        public Editor putBoolean(String k,boolean v){put(k,v);return this;}
        public Editor putInt(String k,int v){put(k,v);return this;}
        public Editor putLong(String k,long v){put(k,v);return this;}
        public Editor remove(String k){SharedPreferences.this.remove(k);return this;}
        public Editor clear(){SharedPreferences.this.clear();return this;}
        public void apply(){} public boolean commit(){return true;}
    }
}""")
add("android.content.Context","""
public class Context {
    public static final int MODE_PRIVATE=0;
    public static final String BLUETOOTH_SERVICE="bluetooth";
    public final android.bluetooth.BluetoothManager m=new android.bluetooth.BluetoothManager();
    private final java.util.Map<String,SharedPreferences> prefs=new java.util.HashMap<>();
    public SharedPreferences getSharedPreferences(String k,int mode){
        return prefs.computeIfAbsent(k,key->new SharedPreferences());
    }
    public Context getApplicationContext(){return this;}
    public int checkSelfPermission(String p){return 0;}
    public Object getSystemService(String name){return m;}
    public <T>T getSystemService(Class<T> c){
        return c.cast(c==android.app.NotificationManager.class?new android.app.NotificationManager():m);
    }
}""")
add("android.content.Intent","""public class Intent {
    public static final int FLAG_ACTIVITY_SINGLE_TOP=1;
    public Intent(Context c,Class<?> target){} String a;
    public String getAction(){return a;} public Intent setAction(String x){a=x;return this;}
    public Intent addFlags(int flags){return this;}
}""")
add("android.content.pm.ServiceInfo","public class ServiceInfo {public static final int FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE=1;}")
add("android.app.Service","""import android.content.*; public class Service extends Context {
    public static final int START_NOT_STICKY=2, STOP_FOREGROUND_REMOVE=1;
    public void onCreate(){} public void onDestroy(){}
    public android.os.IBinder onBind(Intent i){return null;}
    public int onStartCommand(Intent i,int flags,int id){return 0;}
    public int stopCount;
    public void stopSelf(int... id){++stopCount;} public void startForegroundService(Intent i){}
    public void startForeground(int id,Notification n,int... type){}
    public void stopForeground(int flags){}
}""")
add("android.app.NotificationManager","""public class NotificationManager {
    public static final int IMPORTANCE_LOW=1;
    public void createNotificationChannel(NotificationChannel c){} public void notify(int i,Notification n){}
}""")
add("android.app.NotificationChannel","public class NotificationChannel {public NotificationChannel(Object... args){}}")
add("android.app.PendingIntent","""public class PendingIntent {
    public static int FLAG_IMMUTABLE=1,FLAG_UPDATE_CURRENT=2;
    public static PendingIntent getActivity(Object... args){return new PendingIntent();}
    public static PendingIntent getService(Object... args){return new PendingIntent();}
}""")
add("android.app.Notification","""public class Notification {
    public static class Builder {
        public Builder(Object... args){}
        public Builder setSmallIcon(int i){return this;}
        public Builder setContentTitle(String s){return this;}
        public Builder setContentText(String s){return this;}
        public Builder setContentIntent(PendingIntent i){return this;}
        public Builder addAction(Action a){return this;}
        public Builder setOnlyAlertOnce(boolean v){return this;}
        public Builder setOngoing(boolean v){return this;}
        public Notification build(){return new Notification();}
    }
    public static class Action { public static class Builder {
        public Builder(Object... args){} public Action build(){return new Action();}
    }}
}""")
add("android.widget.Toast","""public class Toast {
    public static final int LENGTH_LONG=1;
    public static Toast makeText(Object... args){return new Toast();}
    public void show(){}
}""")
add("android.graphics.drawable.Icon","public class Icon {public static Icon createWithResource(Object... args){return new Icon();}}")
add("org.json.JSONObject","public class JSONObject extends java.util.HashMap<String,Object> {public JSONObject put(String k,Object v){super.put(k,v);return this;}}")
add("org.json.JSONArray","""public class JSONArray extends java.util.ArrayList<Object>{
    public JSONArray(){} public JSONArray(java.util.Collection<?> c){super(c);}
    public JSONArray put(Object v){add(v);return this;}
}""")
add("org.json.JSONException","public class JSONException extends RuntimeException {}")
add("cn.cubebridge.mobile.R","final class R {static class drawable {static int status=1;}} class MainActivity {}")
# Only the pocket controller tests may open this event double. qa/g2m/ble
# independently exercises the actual Kotlin radios with fake physical devices.
add("cn.cubebridge.mobile.G2mHost","""class G2mHost {
    static String alias(byte[] a,boolean b){return (b?"WCU_MY22_":"GAN251Ui_")+"2727";}
    static byte[] identity(Object app, boolean b){
        if(!com.example.cubebridge.G2mSession.allowed)throw new AssertionError();
        return new byte[6];
    }
}""")
add("com.example.cubebridge.G2mSession","""public class G2mSession {
    public static boolean allowed;
    public static G2mSession instance;
    public long epoch,id,delay;
    public int writes,dismissals;
    public boolean external,stopped;
    private java.util.function.BiConsumer<String,String> callback;
    public G2mSession(Object a,Object b,Object c,byte[] id,String n,boolean local,boolean gan,
            java.util.function.BiConsumer<String,String> listener){
        if(!allowed)throw new AssertionError();
        callback=listener;instance=this;
    }
    public void gyro(boolean v){throw new AssertionError();}
    public long stamp(){return epoch;}
    public long quietDelay(){return delay;}
    public void writeReset(long id,long stamp,boolean fromApp){
        if(stamp!=epoch || stopped)throw new AssertionError();
        this.id=id;writes++;external=fromApp;epoch++;
    }
    public void dismissReset(long stamp){dismissals++;}
    public void emit(String kind,String value){
        if(!kind.startsWith("SYNC_") && !"SNAPSHOT".equals(kind))epoch++;
        callback.accept(kind,value);
    }
    public void stop(){stopped=true;}
    public void start(Object... args){}
}""")

# Exercise the production foreground companion, including the independent
# advertiser and scan records. Android continues to own the actual address.
add("android.annotation.SuppressLint","public @interface SuppressLint {String[] value();}")
extend("android.os.ParcelUuid","""
    public java.util.UUID getUuid(){return id;}
    public boolean equals(Object v){return v instanceof ParcelUuid && id.equals(((ParcelUuid)v).id);}
    public int hashCode(){return id.hashCode();}""")
extend("android.os.SystemClock","public static long elapsedRealtimeNanos(){return elapsedRealtime()*1000000L;}")
extend("android.bluetooth.le.ScanResult","public long getTimestampNanos(){return SystemClock.elapsedRealtimeNanos();}")
extend("android.bluetooth.le.ScanRecord","""
    public Map<ParcelUuid,byte[]> getServiceData(){return null;}
    public byte[] getManufacturerSpecificData(int company){return null;}""")
extend("android.bluetooth.le.BluetoothLeAdvertiser","""
    public void startAdvertising(AdvertiseSettings s,AdvertiseData d,AdvertiseCallback cb){
        throw new AssertionError("missing test observer radio");
    }""")
ad = 'android.bluetooth.le.AdvertiseData'
stubs[ad] = stubs[ad].replace("public static class Builder", """
 public android.os.ParcelUuid tag;
 public byte[] value;
 public static class Builder""").replace("public AdvertiseData build()", """
  public Builder addServiceData(android.os.ParcelUuid u,byte[] value){
      d.tag=u;d.value=value.clone();return this;
  }
  public AdvertiseData build()""")
settings = 'android.bluetooth.le.AdvertiseSettings'
stubs[settings] = stubs[settings].replace('int mode;', 'int mode,timeout;public boolean connection=true;').replace(
    'setConnectable(boolean b){', 'setConnectable(boolean b){connection=b;').replace(
    'setTimeout(int ms){', 'setTimeout(int ms){timeout=ms;').replace(
    'settings.mode=mode;', 'settings.mode=mode;settings.connection=connection;settings.timeout=timeout;')

# Simulate the normal case. StopFlow overrides the delay per connection to
# test silent, late and rejected requests independent of the app's timeout.
server = 'android.bluetooth.BluetoothGattServer'
stubs[server] = stubs[server].replace('disconnectDelay=-1;', 'disconnectDelay=30;')
source = root/'src/cn/cubebridge/mobile'
files = [p for p in source.glob('*.java') if p.stem not in
         ('MainActivity','G2mHost','BroadcastDialog','SelfCheck','BuddySetup')]
files += [Path(__file__).with_name(n+'.java') for n in ('RelayFlow','ControlFlow','TurnCheckFlow','QiyiTiming','BuddyFlow','DirectFlow','StopFlow','PacketFlow')]
with tempfile.TemporaryDirectory(prefix='cb-flow-') as td:
    stage = Path(td)
    for name, body in stubs.items():
        p = (stage / name.replace('.','/')).with_suffix('.java')
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(body, encoding='utf8')
        files.append(p)
    # Keep command lines short on Windows.
    (stage/'inputs.txt').write_text('\n'.join('"'+p.as_posix()+'"' for p in files), encoding='utf8')
    subprocess.run([jdk/'javac','-J-Dfile.encoding=UTF-8','--release','8','-Xlint:-options','-encoding','UTF-8','-d','.', '@inputs.txt'],cwd=td,check=True)
    if len(sys.argv)<3 or sys.argv[2]=='packets':
        subprocess.run([jdk/'java','-ea','-cp','.', 'cn.cubebridge.mobile.PacketFlow'],cwd=td,check=True)
    if len(sys.argv)<3 or sys.argv[2]!='packets':
        subprocess.run([jdk/'java','-ea','-cp','.', 'cn.cubebridge.mobile.RelayFlow', *sys.argv[2:]],cwd=td,check=True)
