// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Offline interoperability tests. No radio, real device addresses or captures.
 * References for the fixed examples:
 * poliva/smartcube-web-bluetooth 2077416d, gan-251.unit and moyu32.my22.moves.replay
 * thomaslekieffre/gan2x2ui 4024e8d2, src/ble_protocol.js
 * vo0ov/gan-sdk-ts 41ead2a5, protocol-fixture and protocol-codec tests
 */
public final class PocketTests {
    private static final String HOME = "UUUURRRRFFFFDDDDLLLLBBBB";
    private static final String R = "UFUFRRRRFDFDDBDBLLLLUBUB";
    private static final String U = "UUUUBBRRRRFFDDDDFFLLLLBB";
    private static final String F = "UULLURURFFFFRRDDLDLDBBBB";
    private static final byte[] MAC = Wire.mac("12:34:56:78:9A:BC"); // synthetic test vector
    private static final Wire.Codec MY = Wire.moyu(MAC), GAN = Wire.gan251(MAC);
    private static int checks;

    private static void check(boolean pass, String what) {
        if (!pass) throw new AssertionError(what);
        checks++;
    }

    private static void rejects(Runnable attempt, String what) {
        try { attempt.run(); }
        catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("accepted " + what);
    }

    private static byte[] hex(String data) {
        byte[] bytes = new byte[data.length()/2];
        for (int i=0; i<bytes.length; ++i)
            bytes[i] = (byte)Integer.parseInt(data.substring(i*2,i*2+2),16);
        return bytes;
    }

    private static TwoInput input(String brand) {
        if(!"gan".equals(brand) && !"moyu".equals(brand))throw new IllegalArgumentException("2x2 fixture");
        return new TwoInput("gan".equals(brand),MAC,false);
    }

    private static void selection() {
        for (String n : new String[]{"GAN251ui_ABCD"," ganic251_0123 ","WCU_MY22_0123"}) {
            String expected = n.startsWith("WCU") ? "moyu" : "gan";
            check(expected.equals(InputProfile.classify(n,2)), "recognize " + n);
            check(InputProfile.classify(n,3).isEmpty(), "no 2x2 on 3x3 " + n);
        }
        for (String n : new String[]{"GAN356iCarry","WCU_MY32_0123","QY-QYSC-S-0123"}) {
            check(!InputProfile.classify(n,3).isEmpty(), "3x3 name " + n);
            check(InputProfile.classify(n,2).isEmpty(), "no 3x3 on 2x2 " + n);
        }
        check(InputProfile.profiles("gan",2).length==1 &&
                InputProfile.profiles("gan",2)[0].generation==4, "251 requires Gen4");
        check(!InputProfile.route(2,"gan","qiyi") && !InputProfile.route(2,"qiyi","moyu")
                && InputProfile.route(3,"gan","qiyi"), "brand limits");
        rejects(() -> input("qiyi"), "QiYi 2x2 input");
        rejects(() -> new InputCodec("gan",2,MAC,false,2), "251 using Gen2");
        rejects(() -> new TwoWire("qiyi",MAC,new Cube(2),90), "QiYi 2x2 output");
        for(String brand:new String[]{"gan","moyu","qiyi"})
            rejects(() -> new OutputCodec(brand,MAC,new Cube(2),90),"3x3 output cannot accept 2x2 "+brand);
        for(String brand:new String[]{"gan","moyu"}){
            rejects(() -> new InputCodec(brand,4,MAC,false,2), "2x2 in three-layer reader "+brand);
            rejects(() -> Frames.create(brand,MAC,new Cube(2),90), "2x2 in three-layer output "+brand);
            LocalCheck local=new LocalCheck(brand);
            local.seed(new Cube(2),90);
            check(local.failed() && local.checked()==0,"2x2 bypasses three-layer check "+brand);
        }
    }

    private static void corners() {
        Cube cube = new Cube(2);
        check(cube.ea.length==0 && HOME.equals(cube.facelets()), "corner-only identity");
        check(Cube.fromPocket(null)==null && Cube.fromPocket(HOME+"U")==null &&
                Cube.fromPocket(HOME.replace('B','X'))==null && Cube.fromFacelets(HOME)==null,
                "state dimensions and alphabet");
        char[] mirror = HOME.toCharArray();
        mirror[4]='F'; mirror[9]='R'; // reflect URF, keep the histogram unchanged
        check(Cube.fromPocket(new String(mirror))==null, "reflected corner");
        cube.ca[0]=8;
        check(!cube.valid() && Cube.fromPocket(cube.facelets())==null, "single twisted corner");
        cube.ca[0]=1;
        check(!cube.valid() && Cube.fromPocket(cube.facelets())==null, "duplicate corner");
        cube.ca[1]=0;
        Cube three = new Cube();
        three.ca[0]=1; three.ca[1]=0;
        check(cube.valid() && !three.valid(), "odd corner permutation only on 2x2");
        rejects(() -> cube.relativeTo(three), "3x3 baseline for 2x2");

        // A whole 2x2 rotation consists of opposite quarter turns on parallel layers.
        ArrayDeque<Cube> todo = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();
        todo.add(new Cube(2));
        while (!todo.isEmpty()) {
            Cube pose = todo.remove();
            String f = pose.facelets();
            if (!seen.add(f)) continue;
            check(seen.size()<=24 && pose.solved() && Cube.fromPocket(f).solved(), "rotated solve");
            for (int axis=0;axis<3;axis++) {
                Cube next = pose.copy();
                next.move(axis,0);
                check(!next.solved(), "one turn is not a rotation");
                next.move(axis+3,2);
                todo.add(next);
            }
        }
        check(seen.size()==24, "all solved orientations");
        Cube fixed = new Cube();
        fixed.move(1,0); fixed.move(4,2);
        check(!fixed.solved() && fixed.facelets().length()==54, "3x3 fixed centers");

        Random random = new Random(25122);
        Cube raw = new Cube(2);
        for (int sample=0;sample<32;sample++) {
            raw.move(random.nextInt(6),random.nextInt(3));
            Cube baseline = raw.copy(), expected = new Cube(2);
            String saved = baseline.facelets();
            check(HOME.equals(raw.relativeTo(baseline).facelets()), "calibrated identity");
            for (int i=0;i<32;i++) {
                int face=random.nextInt(6), turn=random.nextInt(3);
                raw.move(face,turn);
                expected.move(face,turn);
                Cube state = Cube.fromPocket(raw.facelets());
                check(state!=null && state.relativeTo(baseline).facelets().equals(expected.facelets()),
                        "local calibration follows absolute snapshots");
                check(Arrays.equals(raw.ca,state.ca) && saved.equals(baseline.facelets()), "immutable reference");
            }
        }
    }

    // These synthetic 20-byte frames are constructed independently of Pocket and Wire.put.
    // Serial 254 followed by a single serial-4 history with the public six-step timing deltas.
    private static final String MY_HOME = "a30002494926db924b6dfe000000000000000000";
    private static final String MY_R = "a30c3451410659924b6dff000000000000000000";
    private static final String MY_SIX = "a503fe0a69026313a802d300000421ab00000000";

    private static void my22() {
        check(Arrays.equals(Pocket.myState(new Cube(2),254),hex(MY_HOME)), "MY22 solved bytes");
        check(Arrays.equals(Pocket.myState(Cube.fromPocket(R),255),hex(MY_R)), "MY22 R bytes");
        byte[] home = MY.encrypt(hex(MY_HOME)), six = MY.encrypt(hex(MY_SIX));
        TwoInput in = input("moyu");
        check(in.feed(six).moves.isEmpty() && !in.ready(), "MY22 needs baseline");
        Cube actual=in.feed(home).state;
        check(actual.solved() && in.anchor()==254 && in.reset()==null && !in.verifying(),
                "MY22 read-only physical reset policy");
        in.stateRequest();
        check(in.feed(MY.encrypt(hex(MY_R))).state==null && in.waitingForTurn()
                && in.anchor()==254, "early A3 cannot swallow A5");
        InputCodec.Batch b = in.feed(six);
        check(!b.mismatch && b.moves.size()==6 && !in.waitingForTurn() && in.anchor()==4,
                "recover six turns including sequence rollover");
        String[] states={R,HOME,U,HOME,F,HOME};
        int[] faces={1,1,0,0,2,2};
        int[] times={0,723,5755,6366,9031,10053};
        TwoWire sender = new TwoWire("moyu",MAC,new Cube(2),91);
        byte[] sent = null;
        for (int i=0;i<6;++i) {
            InputCodec.Move m = b.moves.get(i);
            check(m.face==faces[i] && m.turn==2*(i%2) && m.timeMs==times[i], "MY22 history "+i);
            actual.move(m.face,m.turn);
            check(states[i].equals(actual.facelets()), "six-step projection "+i);
            sent=sender.move(m.face,m.turn,m.timeMs).get(0);
        }
        byte[] expected=hex(MY_SIX);
        expected[13]=6; // virtual sequence starts at zero
        check(Arrays.equals(MY.decrypt(sent),expected), "MY22 outgoing history bit layout");
        check(in.feed(six).moves.isEmpty() && in.anchor()==4, "duplicate history");
        byte[] stale=hex(MY_SIX);
        stale[13]=3;
        check(in.feed(MY.encrypt(stale)).moves.isEmpty() && in.anchor()==4, "late history");
        in.stateRequest();
        check(in.feed(home).state==null && !in.waitingForTurn(), "old A3 after wrap");
        expected[13]=11;
        check(in.feed(MY.encrypt(expected)).mismatch && !in.ready(), "gap beyond six turns");

        TwoInput conflicting=input("moyu");
        conflicting.feed(home);
        conflicting.stateRequest();
        byte[] wrong=hex(MY_HOME);
        wrong[10]=(byte)255;
        conflicting.feed(MY.encrypt(wrong));
        InputCodec.Batch bad=conflicting.feed(six);
        check(bad.mismatch && bad.moves.isEmpty() && !conflicting.ready(), "atomic mismatch discard");
        byte[] invalid=hex(MY_HOME);
        invalid[1]=(byte)0xe0;
        check(Pocket.readMy(invalid)==null, "bad color index");
        rejects(() -> Pocket.myDecode(6), "invalid MY22 code");
    }

    // Independent Gen4 fixtures include a precomputed little-endian CRC.
    private static final String GAN_HOME = "ed0e00000539700000091a2b3c4d000000007090";
    private static final String GAN_R = "ed0e0100850f740a10091a2b3c4d00000000e240";
    private static final String RESET = "d20d05397700000123456789ab00000000000000";
    private static void gan251() {
        TwoInput in = input("gan");
        List<byte[]> begin=in.begin();
        check(begin.size()==3 && in.reset()==null, "no reset on connect");
        check(Arrays.equals(GAN.decrypt(begin.get(0)),hex("df03000000000000000000000000000000000000")),
                "Gen4 hardware request");
        check(Arrays.equals(begin.get(1),hex("b54b697f991c2acf6a07989b05a747d63b5d9d08")),
                "GAN 251 known state request");
        check(Arrays.equals(GAN.decrypt(begin.get(2)),hex("dd0400ef00000000000000000000000000000000")),
                "Gen4 battery request");
        check(Arrays.equals(Pocket.ganState(new Cube(2),0),hex(GAN_HOME)) &&
                Arrays.equals(Pocket.ganState(Cube.fromPocket(R),1),hex(GAN_R)), "GAN state bytes");
        InputCodec.Batch odd=input("gan").feed(GAN.encrypt(hex("ed0e7b002139700000091a2b3c4d00000000e4e0")));
        check(odd.state.valid() && odd.state.ca[0]==1 && odd.state.ca[1]==0, "odd Gen4 permutation");
        check(in.feed(GAN.encrypt(hex("ef02003d00000000000000000000000000001f4d"))).battery==61, "battery");
        check(in.feed(GAN.encrypt(hex("ef0201370000000000000000000000000000a78f"))).battery==-1 &&
                in.battery()==61, "ignore a different battery index");
        byte[] first=GAN.encrypt(hex("0107ffffffffffff60000000000000000000bacb"));
        byte[] next=GAN.encrypt(hex("0107010000000000200000000000000000001d56"));
        check(in.feed(first).moves.isEmpty(), "GAN needs baseline");
        in.feed(GAN.encrypt(hex("ed0efeff0539700000091a2b3c4d000000005e52")));
        check(in.anchor()==65534, "16-bit initial counter");
        InputCodec.Move left=in.feed(first).moves.get(0);
        check(left.face==1 && left.turn==2 && in.anchor()==65535, "R prime at max serial");
        check(in.feed(first).moves.isEmpty(), "duplicate 251 turn");
        InputCodec.Move right=in.feed(next).moves.get(0);
        check(right.face==1 && right.turn==0 && right.timeMs-left.timeMs==2 && in.anchor()==0,
                "clock and serial wrap");
        check(in.feed(first).moves.isEmpty() && in.anchor()==0, "late 251 turn");
        in.stateRequest();
        check(in.feed(GAN.encrypt(hex(GAN_HOME))).state.solved(), "251 state after wrap");
        InputCodec.Batch gap=in.feed(GAN.encrypt(hex("01070a000000020002000000000000000000b84e")));
        check(gap.mismatch && gap.moves.isEmpty() && !in.ready() && in.historyRequest()==null &&
                in.reset()==null, "251 loss requires fresh baseline");

        TwoInput joined=input("gan");
        joined.feed(GAN.encrypt(hex(GAN_HOME)));
        byte[] pair=hex("01070a0000000100020107140000000200480d36");
        InputCodec.Batch both=joined.feed(GAN.encrypt(pair));
        check(both.moves.size()==2 && both.moves.get(0).face==0 && both.moves.get(0).turn==0 &&
                both.moves.get(1).face==2 && both.moves.get(1).turn==2 && both.moves.get(1).timeMs==10,
                "Gen4 multi-record U F prime");
        pair[9]^=1;
        rejects(() -> joined.feed(GAN.encrypt(pair)), "invalid Gen4 CRC");
        TwoInput alt=input("gan");
        alt.feed(GAN.encrypt(hex(GAN_HOME)));
        // 0x81 disambiguates the low-direction layout. The next two masks overlap
        // with ordinary F and R on a different connection.
        String[] alternative={
            "01070a000000010081000000000000000000dc1e",
            "0107140000000200080000000000000000004d28",
            "01071e0000000300200000000000000000009209",
            "0107280000000400800000000000000000004579",
            "010732000000050021000000000000000000aaba"
        };
        int[] axes={1,0,2,1,2}, directions={2,0,0,0,2};
        for (int i=0;i<alternative.length;i++) {
            InputCodec.Move step=alt.feed(GAN.encrypt(hex(alternative[i]))).moves.get(0);
            check(step.face==axes[i] && step.turn==directions[i], "alternate packing "+i);
        }
        TwoInput fresh=input("gan");
        fresh.feed(GAN.encrypt(hex(GAN_R)));
        InputCodec.Move standard=fresh.feed(GAN.encrypt(hex(alternative[1]))).moves.get(0);
        check(standard.face==2 && standard.turn==0, "new session resets the packing choice");
        TwoInput half=input("gan");
        half.feed(GAN.encrypt(hex(GAN_HOME)));
        InputCodec.Batch twice=half.feed(GAN.encrypt(hex("01070a0000000100a00000000000000000009448")));
        check(twice.moves.size()==2 && half.anchor()==1, "one half turn advances one serial");
        for (InputCodec.Move m : twice.moves) check(m.face==1 && m.turn==0, "R2 as R R");
    }

    private static void recovery() {
        for (String brand : new String[]{"gan","moyu"}) {
            boolean gan="gan".equals(brand);
            int mask=gan ? 65535 : 255;
            TwoInput in=input(brand);
            Cube real=new Cube(2);
            byte[] before=gan ? GAN.encrypt(Pocket.ganState(real,mask-1)) :
                    MY.encrypt(Pocket.myState(real,mask-1));
            in.feed(before);
            real.move(1,0);
            byte[] jump=new byte[20];
            jump[0]=(byte)0xa5;
            jump[13]=5;
            InputCodec.Batch gap=in.feed(gan ? GAN.encrypt(Pocket.ganMove(1,0,5,20)) : MY.encrypt(jump));
            check(gap.mismatch && gap.moves.isEmpty(),"gap across counter wrap "+brand);
            in.reanchor();
            in.stateRequest();
            check(in.feed(before).state==null && !in.ready(),"stale state during recovery "+brand);
            byte[] atFive=gan ? GAN.encrypt(Pocket.ganState(real,5)) : MY.encrypt(Pocket.myState(real,5));
            real.move(2,0);
            jump[13]=6;
            in.feed(gan ? GAN.encrypt(Pocket.ganMove(2,0,6,30)) : MY.encrypt(jump));
            check(in.feed(atFive).state==null && !in.ready(),"more turns during recovery "+brand);
            in.stateRequest();
            InputCodec.Batch fresh=in.feed(gan ? GAN.encrypt(Pocket.ganState(real,6)) : MY.encrypt(Pocket.myState(real,6)));
            check(in.ready() && in.anchor()==6 && fresh.moves.isEmpty() &&
                    fresh.state.facelets().equals(real.facelets()),"absolute baseline, no guessed moves "+brand);
            in.stateRequest();
            real.move(2,0);
            in.feed(gan ? GAN.encrypt(Pocket.ganState(real,7)) : MY.encrypt(Pocket.myState(real,7)));
            check(in.waitingForTurn(),"leading snapshot "+brand);
            jump[13]=7;
            InputCodec.Batch matched=in.feed(gan ? GAN.encrypt(Pocket.ganMove(2,0,7,40)) : MY.encrypt(jump));
            check(matched.moves.size()==1 && !matched.mismatch && !in.waitingForTurn(),"overtaken move "+brand);
        }
    }

    private static void resets() {
        TwoInput gan=input("gan");
        byte[] current=GAN.encrypt(hex(GAN_R)), solved=GAN.encrypt(hex(GAN_HOME));
        gan.feed(current);
        byte[] request=gan.reset();
        check(Arrays.equals(GAN.decrypt(request),hex(RESET)) && gan.reset()==null, "251 reset once");
        check(!gan.feed(GAN.encrypt(hex("d204010000000000000000000000000000003bb0"))).resetConfirmed
                && gan.verifying(), "ACK alone never proves reset");
        check(gan.feed(solved).state==null && gan.verifying(), "no early reset echo");
        gan.stateRequest();
        check(!gan.feed(current).resetConfirmed && gan.verifying(), "unsolved readback");
        InputCodec.Batch verified=gan.feed(solved);
        check(verified.resetConfirmed && verified.state.solved() && !gan.verifying(), "verified 251 reset");
        check(!gan.feed(solved).resetConfirmed, "single confirmation");
        TwoInput failed=input("gan");
        failed.feed(current);
        failed.reset();
        rejects(() -> failed.feed(GAN.encrypt(hex("d20100000000000000000000000000000000754b"))),
                "negative 251 reset result");

        for (String target : new String[]{"gan","moyu"}) {
            TwoWire out=new TwoWire(target,MAC,Cube.fromPocket(R),72);
            byte[] before=out.snapshot();
            if(out.gan) {
                check(TwoWire.validReset(out.request(request)), "GAN recognizes solved request");
                byte[] malformed=hex(RESET);
                for(int i=0;i<malformed.length;i++) {
                    malformed[i]^=1;
                    check(!TwoWire.validReset(out.request(GAN.encrypt(malformed))), "GAN invalid reset byte "+i);
                    malformed[i]^=1;
                }
                check(Arrays.equals(GAN.decrypt(out.record(0xd2,1)),Pocket.ganRecord(0xd2,1)),
                        "GAN reset ACK frame");
            }else{
                check(!TwoWire.validReset(out.request(myWrite(MY_HOME))) &&
                      !TwoWire.validReset(out.request(myWrite(MY_R))),"MY22 commands cannot act as GAN reset");
            }
            check(Arrays.equals(before,out.snapshot()),"decoding request cannot apply it "+target);
            check(out.reconcile(new Cube(2),72), "change after confirmed state "+target);
            check(input(target).feed(out.snapshot()).state.solved(), "virtual reset snapshot "+target);
            check(!out.reconcile(new Cube(2),71), "power changes alone preserve timeline "+target);
            rejects(() -> out.move(3,0,3), "invented 2x2 axis");
            rejects(() -> out.reconcile(new Cube(),90), "swapped order");
        }
    }

    private static byte[] myWrite(String state) {
        byte[] raw=hex(state);
        raw[0]=(byte)0xa2;
        raw[10]=0;
        return MY.encrypt(raw);
    }

    private static Cube connect(TwoWire sender, TwoInput receiver) {
        List<byte[]> requests=receiver.begin(), replies=sender.initial(0);
        check(requests.size()==3 && replies.size()==3,"info, state and power");
        int[] requestsExpected=sender.gan?new int[]{0xdf,0xdd,0xdd}:new int[]{0xa1,0xa3,0xa4};
        int[] repliesExpected=sender.gan?new int[]{0xfc,0xed,0xef}:new int[]{0xa1,0xa3,0xa4};
        Cube initial=null;
        for(int i=0;i<3;i++){
            byte[] request=sender.request(requests.get(i));
            check((request[0]&255)==requestsExpected[i], "2x2 request opcode "+i);
            if(sender.gan && i>0)check((request[3]&255)==repliesExpected[i],"GAN selector "+i);
            byte[] frame=replies.get(i);
            byte[] data=sender.request(frame);
            check((data[0]&255)==repliesExpected[i], "2x2 reply opcode "+i);
            InputCodec.Batch b=receiver.feed(frame);
            if(i==0){
                check((sender.gan?Pocket.GAN_NAME:Pocket.MY_NAME).equals(b.hardware),"reported 2x2 model");
                if(!sender.gan)check(Arrays.equals(Arrays.copyOfRange(data,9,15),hex("0201020ce0b1")),
                        "MY22 hardware profile");
            }
            if(b.state!=null)initial=b.state;
            check(b.moves.isEmpty() && b.writes.isEmpty() && !b.mismatch, "no phantom initial moves");
        }
        check(initial!=null && receiver.ready() && receiver.battery()==84, "ready");
        return initial;
    }

    private static int bridge(String from, String to) {
        Cube actual=Cube.fromPocket(R);
        TwoWire cube=new TwoWire(from,MAC,actual,84);
        TwoInput source=input(from);
        TwoWire phone=new TwoWire(to,MAC,connect(cube,source),84);
        TwoInput app=input(to);
        Cube shown=connect(phone,app);
        int emitted=0;
        Random random=new Random(222);
        for (int i=0;i<360;i++) {
            if (i==177) {
                phone.forget();
                app=input(to);
                shown=connect(phone,app);
                check(actual.facelets().equals(shown.facelets()), "state on reconnect");
            }
            int face=random.nextInt(3), turn=random.nextInt(3);
            actual.move(face,turn);
            for (byte[] wire : cube.move(face,turn,41L*i)) {
                InputCodec.Batch received=source.feed(wire);
                check(!received.mismatch && received.moves.size()==1, "physical notification");
                InputCodec.Move m=received.moves.get(0);
                byte[] translated=phone.move(m.face,m.turn,m.timeMs).get(0);
                InputCodec.Batch result=app.feed(translated);
                check(!result.mismatch && result.moves.size()==1, "target notification");
                InputCodec.Move step=result.moves.get(0);
                check(step.face==face && step.turn==(turn==1 ? 0 : turn), "translated direction");
                shown.move(step.face,step.turn);
                emitted++;
            }
            app.stateRequest();
            InputCodec.Batch current=app.feed(phone.snapshot());
            check(actual.facelets().equals(shown.facelets()) && current.state!=null &&
                    actual.facelets().equals(current.state.facelets()) && actual.solved()==current.state.solved(),
                    "state mismatch "+from+" to "+to+" at "+i);
            check(app.anchor()==(emitted & (phone.gan?65535:255)), "fixture serial "+i);
        }
        app.stateRequest();
        check(app.feed(phone.snapshot()).state.facelets().equals(actual.facelets()), "final readback");
        return emitted;
    }

    public static void main(String[] args) {
        selection();
        corners();
        my22();
        gan251();
        recovery();
        resets();
        int turns=bridge("gan","moyu")+bridge("moyu","gan");
        System.out.println("PocketTests PASS: "+checks+" checks, "+turns+" reference fixture quarter turns, "+
                "both directions, 24 orientations, local calibration, counter wrap, loss, reset and reconnect");
    }
}
