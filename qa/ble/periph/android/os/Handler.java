package android.os;
import java.util.*;
public class Handler {
 static TreeMap<Long,ArrayDeque<Runnable>> tasks=new TreeMap<>(); public Handler(Looper l){}
 public void post(Runnable r){postDelayed(r,0);}
 public void postDelayed(Runnable r,long ms){tasks.computeIfAbsent(SystemClock.now+ms, k->new ArrayDeque<>()).addLast(r);}
 public void removeCallbacks(Runnable r){
  for(ArrayDeque<Runnable> queue:tasks.values())queue.removeIf(v->v==r);
  tasks.values().removeIf(ArrayDeque::isEmpty);
 }
 public static void run(long ms){long end=SystemClock.now+ms;while(!tasks.isEmpty()&&tasks.firstKey()<=end){
 SystemClock.now=tasks.firstKey();ArrayDeque<Runnable> q=tasks.firstEntry().getValue();Runnable r=q.removeFirst();if(q.isEmpty())tasks.remove(SystemClock.now);r.run();
 } SystemClock.now=end;}
}