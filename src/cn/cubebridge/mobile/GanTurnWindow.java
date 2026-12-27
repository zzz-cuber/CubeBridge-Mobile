// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.Arrays;

/** GAN Gen3/4 pending low-byte serials. Timeline can be longer than a
 * single read. Never change the established per-request size or cross 255.
 * Real-time moves have timestamps, recovered history slots do not. */
final class GanTurnWindow {
    static final int SIZE=32;
    private final int[] codes=new int[SIZE];
    private final long[] times=new long[SIZE];
    private int count;
    int count(){return count;}
    void clear(){count=0;Arrays.fill(codes,0);}
    void expect(int distance){
        if(distance<=0 || distance>SIZE)throw new IllegalArgumentException("turn gap");
        count=Math.max(count,distance);
    }
    boolean received(int serial){return codes[serial&(SIZE-1)]!=0;}
    void store(int serial,int move,long time){
        int index=serial&(SIZE-1);
        if(codes[index]!=0){
            if(codes[index]!=move+1)throw new IllegalArgumentException("conflicting serial");
            if(times[index]>=0)return;
        }
        codes[index]=move+1;times[index]=time;
    }
    int code(int serial){return codes[serial&(SIZE-1)]-1;}
    long time(int serial){return times[serial&(SIZE-1)];}
    void consume(int serial){
        if(count<=0 || !received(serial))throw new IllegalStateException("gap");
        codes[serial&(SIZE-1)]=0;
        --count;
    }
    int requestEnd(int first){
        int last=first;
        int limit=Math.min(255,(first&~1)+15);
        while(last<limit && last-first+1<count && !received(last+1))++last;
        return last|1;
    }
}
