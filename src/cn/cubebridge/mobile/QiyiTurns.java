// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.Arrays;

/** Reconstruct only supplied QiYi turns. Validate the endpoint and any
 * intervening held pictures BEFORE exposing even the first step of the batch.
 * The device time is an unsigned 1600 Hz clock, not a turn serial. */
final class QiyiTurns {
    private static final long MASK=0xffffffffL;
    private final long[] offset=new long[12];
    private final int[] move=new int[12];
    int count;
    long at(int i){return offset[i];}
    int code(int i){return move[i];}
    static boolean same(Cube a,Cube b){
        return Arrays.equals(a.ca,b.ca) && Arrays.equals(a.ea,b.ea);
    }
    private void insert(long dt,int code){
        int j=count++;
        while(j>0 && dt<offset[j-1]){
            move[j]=move[j-1];offset[j]=offset[j-1];--j;
        }
        offset[j]=dt;move[j]=code;
    }
    boolean prepare(byte[] data,long start,long duration,Cube original,Cube target,InputWindow held){
        count=0;
        int current=Wire.qyMove(data[34]&255);
        boolean mirrored=false;
        for(int i=0;i<11;i++){
            int off=36+i*5;
            int mapped=Wire.qyMove(data[off+4]&255);
            if(mapped<0)continue;
            long dt=(Wire.get(data,off*8,32)-start)&MASK;
            if(dt==0 || dt>duration)continue;
            // Some cubes include a copy of the current event in history.
            if(!mirrored && mapped==current && dt==duration){mirrored=true;continue;}
            insert(dt,mapped);
        }
        if(current>=0)insert(duration,current);
        Cube preview=original.copy();
        int checks=0;
        for(int i=0;i<count;i++){
            preview.move(move[i]>>>1,2*(move[i]&1));
            if(checks<held.size()){
                InputWindow.Frame check=held.get(checks);
                long due=(check.position-start)&MASK;
                if(due<offset[i])return false;
                if(due==offset[i] && same(preview,check.picture))checks++;
            }
        }
        // A later picture is not sufficient when an earlier one disagrees.
        if(!same(preview,target) || (checks<held.size() &&
                ((held.get(checks).position-start)&MASK)<=duration))return false;
        if(checks>0)held.remove(checks);
        return true;
    }
}
