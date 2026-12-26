// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import com.example.cubebridge.BridgeProtocol;
import com.example.cubebridge.BridgeProtocol.GanMove;
import com.example.cubebridge.BridgeProtocol.GanPacket;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import kotlin.Pair;

/** Upstream protocol functions with synthetic plaintext fixtures. No Android or BLE stack. */
public final class G2mTests {
    private static final BridgeProtocol G2M=BridgeProtocol.INSTANCE;

    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError("G2M 251: "+label);
    }

    private static void orientation(){
        byte[] ec=Pocket.ganRecord(0xec,0x50,0,0xc0,0,0x30,0,0xa0,0);
        GanPacket parsed=G2M.parseGanGen4(ec);
        check(parsed.getQuaternion()!=null && parsed.getMoves().isEmpty(),"EC has no turn");
        Attitude q=Attitude.moyu(G2M.makeWcuGyroscope(parsed.getQuaternion()));
        double norm=Math.sqrt(54);
        check(q!=null && Math.abs(q.w-5/norm)<1e-8 && Math.abs(q.x+4/norm)<1e-8 &&
              Math.abs(q.y-3/norm)<1e-8 && Math.abs(q.z+2/norm)<1e-8,"signed EC to AB axes");
        check(G2M.parseGanGen4(Pocket.ganRecord(0xec,0,0,0,0,0,0,0,0)).getQuaternion()==null,
              "zero quaternion ignored");
    }

    private static void practice(){
        Cube expected=new Cube(2);
        GanPacket seed=G2M.parseGanGen4(Pocket.ganState(expected,0));
        check(seed.getInitialized() && Integer.valueOf(0).equals(seed.getStateSerial()),"initial ED");
        char[] state=G2M.solvedFacelets();
        List<Pair<Integer,Integer>> history=new ArrayList<>();
        Random random=new Random(251);
        int[] codes=new int[600];
        int serial=0,wraps=0;
        // 30 s of simulated quarter turns at 20 TPS. The app supplies the
        // history list. Here the independent Pocket codec supplies its entries.
        for(int i=0;i<codes.length;i++){
            int face=random.nextInt(3),turn=random.nextBoolean()?0:2;
            GanPacket packet=G2M.parseGanGen4(Pocket.ganMove(face,turn,i+1,(i+1)*50L));
            check(packet.getMoves().size()==1,"single move "+i);
            GanMove move=packet.getMoves().get(0);
            serial=(serial+1)&255;
            if(serial==0)wraps++;
            check(move.getSerial()==serial && move.getFace()==face && move.getDirection()==turn/2,
                  "move order and direction "+i);
            expected.move(face,turn);
            G2M.applyGanMoveToFacelets(state,move.getFace(),move.getDirection());
            byte[] a3=G2M.makeWcuFaceletStatePocket(state,serial);
            Cube picture=Pocket.readMy(a3);
            check((a3[0]&255)==0xa3 && (a3[10]&255)==serial && picture!=null &&
                  picture.facelets().equals(expected.facelets()),"A3 all 24 stickers "+i);
            codes[i]=Pocket.myEncode(move.getFace(),move.getDirection()*2);
            history.add(0,new Pair<>(codes[i],50));
            if(history.size()>6)history.remove(6);
            byte[] a5=G2M.makeWcuMovePocket(serial,history);
            check((a5[0]&255)==0xa5 && (a5[13]&255)==serial,"A5 sequence "+i);
            for(int slot=0;slot<history.size();slot++){
                check(Wire.get(a5,112+3*slot,3)==codes[i-slot] && Wire.get(a5,8+16*slot,16)==50,
                      "A5 newest-first history "+i+"/"+slot);
            }
        }
        check(wraps==2 && serial==88 && !expected.solved(),"two counter wraps and scrambled final state");
    }

    public static void main(String[] args){
        check(G2M.isGan251("GAN251Ui_0000") && G2M.isGan251(" ganIC251_test ") &&
              !G2M.isGan251("GAN356iCarry") && !G2M.isGan251("WCU_MY22_0000"),"device selection");
        orientation();
        practice();
        System.out.println("G2M 251 protocol OK: name, EC/AB, 600 turns at 20 TPS, two wraps, A3/A5 history");
    }
}
