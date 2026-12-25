package android.bluetooth.le;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class ScanResult {public BluetoothDevice d=new BluetoothDevice();public ScanRecord r=new ScanRecord();
public ScanRecord getScanRecord(){return r;}
public BluetoothDevice getDevice(){return d;}
public boolean isConnectable(){return true;}
public int getRssi(){return -45;}}
