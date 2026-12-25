package android.content;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class Context {public static final String BLUETOOTH_SERVICE="bluetooth";public Context getApplicationContext(){return this;} public Object getSystemService(String name){return new BluetoothManager();}}

