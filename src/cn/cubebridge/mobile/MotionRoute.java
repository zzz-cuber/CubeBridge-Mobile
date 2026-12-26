// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Stable for the lifetime of a three-layer advertisement. A hardware label
 * alone never makes an orientation sample, and a legacy profile stays selectable. */
final class MotionRoute {
    static final String XMD="XMD";
    static final long SAMPLE_WINDOW=1400;
    static final long MAX_AGE=150;
    private MotionRoute(){}
    static String choose(String target,String variant,String ganMode,boolean detected){
        if("gan".equals(target)){
            if("auto".equals(ganMode))return detected ? GanBridge.I3 : "B";
            return GanBridge.select(ganMode);
        }
        if("qiyi".equals(target))return detected ? XMD : "B";
        return variant;
    }
    static boolean supports(String target,String model){
        return "moyu".equals(target) ||
               ("gan".equals(target) && (GanBridge.I3.equals(model)||GanBridge.FOUR.equals(model))) ||
               ("qiyi".equals(target) && XMD.equals(model));
    }
    static boolean needsSamples(String target,String ganMode){
        return "qiyi".equals(target) || "moyu".equals(target) ||
               ("gan".equals(target)&&"auto".equals(ganMode));
    }
    // A late sensor packet never changes the device under an active client.
    // Offer a reversible, explicit profile change on the automatic routes.
    static String alternative(String target,String model,String ganMode,boolean seen){
        if(!seen || model==null)return null;
        if("qiyi".equals(target))return XMD.equals(model)?"B":("B".equals(model)?XMD:null);
        if("gan".equals(target) && "auto".equals(ganMode))
            return GanBridge.I3.equals(model)?"B":("B".equals(model)?GanBridge.I3:null);
        return null;
    }
    static String label(String target,String model){
        if("gan".equals(target))return GanBridge.FOUR.equals(model)?"GAN Gen4 (i4)":
                  GanBridge.I3.equals(model)?"GAN Gen2 (i3)":"GAN Gen2 (iCarry)";
        if("qiyi".equals(target))return XMD.equals(model)?"XMD Tornado V4 i":"奇艺 SC";
        return "WCU MY32 "+model;
    }
}
