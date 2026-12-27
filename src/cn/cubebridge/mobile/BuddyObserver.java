// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Fresh, bounded observations on the optional helper device. Android may
 * deliver the request and primary advertisement in either order. A result
 * needs repeated primary observations, a single address, a matching cached
 * name (when supplied), the service and a request from the owner's relay.
 */
final class BuddyObserver {
    static final long STABLE=550_000_000L;
    private static final int LIMIT=12;
    private final BuddyProof proof;
    private final long start;
    private final List<Ask> requests=new ArrayList<>();
    private final List<Seen> found=new ArrayList<>();
    private final List<Service> services=new ArrayList<>();
    private static final class Service {
        final byte[] address;
        final boolean gen4;
        long time;
        Service(byte[] observed,boolean gen4,long time){
            this.address=observed.clone();this.gen4=gen4;this.time=time;
        }
    }
    boolean conflicting,wrongName;

    static final class Ask {
        final UUID tag;
        final byte[] nonce;
        long time;
        Ask(UUID tag,byte[] nonce,long time){
            this.tag=tag;this.nonce=nonce.clone();this.time=time;
        }
    }
    static final class Seen {
        final String name;
        final byte[] id,address;
        final long first;
        long time;
        boolean cacheOK;
        Seen(String name,byte[] id,byte[] address,long time){
            this.name=name;this.id=id.clone();this.address=address.clone();
            first=this.time=time;
        }
    }
    static final class Answer {
        final String name;
        final byte[] id,address,nonce;
        Answer(Seen seen,Ask ask){
            name=seen.name;id=seen.id.clone();address=seen.address.clone();nonce=ask.nonce.clone();
        }
    }
    BuddyObserver(BuddyProof proof,long start){this.proof=proof;this.start=start;}
    private void expire(long now){
        services.removeIf(item->!BroadcastMatch.fresh(start,item.time,now));
        requests.removeIf(item->!BroadcastMatch.fresh(start,item.time,now));
        found.removeIf(item->!BroadcastMatch.fresh(start,item.time,now));
    }
    void ask(UUID tag,byte[] nonce,long time,long now){
        if(!BuddyProof.tagged(tag) || nonce==null || nonce.length!=BuddyProof.NONCE ||
                !BroadcastMatch.fresh(start,time,now))return;
        expire(now);
        for(Ask a:requests)if(a.tag.equals(tag) && Arrays.equals(nonce,a.nonce)){
            a.time=Math.max(a.time,time);return;
        }
        if(requests.size()<LIMIT)requests.add(new Ask(tag,nonce,time));
    }
    static boolean nameOK(String value){
        return value!=null && (OutputCodec.GAN_NAME.equals(value) || GanTwo.I3_NAME.equals(value) ||
                (value.length()==10 && value.matches("GANi4_[0-9A-F]{4}")));
    }
    // A scan response may deliver the service UUID separately, even before
    // the manufacturer/name advertisement. Require the same observed address.
    void service(byte[] address,boolean gen4,long time,long now){
        if(!BroadcastLease.valid(address) || !BroadcastMatch.fresh(start,time,now))return;
        expire(now);
        for(Service s:services)if(s.gen4==gen4 && Arrays.equals(s.address,address)){
            s.time=Math.max(s.time,time);return;
        }
        if(services.size()<LIMIT)services.add(new Service(address,gen4,time));
    }
    private boolean hasService(Seen seen){
        for(Service s:services)if(s.gen4==seen.name.startsWith("GANi4_") &&
                Arrays.equals(s.address,seen.address))return true;
        return false;
    }
    void observe(String name,String cached,byte[] id,byte[] address,boolean service,long time,long now){
        if(!nameOK(name) || !BroadcastLease.valid(id) || !BroadcastLease.valid(address) ||
                !BroadcastMatch.fresh(start,time,now))return;
        expire(now);
        Seen current=null;
        for(Seen s:found)if(name.equals(s.name) && Arrays.equals(id,s.id) && Arrays.equals(address,s.address)){
            current=s;break;
        }
        if(current==null){
            if(found.size()>=LIMIT)return;
            current=new Seen(name,id,address,time);found.add(current);
        }
        if(time<current.time)return;
        current.time=time;
        if(service)service(address,name.startsWith("GANi4_"),time,now);
        current.cacheOK=cached==null || cached.isEmpty() || cached.equals(name);
    }
    Answer result(long now){
        expire(now);
        conflicting=wrongName=false;
        Answer choice=null;
        for(Ask ask:requests)for(Seen seen:found){
            if(!proof.matches(ask.tag,seen.name,seen.id,ask.nonce,null))continue;
            if(choice!=null && (!Arrays.equals(choice.address,seen.address) ||
                    !Arrays.equals(choice.nonce,ask.nonce) || !Arrays.equals(choice.id,seen.id))){
                conflicting=true;return null;
            }
            choice=new Answer(seen,ask);
            if(!seen.cacheOK)wrongName=true;
        }
        if(choice==null || wrongName)return null;
        for(Seen s:found)if(s.name.equals(choice.name) && Arrays.equals(s.id,choice.id) &&
                Arrays.equals(s.address,choice.address) && hasService(s) && s.time-s.first>=STABLE)return choice;
        return null;
    }
}
