package android.bluetooth.le;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.*;
import android.content.*;
import java.util.*;
public class ScanSettings {public static final int SCAN_MODE_LOW_LATENCY=2;public static class Builder{public Builder setScanMode(int m){return this;} public ScanSettings build(){return new ScanSettings();}}}

