package dev.arif.minikv.snap;
import dev.arif.minikv.core.Store;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
class SnapshotterTest{
  @TempDir Path dir;
  @Test void writeLoadRoundTripWithTtlAndType()throws Exception{
    Map<String,Store.Entry> state=Map.of(
      "a",new Store.Entry("1",0,Store.Type.STRING),
      "n",new Store.Entry("42",System.currentTimeMillis()+60_000,Store.Type.COUNTER),
      "gone",new Store.Entry("x",System.currentTimeMillis()-1,Store.Type.STRING));
    Path f=Snapshotter.write(dir,state,9000);
    Store store=new Store();var loaded=Snapshotter.load(f,store);
    assertEquals(9000,loaded.lsn());assertEquals(2,loaded.keys());
    assertEquals(Store.Type.COUNTER,store.get("n").type());assertNull(store.get("gone"));}
  @Test void corruptSnapshotRejected()throws Exception{
    Path f=Snapshotter.write(dir,Map.of("a",new Store.Entry("1",0,Store.Type.STRING)),1);
    byte[] d=Files.readAllBytes(f);d[20]^=0xFF;Files.write(f,d);
    assertThrows(Exception.class,()->Snapshotter.load(f,new Store()));}
}
