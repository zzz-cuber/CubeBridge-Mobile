package android.bluetooth.le;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class ScanRecord {public String name; public android.util.SparseArray<byte[]> fields=new android.util.SparseArray<>();
 public String getDeviceName(){return name;}
 public android.util.SparseArray<byte[]> getManufacturerSpecificData(){return fields;}
 public List<ParcelUuid> getServiceUuids(){return null;}}
