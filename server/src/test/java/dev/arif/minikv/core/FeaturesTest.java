package dev.arif.minikv.core;
import dev.arif.minikv.cluster.ClusterSlots;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.proto.Resp;
import dev.arif.minikv.wal.WalWriter;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class FeaturesTest{
  @TempDir Path dir;Store store;WalWriter wal;CommandExecutor ex;Stats stats;
  @BeforeEach void setup()throws Exception{store=new Store();stats=new Stats();
    wal=new WalWriter(dir,Config.FsyncPolicy.NO,1<<20,stats,1,0);
    ex=new CommandExecutor(store,wal,stats,dir,0,0,null);}
  @AfterEach void teardown(){wal.close();}
  private String bulk(Resp r){return ((Resp.Bulk)r).s();}
  private long num(Resp r){return ((Resp.Int)r).n();}
  private Resp run(String... a){return ex.execute(List.of(a));}

  @Test void authGate(){
    ex.setPassword("s3cret");
    Session s=new Session(false);
    assertTrue(ex.execute(List.of("GET","k"),s).toString().contains("NOAUTH"));
    assertTrue(ex.execute(List.of("AUTH","wrong"),s).toString().contains("WRONGPASS"));
    assertEquals(Resp.ok(),ex.execute(List.of("AUTH","s3cret"),s));
    assertEquals(Resp.ok(),ex.execute(List.of("SET","k","v"),s));
    assertTrue(bulk(run("INFO")).contains("auth_enabled:1"));}
  @Test void scanWalksAllKeys(){
    for(int i=0;i<25;i++)run("SET","user:"+i,"v"+i);
    run("SET","cart:1","x");
    Set<String> seen=new HashSet<>();String cursor="0";int pages=0;
    do{Resp.Nested r=(Resp.Nested)run("SCAN",cursor,"MATCH","user:*","COUNT","7");
      cursor=((Resp.Bulk)r.items().get(0)).s();
      seen.addAll(((Resp.Arr)r.items().get(1)).items());
      assertTrue(++pages<20);
    }while(!cursor.equals("0"));
    assertEquals(25,seen.size());}
  @Test void hashes(){
    assertEquals(2,num(run("HSET","user:1","name","alice","age","30")));
    assertEquals(0,num(run("HSET","user:1","name","alice2")));
    assertEquals("alice2",bulk(run("HGET","user:1","name")));
    assertEquals(List.of("name","alice2","age","30"),
      ((Resp.Arr)run("HGETALL","user:1")).items());
    assertEquals(2,num(run("HLEN","user:1")));
    assertEquals(new Resp.Simple("hash"),run("TYPE","user:1"));
    assertTrue(run("GET","user:1").toString().contains("WRONGTYPE"));
    assertEquals(1,num(run("HDEL","user:1","age")));
    assertEquals(1,num(run("EXPIRE","user:1","100")));
    assertTrue(num(run("TTL","user:1"))>90);}
  @Test void lists(){
    assertEquals(3,num(run("RPUSH","q","a","b","c")));
    assertEquals(4,num(run("LPUSH","q","z")));
    assertEquals(List.of("z","a","b"),((Resp.Arr)run("LRANGE","q","0","2")).items());
    assertEquals(List.of("b","c"),((Resp.Arr)run("LRANGE","q","-2","-1")).items());
    assertEquals("z",bulk(run("LPOP","q")));
    assertEquals("c",bulk(run("RPOP","q")));
    assertEquals(2,num(run("LLEN","q")));
    assertEquals(new Resp.Simple("list"),run("TYPE","q"));}
  @Test void sets(){
    assertEquals(3,num(run("SADD","tags","a","b","a","c")));
    assertEquals(1,num(run("SISMEMBER","tags","b")));
    assertEquals(0,num(run("SISMEMBER","tags","zz")));
    assertEquals(3,num(run("SCARD","tags")));
    assertEquals(Set.of("a","b","c"),
      new HashSet<>(((Resp.Arr)run("SMEMBERS","tags")).items()));
    assertEquals(1,num(run("SREM","tags","a")));
    assertEquals(new Resp.Simple("set"),run("TYPE","tags"));}
  @Test void pubSub(){
    Session sub=new Session(true);
    List<Resp> pushed=new ArrayList<>();sub.onPush(pushed::add);
    ex.execute(List.of("SUBSCRIBE","news"),sub);
    assertEquals(1,num(run("PUBLISH","news","hello")));
    assertEquals(1,pushed.size());
    Resp.Nested msg=(Resp.Nested)pushed.get(0);
    assertEquals("hello",((Resp.Bulk)msg.items().get(2)).s());
    ex.execute(List.of("UNSUBSCRIBE","news"),sub);
    assertEquals(0,num(run("PUBLISH","news","again")));}
  @Test void evictionLruAndNoEviction(){
    ex.setMemoryLimits(600,Config.EvictionPolicy.ALLKEYS_LRU);
    for(int i=0;i<20;i++)run("SET","k"+i,"v".repeat(50));
    assertTrue(stats.evictions.get()>0,"expected evictions");
    assertTrue(store.approxBytes()<=600+200);
    assertTrue(bulk(run("INFO")).contains("evicted_keys:"));
    ex.setMemoryLimits(10,Config.EvictionPolicy.NOEVICTION);
    assertTrue(run("SET","x","y").toString().contains("OOM"));}
  @Test void clusterMoved(){
    ex.setCluster(ClusterSlots.parse(
      "a@127.0.0.1:6380:0-8191,b@127.0.0.1:6381:8192-16383","a"));
    String foreign=null,own=null;
    for(int i=0;i<1000&&(foreign==null||own==null);i++){
      String k="key"+i;
      if(ClusterSlots.keySlot(k)>8191)foreign=k;else own=k;}
    assertNotNull(foreign);assertNotNull(own);
    assertEquals(Resp.ok(),run("SET",own,"v"));
    Resp moved=run("SET",foreign,"v");
    assertTrue(moved.toString().contains("MOVED"),moved.toString());
    assertTrue(moved.toString().contains("127.0.0.1:6381"));
    assertEquals(ClusterSlots.keySlot(foreign),num(run("CLUSTER","KEYSLOT",foreign)));
    assertTrue(bulk(run("CLUSTER","INFO")).contains("cluster_enabled:1"));
    assertTrue(bulk(run("CLUSTER","NODES")).contains("myself"));}
  @Test void followerApplyPath()throws Exception{
    // leader state -> snapshot bytes -> follower load + replicated record
    run("SET","user:1","alice");run("HSET","profile","name","alice");
    byte[] snap=ex.snapshotBytes();
    Store fs=new Store();Stats fst=new Stats();
    WalWriter fwal=new WalWriter(dir.resolve("follower"),Config.FsyncPolicy.NO,1<<20,fst,1,0);
    CommandExecutor follower=new CommandExecutor(fs,fwal,fst,dir.resolve("follower"),0,0,null);
    long lsn=follower.loadSnapshotBytes(snap);
    assertEquals(ex.currentLsn(),lsn);
    assertEquals("alice",fs.peek("user:1").value());
    follower.applyReplicated(new dev.arif.minikv.wal.WalRecord(lsn+1,
      dev.arif.minikv.wal.WalRecord.Op.SET,"user:2",
      CommandExecutor.payloadWithExpire(0,"bob")));
    assertEquals("bob",fs.peek("user:2").value());
    fwal.close();}
  @Test void bgrewriteaofSnapshots(){
    run("SET","k","v");run("HSET","h","f","1");
    assertEquals(Resp.ok(),run("BGREWRITEAOF"));
    assertNotNull(ex.snapshotFile());
    assertEquals(ex.currentLsn(),ex.snapshotLsn());}
}
