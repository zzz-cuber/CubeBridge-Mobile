// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The Android peripheral owns a separate serial looper. A busy WebView must not
 * delay the next notification after Android returns a callback. The session
 * token is this instance. Closed instances cannot publish late UI updates.
 */
final class RadioPort implements OutputPort {
    private final Consumer<Runnable> radio,ui;
    private final OutputPort target;
    private final Listener owner;
    private volatile boolean closed,allowStatus;
    private boolean failed;

    RadioPort(Consumer<Runnable> radio,Consumer<Runnable> ui,Listener owner,
              Function<Listener,OutputPort> make){
        this.radio=radio;this.ui=ui;this.owner=owner;
        boolean fast=owner.fastMode(), history=owner.qiyiHistory(), primaryService=owner.serviceFirst();
        int advertised=owner.previousLayouts();
        PacketTrace packets=owner.packetTrace();
        boolean board=owner.carryBoard();
        long origin=owner.carryOriginMs();
        byte[] saved=owner.savedBroadcast();
        final byte[] snapshot=saved==null?null:saved.clone();
        refreshPermission();
        target=make.apply(new Listener(){
            public void onPhase(String phase,String info){publish(()->owner.onPhase(phase,info));}
            public void onEvent(String e){publish(()->owner.onEvent(e));}
            public void onAddressWindow(long ticket){publish(()->owner.onAddressWindow(ticket));}
            public byte[] savedBroadcast(){return snapshot==null?null:snapshot.clone();}
            public void onSavedBroadcast(byte[] value){
                byte[] copy=value==null?null:value.clone();
                publish(()->owner.onSavedBroadcast(copy));
            }
            public void onQuery(){publish(owner::onQuery);}
            public void onPower(){publish(owner::onPower);}
            public void onGanFrame(GanBridge.Notification frame){publish(()->owner.onGanFrame(frame));}
            public void onReset(){publish(owner::onReset);}
            public boolean serviceFirst(){return primaryService;}
            public int previousLayouts(){return advertised;}
            public boolean fastMode(){return fast;}
            public PacketTrace packetTrace(){return packets;}
            public boolean carryBoard(){return board;}
            public long carryOriginMs(){return origin;}
            public boolean qiyiHistory(){return history;}
            public boolean allowPocketStatus(){return !closed && allowStatus;}
            public void onTraffic(int pending,int batch,long wait,long callback){
                publish(()->owner.onTraffic(pending,batch,wait,callback));
            }
        });
    }
    public void refreshPermission(){allowStatus=owner.allowPocketStatus();}
    private void publish(Runnable task){
        if(!closed)ui.accept(()->{if(!closed)task.run();});
    }
    private void release(){
        try{target.stop();}catch(RuntimeException ignored){}
    }
    private void send(Runnable task){
        if(closed)return;
        radio.accept(()->{
            if(closed || failed)return;
            try{task.run();}
            catch(RuntimeException ex){
                failed=true;
                release();
                publish(()->{
                    owner.onEvent("SERVER_ERROR");
                    owner.onPhase("ERROR","蓝牙发送暂停，请重新开启广播。");
                });
            }
        });
    }
    public String suggestedName(String app,String profile){return target.suggestedName(app,profile);}
    public void start(String app,String profile,Cube initial,int battery){
        Cube snapshot=initial.copy();
        send(()->target.start(app,profile,snapshot,battery));
    }
    public void stop(){
        if(closed)return;
        closed=true;
        radio.accept(this::release);
    }
    public void stopWithResult(Consumer<String> done){
        if(closed){done.accept("ALREADY");return;}
        // Drop queued work at the UI boundary. Only the terminal result can cross it.
        closed=true;
        radio.accept(()->{
            java.util.concurrent.atomic.AtomicBoolean once=new java.util.concurrent.atomic.AtomicBoolean();
            Consumer<String> finish=r->{if(once.compareAndSet(false,true))ui.accept(()->done.accept(r));};
            try{target.stopWithResult(finish);}
            catch(RuntimeException ex){release();finish.accept("ERROR");}
        });
    }
    public void setBroadcastIdentity(long ticket,byte[] address){
        setBroadcastIdentity(ticket,address,false);
    }
    public void setBroadcastIdentity(long ticket,byte[] address,boolean remember){
        byte[] copy=address.clone();
        send(()->target.setBroadcastIdentity(ticket,copy,remember));
    }
    public void pose(Attitude ignored){}
    public void move(int face,int turn,long ms){send(()->target.move(face,turn,ms));}
    public void state(Cube value,int battery){
        Cube snapshot=value.copy();
        send(()->target.state(snapshot,battery));
    }
    public void pauseForState(){send(target::pauseForState);}
    public void cancelReset(){send(target::cancelReset);}
    public void confirmReset(){send(target::confirmReset);}
    public void battery(int level){send(()->target.battery(level));}
    public void my22Compatibility(boolean value){send(()->target.my22Compatibility(value));}
}
