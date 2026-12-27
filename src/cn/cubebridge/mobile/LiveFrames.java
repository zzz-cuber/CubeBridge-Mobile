// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** Live 3x3 protocol. One instance per active virtual cube. */
abstract class LiveFrames implements Frames {
    abstract void newSession();
    abstract void forgetHistory();
    abstract boolean ready();
    abstract boolean solved();
    abstract boolean setBattery(int level);
    abstract boolean state(Cube value,int level);
    abstract byte[] power();
    abstract byte[] pose(Attitude value,long now);
    abstract byte[] refreshed(long now,boolean confirmReset);
    abstract OutputCodec.Reply command(byte[] bytes,long now);
    boolean validLength(int n) { return n==20; }
    void movePublished(long now) {}
    // Optional device capability reports. Only i3 and MY32 have this field.
    void sourceMotion(boolean enabled) {}
    byte[] motionInfo(){return null;}
}
