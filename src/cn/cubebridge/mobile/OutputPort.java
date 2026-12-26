// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

interface OutputPort {
    interface Listener {
        void onPhase(String phase,String info);
        void onEvent(String code);
        void onReset();
        void onQuery();
        default boolean allowPocketStatus(){return true;}
    }

    String suggestedName(String app,String profile);
    void start(String app,String profile,Cube initial,int battery);
    void stop();
    void pose(Attitude value);
    void move(int face,int turn,long timeMs);
    void pauseForState();
    void state(Cube value,int level);
    void confirmReset();
    void cancelReset();
    void battery(int level);
    void my22Compatibility(boolean enabled);
}
