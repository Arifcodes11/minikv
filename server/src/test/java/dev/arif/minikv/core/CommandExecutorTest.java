package dev.arif.minikv.core;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.proto.Resp;
import dev.arif.minikv.wal.WalWriter;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
class CommandExecutorTest{
  @TempDir Path dir;Store store;WalWriter wal;CommandExecutor ex;
  @BeforeEach void setup()throws Exception{store=new Store();
    wal=new WalWriter(dir,Config.FsyncPolicy.NO,1<<20,new Stats(),1,0);
    ex=new CommandExecutor(store,wal,new Stats(),dir,0,0,null);}
  @AfterEach void teardown(){wal.close();}
  private String bulk(Resp r){return ((Resp.Bulk)r).s();}
  @Test void basicCommands(){
    assertEquals(new Resp.Simple("PONG"),ex.execute(List.of("PING")));
    assertEquals(Resp.ok(),ex.execute(List.of("SET","k","v")));
    assertEquals("v",bulk(ex.execute(List.of("GET","k"))));
    assertNull(bulk(ex.execute(List.of("GET","missing"))));
    assertEquals(new Resp.Int(1),ex.execute(List.of("DEL","k")));
    assertEquals(new Resp.Int(0),ex.execute(List.of("DEL","k")));}
  @Test void errors(){
    assertTrue(ex.execute(List.of("NOPE")).toString().contains("unknown"));
    assertTrue(ex.execute(List.of("GET")).toString().contains("wrong number"));
    ex.execute(List.of("SET","s","abc"));
    assertTrue(ex.execute(List.of("INCR","s")).toString().contains("not an integer"));}
  @Test void expireAndTtl(){
    ex.execute(List.of("SET","k","v"));
    assertEquals(new Resp.Int(-1),ex.execute(List.of("TTL","k")));
    assertEquals(new Resp.Int(1),ex.execute(List.of("EXPIRE","k","100")));
    long ttl=((Resp.Int)ex.execute(List.of("TTL","k"))).n();
    assertTrue(ttl>90&&ttl<=100);
    assertEquals(new Resp.Int(0),ex.execute(List.of("EXPIRE","missing","10")));
    assertEquals(new Resp.Int(-2),ex.execute(List.of("TTL","missing")));}
  @Test void incrConcurrencyExact()throws Exception{
    int threads=8,per=250;
    try(ExecutorService pool=Executors.newVirtualThreadPerTaskExecutor()){
      List<Future<?>> fs=new ArrayList<>();
      for(int t=0;t<threads;t++)fs.add(pool.submit(()->{
        for(int i=0;i<per;i++)ex.execute(List.of("INCR","counter"));return null;}));
      for(Future<?> f:fs)f.get();}
    assertEquals(Integer.toString(threads*per),bulk(ex.execute(List.of("GET","counter"))));}
  @Test void keysTypeInfoFlush(){
    ex.execute(List.of("SET","user:1","alice"));ex.execute(List.of("INCR","n"));
    assertEquals(List.of("user:1"),((Resp.Arr)ex.execute(List.of("KEYS","user:*"))).items());
    assertEquals(new Resp.Simple("counter"),ex.execute(List.of("TYPE","n")));
    assertTrue(bulk(ex.execute(List.of("INFO"))).contains("keys:2"));
    ex.execute(List.of("FLUSHALL"));assertEquals(0,store.size());}
}
