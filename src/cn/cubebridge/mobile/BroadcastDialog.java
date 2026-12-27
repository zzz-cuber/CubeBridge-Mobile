// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.*;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.widget.*;
import java.util.*;

/** Foreground-only, explicit two-screen check. Does not connect or pair any device. */
@SuppressLint("MissingPermission")
final class BroadcastDialog {
    private static final ParcelUuid SERVICE=ParcelUuid.fromString(BroadcastMatch.SERVICE);
    private final Activity host;
    private final RelayService relay;
    private final String ticket;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Set<String> displayed=new HashSet<>();
    private final boolean tablet;
    private final Runnable manual;
    private byte[] expected;
    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothLeAdvertiser sender;
    private AlertDialog dialog;
    private TextView instruction,status;
    private CheckBox remember;
    static CheckBox rememberBox(Activity host){
        CheckBox box=new CheckBox(host);
        box.setText("记住成功的广播（仅存本机，下次广播时附近可见）");
        box.setChecked(true);box.setSaveEnabled(false);
        return box;
    }
    private LinearLayout rows;
    private long start;
    private String selectedKey;
    private final Map<String,Long> lastSeen=new HashMap<>();
    private boolean closed,scanning,sending,checking;
    private BroadcastReview observation;
    BroadcastDialog(Activity host,RelayService relay,String ticket,Runnable manual){
        this.host=host;this.relay=relay;this.ticket=ticket;this.manual=manual;tablet=ticket==null;
    }
    private TextView line(LinearLayout body){
        TextView t=new TextView(host);t.setTextSize(16);t.setPadding(0,10,0,12);
        t.setSaveEnabled(false);body.addView(t);return t;
    }
    void show(){
        if(!tablet)expected=relay.checkIdentity(ticket);
        if(!active()){Toast.makeText(host,"当前状态已变化，请重新核对。",Toast.LENGTH_SHORT).show();return;}
        int pad=(int)(host.getResources().getDisplayMetrics().density*22);
        LinearLayout body=new LinearLayout(host);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad,pad/2,pad,pad/2);
        ScrollView scroll=new ScrollView(host);scroll.addView(body);
        instruction=line(body);
        instruction.setText(tablet?
            "这台设备只做核对，无需连接实体魔方。先在魔方星球断开连接。\n\n中转端保持广播，点「核对本次广播」。在下方选择名称和六位核对码都相同的一项。":
            relay.previewName()+"   核对码  "+BroadcastMatch.tag(expected)+"\n\n平时只需中转端安装 CubeBridge。用内置回传核对时，另一台安卓手机或平板也要装同一版本。\n\n另一台选「三阶」，不用搜索魔方。在首页点「协助手机核对广播」，选对名称和六位核对码，再点「回传给中转手机」。");
        if(!tablet){
            remember=rememberBox(host);body.addView(remember);
            line(body).setText("收到魔方星球查询并发出图案后才会记住。下次先试连，安卓换地址后可能需要重新核对。可在三阶首页清除。");
        }
        status=line(body);
        rows=new LinearLayout(host);rows.setOrientation(LinearLayout.VERTICAL);body.addView(rows);
        AlertDialog.Builder builder=new AlertDialog.Builder(host).setTitle(tablet?"协助手机核对广播":"核对本次广播")
            .setView(scroll).setNegativeButton("关闭",null);
        if(!tablet)builder.setNeutralButton("手动填写",(d,w)->{if(active())manual.run();});
        dialog=builder.create();dialog.setOnDismissListener(d->close());dialog.show();
        ui.post(checkWindow);
        try{
            adapter=host.getSystemService(BluetoothManager.class).getAdapter();
            scanner=adapter.getBluetoothLeScanner();
            if(scanner==null)throw new IllegalStateException();
            status.setText(tablet?"正在搜索附近的中转手机…":"等待另一台设备回传（45 秒）。请保持两端亮屏，暂不连接魔方星球。");
            start=SystemClock.elapsedRealtimeNanos();
            scanning=true;
            // Filter 128-bit service data in software. Older BLE offload
            // filters may truncate the UUID. Check the full tag in receive().
            List<ScanFilter> filters=tablet?Collections.singletonList(new ScanFilter.Builder()
                .setManufacturerData(BroadcastMatch.COMPANY,new byte[]{0,0,0}).build()):null;
            scanner.startScan(filters,new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),scan);
            ui.postDelayed(()->{if(scanning){stopScan();rows.removeAllViews();
                status.setText("本次等待已结束。请先准备好两台设备，保持中转端广播，再关闭此页重新核对。");}},45000);
        }catch(RuntimeException ex){scanFailure();}
    }
    private boolean active(){return !closed && !host.isFinishing() && !host.isDestroyed() &&
        (tablet?relay.canAssist():expected!=null && relay.addressAllowed(ticket));}
    private final Runnable checkWindow=new Runnable(){public void run(){
        if(!active()){close();return;}ui.postDelayed(this,500);
    }};
    private final ScanCallback scan=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult r){ui.post(()->receive(r));}
        @Override public void onBatchScanResults(List<ScanResult> list){ui.post(()->{for(ScanResult r:list)receive(r);});}
        @Override public void onScanFailed(int error){ui.post(()->{if(scanning)scanFailure();});}
    };
    private void scanFailure(){
        stopScan();
        status.setText("扫描不可用。请检查蓝牙和附近设备权限，稍后重试，或在中转手机上手动填写。");
    }
    private void receive(ScanResult result){
        if(!scanning || !active() || result==null ||
          !BroadcastMatch.fresh(start,result.getTimestampNanos(),SystemClock.elapsedRealtimeNanos()))return;
        ScanRecord r=result.getScanRecord();
        if(r==null)return;
        byte[] id=expected,address;
        if(tablet){
            id=BroadcastMatch.virtualId(r.getDeviceName(),r.getManufacturerSpecificData(BroadcastMatch.COMPANY));
            if(id==null || !result.isConnectable() || result.getDevice()==null)return;
            try{address=GanBridge.localAddress(result.getDevice().getAddress());}
            catch(RuntimeException e){scanFailure();return;}
        }else{
            if(result.isConnectable())return;
            address=BroadcastMatch.decode(expected,r.getServiceData(SERVICE));
        }
        if(address==null)return;
        String observed=BroadcastMatch.format(address);
        String key=BroadcastMatch.format(id)+observed;
        if(selectedKey!=null && !selectedKey.equals(key))return;
        if(lastSeen.size()>=12 && !lastSeen.containsKey(key))return;
        lastSeen.put(key,result.getTimestampNanos());
        if(selectedKey!=null || !displayed.add(key))return;
        byte[] selected=id;
        boolean staleName=false;
        if(tablet)try{
            String systemName=result.getDevice().getName();
            staleName=systemName!=null && !r.getDeviceName().equals(systemName);
        }catch(RuntimeException ignored){}
        final boolean mismatch=staleName;
        Button b=new Button(host);b.setAllCaps(false);b.setSaveEnabled(false);
        b.setText(tablet?r.getDeviceName()+"  ·  "+BroadcastMatch.tag(id)+"\n地址尾号 "+observed.substring(12):
            "确认尾号 "+observed.substring(12)+" 并使用");
        status.setText(tablet?"点选后可查看完整地址。请确认是自己的中转手机。":
            "请与协助设备核对地址尾号。尾号不一致请关闭。");
        rows.addView(b);
        b.setOnClickListener(v->{
            if(!scanning || !active()){close();return;}
            if(!recent(key)){status.setText("广播已过期，请等待新广播。");return;}
            rows.removeAllViews();
            if(tablet){selectedKey=key;confirm(selected,address,observed,mismatch,r.getDeviceName());}
            else{
                stopScan();
                boolean ok=relay.setAddress(ticket,address,remember.isChecked());
                Toast.makeText(host,ok?"正在更新。请等协助设备自动复查，再回魔方星球。":"广播已变化，未更新。",Toast.LENGTH_SHORT).show();
                close();
            }
        });
        // Expire observations, including addresses that have since rotated.
        ui.postDelayed(new Runnable(){public void run(){
            if(!scanning || selectedKey!=null)return;
            if(recent(key)){ui.postDelayed(this,1000);return;}
            rows.removeView(b);displayed.remove(key);lastSeen.remove(key);
            if(displayed.isEmpty())status.setText(tablet?"等待附近手机重新广播…":"回传已过期。请在协助设备上重新扫描并回传。");
        }},3000);
    }
    private boolean recent(String key){
        Long time=lastSeen.get(key);
        return time!=null && BroadcastMatch.fresh(start,time,SystemClock.elapsedRealtimeNanos());
    }
    private void confirm(byte[] id,byte[] address,String observed,boolean mismatch,String name){
        instruction.setText("核对码  "+BroadcastMatch.tag(id)+"\n本次广播地址  "+observed+
            "\n\n回传会让附近设备在 8 秒内看到此广播地址和部分核对标识。可改为在手机上手动填写。");
        status.setText(mismatch?"这台设备记住的名称和当前广播名称不同。核对后请在魔方星球刷新设备列表，按当前名称连接。":"只在两边核对码相同时回传。");
        Button send=new Button(host);send.setText("回传给中转手机");rows.addView(send);
        Button verify=new Button(host);verify.setText("手机已更新，复查广播");rows.addView(verify);
        verify.setOnClickListener(v->{
            if(!active()){close();return;}
            stopScan();stopSend();
            rows.removeAllViews();
            startReview(name,address);
        });
        send.setOnClickListener(v->{
            if(!active()){close();return;}
            if(!scanning || !recent(selectedKey)){
                status.setText("刚才的广播已过期，请确认手机仍在广播，关闭后重新核对。");return;
            }
            stopScan();
            send.setEnabled(false);
            try{
                sender=adapter.getBluetoothLeAdvertiser();
                AdvertiseData data=new AdvertiseData.Builder()
                    .addServiceData(SERVICE,BroadcastMatch.encode(id,address)).build();
                AdvertiseSettings config=new AdvertiseSettings.Builder().setConnectable(false)
                    .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).setTimeout(8000).build();
                sending=true;
                sender.startAdvertising(config,data,advert);
                ui.postDelayed(()->{
                    if(!sending)return;
                    stopSend();
                    if(!active()){close();return;}
                    rows.removeAllViews();
                    startReview(name,address);
                },8200);
            }catch(RuntimeException ex){sendFailure();}
        });
        ui.postDelayed(new Runnable(){public void run(){
            if(!scanning)return;
            if(recent(selectedKey)){ui.postDelayed(this,1000);return;}
            stopScan();rows.removeAllViews();instruction.setText("手机广播已变化或暂时不可见。");
            status.setText("请关闭后重新核对，不要使用过期的地址。");
        }},1000);
    }
    // A fresh foreground scan, after the phone has reported an advertising update.
    // No address, scan result or matching tag goes into logs or preferences.
    private void startReview(String name,byte[] address){
        observation=new BroadcastReview(name,address);
        instruction.setText("复查 "+name+" 的广播");
        status.setText("请在中转端核对尾号并确认。正在复查新广播、安卓记住的名称和对应服务，暂不连接魔方星球…");
        checking=true;
        start=SystemClock.elapsedRealtimeNanos();
        try{
            ScanFilter filter=new ScanFilter.Builder().setManufacturerData(BroadcastMatch.COMPANY,new byte[]{0,0,0}).build();
            // Some controllers report the primary advertisement and service
            // UUID separately. Listen for either, then require the same peer.
            ScanFilter serviceFilter=new ScanFilter.Builder().setServiceUuid(new ParcelUuid(observation.service)).build();
            scanner.startScan(Arrays.asList(filter,serviceFilter),new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),review);
            ui.postDelayed(()->{if(checking)finishReview(observation.result());},15000);
        }catch(RuntimeException e){finishReview("复查不可用。请确认附近设备权限和蓝牙状态。");}
    }
    private void reviewResult(ScanResult result){
        if(!checking || !active() || result==null || !result.isConnectable() ||
                result.getDevice()==null || result.getScanRecord()==null ||
                !BroadcastMatch.fresh(start,result.getTimestampNanos(),SystemClock.elapsedRealtimeNanos()))return;
        ScanRecord r=result.getScanRecord();
        try{
            List<ParcelUuid> services=r.getServiceUuids();
            boolean profile=services!=null && services.contains(new ParcelUuid(observation.service));
            if(observation.observe(r.getDeviceName(),result.getDevice().getName(),
                    GanBridge.localAddress(result.getDevice().getAddress()),
                    r.getManufacturerSpecificData(BroadcastMatch.COMPANY),profile))
                finishReview(observation.result());
        }catch(RuntimeException e){finishReview("无法读取广播，请检查附近设备权限。");}
    }
    private final ScanCallback review=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult r){ui.post(()->reviewResult(r));}
        @Override public void onBatchScanResults(List<ScanResult> list){ui.post(()->{for(ScanResult r:list)reviewResult(r);});}
        @Override public void onScanFailed(int error){ui.post(()->finishReview("扫描未启动，请稍后重新核对。"));}
    };
    private void finishReview(String message){
        if(!checking)return;
        checking=false;observation=null;
        try{scanner.stopScan(review);}catch(RuntimeException ignored){}
        if(!closed)status.setText(message);
    }
    private final AdvertiseCallback advert=new AdvertiseCallback(){
        @Override public void onStartSuccess(AdvertiseSettings settings){
            ui.post(()->{if(!sending){stopSend();return;}status.setText("正在回传 8 秒。请在手机核对尾号并确认，随后会自动复查。");});
        }
        @Override public void onStartFailure(int error){ui.post(()->{if(sending)sendFailure();});}
    };
    private void sendFailure(){stopSend();status.setText("这台设备无法回传。请点中转手机的「手动填写」，输入上方地址。");}
    private void stopSend(){sending=false;if(sender!=null)try{sender.stopAdvertising(advert);}catch(RuntimeException ignored){}}
    private void stopScan(){if(!scanning)return;scanning=false;try{scanner.stopScan(scan);}catch(RuntimeException ignored){}}
    void close(){
        if(closed)return;
        closed=true;ui.removeCallbacksAndMessages(null);stopScan();stopSend();finishReview("");
        displayed.clear();lastSeen.clear();selectedKey=null;expected=null;
        if(rows!=null)rows.removeAllViews();
        if(dialog!=null&&dialog.isShowing())dialog.dismiss();
    }
}
