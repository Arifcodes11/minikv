package dev.arif.minikv;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.core.*;
import dev.arif.minikv.net.TcpServer;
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
  private TcpServer tcp;private ExpirySweeper sweeper;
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
    WalReader.Result result=WalReader.replay(config.dataDir(),after,r->applyReplay(r));
    int startSeq=Math.max(result.lastSegmentSeq(),1);
    if(result.lastSegmentSeq()==0)startSeq=Math.max(manifest.nextSegment()-1,1);
    wal=new WalWriter(config.dataDir(),config.fsync(),config.segmentMaxBytes(),stats,startSeq,result.maxLsn());
    executor=new CommandExecutor(store,wal,stats,config.dataDir(),config.snapshotOps(),snapshotLsn,snapshotFile);
    gateway=new MetricsGateway(config.wsPort(),store,executor,stats,config.dataDir());
    gateway.start();
    long ms=System.currentTimeMillis()-t0;
    recovery=new Recovery(snapshotLsn,result.replayed(),result.tornBytes(),store.size(),ms);
    gateway.setRecovery(new MetricsGateway.RecoveryState("online",result.replayed(),result.replayed(),100));
    Log.info("recovery","replayed "+result.replayed()+" records, "+store.size()+" keys restored in "+ms+"ms"
      +(result.tornBytes()>0?" (torn tail truncated: "+result.tornBytes()+" bytes)":""));
    seedDemoIfRequested();
    sweeper=new ExpirySweeper(store);
    tcp=new TcpServer(config.port(),executor,stats);tcp.start();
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
  private void applyReplay(WalRecord r){
    // Same semantics as CommandExecutor.applyReplay; kept here so recovery can
    // run before the WAL writer exists. Executor method is used in tests.
    switch(r.op()){
      case SET->{var b=java.nio.ByteBuffer.wrap(r.payload());long exp=b.getLong();
        String v=new String(r.payload(),8,r.payload().length-8,java.nio.charset.StandardCharsets.UTF_8);
        if(exp==0||exp>System.currentTimeMillis())store.put(r.key(),v,exp,Store.Type.STRING);}
      case DEL->store.remove(r.key());
      case INCR->{long d=java.nio.ByteBuffer.wrap(r.payload()).getLong();
        Store.Entry e=store.get(r.key());long cur=0;
        if(e!=null)try{cur=Long.parseLong(e.value().trim());}catch(NumberFormatException ignored){}
        store.put(r.key(),Long.toString(cur+d),e==null?0:e.expireAtMillis(),Store.Type.COUNTER);}
      case EXPIRE->{long exp=java.nio.ByteBuffer.wrap(r.payload()).getLong();
        if(exp>System.currentTimeMillis())store.expire(r.key(),exp);else store.remove(r.key());}
      case FLUSHALL->store.clear();}}
  public int tcpPort(){return tcp.port();}
  public int gatewayPort(){return gateway.port();}
  public CommandExecutor executor(){return executor;}
  public Store store(){return store;}
  public Recovery recovery(){return recovery;}
  @Override public void close(){
    if(tcp!=null)tcp.close();if(gateway!=null)gateway.close();
    if(sweeper!=null)sweeper.close();if(wal!=null)wal.close();}
}
