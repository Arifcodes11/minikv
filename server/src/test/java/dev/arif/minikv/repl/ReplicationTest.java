package dev.arif.minikv.repl;
import dev.arif.minikv.MiniKvServer;
import dev.arif.minikv.config.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
/** Leader -> follower full sync + live stream, two servers in one JVM.
 *  Needs Java TCP client sockets (blocked in some sandboxes; runs in CI). */
class ReplicationTest{
  @TempDir Path dir;
  private Config config(Path data){
    return new Config(0,0,data,Config.FsyncPolicy.NO,0,1<<20);}
  @Test void followerSyncsAndStreams()throws Exception{
    try(MiniKvServer leader=new MiniKvServer(config(dir.resolve("leader")));
        MiniKvServer follower=new MiniKvServer(config(dir.resolve("follower")))){
      leader.start();follower.start();
      leader.executor().execute(List.of("SET","user:1","alice"));
      leader.executor().execute(List.of("HSET","profile","name","alice"));
      follower.executor().execute(List.of("REPLICAOF","127.0.0.1",
        Integer.toString(leader.tcpPort())));
      waitFor(()->"alice".equals(value(follower,"user:1")));
      assertEquals("hash",follower.executor()
        .execute(List.of("TYPE","profile")).toString().contains("hash")?"hash":"?");
      // live stream
      leader.executor().execute(List.of("SET","user:2","bob"));
      waitFor(()->"bob".equals(value(follower,"user:2")));
      // follower is read-only
      assertTrue(follower.executor().execute(List.of("SET","x","y"))
        .toString().contains("READONLY"));
      String info=((dev.arif.minikv.proto.Resp.Bulk)
        follower.executor().execute(List.of("INFO"))).s();
      assertTrue(info.contains("role:replica"),info);
      // promote back to master
      follower.executor().execute(List.of("REPLICAOF","NO","ONE"));
      assertFalse(follower.executor().isReplica());}}
  private String value(MiniKvServer s,String key){
    var e=s.store().peek(key);return e==null?null:e.value();}
  private void waitFor(java.util.function.BooleanSupplier cond)throws Exception{
    for(int i=0;i<100;i++){if(cond.getAsBoolean())return;Thread.sleep(100);}
    fail("condition not met in 10s");}
}
