// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Stable for the lifetime of a three-layer advertisement. A hardware label
 * alone never makes an orientation sample, and a legacy profile stays selectable. */
final class MotionRoute {
    static final String XMD="XMD";
    static final long MAX_AGE=150;
    private MotionRoute(){}
    // The last parameter is retained for old settings/replay callers.
    // No sensor, including a late one, may select a different service.
    static String choose(String target,String variant,String ganMode,boolean ignored){
        if("gan".equals(target))return GanBridge.select(ganMode);
        if("qiyi".equals(target))return "B";
        return variant;
    }
    static boolean supports(String target,String model){return false;}
    static boolean needsSamples(String target,String ganMode){return false;}
    static String alternative(String target,String model,String ganMode,boolean seen){return null;}
    static String label(String target,String model){
        if("gan".equals(target))return GanBridge.FOUR.equals(model)?"GAN Gen4 (i4)":
                  GanBridge.I3.equals(model)?"GAN Gen2 (i3)":"GAN Gen2 (iCarry)";
        if("qiyi".equals(target))return "奇艺 SC";
        return "WCU MY32 "+model;
    }
}
