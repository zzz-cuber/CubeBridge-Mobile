// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

public class MotionTests {
    static void verify(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args) {
        MotionState m=new MotionState();
        byte[] f=new byte[20];f[0]=(byte)0xab;f[4]=0x40;
        Attitude origin=Attitude.moyu(f);
        f[4]=0;f[8]=0x40;
        Attitude flip=Attitude.moyu(f);
        m.entered("GAN Gen4",false);
        verify(m.observe(origin,5000) && m.angle()==0 && m.fresh(7499) && !m.fresh(7500));
        verify(!m.observe(flip,5001)&&m.angle()==180);
        m.center();verify(m.angle()==0);
        m.hardware("future",0);
        verify(m.description().equals("已收到姿态"));
        long original=m.subscription;
        m.forwarding=true;m.sent=12;m.unsubscribe();
        verify(m.subscription!=original);
        verify(!m.forwarding && m.sent==0 && m.samples==2);
        m.entered("GAN Gen2",true);
        verify(m.samples==0 && m.model.isEmpty() && m.flag==-1 && m.angle()<0 && !m.fresh(8000));
        byte[] id={1,2,3,4,5,6};
        InputCodec gen4=new InputCodec("gan",4,id,false,3,false);
        Wire.Codec gw=Wire.gan(id,false);
        byte[] n=new byte[20];
        byte[] header={(byte)0xfc,6,0,71,65,78,105,52};
        System.arraycopy(header,0,n,0,header.length);
        int crc=Wire.ccitt(n,0,18);
        n[18]=(byte)crc;
        n[19]=(byte)(crc>>>8);
        verify("GANi4".equals(gen4.feed(gw.encrypt(n)).hardware));
        byte[] name=new byte[20];name[0]=0x50;
        name[5]=71;name[6]=65;name[7]=78;
        InputCodec gen2=new InputCodec("gan",2,id,false,3,false);
        verify(gen2.feed(gw.encrypt(name)).gyroFlag==0);
        name[13]=(byte)0x80;
        verify(gen2.feed(gw.encrypt(name)).gyroFlag==1);
        InputCodec my=new InputCodec("moyu",0,id,false,3,false);
        verify(my.requestGyro(true)==null);
        LiveFrames myHost=Frames.create("moyu",id,new Cube(3),87);
        my.feed(myHost.snapshot());
        Wire.Codec mw=Wire.moyu(id);
        byte[] enable=my.requestGyro(true), disable=my.requestGyro(false);
        verify((mw.decrypt(enable)[0]&255)==0xac && mw.decrypt(enable)[2]==1 && mw.decrypt(disable)[2]==0);
        myHost.initial(0);
        myHost.command(disable,1);verify(myHost.pose(origin,1)==null);
        myHost.command(enable,2);verify(myHost.pose(origin,2)!=null);
        for(String a:new String[]{"moyu","gan","qiyi"}) {
            LiveFrames output=Frames.create(a,id,new Cube(3),83);
            InputCodec reader=new InputCodec(a,2,id,false,3,false);
            verify(output.pose(origin,0)==null);
            for (byte[] packet:output.initial(0))reader.feed(packet);
            int before=reader.anchor();
            for(int i=0;i<250;i++) {
                byte[] data=output.pose(i%2==0?origin:flip,900*i);
                if ("qiyi".equals(a)) {
                    verify(data==null && !MotionRoute.supports(a,"XMD"));
                    // A physical XMD is still an allowed source.
                    data=Wire.qySensor((i%2==0?origin:flip).qiyiFrame(i%100,i*1440L,83));
                }
                InputCodec.Batch b=reader.feed(data);
                verify(b.pose!=null && b.state==null && b.moves.isEmpty() && b.writes.isEmpty());
                verify(reader.anchor()==before && !reader.verifying());
                verify(i%2==0?b.pose.w==1:b.pose.x==1);
                if("qiyi".equals(a))verify(Wire.qyOpen(data)==null && output.command(data,i).ignored);
            }
            java.util.List<byte[]> turns=output.move(1,0,300000);
            verify(turns.size()==1);
            byte[] turn=turns.get(0);
            InputCodec.Batch actual=reader.feed(turn);
            verify(actual.moves.size()==1 && actual.moves.get(0).face==1 && actual.moves.get(0).turn==0);
            // QYSC deduplicates by timestamp. The other two routes use serial numbers.
            if(!"qiyi".equals(a))verify(reader.anchor()!=before);
            verify(reader.feed(turn).moves.isEmpty());
        }
        System.out.println("MotionTests PASS: model, flags, freshness, 750 input poses, 250 blocked for SC, independent move serials");
    }
}
