// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only known smart cubes enter this list. No automatic selection, even for a saved address. */
final class Nearby {
    private static final Pattern MODEL_GAN = Pattern.compile(
            "GAN(?:[0-9]|I(?:[0-9]|C|[_-])|MINI|[_-])|MG(?:[0-9]|AI|[_-])|AICUBE");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}]");
    final String name,brand;
    final int order;
    private Nearby(String name,String brand,int order) {
        this.name=name;this.brand=brand;this.order=order;
    }

    static Nearby identify(String raw,boolean ganService,boolean qiyiId) {
        String n=raw==null?"":CONTROL.matcher(raw).replaceAll("").trim();
        if(n.length()>48)n=n.substring(0,48);
        String model=n.toUpperCase(Locale.ROOT);
        String two=InputProfile.classify(n,2);
        if(!two.isEmpty())return new Nearby(n,two,2);
        String three=InputProfile.classify(n,3);
        if("gan".equals(three) && !MODEL_GAN.matcher(model).lookingAt() && !ganService)return null;
        if(!three.isEmpty())return new Nearby(n,three,3);
        // Anonymous data needs a cube-specific identifier. Generic UART / FFF0
        // service UUIDs and manufacturer IDs alone are shared with non-cubes.
        if(!n.isEmpty())return null;
        if(qiyiId)return new Nearby("QY-QYSC","qiyi",3);
        if(ganService)return new Nearby("GAN","gan",3);
        return null;
    }

    boolean matches(String b,int size){return order==size && brand.equals(b);}
    // A GAN service-only advertisement is listed provisionally as 3x3.
    // Its scan response can identify a 251 without repeating the identifier.
    boolean keepsAdvertisementOf(Nearby previous){
        return previous!=null && (previous.matches(brand,order) ||
                (matches("gan",2) && previous.matches("gan",3) && "GAN".equals(previous.name)));
    }
    String target(String source,String app) {
        if(source.equals(app))return brand; // single-cube read mode
        if(!brand.equals(app) && InputProfile.route(order,brand,app))return app;
        if(!brand.equals(source) && InputProfile.route(order,brand,source))return source;
        return "moyu".equals(brand)?"gan":"moyu";
    }
    String pairKey(){return pairKey(brand,order);}
    static String pairKey(String brand,int order){return (order==2?"pair_2_":"pair_")+brand;}

    static final class Row {
        final String address,tail,longTail,id;
        final Nearby model;
        int rssi;
        boolean connectable;
        Row(String address,String id,Nearby model) {
            this.address=address;this.model=model;this.id=id;
            String hex=address.replace(":","");
            tail=hex.substring(Math.max(0,hex.length()-4));
            longTail=hex.substring(Math.max(0,hex.length()-6));
        }
    }

    static final class List {
        final LinkedHashMap<String,Row> rows=new LinkedHashMap<>();
        private int version,next;
        void clear(){rows.clear();next=0;version++;}
        void changedRoute(){version++;}
        String token(Row r){return version+"-"+r.id;}
        // Extend only colliding labels. The per-scan row number breaks any
        // remaining tie without putting a complete BLE address in the WebView.
        String displayTail(Row row){
            String label=row.tail;
            for(Row other:rows.values()){
                if(other==row || !other.tail.equals(row.tail) || !other.model.name.equals(row.model.name))continue;
                if(other.longTail.equals(row.longTail))return row.longTail+" #"+row.id;
                label=row.longTail;
            }
            return label;
        }
        Row find(String token) {
            for(Row r:rows.values())if(token(r).equals(token))return r;
            return null;
        }
        void update(String address,Nearby model,int rssi,boolean connectable) {
            Row row=rows.get(address);
            if(row==null || !row.model.name.equals(model.name) || !row.model.matches(model.brand,model.order)) {
                row=new Row(address,Integer.toString(++next),model);
                rows.put(address,row);
            }
            row.rssi=rssi;row.connectable=connectable;
        }
    }
}
