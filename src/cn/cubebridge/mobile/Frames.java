// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.List;

/** Offline check port. A live peripheral controls its own subscription sequence. */
interface Frames {
    List<byte[]> initial(long ms);
    byte[] snapshot();
    List<byte[]> move(int face,int turn,long timeMs);
    static Frames create(String brand,byte[] id,Cube cube,int level) {
        return cube.order==2 ? new TwoWire(brand,id,cube,level) : new OutputCodec(brand,id,cube,level);
    }
}
