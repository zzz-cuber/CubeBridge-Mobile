// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.List;

/** Three-layer offline check port. A live peripheral controls its own subscription sequence. */
interface Frames {
    List<byte[]> initial(long ms);
    byte[] snapshot();
    List<byte[]> move(int face,int turn,long timeMs);
    static Frames create(String brand,byte[] id,Cube cube,int level) {
        return new OutputCodec(brand,id,cube,level);
    }
}
