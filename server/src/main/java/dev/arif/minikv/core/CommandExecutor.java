package dev.arif.minikv.core;
import dev.arif.minikv.cluster.ClusterSlots;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.proto.Resp;
import dev.arif.minikv.snap.Snapshotter;
import dev.arif.minikv.util.Log;
import dev.arif.minikv.wal.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
/**
 * Command execution. Writes are serialized on one lock: WAL LSN order ==
 * apply order == ack order, which makes INCR atomic and replay exact.
 * Every write: append WAL (+fsync per policy) -> apply -> reply.
 * Reads are lock-free against the ConcurrentHashMap (collections are
 * copied under the write lock before being returned).
 */
public final class CommandExecutor{
  public record WalEvent(long lsn,String op,String key,String detail,double fsyncMs){}
  /** Replication control, implemented by repl/ReplicationManager. */
  public interface ReplicationControl{
    Resp replicaOf(String host,int port); // host null = REPLICAOF NO ONE
    String role();long offset();String leader();}
  private static final Set<String> WRITE_CMDS=Set.of("SET","DEL","INCR","EXPIRE","FLUSHALL",
    "HSET","HDEL","LPUSH","RPUSH","LPOP","RPOP","SADD","SREM","SNAPSHOT","BGREWRITEAOF");
  private static final Set<String> KEY_CMDS=Set.of("GET","SET","DEL","INCR","EXPIRE","TTL","TYPE",
    "HSET","HGET","HDEL","HGETALL","HLEN","LPUSH","RPUSH","LPOP","RPOP","LRANGE","LLEN",
    "SADD","SREM","SMEMBERS","SCARD","SISMEMBER");
  private final Store store;private final WalWriter wal;private final Stats stats;
  private final Path dataDir;private final long snapshotOps;
  private final ReentrantLock writeLock=new ReentrantLock();
  private long opsSinceSnapshot,snapshotLsn;private String snapshotFile;
  private volatile Consumer<WalEvent> walListener=e->{};
  private volatile Consumer<WalRecord> recordListener=r->{};
  private volatile Runnable snapshotListener=()->{};
  private volatile String password;private final PubSub pubSub=new PubSub();
  private volatile ClusterSlots cluster;
  private volatile long maxMemory;private volatile Config.EvictionPolicy eviction=Config.EvictionPolicy.ALLKEYS_LRU;
  private volatile ReplicationControl replication;
  public CommandExecutor(Store store,WalWriter wal,Stats stats,Path dataDir,long snapshotOps,long snapshotLsn,String snapshotFile){
    this.store=store;this.wal=wal;this.stats=stats;this.dataDir=dataDir;this.snapshotOps=snapshotOps;
    this.snapshotLsn=snapshotLsn;this.snapshotFile=snapshotFile;}
  public void onWalEvent(Consumer<WalEvent> l){walListener=l;}
  public void onRecord(Consumer<WalRecord> l){recordListener=l;}
  public void onSnapshot(Runnable r){snapshotListener=r;}
  public void setPassword(String p){password=(p==null||p.isEmpty())?null:p;}
  public boolean authEnabled(){return password!=null;}
  public PubSub pubSub(){return pubSub;}
  public void setCluster(ClusterSlots c){cluster=c;}
  public ClusterSlots cluster(){return cluster;}
  public void setMemoryLimits(long max,Config.EvictionPolicy policy){maxMemory=max;eviction=policy;}
  public void setReplication(ReplicationControl r){replication=r;}
  public boolean isReplica(){return replication!=null&&"replica".equals(replication.role());}
  public long snapshotLsn(){return snapshotLsn;}
  public String snapshotFile(){return snapshotFile;}
  public long currentLsn(){return wal.lastLsn();}
  public Store store(){return store;}

  public Resp execute(List<String> args){return execute(args,Session.trusted());}
  public Resp execute(List<String> args,Session session){
    if(args.isEmpty())return Resp.err("empty command");
    stats.op();
    String cmd=args.get(0).toUpperCase(Locale.ROOT);
    try{
      if(cmd.equals("AUTH"))return auth(args,session);
      if(password!=null&&!session.authenticated())
        return Resp.coded("NOAUTH","Authentication required.");
      if(isReplica()&&WRITE_CMDS.contains(cmd))
        return Resp.coded("READONLY","You can't write against a read only replica.");
      if(cluster!=null&&KEY_CMDS.contains(cmd)&&args.size()>=2){
        int slot=ClusterSlots.keySlot(args.get(1));
        if(!cluster.self().owns(slot)){var owner=cluster.owner(slot);
          if(owner!=null)return Resp.coded("MOVED",slot+" "+owner.addr());}}
      return switch(cmd){
        case "PING"->args.size()>2?arity(cmd):new Resp.Simple(args.size()==2?args.get(1):"PONG");
        case "GET"->args.size()!=2?arity(cmd):get(args.get(1));
        case "SET"->set(args);
        case "DEL"->args.size()<2?arity(cmd):del(args);
        case "INCR"->args.size()!=2?arity(cmd):incr(args.get(1));
        case "EXPIRE"->args.size()!=3?arity(cmd):expire(args.get(1),args.get(2));
        case "TTL"->args.size()!=2?arity(cmd):ttl(args.get(1));
        case "TYPE"->args.size()!=2?arity(cmd):type(args.get(1));
        case "KEYS"->args.size()!=2?arity(cmd):new Resp.Arr(store.keysMatching(args.get(1),1000));
        case "SCAN"->scan(args);
        case "HSET"->hset(args);
        case "HGET"->args.size()!=3?arity(cmd):hget(args.get(1),args.get(2));
        case "HDEL"->args.size()<3?arity(cmd):hdel(args);
        case "HGETALL"->args.size()!=2?arity(cmd):hgetall(args.get(1));
        case "HLEN"->args.size()!=2?arity(cmd):collLen(args.get(1),Store.Type.HASH);
        case "LPUSH"->push(args,true);
        case "RPUSH"->push(args,false);
        case "LPOP"->pop(args,true);
        case "RPOP"->pop(args,false);
        case "LRANGE"->args.size()!=4?arity(cmd):lrange(args);
        case "LLEN"->args.size()!=2?arity(cmd):collLen(args.get(1),Store.Type.LIST);
        case "SADD"->sadd(args);
        case "SREM"->args.size()<3?arity(cmd):srem(args);
        case "SMEMBERS"->args.size()!=2?arity(cmd):smembers(args.get(1));
        case "SCARD"->args.size()!=2?arity(cmd):collLen(args.get(1),Store.Type.SET);
        case "SISMEMBER"->args.size()!=3?arity(cmd):sismember(args.get(1),args.get(2));
        case "SUBSCRIBE"->subscribe(args,session,true);
        case "UNSUBSCRIBE"->subscribe(args,session,false);
        case "PUBLISH"->args.size()!=3?arity(cmd):new Resp.Int(pubSub.publish(args.get(1),args.get(2)));
        case "CLUSTER"->clusterCmd(args);
        case "REPLICAOF"->replicaOf(args);
        case "INFO","STATS"->new Resp.Bulk(info());
        case "SNAPSHOT","BGREWRITEAOF"->snapshotCmd();
        case "FLUSHALL"->flushAll();
        case "COMMAND"->new Resp.Arr(COMMANDS);
        default->Resp.err("unknown command '"+args.get(0)+"'");};}
    catch(IOException e){Log.error("executor",cmd+" failed: "+e.getMessage());return Resp.err("io error: "+e.getMessage());}
    catch(IllegalArgumentException e){return Resp.err(e.getMessage());}}
  public static final List<String> COMMANDS=List.of("AUTH","PING","SET","GET","DEL","INCR","EXPIRE",
    "TTL","TYPE","KEYS","SCAN","HSET","HGET","HDEL","HGETALL","HLEN","LPUSH","RPUSH","LPOP","RPOP",
    "LRANGE","LLEN","SADD","SREM","SMEMBERS","SCARD","SISMEMBER","SUBSCRIBE","UNSUBSCRIBE","PUBLISH",
    "CLUSTER","REPLICAOF","INFO","SNAPSHOT","BGREWRITEAOF","FLUSHALL","COMMAND");
  private Resp arity(String c){return Resp.err("wrong number of arguments for '"+c.toLowerCase(Locale.ROOT)+"' command");}
  private Resp wrongType(){return Resp.coded("WRONGTYPE",
    "Operation against a key holding the wrong kind of value");}
  private void checkKey(String k){if(k.isEmpty())throw new IllegalArgumentException("key must not be empty");
    if(k.getBytes(StandardCharsets.UTF_8).length>4096)throw new IllegalArgumentException("key too large (max 4096 bytes)");}

  private Resp auth(List<String> args,Session session){
    if(args.size()!=2)return arity("AUTH");
    if(password==null)return Resp.err("AUTH <password> called without any password configured");
    boolean ok=MessageDigest.isEqual(password.getBytes(StandardCharsets.UTF_8),
      args.get(1).getBytes(StandardCharsets.UTF_8));
    if(!ok)return Resp.coded("WRONGPASS","invalid username-password pair or user is disabled.");
    session.setAuthenticated(true);return Resp.ok();}

  private Resp get(String key){checkKey(key);Store.Entry e=store.get(key);
    if(e!=null&&e.type()!=Store.Type.STRING&&e.type()!=Store.Type.COUNTER)return wrongType();
    return new Resp.Bulk(e==null?null:e.value());}
  private Resp ttl(String key){checkKey(key);Store.Entry e=store.get(key);
    return new Resp.Int(e==null?-2:e.ttlSeconds(System.currentTimeMillis()));}
  private Resp type(String key){checkKey(key);Store.Entry e=store.get(key);
    return new Resp.Simple(e==null?"none":e.type().wire());}

  /** SCAN cursor [MATCH pattern] [COUNT n] over the sorted key snapshot. */
  private Resp scan(List<String> args){
    if(args.size()<2)return arity("SCAN");
    long cursor=parseLong(args.get(1),"cursor");
    if(cursor<0)throw new IllegalArgumentException("invalid cursor");
    String pattern="*";int count=10;
    for(int i=2;i<args.size();i++){String opt=args.get(i).toUpperCase(Locale.ROOT);
      if(opt.equals("MATCH")&&i+1<args.size())pattern=args.get(++i);
      else if(opt.equals("COUNT")&&i+1<args.size()){
        long n=parseLong(args.get(++i),"count");
        if(n<=0||n>10000)throw new IllegalArgumentException("COUNT must be 1..10000");
        count=(int)n;}
      else throw new IllegalArgumentException("syntax error");}
    List<String> keys=store.sortedKeys();
    List<String> out=new ArrayList<>();long i=cursor;
    while(i<keys.size()&&out.size()<count){
      String k=keys.get((int)i);i++;
      if(Store.globMatch(pattern,k))out.add(k);}
    long next=i>=keys.size()?0:i;
    return new Resp.Nested(List.of(new Resp.Bulk(Long.toString(next)),new Resp.Arr(out)));}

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
    Resp oom=checkNoEviction();if(oom!=null)return oom;
    writeLock.lock();try{
      byte[] payload=payloadWithExpire(expireAt,value);
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.SET,key,payload);
      store.put(key,value,expireAt,Store.Type.STRING);
      afterWrite(lsn,WalRecord.Op.SET,key,payload,value,t0);evictIfNeeded(key);return Resp.ok();
    }finally{writeLock.unlock();}}
  private Resp del(List<String> args)throws IOException{
    writeLock.lock();try{long deleted=0;
      for(int i=1;i<args.size();i++){String key=args.get(i);checkKey(key);
        if(store.peek(key)!=null){long t0=System.nanoTime();
          long lsn=wal.append(WalRecord.Op.DEL,key,new byte[0]);
          store.remove(key);deleted++;afterWrite(lsn,WalRecord.Op.DEL,key,new byte[0],"",t0);}}
      return new Resp.Int(deleted);
    }finally{writeLock.unlock();}}
  private Resp incr(String key)throws IOException{checkKey(key);
    writeLock.lock();try{
      Store.Entry e=store.peek(key);long cur=0;
      if(e!=null){if(e.type()!=Store.Type.STRING&&e.type()!=Store.Type.COUNTER)return wrongType();
        try{cur=Long.parseLong(e.value().trim());}
        catch(NumberFormatException ex){return Resp.err("value is not an integer or out of range");}}
      long next;try{next=Math.addExact(cur,1);}
      catch(ArithmeticException ex){return Resp.err("increment would overflow");}
      byte[] payload=ByteBuffer.allocate(8).putLong(1).array();
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.INCR,key,payload);
      store.put(key,Long.toString(next),e==null?0:e.expireAtMillis(),Store.Type.COUNTER);
      afterWrite(lsn,WalRecord.Op.INCR,key,payload,Long.toString(next),t0);
      return new Resp.Int(next);
    }finally{writeLock.unlock();}}
  private Resp expire(String key,String secs)throws IOException{checkKey(key);
    long n=parseLong(secs,"expire time");
    writeLock.lock();try{
      if(store.peek(key)==null)return new Resp.Int(0);
      long expireAt=System.currentTimeMillis()+n*1000;
      byte[] payload=ByteBuffer.allocate(8).putLong(expireAt).array();
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.EXPIRE,key,payload);
      store.expire(key,expireAt);
      afterWrite(lsn,WalRecord.Op.EXPIRE,key,payload,n+"s",t0);
      return new Resp.Int(1);
    }finally{writeLock.unlock();}}
  private Resp flushAll()throws IOException{
    writeLock.lock();try{long t0=System.nanoTime();
      long lsn=wal.append(WalRecord.Op.FLUSHALL,"",new byte[0]);
      store.clear();afterWrite(lsn,WalRecord.Op.FLUSHALL,"",new byte[0],"",t0);return Resp.ok();
    }finally{writeLock.unlock();}}
  private Resp snapshotCmd()throws IOException{
    writeLock.lock();try{doSnapshot();return Resp.ok();}finally{writeLock.unlock();}}

  // ---- hashes ----
  @SuppressWarnings("unchecked")
  private Map<String,String> hashOf(String key,boolean create){
    Store.Entry e=store.peek(key);
    if(e==null){if(!create)return null;
      Map<String,String> m=new LinkedHashMap<>();store.put(key,m,0,Store.Type.HASH);return m;}
    if(e.type()!=Store.Type.HASH)return null;
    return (Map<String,String>)e.raw();}
  private Resp hset(List<String> args)throws IOException{
    if(args.size()<4||args.size()%2!=0)return arity("HSET");
    String key=args.get(1);checkKey(key);
    Store.Entry e=store.peek(key);
    if(e!=null&&e.type()!=Store.Type.HASH)return wrongType();
    Resp oom=checkNoEviction();if(oom!=null)return oom;
    writeLock.lock();try{
      List<String> pairs=args.subList(2,args.size());
      byte[] payload=Payloads.strings(pairs);
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.HSET,key,payload);
      Map<String,String> m=hashOf(key,true);long added=0;
      for(int i=0;i<pairs.size();i+=2)if(m.put(pairs.get(i),pairs.get(i+1))==null)added++;
      afterWrite(lsn,WalRecord.Op.HSET,key,payload,pairs.get(0),t0);evictIfNeeded(key);
      return new Resp.Int(added);
    }finally{writeLock.unlock();}}
  private Resp hget(String key,String field){checkKey(key);
    writeLock.lock();try{Store.Entry e=store.get(key);if(e==null)return new Resp.Bulk(null);
      if(e.type()!=Store.Type.HASH)return wrongType();
      return new Resp.Bulk(hashOf(key,false).get(field));
    }finally{writeLock.unlock();}}
  private Resp hdel(List<String> args)throws IOException{
    String key=args.get(1);checkKey(key);
    Store.Entry e=store.peek(key);
    if(e!=null&&e.type()!=Store.Type.HASH)return wrongType();
    writeLock.lock();try{
      List<String> fields=args.subList(2,args.size());
      byte[] payload=Payloads.strings(fields);
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.HDEL,key,payload);
      Map<String,String> m=hashOf(key,false);long removed=0;
      if(m!=null){for(String f:fields)if(m.remove(f)!=null)removed++;
        if(m.isEmpty())store.remove(key);}
      afterWrite(lsn,WalRecord.Op.HDEL,key,payload,"",t0);
      return new Resp.Int(removed);
    }finally{writeLock.unlock();}}
  private Resp hgetall(String key){checkKey(key);
    writeLock.lock();try{Store.Entry e=store.get(key);if(e==null)return new Resp.Arr(List.of());
      if(e.type()!=Store.Type.HASH)return wrongType();
      List<String> out=new ArrayList<>();
      hashOf(key,false).forEach((f,v)->{out.add(f);out.add(v);});
      return new Resp.Arr(out);
    }finally{writeLock.unlock();}}

  // ---- lists ----
  @SuppressWarnings("unchecked")
  private ArrayDeque<String> listOf(String key,boolean create){
    Store.Entry e=store.peek(key);
    if(e==null){if(!create)return null;
      ArrayDeque<String> d=new ArrayDeque<>();store.put(key,d,0,Store.Type.LIST);return d;}
    if(e.type()!=Store.Type.LIST)return null;
    return (ArrayDeque<String>)e.raw();}
  private Resp push(List<String> args,boolean left)throws IOException{
    if(args.size()<3)return arity(left?"LPUSH":"RPUSH");
    String key=args.get(1);checkKey(key);
    Store.Entry e=store.peek(key);
    if(e!=null&&e.type()!=Store.Type.LIST)return wrongType();
    Resp oom=checkNoEviction();if(oom!=null)return oom;
    writeLock.lock();try{
      List<String> vals=args.subList(2,args.size());
      byte[] payload=Payloads.strings(vals);
      WalRecord.Op op=left?WalRecord.Op.LPUSH:WalRecord.Op.RPUSH;
      long t0=System.nanoTime();long lsn=wal.append(op,key,payload);
      ArrayDeque<String> d=listOf(key,true);
      for(String v:vals)if(left)d.addFirst(v);else d.addLast(v);
      afterWrite(lsn,op,key,payload,vals.get(0),t0);evictIfNeeded(key);
      return new Resp.Int(d.size());
    }finally{writeLock.unlock();}}
  private Resp pop(List<String> args,boolean left)throws IOException{
    if(args.size()!=2)return arity(left?"LPOP":"RPOP");
    String key=args.get(1);checkKey(key);
    Store.Entry e=store.peek(key);
    if(e!=null&&e.type()!=Store.Type.LIST)return wrongType();
    writeLock.lock();try{
      if(store.peek(key)==null)return new Resp.Bulk(null);
      WalRecord.Op op=left?WalRecord.Op.LPOP:WalRecord.Op.RPOP;
      long t0=System.nanoTime();long lsn=wal.append(op,key,new byte[0]);
      ArrayDeque<String> d=listOf(key,false);
      String v=d==null?null:(left?d.pollFirst():d.pollLast());
      if(d!=null&&d.isEmpty())store.remove(key);
      afterWrite(lsn,op,key,new byte[0],v==null?"":v,t0);
      return new Resp.Bulk(v);
    }finally{writeLock.unlock();}}
  private Resp lrange(List<String> args){
    String key=args.get(1);checkKey(key);
    long start=parseLong(args.get(2),"start"),stop=parseLong(args.get(3),"stop");
    writeLock.lock();try{Store.Entry e=store.get(key);if(e==null)return new Resp.Arr(List.of());
      if(e.type()!=Store.Type.LIST)return wrongType();
      List<String> all=new ArrayList<>(listOf(key,false));int n=all.size();
      int s=(int)(start<0?n+start:start),t=(int)(stop<0?n+stop:stop);
      s=Math.max(s,0);t=Math.min(t,n-1);
      if(s>t||s>=n)return new Resp.Arr(List.of());
      return new Resp.Arr(all.subList(s,t+1));
    }finally{writeLock.unlock();}}

  // ---- sets ----
  @SuppressWarnings("unchecked")
  private LinkedHashSet<String> setOf(String key,boolean create){
    Store.Entry e=store.peek(key);
    if(e==null){if(!create)return null;
      LinkedHashSet<String> s=new LinkedHashSet<>();store.put(key,s,0,Store.Type.SET);return s;}
    if(e.type()!=Store.Type.SET)return null;
    return (LinkedHashSet<String>)e.raw();}
  private Resp sadd(List<String> args)throws IOException{
    if(args.size()<3)return arity("SADD");
    String key=args.get(1);checkKey(key);
    Store.Entry e=store.peek(key);
    if(e!=null&&e.type()!=Store.Type.SET)return wrongType();
    Resp oom=checkNoEviction();if(oom!=null)return oom;
    writeLock.lock();try{
      List<String> vals=args.subList(2,args.size());
      byte[] payload=Payloads.strings(vals);
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.SADD,key,payload);
      LinkedHashSet<String> s=setOf(key,true);long added=0;
      for(String v:vals)if(s.add(v))added++;
      afterWrite(lsn,WalRecord.Op.SADD,key,payload,vals.get(0),t0);evictIfNeeded(key);
      return new Resp.Int(added);
    }finally{writeLock.unlock();}}
  private Resp srem(List<String> args)throws IOException{
    String key=args.get(1);checkKey(key);
    Store.Entry e=store.peek(key);
    if(e!=null&&e.type()!=Store.Type.SET)return wrongType();
    writeLock.lock();try{
      List<String> vals=args.subList(2,args.size());
      byte[] payload=Payloads.strings(vals);
      long t0=System.nanoTime();long lsn=wal.append(WalRecord.Op.SREM,key,payload);
      LinkedHashSet<String> s=setOf(key,false);long removed=0;
      if(s!=null){for(String v:vals)if(s.remove(v))removed++;
        if(s.isEmpty())store.remove(key);}
      afterWrite(lsn,WalRecord.Op.SREM,key,payload,"",t0);
      return new Resp.Int(removed);
    }finally{writeLock.unlock();}}
  private Resp smembers(String key){checkKey(key);
    writeLock.lock();try{Store.Entry e=store.get(key);if(e==null)return new Resp.Arr(List.of());
      if(e.type()!=Store.Type.SET)return wrongType();
      return new Resp.Arr(new ArrayList<>(setOf(key,false)));
    }finally{writeLock.unlock();}}
  private Resp sismember(String key,String member){checkKey(key);
    writeLock.lock();try{Store.Entry e=store.get(key);if(e==null)return new Resp.Int(0);
      if(e.type()!=Store.Type.SET)return wrongType();
      return new Resp.Int(setOf(key,false).contains(member)?1:0);
    }finally{writeLock.unlock();}}
  private Resp collLen(String key,Store.Type type){checkKey(key);
    writeLock.lock();try{Store.Entry e=store.get(key);if(e==null)return new Resp.Int(0);
      if(e.type()!=type)return wrongType();
      return new Resp.Int(((Collection<?>)(
        e.raw() instanceof Map<?,?> m?m.keySet():(Collection<?>)e.raw())).size());
    }finally{writeLock.unlock();}}

  // ---- pub/sub ----
  private Resp subscribe(List<String> args,Session session,boolean sub){
    if(sub&&args.size()<2)return arity("SUBSCRIBE");
    List<String> chans=sub?args.subList(1,args.size())
      :(args.size()>=2?args.subList(1,args.size()):List.copyOf(session.channels()));
    Resp last=new Resp.Nested(List.of(new Resp.Bulk(sub?"subscribe":"unsubscribe"),
      new Resp.Bulk(""),new Resp.Int(session.channels().size())));
    for(int i=0;i<chans.size();i++){String ch=chans.get(i);
      int count;
      if(sub){session.channels().add(ch);count=pubSub.subscribe(session,ch);}
      else{session.channels().remove(ch);count=pubSub.unsubscribe(session,ch);}
      last=new Resp.Nested(List.of(new Resp.Bulk(sub?"subscribe":"unsubscribe"),
        new Resp.Bulk(ch),new Resp.Int(count)));
      if(i<chans.size()-1)session.push(last);} // last one is the direct reply
    return last;}

  // ---- cluster / replication ----
  private Resp clusterCmd(List<String> args){
    if(args.size()<2)return arity("CLUSTER");
    String sub=args.get(1).toUpperCase(Locale.ROOT);
    if(cluster==null)return Resp.err("cluster mode is not enabled on this node");
    return switch(sub){
      case "KEYSLOT"->args.size()!=3?arity("CLUSTER KEYSLOT")
        :new Resp.Int(ClusterSlots.keySlot(args.get(2)));
      case "INFO"->new Resp.Bulk("cluster_enabled:1\r\ncluster_state:ok\r\n"
        +"cluster_slots_assigned:16384\r\ncluster_known_nodes:"+cluster.nodes().size()
        +"\r\ncluster_self:"+cluster.self().id()+"\r\n");
      case "NODES"->{StringBuilder b=new StringBuilder();
        for(var n:cluster.nodes())b.append(n.id()).append(' ').append(n.addr())
          .append(n.id().equals(cluster.self().id())?" myself,master":" master")
          .append(" connected ").append(n.start()).append('-').append(n.end()).append('\n');
        yield new Resp.Bulk(b.toString());}
      default->Resp.err("unknown CLUSTER subcommand '"+args.get(1)+"'");};}
  private Resp replicaOf(List<String> args){
    if(replication==null)return Resp.err("replication is not available on this node");
    if(args.size()==3&&args.get(1).equalsIgnoreCase("NO")&&args.get(2).equalsIgnoreCase("ONE"))
      return replication.replicaOf(null,0);
    if(args.size()!=3)return arity("REPLICAOF");
    int port;try{port=Integer.parseInt(args.get(2));}
    catch(NumberFormatException e){return Resp.err("port is not an integer");}
    return replication.replicaOf(args.get(1),port);}

  // ---- eviction ----
  private Resp checkNoEviction(){
    if(maxMemory>0&&eviction==Config.EvictionPolicy.NOEVICTION
        &&store.approxBytes()>=maxMemory)
      return Resp.coded("OOM","command not allowed when used memory > 'maxmemory'.");
    return null;}
  /** Caller holds writeLock. Evict (WAL-logged as DEL) until under cap. */
  private void evictIfNeeded(String justWritten)throws IOException{
    if(maxMemory<=0||eviction==Config.EvictionPolicy.NOEVICTION)return;
    while(store.approxBytes()>maxMemory&&store.size()>1){
      String victim=pickVictim(justWritten);
      if(victim==null)break;
      long t0=System.nanoTime();
      long lsn=wal.append(WalRecord.Op.DEL,victim,new byte[0]);
      store.remove(victim);stats.evictions.incrementAndGet();
      afterWrite(lsn,WalRecord.Op.DEL,victim,new byte[0],"evicted",t0);}}
  private String pickVictim(String exclude){
    String victim=null;long best=Long.MAX_VALUE;long now=System.currentTimeMillis();
    for(var e:store.snapshotView().entrySet()){
      if(e.getKey().equals(exclude))continue;
      long score=switch(eviction){
        case ALLKEYS_LRU->e.getValue().lastAccess();
        case ALLKEYS_LFU->e.getValue().accessCount();
        case VOLATILE_TTL->e.getValue().expireAtMillis()>0
          ?e.getValue().expireAtMillis()-now:Long.MAX_VALUE;
        case NOEVICTION->Long.MAX_VALUE;};
      if(score<best){best=score;victim=e.getKey();}}
    return best==Long.MAX_VALUE?null:victim;}

  private long parseLong(String s,String what){try{return Long.parseLong(s);}
    catch(NumberFormatException e){throw new IllegalArgumentException(what+" is not an integer");}}
  static byte[] payloadWithExpire(long expireAt,String value){
    byte[] v=value.getBytes(StandardCharsets.UTF_8);
    ByteBuffer b=ByteBuffer.allocate(8+v.length);b.putLong(expireAt);b.put(v);return b.array();}

  /** Apply a replayed/replicated record (no WAL append, no ack). */
  public void applyReplay(WalRecord r){
    writeLock.lock();try{applyRecord(r);}finally{writeLock.unlock();}}
  /** Follower path: append to own WAL, then apply. Caller: replication. */
  public void applyReplicated(WalRecord r)throws IOException{
    writeLock.lock();try{
      long t0=System.nanoTime();
      long lsn=wal.append(r.op(),r.key(),r.payload());
      applyRecord(r);
      afterWrite(lsn,r.op(),r.key(),r.payload(),"replicated",t0);
    }finally{writeLock.unlock();}}
  /** Full-sync path: replace state with leader snapshot bytes. */
  public long loadSnapshotBytes(byte[] bytes)throws IOException{
    writeLock.lock();try{
      store.clear();
      var loaded=Snapshotter.decode(bytes,store,"replication-sync");
      return loaded.lsn();
    }finally{writeLock.unlock();}}
  /** Snapshot bytes + LSN for a connecting follower (PSYNC full sync). */
  public byte[] snapshotBytes(){
    writeLock.lock();try{
      return Snapshotter.encode(store.snapshotView(),wal.lastLsn());
    }finally{writeLock.unlock();}}
  @SuppressWarnings("unchecked")
  private void applyRecord(WalRecord r){
    switch(r.op()){
      case SET->{ByteBuffer b=ByteBuffer.wrap(r.payload());long exp=b.getLong();
        String v=new String(r.payload(),8,r.payload().length-8,StandardCharsets.UTF_8);
        if(exp==0||exp>System.currentTimeMillis())store.put(r.key(),v,exp,Store.Type.STRING);}
      case DEL->store.remove(r.key());
      case INCR->{long delta=ByteBuffer.wrap(r.payload()).getLong();
        Store.Entry e=store.peek(r.key());long cur=0;long exp=0;
        if(e!=null&&(e.type()==Store.Type.STRING||e.type()==Store.Type.COUNTER)){
          exp=e.expireAtMillis();
          try{cur=Long.parseLong(e.value().trim());}catch(NumberFormatException ignored){}}
        store.put(r.key(),Long.toString(cur+delta),exp,Store.Type.COUNTER);}
      case EXPIRE->{long exp=ByteBuffer.wrap(r.payload()).getLong();
        if(exp>System.currentTimeMillis())store.expire(r.key(),exp);else store.remove(r.key());}
      case FLUSHALL->store.clear();
      case HSET->{List<String> pairs=Payloads.parseStrings(r.payload());
        Map<String,String> m=hashOf(r.key(),true);
        if(m!=null)for(int i=0;i+1<pairs.size();i+=2)m.put(pairs.get(i),pairs.get(i+1));}
      case HDEL->{Map<String,String> m=hashOf(r.key(),false);
        if(m!=null){for(String f:Payloads.parseStrings(r.payload()))m.remove(f);
          if(m.isEmpty())store.remove(r.key());}}
      case LPUSH->{ArrayDeque<String> d=listOf(r.key(),true);
        if(d!=null)for(String v:Payloads.parseStrings(r.payload()))d.addFirst(v);}
      case RPUSH->{ArrayDeque<String> d=listOf(r.key(),true);
        if(d!=null)for(String v:Payloads.parseStrings(r.payload()))d.addLast(v);}
      case LPOP->{ArrayDeque<String> d=listOf(r.key(),false);
        if(d!=null){d.pollFirst();if(d.isEmpty())store.remove(r.key());}}
      case RPOP->{ArrayDeque<String> d=listOf(r.key(),false);
        if(d!=null){d.pollLast();if(d.isEmpty())store.remove(r.key());}}
      case SADD->{LinkedHashSet<String> s=setOf(r.key(),true);
        if(s!=null)s.addAll(Payloads.parseStrings(r.payload()));}
      case SREM->{LinkedHashSet<String> s=setOf(r.key(),false);
        if(s!=null){for(String v:Payloads.parseStrings(r.payload()))s.remove(v);
          if(s.isEmpty())store.remove(r.key());}}}}

  private void afterWrite(long lsn,WalRecord.Op op,String key,byte[] payload,String detail,long t0)throws IOException{
    stats.writes.incrementAndGet();
    walListener.accept(new WalEvent(lsn,op.name(),key,detail,(System.nanoTime()-t0)/1e6));
    recordListener.accept(new WalRecord(lsn,op,key,payload));
    if(snapshotOps>0&&++opsSinceSnapshot>=snapshotOps)doSnapshot();}
  /** Caller holds writeLock. Snapshot, rotate WAL, delete covered segments.
   *  BGREWRITEAOF is this same compaction: snapshot + truncate covered WAL. */
  public void doSnapshot()throws IOException{
    long lsn=wal.lastLsn();
    Path snap=Snapshotter.write(dataDir,store.snapshotView(),lsn);
    wal.rotate();
    snapshotLsn=lsn;snapshotFile=snap.getFileName().toString();opsSinceSnapshot=0;
    new Manifest(snapshotFile,snapshotLsn,wal.segmentSeq()+1).save(dataDir);
    for(var e:WalReader.segmentMaxLsn(dataDir).entrySet())
      if(e.getKey()!=wal.segmentSeq()&&e.getValue()<=lsn)
        Files.deleteIfExists(dataDir.resolve(WalWriter.segmentName(e.getKey())));
    for(Path p:Snapshotter.snapshots(dataDir))
      if(!p.getFileName().toString().equals(snapshotFile))Files.deleteIfExists(p);
    Manifest.fsyncDir(dataDir);snapshotListener.run();}
  public String info(){
    String role=replication==null?"master":replication.role();
    return "# Server\r\nminikv_version:0.2.0\r\nuptime_seconds:"+stats.uptimeSeconds()
      +"\r\nauth_enabled:"+(authEnabled()?1:0)
      +"\r\ncluster_enabled:"+(cluster!=null?1:0)
      +"\r\n# Replication\r\nrole:"+role
      +(replication!=null?"\r\nreplica_offset:"+replication.offset()
        +"\r\nleader:"+(replication.leader()==null?"":replication.leader()):"")
      +"\r\n# Stats\r\nops_total:"+stats.ops.get()+"\r\nops_per_sec:"+stats.opsPerSec()
      +"\r\nconnections:"+stats.connections.get()
      +"\r\nevicted_keys:"+stats.evictions.get()
      +"\r\npubsub_channels:"+pubSub.channelCount()
      +"\r\nfsync_p50_ms:"+String.format(Locale.ROOT,"%.3f",stats.fsyncP50())
      +"\r\n# Memory\r\nused_memory_approx:"+store.approxBytes()
      +"\r\nmaxmemory:"+maxMemory
      +"\r\nmaxmemory_policy:"+eviction.name().toLowerCase(Locale.ROOT).replace('_','-')
      +"\r\n# Keyspace\r\nkeys:"+store.size()
      +"\r\n# Persistence\r\ncurrent_lsn:"+wal.lastLsn()+"\r\nsnapshot_lsn:"+snapshotLsn
      +"\r\nwal_bytes:"+wal.totalBytes()+"\r\nactive_segment:"+wal.activeFile().getFileName()+"\r\n";}
}
