// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Test-only loopback peripheral, stdin/stdout, no Android or external device access.
 * Runs behind the public client library's mock GATT; never contact a real device. */
public final class ClientPeripheral {
    static String hex(byte[] d){
        StringBuilder out=new StringBuilder(2*d.length);
        for(byte b:d)out.append("0123456789abcdef".charAt(b>>4 &15)).append("0123456789abcdef".charAt(b&15));
        return out.toString();
    }
    static byte[] bytes(String s){
        byte[] d=new byte[s.length()/2];
        for(int i=0;i<d.length;i++)d[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);
        return d;
    }
    static String list(List<byte[]> frames){
        StringBuilder b=new StringBuilder();
        for(byte[] f:frames)b.append(' ').append(hex(f));
        return b.toString();
    }
    public static void main(String[] args)throws Exception{
        String brand=args[0],model=args[1];
        int stride=Integer.parseInt(args[2]);
        InputProfile[] service=InputProfile.profiles(brand);
        InputProfile svc=service["G4".equals(model)?0:service.length-1];
        byte[] id=Wire.mac(args[3]);
        Cube cube=new Cube();
        boolean history=args.length>5 && "history".equals(args[5]);
        LiveFrames device=Frames.output(brand,model,id,cube,73,history);
        boolean gyro=MotionRoute.supports(brand,model) && !"no".equals(args[4]);
        if(device instanceof MoyuBridge)((MoyuBridge)device).sourceMotion(gyro);
        if(device instanceof GanTwo)((GanTwo)device).sourceMotion(gyro);
        device.newSession();
        System.out.println(svc.service+" "+svc.notify+" "+svc.write+" "+
                BroadcastMatch.company(brand)+" "+hex(BroadcastMatch.manufacturer(brand,id)));
        ThreeHandshake bridge="gan".equals(brand)?new ThreeHandshake(true,false,new OutputPort.Listener(){
            public void onPhase(String phase,String info){}
            public void onEvent(String e){}
            public void onQuery(){}
            public void onReset(){}
        }):null;
        if(bridge!=null){bridge.subscribe();bridge.beginGan(device,0);}
        boolean receivedStateRequest=false;
        BufferedReader input=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.US_ASCII));
        String line;
        while((line=input.readLine())!=null){
            if(line.equals("FALLBACK")){
                String extra=bridge!=null && bridge.hasStartup()?list(bridge.remaining()):device.ready()?"":list(device.initial(0));
                System.out.println("START "+receivedStateRequest+extra);
            }else if(line.equals("RUN")){
                Random random=new Random(1707);int emitted=0;
                for(int i=0;i<360;i++){
                    int face=random.nextInt(6), turn=2*random.nextInt(2);
                    long t=2000+i*50;
                    cube.move(face,turn);
                    List<byte[]> frames=device.move(face,turn,t);
                    if(frames.size()!=1)throw new AssertionError("quarter turn");
                    String notify="";
                    // First move is always sent immediately. Strides > 1 model dropped notifications, not a live batching policy.
                    if(i%stride==0 || i==359 || cube.solved()){
                        notify=" "+hex(frames.get(0));emitted++;
                    }
                    device.movePublished(t);
                    System.out.println("MOVE "+face+" "+turn/2+" "+cube.facelets()+notify);
                    if(gyro && i%4==3){
                        byte[] raw=bytes(i%8==3?"ab00000020000000e00000002000000020000000":
                                             "ab0000002000000020000000e000000020000000");
                        Attitude q=Attitude.moyu(raw);
                        byte[] packet=device.pose(q,t+18);
                        if(packet==null)throw new AssertionError("pose unavailable");
                        System.out.println("POSE "+q.x+" "+q.y+" "+q.z+" "+q.w+" "+hex(packet));
                    }
                }
                System.out.println("STATE "+cube.facelets()+" "+hex(device.snapshot())+" "+emitted);
                System.out.println("END");
            }else if(line.equals("QUIT"))return;
            else if(line.startsWith("WRITE ")){
                byte[] request=bytes(line.substring(6));
                OutputCodec.Reply r=device.command(request,0);
                if(bridge!=null && !r.ignored && !r.passive)bridge.reply(r);
                if(r.stateQuery || r.hello)receivedStateRequest=true;
                if(r.close || r.reset) throw new AssertionError("unexpected operation on test stream");
                System.out.println((r.ignored?"UNHANDLED":"ANSWER")+list(r.data));
            }else throw new AssertionError("test control");
        }
    }
}
