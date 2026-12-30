// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

interface OutputPort {
    interface Listener {
        void onPhase(String phase,String info);
        void onEvent(String code);
        void onReset();
        void onQuery();
        default void onPower(){}
        default void onGanFrame(GanBridge.Notification frame){}
        default boolean allowPocketStatus(){return true;}
        // Service-first is a second standard legacy BLE layout. No peer
        // address, private API or change of the live protocol is involved.
        default boolean serviceFirst(){return false;}
        default int previousLayouts(){return 0;}
        default boolean qiyiHistory(){return false;}
        default boolean fastMode(){return false;}
        default PacketTrace packetTrace(){return null;}
        default boolean carryBoard(){return false;}
        default long carryOriginMs(){return 0;}
        default void onAddressWindow(long ticket){}
        // Internal only. Neither goes to the WebView, logs or the diagnostic report.
        default byte[] savedBroadcast(){return null;}
        default void onSavedBroadcast(byte[] value){}
        // Queue depth in turns, excluding an in-flight notification. batch > 0 only on
        // a successful submission. An unavailable timing sample is reported as -1.
        default void onTraffic(int pending,int batch,long waitMs,long callbackMs){}
    }

    default void refreshPermission(){}
    default void setBroadcastIdentity(long ticket,byte[] address){}
    default void setBroadcastIdentity(long ticket,byte[] address,boolean remember){
        setBroadcastIdentity(ticket,address);
    }
    String suggestedName(String app,String profile);
    void start(String app,String profile,Cube initial,int battery);
    void stop();
    /** One terminal result, independent of the normal listener which is silenced on stop. */
    default void stopWithResult(java.util.function.Consumer<String> done){
        stop();done.accept("LOCAL");
    }
    default void sourceMotion(boolean enabled){}
    void pose(Attitude value);
    default void pose(Attitude value,long queuedMs){pose(value);}
    void move(int face,int turn,long timeMs);
    void pauseForState();
    void state(Cube value,int level);
    void confirmReset();
    void cancelReset();
    void battery(int level);
    void my22Compatibility(boolean enabled);
}
