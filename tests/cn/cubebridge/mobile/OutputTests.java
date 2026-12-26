// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.List;

/** Pure JVM tests for the tablet-facing protocols. Never opens a Bluetooth adapter. */
public final class OutputTests {
    private static final byte[] ID=Wire.mac("DE:11:22:33:44:55");
    private static int checks;

    private static void check(boolean ok,String why) {
        checks++;
        if (!ok) throw new AssertionError(why);
    }
    private static void same(Cube expected,Cube got,String why) {
        check(got!=null && expected.facelets().equals(got.facelets()),why);
    }
    private static byte[] command(int opcode,int serial,int count) {
        byte[] data=new byte[20];
        data[0]=(byte)opcode;
        data[1]=(byte)serial;
        data[2]=(byte)count;
        return data;
    }
    private static byte[] single(OutputCodec.Reply reply) {
        check(!reply.ignored && !reply.reset && !reply.close && reply.data.size()==1,"single reply");
        return reply.data.get(0);
    }
    private static byte[] answer(LegacyOutput out, Wire.Codec wire,int op,int serial,int count) {
        return wire.decrypt(single(out.command(wire.encrypt(command(op,serial,count)),1000)));
    }
    private static void gan() {
        Wire.Codec wire=Wire.gan(ID,false);
        Cube model=new Cube();
        LegacyOutput out=new LegacyOutput("gan",ID,model,75);
        List<byte[]> frames=out.initial(1000);
        check(frames.size()==3 && out.ready() && out.initial(1001).isEmpty(),"GAN initial only once");
        check(wire.decrypt(frames.get(0))[0]==0x50,"GAN hardware");
        same(model,Wire.ganUnpack(wire.decrypt(frames.get(1)),12,true),"GAN initial");
        check((wire.decrypt(frames.get(2))[0]&255)==0x90 && wire.decrypt(frames.get(2))[1]==75,"GAN power");
        check(!out.setBattery(-1) && !out.setBattery(110) && out.setBattery(88),"battery bounds");
        check(answer(out,wire,5,0,0)[0]==0x50 && answer(out,wire,9,0,0)[1]==88,"GAN query");
        int[] moves=new int[400], times=new int[400];
        int n=0;
        for (int i=0;i<270;i++) {
            int face=i%6,turn=(i/6)%3;
            frames=out.move(face,turn,1000+307L*i);
            check(frames.size()==(turn==1 ? 2 : 1),"GAN split half");
            int step=turn==2 ? 2 : 0;
            for (int j=0;j<frames.size();j++) {
                model.move(face,step);
                n++;
                moves[n]=face*2+step/2;
                // A strictly positive interval keeps a same-time second quarter
                // turn valid on Gen2. Preserve measured intervals otherwise.
                times[n]=n==1 || j!=0 ? 1 : 307;
                byte[] f=wire.decrypt(frames.get(j));
                check(Wire.get(f,0,4)==2 && Wire.get(f,4,8)==(n&255),"GAN frame and wrap");
                for (int k=0;k<Math.min(n,7);k++) {
                    check(Wire.get(f,12+5*k,5)==moves[n-k],"GAN history");
                    check(Wire.get(f,47+16*k,16)==times[n-k],"GAN interval");
                }
            }
        }
        same(model,Wire.ganUnpack(answer(out,wire,4,0,0),12,true),"GAN current state");
        byte[] f=answer(out,wire,7,n,28);
        check(Wire.get(f,12,5)==28 && Wire.get(f,4,8)==(n&255),"GAN resend count");
        for (int k=0;k<28;k++) check(Wire.get(f,17+5*k,5)==moves[n-k],"GAN history query");
        f=answer(out,wire,6,n-1,9);
        check(Wire.get(f,12,4)==9 && Wire.get(f,4,8)==((n-1)&255),"GAN resend time");
        for (int k=0;k<9;k++)
            check(((f[2+2*k]&255)+((f[3+2*k]&255)<<8))==times[n-1-k],"GAN LE interval");
        check(Wire.get(answer(out,wire,7,n-29,28),0,4)==4,"GAN history outside buffer");
        check(out.command(wire.encrypt(command(6,n,10)),2000).ignored,"GAN oversized query");
        byte[] reset={10,5,0x39,0x77,0,0,1,0x23,0x45,0x67,(byte)0x89,(byte)0xab,0,0,0,0,0,0,0,0};
        OutputCodec.Reply r=out.command(wire.encrypt(reset),2000);
        check(r.reset && r.data.isEmpty() && !out.solved(),"GAN reset awaits consent");
        reset[13]=0x10;
        check(out.command(wire.encrypt(reset),2001).ignored,"GAN invalid reset");
        check(out.state(new Cube(),88) && !out.state(new Cube(),88),"GAN verified state");
        same(new Cube(),Wire.ganUnpack(wire.decrypt(out.refreshed(2100,true)),12,true),"GAN confirmed");
        out.newSession();
        check(!out.ready() && out.initial(2500).size()==3,"GAN reconnect");
        check(Wire.get(answer(out,wire,7,n,3),0,4)==4,"GAN reconnect drops history");
    }

    private static void moyu() {
        Wire.Codec wire=Wire.moyu(ID);
        Cube model=new Cube();
        LegacyOutput out=new LegacyOutput("moyu",ID,model,49);
        check((answer(out,wire,0xa1,0,0)[0]&255)==0xa1 && !out.ready(),"MY32 info");
        check(answer(out,wire,0xa4,0,0)[1]==49 && !out.ready(),"MY32 power");
        List<byte[]> init=out.initial(750);
        check(init.size()==1 && out.ready(),"MY32 timeout only sends missing state");
        same(model,Wire.moyuUnpack(wire.decrypt(init.get(0))),"MY32 initial");
        out.newSession();
        same(model,Wire.moyuUnpack(answer(out,wire,0xa3,0,0)),"MY32 requested state");
        check(out.ready() && out.initial(1400).isEmpty(),"MY32 no duplicate");
        for (int i=0;i<300;i++) {
            model.move(i%6,(i%2)*2);
            byte[] f=wire.decrypt(out.move(i%6,(i%2)*2,i*342L).get(0));
            check((f[0]&255)==0xa5 && (f[11]&255)==((i+1)&255),"MY32 serial and wrap");
            for (int k=0;k<Math.min(i+1,5);k++) {
                int j=i-k;
                check(Wire.get(f,8+16*k,16)==(j==0 ? 0 : 342),"MY32 elapsed");
                check(Wire.get(f,96+5*k,5)==Wire.moyuCode(j%6,(j%2)*2),"MY32 history");
            }
        }
        same(model,Wire.moyuUnpack(answer(out,wire,0xa3,0,0)),"MY32 snapshot");
        byte[] history=answer(out,wire,0xa8,298,0);
        check((history[0]&255)==0xa8 && (history[13]&255)==(298&255),"MY32 six-turn range");
        for (int k=0;k<6;k++) {
            int j=297-k;
            check(Wire.get(history,112+5*k,5)==Wire.moyuCode(j%6,(j%2)*2),"MY32 resend");
        }
        check((answer(out,wire,0xa8,260,0)[0]&255)==0xa3,"MY32 old history");
        check((answer(out,wire,0xac,0,0)[0]&255)==0xac,"MY32 control reply");
        byte[] reset=Wire.moyuState(new Cube(),0);
        reset[0]=(byte)0xa2;
        OutputCodec.Reply r=out.command(wire.encrypt(reset),4000);
        check(r.reset && r.data.isEmpty(),"MY32 reset awaits consent");
        same(model,Wire.moyuUnpack(wire.decrypt(out.refreshed(4100,false))),"MY32 cancel");
        Wire.put(reset,8,3,7);
        check(out.command(wire.encrypt(reset),4200).ignored,"MY32 invalid sticker");
        out.state(new Cube(),47);
        byte[] ack=wire.decrypt(out.refreshed(4400,true));
        check((ack[0]&255)==0xa2 && Wire.moyuUnpack(ack).solved(),"MY32 readback");
        check(out.command(wire.encrypt(command(0xa0,0,0)),4500).close,"MY32 close");
        out.newSession();
        check(out.initial(5000).size()==3,"MY32 fallback");
    }

    private static byte[] qySync(Cube cube) {
        byte[] sync=new byte[34];
        sync[0]=4;
        Wire.qyPack(sync,5,cube);
        return Wire.qySeal(sync);
    }
    private static void qiyi() {
        Cube model=new Cube();
        LegacyOutput out=new LegacyOutput("qiyi",ID,model,86);
        byte[] solved=qySync(model);
        check(out.command(solved,1).ignored,"QY reset before hello");
        byte[] hello=Wire.qySeal(new byte[17]);
        byte[] first=single(out.command(hello,1000));
        check(first.length==48 && out.ready() && out.initial(1800).isEmpty(),"QY hello");
        byte[] d=Wire.qyOpen(first);
        check(d.length==38 && d[2]==2 && d[35]==86,"QY hello fields");
        same(model,Wire.qyUnpack(d,7),"QY initial");
        check(Wire.qyOpen(single(out.command(solved,1100)))[2]==4,"QY immediate echo");
        int previous=Wire.get(d,24,32);
        int[] ticks=new int[80], codes=new int[80];
        int n=0;
        for (int i=0;i<48;i++) {
            int face=i%6,turn=(i/6)%3,step=turn==2 ? 2 : 0;
            List<byte[]> frames=out.move(face,turn,4_000_000_000L+i*50);
            check(frames.size()==(turn==1 ? 2 : 1),"QY split half");
            for (byte[] frame:frames) {
                model.move(face,step);
                d=Wire.qyOpen(frame);
                check(frame.length==96 && d.length==94 && d[2]==3 && d[35]==86,"QY event");
                check(d[91]==(model.solved()?1:0),"QY solved flag");
                same(model,Wire.qyUnpack(d,7),"QY move");
                ticks[n]=Wire.get(d,24,32);
                codes[n]=Wire.qyCode(face,step);
                check(ticks[n]-previous>0 && (d[34]&255)==codes[n],"QY monotonic clock");
                previous=ticks[n];
                for (int k=0;k<Math.min(n,11);k++) {
                    check(Wire.get(d,(36+5*k)*8,32)==ticks[n-1-k],"QY past tick");
                    check((d[40+5*k]&255)==codes[n-1-k],"QY past code");
                }
                n++;
            }
            out.movePublished(1120+i*50);
            if (i==0) for (int j=0;j<2;j++) {
                d=Wire.qyOpen(single(out.command(solved,1130+j*10)));
                check(d[2]==5,"QY delayed echo returns snapshot");
                same(model,Wire.qyUnpack(d,7),"QY delayed echo preserves next move");
            }
        }
        byte[] req=Wire.qySeal(new byte[]{5,0,0,0,0});
        OutputCodec.Reply result=out.command(req,4000);
        check(result.query && Wire.qyOpen(single(result))[2]==5,"QY query");
        result=out.command(solved,5000);
        check(result.reset && result.data.isEmpty(),"QY reset awaits readback");
        same(model,Wire.qyUnpack(Wire.qyOpen(out.refreshed(5100,false)),7),"QY cancelled");
        byte[] invalid=solved.clone(); invalid[2]^=1;
        check(out.command(invalid,5200).ignored,"QY invalid frame");
        out.state(new Cube(),72);
        d=Wire.qyOpen(out.refreshed(5300,true));
        check(d[2]==4 && d[35]==72 && Wire.qyUnpack(d,7).solved(),"QY confirmed");
        out.newSession();
        check(out.initial(5400).size()==1,"QY reconnect");
        d=Wire.qyOpen(out.move(0,0,0).get(0));
        check(Wire.get(d,24,32)-previous>0 && Wire.get(d,288,32)==-1,"QY restart timeline and history");
    }

    public static void main(String[] args) {
        gan(); moyu(); qiyi();
        for (String brand:new String[]{"gan","qiyi","moyu"}) {
            LegacyOutput out=new LegacyOutput(brand,ID,new Cube(),-1);
            check(out.command(null,0).ignored,"null");
            for (int length=0;length<=128;length++) {
                boolean ok=brand.equals("qiyi") ? length>=16 && length<=96 && length%16==0 : length==20;
                check(out.validLength(length)==ok,"length");
                if (!ok) check(out.command(new byte[length],0).ignored,"reject malformed");
            }
        }
        System.out.println("OutputTests OK ("+checks+" checks)");
    }
}
