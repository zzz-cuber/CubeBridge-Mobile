package android.bluetooth;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class BluetoothGattService {public BluetoothGattCharacteristic nt=new BluetoothGattCharacteristic(),wr=new BluetoothGattCharacteristic();
 public BluetoothGattCharacteristic getCharacteristic(UUID id){return (id.toString().endsWith("b1")||id.toString().startsWith("0000fff6")||id.toString().startsWith("28be4cb6"))?nt:wr;}}

