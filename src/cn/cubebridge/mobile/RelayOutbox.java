// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.ArrayDeque;

/**
 * Three-layer GATT outbox. The radio thread is the sole owner. Seeing a turn
 * in a history slot isn't equivalent to delivering it as an animation event.
 * Only MY32 has an independently checked, serial-based multi-turn consumer.
 */
final class RelayOutbox {
    static final int MAX_TURNS=256, MAX_CONTROL=48;
    private static final int WINDOW=5;
    enum Kind { TURN, REPLY, INFO, BASE, CAPABILITY, POSE }
    static final class Item {
        final byte[] data;
        final Kind kind;
        final int group,action,cause;
        final long at;
        Item(byte[] data, Kind kind,int group,long at,int action,int cause) {
            this.cause=cause;
            this.action=action;
            this.data=data;this.kind=kind;this.group=group;this.at=at;
        }
    }
    static final class Send {
        final Item head,last;
        final int turns;
        Send(Item head,Item last,int turns){this.head=head;this.last=last;this.turns=turns;}
    }

    private final ArrayDeque<Item> fifo=new ArrayDeque<>();
    private final boolean combine;
    private int pending,group,previous;
    private Send selected;
    RelayOutbox(boolean my32,boolean fast){combine=my32 && fast;}
    int pending(){return pending;}
    int size(){return fifo.size();}
    boolean isEmpty(){return fifo.isEmpty();}
    void barrier(){++group;}
    void clear(){
        fifo.clear();selected=null;
        pending=previous=0;
        barrier();
    }
    boolean add(byte[] data,Kind kind,long time){return add(data,kind,time,-1);}
    boolean add(byte[] data,Kind kind,long time,int action){return add(data,kind,time,action,0);}
    boolean add(byte[] data,Kind kind,long time,int action,int cause){
        if(kind==Kind.TURN ? pending>=MAX_TURNS : size()-pending>=MAX_CONTROL)return false;
        fifo.addLast(new Item(data,kind,group,time,action,cause));
        if(kind==Kind.TURN)pending++;
        else barrier();
        return true;
    }
    // Reserve, don't dequeue. An MTU change, later command, or new turn must not
    // change an already attempted notification. Only commit after OS acceptance.
    Send peek(boolean healthy){
        if(selected!=null)return selected;
        Item first=fifo.getFirst(),last=first;
        int n=first.kind==Kind.TURN?1:0;
        if(combine && healthy && n>0 && pending>1){
            // If one notification disappears, its successor can still cover
            // both batches. Count TURNs only, not intervening status packets.
            int room=Math.min(3,WINDOW-previous);
            n=0;
            for(Item item:fifo){
                if(item.kind!=Kind.TURN || item.group!=first.group)break;
                last=item;
                if(++n==room)break;
            }
        }
        return selected=new Send(first,last,n);
    }
    void commit(Send send) {
        if(selected!=send || fifo.peekFirst()!=send.head)throw new IllegalStateException("outbox changed");
        for(int i=0;i<Math.max(1,send.turns);i++)fifo.removeFirst();
        if(send.turns>0){pending-=send.turns;previous=send.turns;}
        selected=null;
    }
}
