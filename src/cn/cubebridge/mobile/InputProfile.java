// SPDX-License-Identifier: GPL-3.0-only
// Ported from CubeBridge3/main/cube_client.c (c) 2026 The cubebridge authors.
package cn.cubebridge.mobile;

import java.util.Locale;
import java.util.UUID;

/** The scan name selects a family. Discovering services selects the generation. */
final class InputProfile {
    final int generation;
    final UUID service, notify, write;

    private InputProfile(int generation, String svc, String nt, String wr) {
        this.generation = generation;
        service = UUID.fromString(svc);
        notify = UUID.fromString(nt);
        write = UUID.fromString(wr);
    }

    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final String SIG = "-0000-1000-8000-00805f9b34fb";
    private static final String MY = "0783b03e-7735-b5a0-1760-a305d2795c";
    private static final String G3 = "-43e6-47b7-9cb0-5fc21d4ae340";
    private static final InputProfile MY3 = new InputProfile(0, MY+"b0", MY+"b1", MY+"b2");
    private static final InputProfile QY = new InputProfile(0,
            "0000fff0"+SIG, "0000fff6"+SIG, "0000fff6"+SIG);
    private static final InputProfile GAN2 = new InputProfile(2,
            "6e400001-b5a3-f393-e0a9-e50e24dc4179",
            "28be4cb6-cd67-11e9-a32f-2a2ae2dbcce4",
            "28be4a4a-cd67-11e9-a32f-2a2ae2dbcce4");
    private static final InputProfile GAN3 = new InputProfile(3,
            "8653000a"+G3, "8653000b"+G3, "8653000c"+G3);
    private static final InputProfile GAN4 = new InputProfile(4,
            "00000010-0000-fff7-fff6-fff5fff4fff0", "0000fff6"+SIG, "0000fff5"+SIG);

    // The order of the scan candidates must never choose the output service.
    static InputProfile ganOutput(boolean modern){ return modern?GAN4:GAN2; }

    static InputProfile[] profiles(String brand) {
        if ("moyu".equals(brand)) return new InputProfile[] {MY3};
        if ("qiyi".equals(brand)) return new InputProfile[] {QY};
        if ("gan".equals(brand)) return new InputProfile[] {GAN4, GAN3, GAN2};
        throw new IllegalArgumentException("brand");
    }

    static final UUID GAN251_ALT = UUID.fromString("0000fff7"+SIG);

    static boolean route(int order, String brand, String app) {
        return (order == 2 || order == 3) && family(order,brand) && family(order,app);
    }
    private static boolean family(int order,String name) {
        return "gan".equals(name) || "moyu".equals(name) || (order == 3 && "qiyi".equals(name));
    }

    static InputProfile[] profiles(String brand,int order) {
        if (!route(order,brand,brand)) throw new IllegalArgumentException("profile");
        return order==2 && "gan".equals(brand) ? new InputProfile[]{GAN4} : profiles(brand);
    }

    static String classify(String name) { return classify(name,3); }

    static String classify(String name, int order) {
        if (name==null) return "";
        String model=name.trim().toUpperCase(Locale.ROOT);
        if (model.startsWith("GAN251") || model.startsWith("GANIC251"))
            return order==2 ? "gan" : "";
        if (order == 2) return model.matches("WCU_MY22(?:_.*)?") ? "moyu" : "";
        if (order != 3) return "";
        String n = model;
        if (n.startsWith("WCU_MY3")) return "moyu";
        if (n.startsWith("QY-QYSC") || n.startsWith("XMD-TORNADOV4-I")) return "qiyi";
        if (n.startsWith("GAN") || n.startsWith("MG") || n.startsWith("AICUBE")) return "gan";
        return "";
    }

    // Android separates the company identifier from the manufacturer payload.
    static byte[] advertised(String brand, int company, byte[] payload) {
        if (payload == null || payload.length < 6) return null;
        int start;
        if ("moyu".equals(brand)) start = payload.length - 6;
        else if ("qiyi".equals(brand) && company == 0x0504) start = 0;
        else if ("gan".equals(brand) && (company & 255) == 1) start = Math.min(payload.length,9)-6;
        else return null;
        byte[] mac = new byte[6];
        for (int i = 0; i < mac.length; ++i) mac[i] = payload[start + 5 - i];
        return mac;
    }

    static byte[] fallback(String brand, String name, String address) {
        // Some QYSCs advertise a transport address different from the hello ID.
        if ("qiyi".equals(brand) && name != null && name.length() >= 4) {
            String n = name.toUpperCase(Locale.ROOT);
            String model = n.startsWith("XMD") ? "A6" : n.startsWith("QY-QYSC-A") ? "A2" : "A3";
            String suffix = n.substring(n.length()-4);
            byte[] mac = Wire.mac("CC:"+model+":00:00:"+suffix.substring(0,2)+":"+suffix.substring(2));
            if (mac != null) return mac;
        }
        return Wire.mac(address);
    }
}
