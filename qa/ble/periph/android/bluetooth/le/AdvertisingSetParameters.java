package android.bluetooth.le;
public final class AdvertisingSetParameters {
 public static final int INTERVAL_LOW=160,INTERVAL_MEDIUM=400,TX_POWER_MEDIUM=-7;
 private final boolean legacy,scannable,connectable;
 private final int interval,power;
 private AdvertisingSetParameters(Builder b){
  legacy=b.legacy;scannable=b.scannable;connectable=b.connectable;
  interval=b.interval;power=b.power;
 }
 public boolean isLegacy(){return legacy;}
 public boolean isScannable(){return scannable;}
 public boolean isConnectable(){return connectable;}
 public int getInterval(){return interval;}
 public int getTxPowerLevel(){return power;}
 public static final class Builder {
  private boolean legacy,scannable,connectable;
  private int interval=INTERVAL_MEDIUM,power=TX_POWER_MEDIUM;
  public Builder setLegacyMode(boolean v){legacy=v;return this;}
  public Builder setScannable(boolean v){scannable=v;return this;}
  public Builder setConnectable(boolean v){connectable=v;return this;}
  public Builder setInterval(int v){interval=v;return this;}
  public Builder setTxPowerLevel(int v){power=v;return this;}
  public AdvertisingSetParameters build(){return new AdvertisingSetParameters(this);}
 }
}
