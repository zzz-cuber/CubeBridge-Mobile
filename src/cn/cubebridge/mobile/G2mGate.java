// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** The landing order and the pre-beta.13 temporary-name recovery rule. */
final class G2mGate {
    static int home(boolean firstLaunch,int savedOrder){
        return !firstLaunch && savedOrder==2 ? 2 : 3;
    }
    static boolean borrowed(String storedId,String name){
        if(storedId==null || name==null || !storedId.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))return false;
        String suffix=storedId.substring(12).replace(":","").toUpperCase(java.util.Locale.ROOT);
        return name.equals("WCU_MY22_"+suffix) || name.equals("WCU_MY32_"+suffix);
    }
}
