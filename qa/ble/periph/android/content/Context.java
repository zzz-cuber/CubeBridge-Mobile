package android.content;
public class Context {
 public static final int MODE_PRIVATE=0;
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String s,int n){return new SharedPreferences();}
 public android.bluetooth.BluetoothManager m=new android.bluetooth.BluetoothManager();
 public <T>T getSystemService(Class<T> c){return c.cast(m);}
}