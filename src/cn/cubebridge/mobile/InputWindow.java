// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.Arrays;

/**
 * Bounded reorder window for live MoYu / GAN2 notifications and QiYi events.
 * An in-order packet never waits. Only the central owns the 90 ms deadline.
 * Keep the complete validated event so a late predecessor can unlock its
 * history. Nothing scheduled here writes to the cube or changes its state.
 */
final class InputWindow {
    static final int WAIT_MS=90;
    private static final int MAX=4;
    static final class Frame {
        final long position;
        final byte[] bytes;
        final Cube picture;
        Frame(long position,byte[] bytes,Cube picture){
            this.position=position;
            this.bytes=bytes;
            this.picture=picture;
        }
    }
    private final long mask;
    private final Frame[] items=new Frame[MAX];
    private int size;

    InputWindow(boolean timestamps){mask=timestamps?0xffffffffL:255;}
    int size(){return size;}
    Frame get(int index){return items[index];}
    long last(){return items[size-1].position;}
    void clear(){Arrays.fill(items,null);size=0;}
    void remove(int n){
        if(n<1 || n>size)throw new IllegalArgumentException("input window");
        System.arraycopy(items,n,items,0,size-n);
        Arrays.fill(items,size-n,size,null);
        size-=n;
    }
    void hold(long origin,long value,byte[] raw,Cube picture){
        long distance=(value-origin)&mask;
        if(distance>mask/2)throw new IllegalArgumentException("stale event");
        int i=0;
        while(i<size && ((items[i].position-origin)&mask)<distance)i++;
        if(i<size && items[i].position==value){
            if(Arrays.equals(items[i].bytes,raw))return;
            throw new IllegalArgumentException("conflicting turn");
        }
        if(size>=MAX)throw new IllegalArgumentException("input window full");
        System.arraycopy(items,i,items,i+1,size-i);
        items[i]=new Frame(value,raw.clone(),picture);
        size++;
    }
}
