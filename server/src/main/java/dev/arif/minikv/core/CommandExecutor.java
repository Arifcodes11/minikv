package dev.arif.minikv.core;
import dev.arif.minikv.proto.Resp;
import dev.arif.minikv.snap.Snapshotter;
import dev.arif.minikv.util.Log;
import dev.arif.minikv.wal.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
/**
 * Command execution. Writes are serialized on one lock: WAL LSN order ==
 * apply order == ack order, which makes INCR atomic and replay exact.
 * Every write: append WAL (+fsync per policy) -> apply -> reply.
 * Reads are lock-free against the ConcurrentHashMap.
 */
public final class CommandExecutor{
  public record WalEvent(long lsn,String op,String key,String detail,double fsyncMs){}
  private final Store store;private final WalWriter wal;private final Stats stats;
  private final Path dataDir;private final long snapshotOps;
  private final ReentrantLock writeLock=new ReentrantLock();
  private long opsSinceSnapshot,snapshotLsn;private String snapshotFile;
  private volatile Consumer<WalEvent> walListener=e->{};
  private volatile Runnable snapshotListener=()->{};
  public CommandExecutor(Store store,WalWriter wal,Stats stats,Path dataDir,long snapshotOps,long snapshotLsn,String snapshotFile){
    this.store=store;this.wal=wal;this.stats=stats;this.dataDir=dataDir;this.snapshotOps=snapshotOps;
    this.snapshotLsn=snapshotLsn;this.snapshotFile=snapshotFile;}
  public void onWalEvent(Consumer<WalEvent> l){walListener=l;}
  public void onSnapshot(Runnable r){snapshotListener=r;}
  public long snapshotLsn(){return snapshotLsn;}
  public String snapshotFile(){return snapshotFile;}
  public long currentLsn(){return wal.lastLsn();}

  public Resp execute(List<String> args){
    if(args.isEmpty())return Resp.err("empty command");
    stats.op();
    String cmd=args.get(0).toUpperCase(Locale.ROOT);
    try{return switch(cmd){
      case "PING"->args.size()>2?arity(cmd):new Resp.Simple(args.size()==2?args.get(1):"PONG");
      case "GET"->args.size()!=2?arity(cmd):get(args.get(1));
      case "SET"->set(args);
      case "DEL"->args.size()<2?arity(cmd):del(args);
      case "INCR"->args.size()!=2?arity(cmd):incr(args.get(1));
      case "EXPIRE"->args.size()!=3?arity(cmd):expire(args.get(1),args.get(2));
      case "TTL"->args.size()!=2?arity(cmd):ttl(args.get(1));
      case "TYPE"->args.size()!=2?arity(cmd):type(args.get(1));
      case "KEYS"->args.size()!=2?arity(cmd):new Resp.Arr(store.keysMatching(args.get(1),1000));
      case "INFO","STATS"->new Resp.Bulk(info());
      case "SNAPSHOT"->snapshotCmd();
      case "FLUSHALL"->flushAll();
      case "COMMAND"->new Resp.Arr(List.of("SET","GET","DEL","INCR","EXPIRE","PING","TTL","TYPE","KEYS","INFO","SNAPSHOT","FLUSHALL"));
      default->Resp.err("unknown command '"+args.get(0)+"'");};}
    catch(IOException e){Log.error("executor",cmd+" failed: "+e.getMessage());return Resp.err("io error: "+e.getMessage());}
    catch(IllegalArgumentException e){return Resp.err(e.getMessage());}}
  private Resp arity(String c){return Resp.err("wrong number of arguments for '"+c.toLowerCase(Locale.ROOT)+"' command");}
  private void checkKey(String k){if(k.isEmpty())throw new IllegalArgumentException("key must not be empty");
    if(k.getBytes(StandardCharsets.UTF_8).length>4096)throw new IllegalArgumentException("key too large (max 4096 bytes)");}

  private Resp get(String key){checkKey(key);Store.Entry e=store.get(key);
    return new Resp.Bulk(e==null?null:e.value());}
  private Resp ttl(String key){checkKey(key);Store.Entry e=store.get(key);
    return new Resp.Int(e==null?-2:e.ttlSeconds(System.currentTimeMillis()));}
  private Resp type(String key){checkKey(key);Store.Entry e=store.get(key);
    return new Resp.Simple(e==null?"none":e.type()==Store.Type.COUNTER?"counter":"string");}

  private Resp set(List<String> args)throws IOException{
    if(args.size()<3)return arity("SET");
    String key=args.get(1),value=args.get(2);checkKey(key);
    long expireAt=0;
    for(int i=3;i<args.size();i++){String opt=args.get(i).toUpperCase(Locale.ROOT);
      if((opt.equals("EX")||opt.equals("PX"))&&i+1<args.size()){
        long n=parseLong(args.get(++i),"expire time");
        if(n<=0)throw new IllegalArgumentException("invalid expire time");
        expireAt=System.currentTimeMillis()+(opt.equals("EX")?n*1000:n);}
      else throw new IllegalArgumentException("syntax error");}
    writeLock.lock();try{
      byte[] payload=payloadWithExpire(expireAt,value);
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.SET,key,payload);
      store.put(key,value,expireAt,Store.Type.STRING);
      afterWrite(lsn,"SET",key,value,t0);return Resp.ok();
    }finally{writeLock.unlock();}}
  private Resp del(List<String> args)throws IOException{
    writeLock.lock();try{long deleted=0;
      for(int i=1;i<args.size();i++){String key=args.get(i);checkKey(key);
        if(store.get(key)!=null){long t0=System.nanoTime();
          long lsn=wal.append(WalRecord.Op.DEL,key,new byte[0]);
          store.remove(key);deleted++;afterWrite(lsn,"DEL",key,"",t0);}}
      return new Resp.Int(deleted);
    }finally{writeLock.unlock();}}
  private Resp incr(String key)throws IOException{checkKey(key);
    writeLock.lock();try{
      Store.Entry e=store.get(key);long cur=0;
      if(e!=null){try{cur=Long.parseLong(e.value().trim());}
        catch(NumberFormatException ex){return Resp.err("value is not an integer or out of range");}}
      long next;try{next=Math.addExact(cur,1);}
      catch(ArithmeticException ex){return Resp.err("increment would overflow");}
      byte[] payload=ByteBuffer.allocate(8).putLong(1).array();
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.INCR,key,payload);
      store.put(key,Long.toString(next),e==null?0:e.expireAtMillis(),Store.Type.COUNTER);
      afterWrite(lsn,"INCR",key,Long.toString(next),t0);
      return new Resp.Int(next);
    }finally{writeLock.unlock();}}
  private Resp expire(String key,String secs)throws IOException{checkKey(key);
    long n=parseLong(secs,"expire time");
    writeLock.lock();try{
      if(store.get(key)==null)return new Resp.Int(0);
      long expireAt=System.currentTimeMillis()+n*1000;
      byte[] payload=ByteBuffer.allocate(8).putLong(expireAt).array();
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.EXPIRE,key,payload);
      store.expire(key,expireAt);
      afterWrite(lsn,"EXPIRE",key,n+"s",t0);
      return new Resp.Int(1);
    }finally{writeLock.unlock();}}
  private Resp flushAll()throws IOException{
    writeLock.lock();try{long t0=System.nanoTime();
      long lsn=wal.append(WalRecord.Op.FLUSHALL,"",new byte[0]);
      store.clear();afterWrite(lsn,"FLUSHALL","","",t0);return Resp.ok();
    }finally{writeLock.unlock();}}
  private Resp snapshotCmd()throws IOException{
    writeLock.lock();try{doSnapshot();return Resp.ok();}finally{writeLock.unlock();}}
  private long parseLong(String s,String what){try{return Long.parseLong(s);}
    catch(NumberFormatException e){throw new IllegalArgumentException(what+" is not an integer");}}
  static byte[] payloadWithExpire(long expireAt,String value){
    byte[] v=value.getBytes(StandardCharsets.UTF_8);
    ByteBuffer b=ByteBuffer.allocate(8+v.length);b.putLong(expireAt);b.put(v);return b.array();}

  /** Apply a replayed record (no WAL append, no ack). */
  public void applyReplay(WalRecord r){
    switch(r.op()){
      case SET->{ByteBuffer b=ByteBuffer.wrap(r.payload());long exp=b.getLong();
        String v=new String(r.payload(),8,r.payload().length-8,StandardCharsets.UTF_8);
        if(exp==0||exp>System.currentTimeMillis())store.put(r.key(),v,exp,Store.Type.STRING);}
      case DEL->store.remove(r.key());
      case INCR->{long delta=ByteBuffer.wrap(r.payload()).getLong();
        Store.Entry e=store.get(r.key());long cur=0;
        if(e!=null)try{cur=Long.parseLong(e.value().trim());}catch(NumberFormatException ignored){}
        store.put(r.key(),Long.toString(cur+delta),e==null?0:e.expireAtMillis(),Store.Type.COUNTER);}
      case EXPIRE->{long exp=ByteBuffer.wrap(r.payload()).getLong();
        if(exp>System.currentTimeMillis())store.expire(r.key(),exp);else store.remove(r.key());}
      case FLUSHALL->store.clear();}}

  private void afterWrite(long lsn,String op,String key,String detail,long t0)throws IOException{
    stats.writes.incrementAndGet();
    walListener.accept(new WalEvent(lsn,op,key,detail,(System.nanoTime()-t0)/1e6));
    if(snapshotOps>0&&++opsSinceSnapshot>=snapshotOps)doSnapshot();}
  /** Caller holds writeLock. Snapshot, rotate WAL, delete covered segments. */
  public void doSnapshot()throws IOException{
    long lsn=wal.lastLsn();
    Path snap=Snapshotter.write(dataDir,store.snapshotView(),lsn);
    wal.rotate();
    snapshotLsn=lsn;snapshotFile=snap.getFileName().toString();opsSinceSnapshot=0;
    new Manifest(snapshotFile,snapshotLsn,wal.segmentSeq()+1).save(dataDir);
    // delete covered sealed segments + older snapshots
    for(var e:WalReader.segmentMaxLsn(dataDir).entrySet())
      if(e.getKey()!=wal.segmentSeq()&&e.getValue()<=lsn)
        Files.deleteIfExists(dataDir.resolve(WalWriter.segmentName(e.getKey())));
    for(Path p:Snapshotter.snapshots(dataDir))
      if(!p.getFileName().toString().equals(snapshotFile))Files.deleteIfExists(p);
    Manifest.fsyncDir(dataDir);snapshotListener.run();}
  public String info(){
    return "# Server\r\nminikv_version:0.1.0\r\nuptime_seconds:"+stats.uptimeSeconds()
      +"\r\n# Stats\r\nops_total:"+stats.ops.get()+"\r\nops_per_sec:"+stats.opsPerSec()
      +"\r\nconnections:"+stats.connections.get()+"\r\nfsync_p50_ms:"+String.format("%.3f",stats.fsyncP50())
      +"\r\n# Keyspace\r\nkeys:"+store.size()
      +"\r\n# Persistence\r\ncurrent_lsn:"+wal.lastLsn()+"\r\nsnapshot_lsn:"+snapshotLsn
      +"\r\nwal_bytes:"+wal.totalBytes()+"\r\nactive_segment:"+wal.activeFile().getFileName()+"\r\n";}
}
