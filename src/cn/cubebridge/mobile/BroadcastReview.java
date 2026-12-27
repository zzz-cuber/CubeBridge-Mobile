// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.UUID;

/** One foreground scan of the public advertisement after a user-approved change.
 * Never treat the manufacturer's data or a cached name alone as confirmation. */
final class BroadcastReview {
    private final String name;
    private final byte[] address;
    final UUID service;
    private boolean seen,rotated,serviceSeen,cacheMatch,cacheMissing;
    BroadcastReview(String name,byte[] address){
        this.name=name;
        this.address=address.clone();
        InputProfile[] options=InputProfile.profiles("gan");
        service=options[name.startsWith("GANi4_")?0:options.length-1].service;
    }
    boolean observe(String advertised,String cached,byte[] observed,byte[] data,boolean correctService){
        if(!BroadcastMatch.readback(name,address,advertised,observed,data)){
            if(name.equals(advertised) && observed!=null && !Arrays.equals(address,observed)
                    && Arrays.equals(GanBridge.manufacturer(address),data))rotated=true;
            // A service-only scan response is useful only from this exact
            // address, with no conflicting name or manufacturer payload.
            if(!correctService || data!=null || !Arrays.equals(observed,address) ||
                    (advertised!=null && !name.equals(advertised)))return false;
            serviceSeen=true;
            if(!seen)return false;
        }else {
            seen=true;
            serviceSeen|=correctService;
        }
        cacheMatch=name.equals(cached);
        cacheMissing=cached==null || cached.isEmpty();
        return cacheMatch && serviceSeen;
    }
    String result(){
        if(!seen && rotated)return "中转端广播地址已变化。请在中转端重新开启广播，重新核对，再连接魔方星球。";
        if(!seen)return "尚未看到名称、地址和标识一致的新广播。请确认中转端已点尾号并显示已更新，保持亮屏后重试。";
        if(!cacheMatch)return (cacheMissing?"安卓尚未返回设备名称。":"安卓记住的设备名与当前广播不同。")+
            "请关闭此页，重新打开魔方星球的设备列表，刷新后只连接 "+name+"。";
        if(!serviceSeen)return "名称、地址和标识一致，尚未读到对应的服务广播。请在魔方星球刷新设备列表后试连，若不跟转请保留摘要。";
        return "复查一致。请关闭此页，回到魔方星球刷新列表，连接 "+name+"，在练习页慢拧 R、U、U′、R′ 核对每一步。";
    }
}
