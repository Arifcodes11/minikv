package dev.arif.minikv.core;
import java.util.*;
import java.util.concurrent.atomic.*;
/** Counters for INFO + the metrics gateway. */
public final class Stats{
  public final long startedAt=System.currentTimeMillis();
  public final AtomicLong ops=new AtomicLong(),writes=new AtomicLong(),connections=new AtomicLong(),evictions=new AtomicLong();
  private final long[] buckets=new long[60];private final long[] bucketSec=new long[60];
  private final ArrayDeque<Double> fsyncMs=new ArrayDeque<>();
  public void op(){ops.incrementAndGet();long s=System.currentTimeMillis()/1000;int i=(int)(s%60);
    synchronized(buckets){if(bucketSec[i]!=s){bucketSec[i]=s;buckets[i]=0;}buckets[i]++;}}
  public long opsPerSec(){long s=System.currentTimeMillis()/1000;synchronized(buckets){
    return bucketSec[(int)((s-1)%60)]==s-1?buckets[(int)((s-1)%60)]:0;}}
  public List<Long> opsHistory(){long s=System.currentTimeMillis()/1000;List<Long> out=new ArrayList<>();
    synchronized(buckets){for(long t=s-30;t<s;t++){int i=(int)(t%60);out.add(bucketSec[i]==t?buckets[i]:0L);}}return out;}
  public void fsync(double ms){synchronized(fsyncMs){fsyncMs.addLast(ms);while(fsyncMs.size()>200)fsyncMs.removeFirst();}}
  public double fsyncP50(){synchronized(fsyncMs){if(fsyncMs.isEmpty())return 0;
    List<Double> c=new ArrayList<>(fsyncMs);Collections.sort(c);return c.get(c.size()/2);}}
  public long uptimeSeconds(){return (System.currentTimeMillis()-startedAt)/1000;}
  public long memoryMb(){Runtime r=Runtime.getRuntime();return (r.totalMemory()-r.freeMemory())/(1024*1024);}
}
