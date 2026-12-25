// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.Locale;

/** Radio-free regressions for handover, filtered discovery and duplicate BLE names. */
public final class NearbyTests {
    private static void check(boolean b) { if(!b)throw new AssertionError(); }
    public static void main(String[] args) {
        String[] models={"GAN251Ui_0123","ganic251_9876","WCU_MY22_1234","WCU_MY32_5678",
            "GAN356iCarry","GANi4_3456","GANicXXX","GAN12uiFp-753","AiCube-1234","MG3Ai",
            "QY-QYSC-S-0123","XMD-TornadoV4-i-0123"};
        String[] brands={"gan","moyu","qiyi"};
        int routes=0;
        for(String raw:models){
            Nearby item=Nearby.identify(raw,false,false);
            check(item!=null);
            for(int size:new int[]{2,3})for(String brand:brands)for(String app:brands){
                if(!InputProfile.route(size,brand,app))continue;
                String target=item.target(brand,app);
                check(InputProfile.route(item.order,item.brand,target));
                check(item.brand.equals(target)==brand.equals(app));
                if(!brand.equals(app)&&!item.brand.equals(app)&&InputProfile.route(item.order,item.brand,app))
                    check(target.equals(app));
                routes++;
            }
        }
        for(String raw:new String[]{"","Headphones","GAN Smart Timer","MG Speaker","GANRobot","WCU_MY23_ABC","GANGWAY","Ordinary watch"})
            check(Nearby.identify(raw,false,false)==null);
        check(Nearby.identify("Headphones",true,false)==null);
        Nearby anonymous=Nearby.identify(null,true,false);
        Nearby gan251=Nearby.identify("GAN251Ui_9999",true,false);
        check(anonymous.matches("gan",3));
        check(Nearby.identify(null,false,true).matches("qiyi",3));
        check(gan251.matches("gan",2));
        check(gan251.keepsAdvertisementOf(anonymous));
        check(gan251.keepsAdvertisementOf(gan251));
        check(!gan251.keepsAdvertisementOf(null));
        check(!gan251.keepsAdvertisementOf(Nearby.identify("GAN356iCarry",true,false)));
        check(!gan251.keepsAdvertisementOf(Nearby.identify("WCU_MY22_9999",false,false)));
        check(!anonymous.keepsAdvertisementOf(gan251));
        check(Nearby.identify("WCU_MY32_12\u202e34",false,false).name.equals("WCU_MY32_1234"));
        check(Nearby.pairKey("gan",2).equals("pair_2_gan"));
        check(Nearby.pairKey("gan",3).equals("pair_gan"));
        Nearby.List list=new Nearby.List();
        Nearby model=Nearby.identify("GAN356iCarry",false,false);
        String a="12:34:56:78:90:01",b="12:34:56:78:90:02";
        list.update(a,model,-58,true);
        list.update(b,model,-65,true);
        String old=list.token(list.rows.get(a)), other=list.token(list.rows.get(b));
        check(!old.equals(other) && list.rows.size()==2);
        check(list.find(old).tail.equals("9001") && list.find(other).tail.equals("9002"));
        list.update(a,model,-55,true);
        check(list.find(old).rssi==-55 && list.rows.size()==2);
        Nearby.List collision=new Nearby.List();
        String c="12:34:56:77:90:01",d="12:34:00:78:90:01";
        collision.update(a,model,-51,true);
        String token=collision.token(collision.rows.get(a));
        collision.update(c,gan251,-50,true);
        check(collision.displayTail(collision.find(token)).equals("9001"));
        collision.update(c,model,-49,true);
        check(collision.displayTail(collision.find(token)).equals("789001"));
        check(collision.displayTail(collision.rows.get(c)).equals("779001"));
        collision.update(d,model,-51,true);
        String label=collision.displayTail(collision.find(token));
        check(label.startsWith("789001 #") && !label.equals(collision.displayTail(collision.rows.get(d))));
        collision.update(a,model,-67,true);
        check(label.equals(collision.displayTail(collision.find(token))));
        collision.changedRoute();
        check(label.equals(collision.displayTail(collision.rows.get(a))));
        collision.update(c,gan251,-49,true);
        collision.update(d,gan251,-49,true);
        check(collision.displayTail(collision.rows.get(a)).equals("9001"));
        list.update(b,Nearby.identify("GAN251Ui_9002",true,false),-67,false);
        check(list.find(other)==null && !list.rows.get(b).connectable);
        list.changedRoute();
        check(list.find(old)==null && list.rows.size()==2);
        String selected=list.token(list.rows.get(a));
        list.clear();list.update(b,model,-47,true);
        check(list.find(selected)==null && list.find(old)==null && !list.rows.containsKey(a));
        for(int i=0;i<40;i++)list.update(String.format(Locale.ROOT,"02:34:56:78:90:%02X",i),model,-80,true);
        check(list.rows.size()==41);
        System.out.println("NearbyTests PASS: "+routes+" route choices, split GAN 251 ads, 41 devices, duplicate suffixes, stale taps and identity changes");
    }
}
