// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.List;

/** Three-layer offline check port. A live peripheral controls its own subscription sequence. */
interface Frames {
    List<byte[]> initial(long ms);
    byte[] snapshot();
    List<byte[]> move(int face,int turn,long timeMs);
    static LiveFrames create(String brand,byte[] id,Cube cube,int level) {
        return output(brand,"B",id,cube,level);
    }
    static LiveFrames output(String brand,String profile,byte[] id,Cube cube,int level){
        return output(brand,profile,id,cube,level,false);
    }
    static LiveFrames output(String brand,String profile,byte[] id,Cube cube,int level,boolean qiyiHistory){
        if(cube==null || cube.order!=3)throw new IllegalArgumentException("3x3 output only");
        if("gan".equals(brand))return GanBridge.make(profile,id,cube,level);
        if("qiyi".equals(brand))return new QiyiBridge(id,cube,level,qiyiHistory);
        if("moyu".equals(brand))return new MoyuBridge(id,cube,level);
        throw new IllegalArgumentException("unrecognized output");
    }
}
