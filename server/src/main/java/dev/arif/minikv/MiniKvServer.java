package dev.arif.minikv;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.core.*;
import dev.arif.minikv.cluster.ClusterSlots;
import dev.arif.minikv.net.TcpServer;
import dev.arif.minikv.repl.ReplicationManager;
import dev.arif.minikv.snap.Snapshotter;
import dev.arif.minikv.ttl.ExpirySweeper;
import dev.arif.minikv.util.Log;
import dev.arif.minikv.wal.*;
import dev.arif.minikv.ws.MetricsGateway;
import java.io.IOException;
import java.nio.file.*;
/**
 * Orchestration: gateway up first (so recovery progress is visible), then
 * load snapshot -> replay WAL -> truncate torn tail -> open TCP traffic.
 */
public final class MiniKvServer implements AutoCloseable{
  private final Config config;private final Store store=new Store();private final Stats stats=new Stats();
  private WalWriter wal;private CommandExecutor executor;private MetricsGateway gateway;
  private TcpServer tcp;private ExpirySweeper sweeper;private ReplicationManager replication;
  public record Recovery(long snapshotLsn,long replayed,long tornBytes,int keys,long millis){}
  private Recovery recovery;
  public MiniKvServer(Config config){this.config=config;}
  public Recovery start()throws IOException{
    long t0=System.currentTimeMillis();
    Files.createDirectories(config.dataDir());
    Manifest manifest=Manifest.load(config.dataDir());
    // Executor needs a WAL; create it after replay knows the last LSN, but the
    // gateway needs the executor first — so replay into the store directly,
    // then wire executor+gateway, then open TCP. Recovery state is published
    // as soon as the gateway exists.
    long snapshotLsn=0;String snapshotFile=null;
    if(manifest.snapshotFile()!=null){
      Path snap=config.dataDir().resolve(manifest.snapshotFile());
      if(Files.exists(snap)){try{var loaded=Snapshotter.load(snap,store);
          snapshotLsn=loaded.lsn();snapshotFile=manifest.snapshotFile();
          Log.info("recovery","loaded "+snapshotFile+" lsn="+snapshotLsn+" keys="+loaded.keys());
        }catch(IOException e){Log.warn("recovery","snapshot unusable ("+e.getMessage()+") — replaying full WAL");store.clear();}}}
    // temporary executor-less replay applier via a throwaway executor is avoided:
    // apply records with a small inline applier mirroring CommandExecutor.applyReplay
    final long after=snapshotLsn;
    WalReader.Result result=WalReader.replay(config.dataDir(),after,r->replayApplier(r));
    int startSeq=Math.max(result.lastSegmentSeq(),1);
    if(result.lastSegmentSeq()==0)startSeq=Math.max(manifest.nextSegment()-1,1);
    wal=new WalWriter(config.dataDir(),config.fsync(),config.segmentMaxBytes(),stats,startSeq,result.maxLsn());
    executor=new CommandExecutor(store,wal,stats,config.dataDir(),config.snapshotOps(),snapshotLsn,snapshotFile);
    executor.setPassword(config.password());
    executor.setMemoryLimits(config.maxMemory(),config.eviction());
    if(config.clusterEnabled())
      executor.setCluster(ClusterSlots.parse(config.clusterNodes(),config.clusterSelf()));
    replication=new ReplicationManager(executor);
    replication.setPassword(config.password());
    executor.setReplication(replication);
    gateway=new MetricsGateway(config.wsPort(),store,executor,stats,config.dataDir());
    gateway.setPassword(config.password());
    gateway.start();
    long ms=System.currentTimeMillis()-t0;
    recovery=new Recovery(snapshotLsn,result.replayed(),result.tornBytes(),store.size(),ms);
    gateway.setRecovery(new MetricsGateway.RecoveryState("online",result.replayed(),result.replayed(),100));
    Log.info("recovery","replayed "+result.replayed()+" records, "+store.size()+" keys restored in "+ms+"ms"
      +(result.tornBytes()>0?" (torn tail truncated: "+result.tornBytes()+" bytes)":""));
    seedDemoIfRequested();
    sweeper=new ExpirySweeper(store);
    tcp=new TcpServer(config.port(),executor,stats);
    if(config.tlsEnabled())tcp.setTls(config.tlsKeystore(),config.tlsPassword());
    tcp.setReplication(replication);tcp.start();
    if(config.replicaOf()!=null&&!config.replicaOf().isBlank()){
      String[] hp=config.replicaOf().split(":");
      replication.replicaOf(hp[0],Integer.parseInt(hp[1]));}
    Log.info("minikv","ready: tcp :"+tcp.port()+" gateway :"+gateway.port()+" data="+config.dataDir()
      +" fsync="+config.fsync().name().toLowerCase());
    return recovery;}
  /** Optional demo seed (MINIKV_SEED_DEMO=true): writes sample keys through
   *  the normal WAL path, only when the store recovered empty. Off by default. */
  private void seedDemoIfRequested(){
    if(!"true".equalsIgnoreCase(System.getenv("MINIKV_SEED_DEMO"))||store.size()>0)return;
    String[][] seed={{"SET","user:1","alice"},{"SET","user:2","bob"},
      {"SET","session:9f2","active","EX","3600"},{"SET","cart:204","3 items"},
      {"SET","rate:ip:10.0.0.4","42"},{"SET","lock:job:77","worker-3","EX","300"},
      {"SET","feature:dark","on"}};
    for(String[] c:seed)executor.execute(java.util.List.of(c));
    Log.info("minikv","seeded "+seed.length+" demo keys (MINIKV_SEED_DEMO=true)");}
  /** Replay before the executor exists: apply via a throwaway executor
   *  sharing the store (null WAL — applyReplay never appends). */
  private CommandExecutor replayExecutor;
  private void replayApplier(WalRecord r){
    if(replayExecutor==null)
      replayExecutor=new CommandExecutor(store,null,stats,config.dataDir(),0,0,null);
    replayExecutor.applyReplay(r);}
  public int tcpPort(){return tcp.port();}
  public int gatewayPort(){return gateway.port();}
  public CommandExecutor executor(){return executor;}
  public Store store(){return store;}
  public ReplicationManager replication(){return replication;}
  public Recovery recovery(){return recovery;}
  @Override public void close(){
    if(replication!=null)replication.close();if(tcp!=null)tcp.close();if(gateway!=null)gateway.close();
    if(sweeper!=null)sweeper.close();if(wal!=null)wal.close();}
}
