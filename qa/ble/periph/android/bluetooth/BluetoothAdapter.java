package android.bluetooth;
import android.bluetooth.le.BluetoothLeAdvertiser;
public class BluetoothAdapter {
 public boolean enabled=true; public String name="owner";
 public BluetoothLeAdvertiser radio=new BluetoothLeAdvertiser();
 public boolean isEnabled(){return enabled;}
 public BluetoothLeAdvertiser getBluetoothLeAdvertiser(){return radio;}
 public String getName(){return name;}
}