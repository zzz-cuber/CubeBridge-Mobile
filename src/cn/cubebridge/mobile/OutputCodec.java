// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.List;

/** Shared response envelope. No protocol engine or mutable session is shared. */
final class OutputCodec {
    private OutputCodec() {}
    static final String GAN_NAME="GAN356iCarry";
    static final class Reply {
        final List<byte[]> data = new ArrayList<>(3);
        String localOnly;
        int sensor=-1; // unchanged, off, on
        boolean info, history, reset, query, stateQuery, close, ignored, passive, hello, turnAck;
    }

}
