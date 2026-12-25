package android.bluetooth.le;
public class AdvertiseData {
 public int company=-1;public byte[] payload;public boolean name,tx;public android.os.ParcelUuid svc;
 public int size(String n){return (name?2+n.length():0)+(payload==null?0:4+payload.length)+(svc==null?0:svc.id.toString().startsWith("0000fff0")?4:18)+(tx?3:0);}
 public static class Builder {
  final AdvertiseData d=new AdvertiseData();
  public Builder setIncludeDeviceName(boolean b){d.name=b;return this;}
  public Builder addServiceUuid(android.os.ParcelUuid u){d.svc=u;return this;}
  public Builder addManufacturerData(int c,byte[] payload){d.payload=payload;d.company=c;return this;}
  public Builder setIncludeTxPowerLevel(boolean b){d.tx=b;return this;}
  public AdvertiseData build(){return d;}
 }
}