// SPDX-License-Identifier: GPL-3.0-only
package android.os;

import java.util.PriorityQueue;
public class Handler {
    private static long index;
    private static class Job implements Comparable<Job> {
        final Handler owner;
        final Runnable job;
        final long time, id;
        Job(Handler h, Runnable r, long t) { owner=h; job=r; time=t; id=index++; }
        public int compareTo(Job other) { return time==other.time ? Long.compare(id,other.id) : Long.compare(time,other.time); }
    }
    private static final PriorityQueue<Job> queue = new PriorityQueue<>();
    public Handler(Looper l) {}
    public boolean post(Runnable r) { return postDelayed(r,0); }
    public boolean postDelayed(Runnable r,long delay) {
        queue.add(new Job(this,r,SystemClock.now+delay));
        return true;
    }
    public void removeCallbacks(Runnable r) { queue.removeIf(j->j.owner==this && j.job==r); }
    public void removeCallbacksAndMessages(Object token) { queue.removeIf(j->j.owner==this); }
    public static void run(long ms) {
        long end=SystemClock.now+ms;
        while (!queue.isEmpty() && queue.peek().time<=end) {
            Job next=queue.poll();
            SystemClock.now=next.time;
            next.job.run();
        }
        SystemClock.now=end;
    }
}
