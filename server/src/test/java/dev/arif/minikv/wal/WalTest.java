package dev.arif.minikv.wal;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.core.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class WalTest{
  @TempDir Path dir;
  private CommandExecutor executor(Store store,WalWriter wal,long snapOps){
    return new CommandExecutor(store,wal,new Stats(),dir,snapOps,0,null);}
  @Test void appendReplayRoundTrip()throws Exception{
    Store store=new Store();
    try(WalWriter wal=new WalWriter(dir,Config.FsyncPolicy.ALWAYS,1<<20,new Stats(),1,0)){
      CommandExecutor ex=executor(store,wal,0);
      ex.execute(List.of("SET","user:1","alice"));
      ex.execute(List.of("INCR","n"));ex.execute(List.of("INCR","n"));
      ex.execute(List.of("SET","tmp","x","EX","1000"));
      ex.execute(List.of("DEL","tmp"));}
    Store restored=new Store();
    CommandExecutor replay=executor(restored,
      new WalWriter(dir.resolve("other"),Config.FsyncPolicy.NO,1<<20,new Stats(),1,0),0);
    WalReader.Result r=WalReader.replay(dir,0,replay::applyReplay);
    assertEquals(5,r.replayed());assertEquals(5,r.maxLsn());
    assertEquals("alice",restored.get("user:1").value());
    assertEquals("2",restored.get("n").value());assertNull(restored.get("tmp"));}
  @Test void tornTailTruncated()throws Exception{
    Store store=new Store();
    try(WalWriter wal=new WalWriter(dir,Config.FsyncPolicy.ALWAYS,1<<20,new Stats(),1,0)){
      CommandExecutor ex=executor(store,wal,0);
      ex.execute(List.of("SET","a","1"));ex.execute(List.of("SET","b","2"));}
    Path seg=dir.resolve("wal-000001.log");long good=Files.size(seg);
    Files.write(seg,new byte[]{0x4B,0,0,0,9,9,9},StandardOpenOption.APPEND); // half-written record
    List<WalRecord> got=new ArrayList<>();
    WalReader.Result r=WalReader.replay(dir,0,got::add);
    assertEquals(2,got.size());assertEquals(7,r.tornBytes());
    assertEquals(good,Files.size(seg),"torn tail must be truncated at last good crc");}
  @Test void corruptCrcStopsReplay()throws Exception{
    Store store=new Store();
    try(WalWriter wal=new WalWriter(dir,Config.FsyncPolicy.ALWAYS,1<<20,new Stats(),1,0)){
      CommandExecutor ex=executor(store,wal,0);
      ex.execute(List.of("SET","a","1"));ex.execute(List.of("SET","b","2"));}
    Path seg=dir.resolve("wal-000001.log");byte[] data=Files.readAllBytes(seg);
    data[data.length-6]^=0xFF;Files.write(seg,data); // flip a payload byte in last record
    List<WalRecord> got=new ArrayList<>();WalReader.replay(dir,0,got::add);
    assertEquals(1,got.size());assertEquals("a",got.get(0).key());}
  @Test void segmentRotationAndCoveredDeletion()throws Exception{
    Store store=new Store();
    try(WalWriter wal=new WalWriter(dir,Config.FsyncPolicy.NO,4096,new Stats(),1,0)){
      CommandExecutor ex=executor(store,wal,0);
      for(int i=0;i<200;i++)ex.execute(List.of("SET","key:"+i,"value-"+i+"-padding-padding"));
      assertTrue(WalWriter.segments(dir).size()>1,"segments must rotate by size");
      ex.execute(List.of("SNAPSHOT"));
      assertEquals(1,WalWriter.segments(dir).size(),"covered segments deleted after snapshot");
      assertTrue(Files.exists(dir.resolve("manifest.json")));}
    // recovery from snapshot alone
    Store restored=new Store();Manifest m=Manifest.load(dir);
    var loaded=dev.arif.minikv.snap.Snapshotter.load(dir.resolve(m.snapshotFile()),restored);
    assertEquals(200,loaded.keys());assertEquals("value-199-padding-padding",restored.get("key:199").value());}
}
