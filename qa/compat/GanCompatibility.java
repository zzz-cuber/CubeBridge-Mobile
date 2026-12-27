// SPDX-License-Identifier: GPL-3.0-only
// CubeBridge Mobile · z的三次方
package cn.cubebridge.mobile;

import java.io.*;
import java.util.*;

/**
 * Compile the same test with BOTH releases. beta.18 supplies an immutable
 * sequence of synthetic physical notifications to both builds. No live BLE,
 * phone addresses, real users' records or platform-specific code involved.
 */
public final class GanCompatibility {
    static final int TURNS=1024;
    static final byte[] CUBE={ (byte)0xcc, (byte)0xa3, 0, 0, 0x23,0x45 };
    static final byte[] OBSERVED={0x42,0x19,0x7c,0x32,0x0f,(byte)0xa1};
    static int code(int i){return ((11*i)^(i>>>2)^(i/11))%12;}
    static void require(boolean ok){if(!ok)throw new AssertionError("baseline diverged");}
    static void write(DataOutputStream out,byte[] packet)throws IOException{
        out.writeInt(packet.length);out.write(packet);
    }
    static byte[] read(DataInputStream in)throws IOException{
        int size=in.readInt();require(size>0 && size<=256);
        byte[] packet=new byte[size];in.readFully(packet);return packet;
    }
    static void generate(File file,String src)throws Exception{
        try(DataOutputStream f=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))){
            LiveFrames cube=Frames.output(src,"B",CUBE,new Cube(),61);
            List<byte[]> first=cube.initial(0);
            f.writeInt(first.size());
            for(byte[] p:first)write(f,p);
            for(int i=0;i<TURNS;i++){
                int c=code(i);
                long t=50L*(i+1);
                List<byte[]> frames=cube.move(c/2,(c%2)*2,t);
                require(frames.size()==1);write(f,frames.get(0));
                cube.movePublished(t);
            }
        }
    }
    static void run(File file,String src,String profile,boolean matched,DataOutputStream log)throws Exception{
        try(DataInputStream f=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            InputCodec input=new InputCodec(src,0,CUBE,false,3,true);
            int n=f.readInt();require(n>=1 && n<=10);
            for(int i=0;i<n;i++)input.feed(read(f));
            require(input.ready());
            byte[] id={(byte)0xc1,(byte)0xaa,0x11,0x22,0x33,0x44};
            LiveFrames output=GanBridge.make(profile,id,new Cube(),61);
            if(output instanceof GanTwo)((GanTwo)output).sourceMotion("I3".equals(profile));
            if(matched){
                byte[] back=BroadcastMatch.encode(id,OBSERVED);
                write(log,back);
                byte[] used=BroadcastMatch.decode(id,back);
                require(Arrays.equals(OBSERVED,used));
                output=GanBridge.withIdentity(output,used);
                write(log,GanBridge.manufacturer(used));
            }
            output.newSession();
            for(byte[] frame:output.initial(0))write(log,frame);
            Cube reference=new Cube();
            for(int i=0;i<TURNS;i++){
                InputCodec.Batch batch=input.feed(read(f));
                require(!batch.mismatch && batch.moves.size()==1);
                InputCodec.Move m=batch.moves.get(0);
                require(m.face==code(i)/2 && m.turn==(code(i)%2)*2);
                reference.move(m.face,m.turn);
                List<byte[]> frames=output.move(m.face,m.turn,m.timeMs);
                require(frames.size()==1 && output.solved()==reference.solved());
                write(log,frames.get(0));write(log,output.snapshot());
                output.movePublished(50L*(i+1));
            }
            require(f.read()==-1);
        }
    }
    public static void main(String[] args)throws Exception{
        for(String src:new String[]{"qiyi","moyu"}){
            File file=new File(src+".in");
            if(args[0].equals("18"))generate(file,src);
            for(String model:new String[]{"B","I3","G4"})for(boolean checked:new boolean[]{false,true}){
                File target=new File(src+"-"+model+"-"+checked+"."+args[0]+".bin");
                try(DataOutputStream log=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(target)))){
                    run(file,src,model,checked,log);
                }
            }
        }
    }
}
