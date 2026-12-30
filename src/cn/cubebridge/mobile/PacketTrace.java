// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Opt-in, single-run, in-memory GATT journal. Never copy this into routine
 * diagnostics, preferences, Logcat, broadcasts, clipboard or the WebView.
 * Only the current server's own GAN characteristics and CCCD carry payloads.
 * Fields are fixed event names / enums / numbers, never free-form inputs.
 */
final class PacketTrace {
    static final int HEAD=1536, LIMIT=16384, MAX_VALUE=512;
    private static final String HEX="0123456789ABCDEF";
    private final long start;
    private final int api;
    private final boolean moyu;
    private final ArrayList<Entry> opening=new ArrayList<>();
    private final ArrayDeque<Entry> recent=new ArrayDeque<>();
    private int total,oversize,unknown,rx,accepted,notified,moveOk,queries,replies,markers,servers,links,subscriptions;
    private boolean sealed,deleted;

    private static final class Entry {
        final int index,server,link,sub,ref;
        final long ms;
        final String event,fields;
        final byte[] value;
        Entry(int i,long t,int s,int l,int u,String name,int r,String f,byte[] bytes){
            index=i;ms=t;server=s;link=l;sub=u;event=name;ref=r;fields=f;
            value=bytes==null?null:bytes.clone();
        }
        void render(StringBuilder b){
            b.append(index).append('\t').append(ms).append('\t').append(server).append('\t')
             .append(link).append('\t').append(sub).append('\t').append(event).append('\t')
             .append(ref).append('\t').append(fields.isEmpty()?"-":fields).append('\t')
             .append(value==null?-1:value.length).append('\t');
            if(value==null || value.length==0)b.append('-');
            else for(byte a:value)b.append(HEX.charAt((a&255)>>>4)).append(HEX.charAt(a&15));
            b.append('\n');
        }
    }

    PacketTrace(long since,int sdk,boolean fromMoyu){
        start=since;api=sdk;moyu=fromMoyu;
        note(since,"BEGIN","");
    }
    // Per-server handles survive button-driven re-advertising. An old server's
    // delayed callbacks cannot acquire the identifiers of the new one.
    final class Port {
        final int server;
        int link,sub;
        Port(int server){this.server=server;}
        int put(long at,String event,int ref,String fields,byte[] data){
            return append(at,server,link,sub,event,ref,fields,data);
        }
        void event(long at,String event,String fields){put(at,event,0,fields,null);}
        void connected(long at,String why) {
            link=newLink();sub=0;event(at,"LINK",why);
        }
        void subscribed(long at,int mtu){
            sub=newSub();event(at,"SUBSCRIBE","mtu="+mtu);
        }
        void down(long at,String reason){
            event(at,"DOWN",reason);link=0;sub=0;
        }
        void unsubscribe(long at){
            event(at,"UNSUBSCRIBE","");sub=0;
        }
    }
    synchronized Port open(long at,String model,boolean board,boolean fast){
        Port p=new Port(++servers);
        p.event(at,"SERVER","model="+model+" board="+(board?1:0)+" fast="+(fast?1:0));
        return p;
    }
    private synchronized int newLink(){return ++links;}
    private synchronized int newSub(){return ++subscriptions;}
    void note(long at,String name,String fields){append(at,0,0,0,name,0,fields,null);}
    synchronized int mark(long at){
        if(sealed||deleted)return 0;
        note(at,"USER_ATTEMPT","n="+(++markers));return markers;
    }
    synchronized void finish(long at){
        if(!sealed && !deleted){note(at,"END","");sealed=true;}
    }
    synchronized boolean complete(){return sealed && !deleted;}
    synchronized void erase(){
        deleted=true;
        for(Entry e:opening)if(e.value!=null)Arrays.fill(e.value,(byte)0);
        for(Entry e:recent)if(e.value!=null)Arrays.fill(e.value,(byte)0);
        opening.clear();recent.clear();
    }
    private synchronized int append(long at,int s,int l,int u,String name,int ref,String fields,byte[] bytes){
        if(sealed||deleted)return 0;
        if(bytes!=null && bytes.length>MAX_VALUE){
            fields+=" omitted="+bytes.length;bytes=null;++oversize;
        }
        switch(name){
            case "WRITE":++rx;break;
            case "UNKNOWN":++unknown;break;
            case "ASK_STATE":++queries;break;
            case "ACCEPT":++accepted;break;
            case "CALLBACK_OK":
                ++notified;
                if(fields.startsWith("kind=TURN "))++moveOk;
                if(fields.startsWith("kind=STATE ") && fields.endsWith(" stateReply=1"))++replies;
                break;
        }
        Entry e=new Entry(++total,Math.max(0,at-start),s,l,u,name,ref,fields,bytes);
        if(total<=HEAD)opening.add(e);
        else {
            if(recent.size()==LIMIT-HEAD)recent.removeFirst();
            recent.addLast(e);
        }
        return total;
    }
    private int lost(){return Math.max(0,total-LIMIT);}
    synchronized String brief(){
        if(deleted)return "";
        return "链路 "+links+" · 订阅 "+subscriptions+" · 写入 "+rx+" · 未识别 "+unknown+
               "\n图案查询 "+queries+" · 对应回复回调成功 "+replies+" · 面转回调成功 "+moveOk+
               "\n记录 "+(total-lost())+" 条"+(lost()>0?"，中段省略 "+lost()+" 条":"")+
               (oversize>0?"，超长值省略 "+oversize+" 条":"");
    }
    // A copy of references is taken under the lock. Only the native, explicit
    // 'Save TXT' action calls this after stop, on a worker. No per-turn hex work.
    String export(){
        final List<Entry> rows;
        final String summary;
        synchronized(this){
            if(!complete())throw new IllegalStateException("trace unavailable");
            rows=new ArrayList<>(opening);rows.addAll(recent);
            summary="# CubeBridge-GATT/1 beta.28 AndroidAPI="+api+" source="+(moyu?"moyu":"qiyi")+" target=gan order=3\n"+
                "# events="+total+" stored="+rows.size()+" dropped="+lost()+" oversize="+oversize+
                " write="+rx+" unknown="+unknown+" accepted="+accepted+" callbackOK="+notified+
                " moveOK="+moveOk+" stateQueries="+queries+" stateReplyOK="+replies+" userMarks="+markers+"\n";
        }
        StringBuilder text=new StringBuilder(summary);
        text.append("# 仅本次中继服务。ms 为相对时间，行号为处理顺序。0 表示无对应编号。字节可能含设备信息，请私下保管。\n")
            .append("# WRITE 为收到的特征写入，UNKNOWN 的 ref 对应写入。NOTIFY 为调用尝试，ACCEPT 为系统受理，CALLBACK_OK 为系统回调成功。\n")
            .append("# ref 指向关联行。ATT_REPLY 是读写应答。n=-1 表示无值。应用端记录无法证明空中送达或对端跟转。\n")
            .append("id\tms\tserver\tlink\tsub\tevent\tref\tfields\tn\thex\n");
        int previous=0;
        for(Entry e:rows){
            if(e.index!=previous+1)text.append("# GAP first=").append(previous+1).append(" last=").append(e.index-1).append('\n');
            e.render(text);previous=e.index;
        }
        return text.append("# EOF rows=").append(rows.size()).append('\n').toString();
    }
}
