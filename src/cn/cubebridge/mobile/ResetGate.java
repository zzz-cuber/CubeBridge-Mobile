// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

/** One confirmation per connected session. The WebView may post a stale tap. */
final class ResetGate {
    enum Action { IGNORE, CANCEL, LOCAL, WRITE }
    static final long QUIET=2000, TIMEOUT=15000;
    long id,opened;
    boolean pending,phone;
    ResetGate(long seed){id=seed;}
    boolean open(boolean manual,long now,long lastMove,boolean active,boolean subscribed) {
        if (pending || !active || (!manual && !subscribed) || now-lastMove<QUIET) return false;
        ++id;pending=true;phone=manual;opened=now;return true;
    }
    void invalidate(){++id;pending=false;}
    Action answer(boolean approve,String ticket,long now,boolean active,boolean subscribed,boolean local) {
        if(!pending || !Long.toString(id).equals(ticket))return Action.IGNORE;
        if(approve && now-opened<400)return Action.IGNORE;
        invalidate();
        if(!approve || !active || (!phone && !subscribed) || now-opened>=TIMEOUT)return Action.CANCEL;
        return local ? Action.LOCAL : Action.WRITE;
    }
}
