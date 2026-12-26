// SPDX-License-Identifier: GPL-3.0-only
// GAN 251 Ui and MY22 interoperability. See THIRD_PARTY_NOTICES.md.
package cn.cubebridge.mobile;

import java.util.Arrays;
import java.util.List;

/** Per-connection 2x2 input. No 3x3 edges, history table or counter truncation. */
final class TwoInput {
    private final boolean gan, live;
    private final int mask;
    private final Wire.Codec wire;
    private Cube cube, leading;
    private int floor=-1, serial=-1, leadingSerial, power=-1, layout;
    private long elapsed, previous=-1;
    private boolean requested, resetting, verify, invalid;
    // Only a small forward window may be bridged by a matching D1 reply.
    // Each slot represents one source sequence, including an encoded half turn.
    private final int[] actions=new int[16];
    private final long[] times=new long[16];
    private int window, historyEnd=-1, historySize;
    // A read can be overtaken by live turns. Only the validated contiguous
    // suffix *after* reanchor is eligible for replay over that absolute state.
    // Retain at most 1.6 seconds at 20 turns/s, below half a MY22 counter.
    private static final int TAIL=32;
    private final int[] tailAction=new int[TAIL];
    private final long[] tailTime=new long[TAIL];
    private int tailSize;
    private boolean repairing;
    private int fixedHigh=-1;

    TwoInput(boolean gan,byte[] id,boolean live){
        this.gan=gan;
        this.live=live;
        mask=gan?65535:255;
        wire=gan?Wire.gan251(id):Wire.moyu(id);
    }

    boolean ready(){return cube!=null && !invalid;}
    boolean missing(){return window!=0;}
    boolean verifying(){return resetting;}
    boolean waitingForTurn(){return leading!=null;}
    int battery(){return power;}
    int anchor(){return serial;}

    private byte[] request(int... bytes){
        byte[] raw=new byte[20];
        for(int i=0;i<bytes.length;i++)raw[i]=(byte)bytes[i];
        return wire.encrypt(raw);
    }
    List<byte[]> begin(){
        return Arrays.asList(gan?request(0xdf,3):request(0xa1),stateRequest(),batteryRequest());
    }
    byte[] batteryRequest(){return gan?request(0xdd,4,0,0xef):request(0xa4);}
    byte[] stateRequest(){
        requested=true;
        if(resetting)verify=true;
        return gan?request(0xdd,4,0,0xed):request(0xa3);
    }
    byte[] reset(){
        if(!gan || !ready() || resetting || missing() || waitingForTurn())return null;
        resetting=true;
        requested=verify=false;
        return request(0xd2,13,5,0x39,0x77,0,0,1,0x23,0x45,0x67,0x89,0xab,0,0);
    }
    byte[] historyRequest(){
        if(!gan || !live || !missing() || resetting)return null;
        // The D1 index is eight bits, while MOVE and ED use sixteen. Do not
        // request bytes straddling the low-byte wrap (padding is not a turn).
        int first=(serial+1)&255, last=first;
        while(last<255 && last-first+1<window && actions[last-first+1]==0)last++;
        historyEnd=last|1;
        historySize=historyEnd-(first&~1)+1;
        return request(0xd1,4,historyEnd,0,historySize,0);
    }
    byte[] lastTurnRequest(){
        // A lone missed final turn does not have a following MOVE. Query
        // just its aligned pair after the live notification's grace period.
        if(!gan || !live || missing() || resetting || leading==null ||
                ((leadingSerial-serial)&mask)!=1)return null;
        historyEnd=(leadingSerial&255)|1;
        historySize=2;
        return request(0xd1,4,historyEnd,0,historySize,0);
    }

    private void observe(int seq){
        if(floor<0 || ((seq-floor)&mask)<=mask/2)floor=seq;
    }
    void reanchor(){
        if(resetting)throw new IllegalStateException("reset pending");
        if(serial>=0)observe((serial+window)&mask);
        if(leading!=null)observe(leadingSerial);
        serial=-1; previous=-1; window=0; historyEnd=-1;
        cube=leading=null;
        repairing=live;
        tailSize=0;
        invalid=requested=false;
        Arrays.fill(actions,0);
    }
    private void remember(int seq,int action,long time){
        int diff=floor<0?1:(seq-floor)&mask;
        if(diff==0 || diff>mask/2){
            // A contradictory duplicate cannot be used to rebuild a suffix.
            if(((floor-seq)&mask)<tailSize && tailAction[seq%TAIL]!=action)tailSize=0;
            return;
        }
        floor=seq;
        if(!repairing || diff!=1 || action==0)tailSize=0;
        if(!repairing || action==0)return;
        tailAction[seq%TAIL]=action;
        tailTime[seq%TAIL]=time;
        tailSize=Math.min(TAIL,tailSize+1);
    }
    private void diagnostic(InputCodec.Batch b,String code,boolean suspect){
        if(b.diagnostic==null || (suspect&&!b.suspect) || b.mismatch)b.diagnostic=code;
        b.suspect|=suspect;
    }
    private void unreliable(InputCodec.Batch b,String code){
        if(!live)throw new IllegalArgumentException(code);
        diagnostic(b,code,true);
    }
    private void gap(InputCodec.Batch b,int seq,String why){
        observe(seq);
        b.mismatch=true;
        diagnostic(b,why,true);
    }
    private void battery(InputCodec.Batch b,int level){
        if(level<=100 && level!=power)b.battery=power=level;
    }
    private void state(InputCodec.Batch b,Cube incoming,int seq){
        if(incoming==null){
            unreliable(b,gan?"GAN251_STATE":"MY22_STATE");
            return;
        }
        if(repairing && !requested)return;
        int replay=floor>=0 && ((seq-floor)&mask)>mask/2 ? (floor-seq)&mask : 0;
        if(replay>tailSize)return;
        if(resetting){
            if(!verify || !incoming.solved())return;
            resetting=verify=false;
            previous=-1;
            b.resetConfirmed=true;
        }else if(ready()){
            if(!requested || !b.moves.isEmpty())return;
            int delta=(seq-serial)&mask;
            if(delta>mask/2)return;
            requested=false;
            if(delta>0){
                // A requested absolute state can precede its MOVE notification.
                if(!gan && delta>6){gap(b,seq,"MY22_GAP");return;}
                leading=incoming;
                leadingSerial=seq;
                return;
            }
            if(!cube.facelets().equals(incoming.facelets())){
                gap(b,seq,gan?"GAN251_CONFLICT":"MY22_CONFLICT");
                return;
            }
        }
        requested=false;
        floor=-1;
        serial=seq;
        cube=incoming.copy();
        b.state=incoming;
        repairing=false;
        tailSize=0;
        for(int n=0;n<replay;n++){
            int index=(serial+1)%TAIL;
            if(gan)play(b,tailAction[index],tailTime[index]);
            else{
                elapsed+=tailTime[index];
                append(b,tailAction[index]-1);
                advance(b);
            }
        }
        if(replay>0)diagnostic(b,gan?"GAN251_TAIL_OK":"MY22_TAIL_OK",false);
    }
    // A requested state arrived before its live move. Give that move a
    // chance, then use the already validated picture without inventing steps.
    Cube takeLeading(){
        if(!ready() || resetting || missing() || leading==null)return null;
        Cube state=leading;
        leading=null;
        cube=state.copy();
        serial=leadingSerial;
        historyEnd=-1;
        requested=false;
        previous=-1;
        return state;
    }
    private void append(InputCodec.Batch b,int code){
        InputCodec.Move m=new InputCodec.Move(code,elapsed);
        cube.move(m.face,m.turn);
        b.moves.add(m);
        requested=false;
    }
    private void advance(InputCodec.Batch b){
        serial=(serial+1)&mask;
        if(leading!=null && serial==leadingSerial){
            if(!cube.facelets().equals(leading.facelets()))
                gap(b,serial,gan?"GAN251_CONFLICT":"MY22_CONFLICT");
            leading=null;
            if(window==0)historyEnd=-1;
        }
    }
    InputCodec.Batch feed(byte[] packet){
        if(invalid)throw new IllegalStateException("re-anchor required");
        InputCodec.Batch b=new InputCodec.Batch();
        b.accepted=false;
        if(packet==null || packet.length<16 || packet.length>(gan?512:20) || (!gan && packet.length!=20)){
            unreliable(b,gan?"GAN251_SIZE":"MY22_SIZE");
            return b;
        }
        if(!gan){
            b.accepted=true;
            moyu(wire.decrypt(packet),b);
        }else{
            byte[] frame=wire.decrypt(packet);
            if(valid(frame)){
                b.accepted=true;
                records(frame,b);
            }else if(live && packet.length>20 && packet.length%20==0){
                // Some transports join whole notifications. Split exclusively
                // at fixed boundaries, requiring an independent CRC per frame.
                for(int i=0;i<packet.length && !b.mismatch;i+=20){
                    byte[] part=wire.decrypt(Arrays.copyOfRange(packet,i,i+20));
                    if(!valid(part)){unreliable(b,"GAN251_CRC");continue;}
                    b.accepted=true;
                    records(part,b);
                }
                diagnostic(b,"GAN251_MULTI",false);
            }else unreliable(b,"GAN251_CRC");
        }
        if(b.mismatch){
            invalid=true;
            b.state=null;
            b.moves.clear();
        }
        return b;
    }
    private static boolean valid(byte[] data){
        int end=data.length-2;
        return Wire.ccitt(data,0,end)==((data[end]&255)|((data[end+1]&255)<<8));
    }
    private void records(byte[] d,InputCodec.Batch b){
        int end=d.length-2;
        for(int p=0;p<end && !b.mismatch;){
            int op=d[p++]&255;
            if(op==0)return;
            int len=p<end ? d[p++]&255 : 0;
            if(len==0 || len>end-p){
                // Padding or an incomplete record. Never search for an opcode
                // inside the payload or apply unchecked trailing bytes.
                if(!live || op==1)unreliable(b,"GAN251_RECORD");
                else diagnostic(b,"GAN251_TAIL",false);
                return;
            }
            switch(op){
                case 1:
                    if(len==7)move(d,p,b);
                    else unreliable(b,"GAN251_MOVE");
                    break;
                case 0xd1: history(d,p,len,b);break;
                case 0xed:
                    if(len>=7)state(b,Pocket.readGan(d,p*8+16),ganSerial(u16(d,p),-1,b));
                    else unreliable(b,"GAN251_STATE");
                    break;
                case 0xec:{
                    Attitude a=len<8?null:Attitude.gan(d,p*8);
                    if(a!=null)b.pose=a;
                    else diagnostic(b,"GAN251_POSE",false);
                    break;
                }
                case 0xfc:if(len>1)b.hardware=InputCodec.model(d,p+1,len-1);break;
                case 0xef:
                    if(len>=2 && d[p]==0)battery(b,d[p+1]&255);
                    else if(len<2)diagnostic(b,"GAN251_POWER",false);
                    break;
                case 0xea:throw new InputCodec.DeviceDisconnect();
                case 0xd2:
                    if(resetting && !((len==1 || len>=4) && d[p]==1 &&
                        (len==1 || (d[p+1]|d[p+2]|d[p+3])==0)))
                        throw new IllegalArgumentException("negative 251 reset");
                    break;
                default:break;
            }
            p+=len;
        }
    }
    private static int u16(byte[] d,int p){return (d[p]&255)|((d[p+1]&255)<<8);}
    private int ganSerial(int raw,long stamp,InputCodec.Batch b){
        // Normal Gen4 uses the entire counter. Infer a fixed high byte only
        // on a forward MOVE across a low-byte boundary, never from a snapshot
        // or a replay whose timestamp predates the last accepted turn.
        int base=ready()?serial:floor;
        if(base<0 || resetting)return raw;
        int high=raw>>>8, low=(raw-base)&255;
        if(high!=fixedHigh && high==(base>>>8) && raw<base &&
                stamp>=0 && low>0 && low<=actions.length &&
                (previous<0 || ((stamp-previous)&0xffffffffL)<0x80000000L)){
            fixedHigh=high;
            diagnostic(b,"GAN251_SERIAL8",false);
        }
        if(high!=fixedHigh)return raw;
        if(stamp>=0 && previous>=0 && ((stamp-previous)&0xffffffffL)>=0x80000000L)return base;
        return (base+(low<128?low:low-256))&mask;
    }
    private void move(byte[] d,int p,InputCodec.Batch b){
        long stamp=u16(d,p)|((long)u16(d,p+2)<<16);
        int seq=ganSerial(u16(d,p+4),stamp,b);
        if(!ready() && !repairing){if(live || floor>=0)observe(seq);return;}
        if(resetting)throw new IllegalStateException("move during reset");
        int delta=(seq-serial)&mask;
        if(!repairing){
            if(delta==0 || delta>mask/2)return;
            if(delta>actions.length || (!live && delta!=1)){gap(b,seq,"GAN251_GAP");return;}
        }
        int bits=d[p+6]&255;
        int face=Pocket.ganFace(bits&63), dir=bits>>>6, alt=Pocket.ganFace(bits>>>2);
        boolean normal=face>=0 && face<3 && dir<3;
        boolean other=alt>=0 && alt<3 && (bits&3)<3;
        if(layout==0 && normal!=other)layout=normal?1:2;
        if(layout==2){face=alt;dir=bits&3;}
        if(face<0 || face>2 || dir>2){
            if(repairing)remember(seq,0,0);
            else gap(b,seq,"GAN251_MOVE");
            return;
        }
        int action=1+face*3+dir;
        if(repairing){remember(seq,action,stamp);return;}
        if(actions[delta-1]!=0 && actions[delta-1]!=action){
            gap(b,seq,"GAN251_CONFLICT");return;
        }
        actions[delta-1]=action;
        times[delta-1]=stamp;
        if(delta>1 && window==0)diagnostic(b,"GAN251_GAP",false);
        window=Math.max(window,delta);
        drain(b);
    }
    private void history(byte[] d,int p,int len,InputCodec.Batch b){
        if(historyEnd<0 || len<2 || (d[p]&255)!=historyEnd)return;
        if(window==0){
            int index=(historyEnd-leadingSerial)&255;
            historyEnd=-1;
            if(leading==null || ((leadingSerial-serial)&mask)!=1 || index>1)return;
            int raw=Wire.get(d,(p+1)*8+4*index,4);
            int face=historyFace(raw);
            if(face<0)return;
            Cube candidate=cube.copy();
            candidate.move(face,(raw&1)*2);
            if(!Arrays.equals(candidate.ca,leading.ca))return;
            play(b,1+3*face+(raw&1),-1);
            diagnostic(b,"GAN251_LAST_OK",false);
            return;
        }
        int n=Math.min((len-1)*2,historySize);
        historyEnd=-1;
        for(int i=0;i<n;i++){
            int index=((d[p]-i-serial-1)&255);
            if(index>=window || actions[index]!=0)continue;
            int raw=Wire.get(d,(p+1)*8+4*i,4);
            // Only U/R/F can be represented by this 2x2. D/L/B, padding
            // and undefined codes never repair a gap.
            int face=historyFace(raw);
            if(face<0){diagnostic(b,"GAN251_HISTORY_BAD",false);continue;}
            actions[index]=1+3*face+(raw&1);
            times[index]=-1;
        }
        int count=b.moves.size();
        drain(b);
        if(b.moves.size()>count)diagnostic(b,"GAN251_HISTORY_OK",false);
    }
    private static int historyFace(int raw){
        int axis=raw>>>1;
        return axis==1?0:axis==5?1:axis==3?2:-1;
    }
    private void play(InputCodec.Batch b,int action,long time){
        if(time>=0){
            if(previous>=0){
                long dt=(time-previous)&0xffffffffL;
                if(dt<0x80000000L)elapsed+=dt;
                else diagnostic(b,"GAN251_CLOCK",false);
            }
            previous=time;
        }
        int value=action-1;
        int code=value/3*2;
        append(b,code+(value%3==1?1:0));
        if(value%3==2)append(b,code);
        advance(b);
    }
    private void drain(InputCodec.Batch b){
        int n=0;
        while(n<window && actions[n]!=0 && !b.mismatch){
            play(b,actions[n],times[n]);
            n++;
        }
        if(n==0)return;
        window-=n;
        System.arraycopy(actions,n,actions,0,window);
        System.arraycopy(times,n,times,0,window);
        Arrays.fill(actions,window,window+n,0);
        if(window==0)historyEnd=-1;
    }
    private void moyu(byte[] d,InputCodec.Batch b){
        switch(d[0]&255){
            case 0xa1:b.hardware=InputCodec.model(d,1,8);break;
            case 0xab:b.pose=Attitude.moyu(d);break;
            case 0xa4:battery(b,d[1]&255);break;
            case 0xa3:state(b,Pocket.readMy(d),d[10]&255);break;
            case 0xa5:{
                int seq=d[13]&255;
                if(repairing){
                    int delta=floor<0 ? 1 : (seq-floor)&255;
                    if(delta>=128)return;
                    for(int i=Math.min(6,delta)-1;i>=0;i--){
                        int raw=Wire.get(d,112+i*3,3);
                        remember((seq-i)&255,raw<6?1+Pocket.myDecode(raw):0,Wire.get(d,8+i*16,16));
                    }
                    return;
                }
                if(!ready()){if(live || floor>=0)observe(seq);return;}
                int delta=(seq-serial)&255;
                if(delta==0 || delta>=128)return;
                if(delta>6){gap(b,seq,"MY22_GAP");return;}
                for(int i=delta-1;i>=0;i--){
                    int raw=Wire.get(d,112+i*3,3);
                    if(raw>=6){gap(b,seq,"MY22_MOVE");return;}
                    elapsed+=Wire.get(d,8+i*16,16);
                    append(b,Pocket.myDecode(raw));
                    advance(b);
                }
                break;
            }
        }
    }
}
