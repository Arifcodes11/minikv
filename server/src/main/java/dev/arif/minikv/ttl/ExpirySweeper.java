package dev.arif.minikv.ttl;
import dev.arif.minikv.core.Store;
import java.util.concurrent.*;
/** Background TTL scan every 100ms (lazy expiry on read covers the gaps). */
public final class ExpirySweeper implements AutoCloseable{
  private final ScheduledExecutorService exec;
  public ExpirySweeper(Store store){
    exec=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"expiry-sweeper");t.setDaemon(true);return t;});
    exec.scheduleAtFixedRate(store::sweepExpired,100,100,TimeUnit.MILLISECONDS);}
  @Override public void close(){exec.shutdownNow();}
}
