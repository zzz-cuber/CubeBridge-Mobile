// SPDX-License-Identifier: GPL-3.0-only
package cn.cubebridge.mobile;
import java.util.*;

public final class RadioPortTests implements OutputPort.Listener {
    private final Deque<Runnable> ui=new ArrayDeque<>(),radio=new ArrayDeque<>();
    private final List<String> events=new ArrayList<>();
    private Endpoint server;
    private boolean speedy=true,allowed=true,history=true;
    public void onEvent(String e){events.add(e);}
    public void onQuery(){events.add("ask");}
    public void onReset(){events.add("reset");}
    public void onPhase(String p,String info){events.add(p);}
    public void onTraffic(int p,int b,long w,long c){events.add("q"+p);}
    public boolean fastMode(){return speedy;}
    public boolean qiyiHistory(){return history;}
    public boolean allowPocketStatus(){return allowed;}
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static void run(Deque<Runnable> q){while(!q.isEmpty())q.removeFirst().run();}
    private static final class Endpoint implements OutputPort {
        final Listener sink;
        int turns,starts,stops;
        Endpoint(Listener sink){this.sink=sink;}
        public String suggestedName(String a,String b){return a+b;}
        public void start(String a,String b,Cube initial,int level){
            check(initial.solved());starts++;sink.onPhase("started","");
        }
        public void state(Cube c,int level){check(!c.solved());sink.onEvent("state");}
        public void pauseForState(){sink.onQuery();}
        public void cancelReset(){}
        public void confirmReset(){sink.onReset();}
        public void my22Compatibility(boolean enabled){}
        public void pose(Attitude sample){}
        public void battery(int level){throw new IllegalStateException("radio unavailable");}
        public void move(int f,int t,long tm){sink.onTraffic(++turns,0,-1,-1);}
        public void stop(){stops++;}
    }
    private RadioPort open(){
        return new RadioPort(radio::add,ui::add,this,l->server=new Endpoint(l));
    }
    private void test(){
        RadioPort p=open();
        history=false; // changing a later preference must not affect an active session
        check(server.sink.qiyiHistory());
        Cube initial=new Cube(2);
        p.start("x","y",initial,90);
        initial.move(1,0);p.state(initial,90);initial.move(1,2);
        check(initial.solved() && server.starts==0 && p.suggestedName("x","y").equals("xy"));
        p.move(0,2,20);p.pauseForState();p.confirmReset();
        speedy=false;allowed=false;
        check(server.sink.fastMode() && server.sink.allowPocketStatus());
        p.refreshPermission();check(!server.sink.allowPocketStatus());
        run(radio);
        check(events.isEmpty() && server.starts==1 && server.turns==1);
        run(ui);check(events.toString().equals("[started, state, q1, ask, reset]"));
        events.clear();
        p.move(0,0,50);run(radio);
        p.move(1,0,60);p.stop();p.stop();p.move(1,0,70);
        Endpoint old=server; RadioPort next=open();
        next.start("x","z",initial,85);
        old.sink.onReset();old.sink.onQuery();old.sink.onEvent("late");
        run(radio);run(ui);
        check(old.turns==2 && old.stops==1 && !server.sink.fastMode() && !server.sink.qiyiHistory());
        check(server.starts==1 && events.toString().equals("[started]"));
        events.clear();next.battery(10);next.move(1,0,80);run(radio);run(ui);
        check(server.stops==1 && server.turns==0 && events.toString().equals("[SERVER_ERROR, ERROR]"));
        next.stop();run(radio);run(ui);
        RadioPort dead=open();dead.start("x","z",initial,80);dead.stop();run(radio);run(ui);
        check(server.starts==0 && server.stops==1);
    }
    public static void main(String[] args){
        new RadioPortTests().test();
        System.out.println("RadioPortTests PASS: worker FIFO, snapshots, listener isolation, stale callbacks and errors");
    }
}
