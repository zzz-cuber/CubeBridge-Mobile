package android.bluetooth.le;
public class AdvertiseSettings {
 public static final int ADVERTISE_MODE_BALANCED=1,ADVERTISE_MODE_LOW_LATENCY=2,ADVERTISE_TX_POWER_MEDIUM=2;
 public int mode;
 public static class Builder {
  int mode;
  public Builder setAdvertiseMode(int mode){this.mode=mode;return this;}
  public Builder setTxPowerLevel(int n){return this;}
  public Builder setConnectable(boolean b){return this;}
  public Builder setTimeout(int ms){return this;}
  public AdvertiseSettings build(){AdvertiseSettings settings=new AdvertiseSettings();settings.mode=mode;return settings;}
 }
}
