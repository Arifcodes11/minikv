package dev.arif.minikv.snap;
import dev.arif.minikv.core.Store;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32;
import static org.junit.jupiter.api.Assertions.*;
class SnapshotV2Test{
  @TempDir Path dir;
  @Test void collectionsRoundTrip()throws Exception{
    Store s=new Store();
    s.put("user:1",new LinkedHashMap<>(Map.of("name","alice","age","30")),0,Store.Type.HASH);
    s.put("q",new ArrayDeque<>(List.of("a","b")),0,Store.Type.LIST);
    s.put("tags",new LinkedHashSet<>(List.of("x","y")),0,Store.Type.SET);
    s.put("plain","v",0,Store.Type.STRING);
    Path f=Snapshotter.write(dir,s.snapshotView(),42);
    Store restored=new Store();
    var loaded=Snapshotter.load(f,restored);
    assertEquals(42,loaded.lsn());assertEquals(4,loaded.keys());
    assertEquals(Store.Type.HASH,restored.get("user:1").type());
    assertEquals("3 fields".replace("3","2"),restored.get("user:1").value());
    assertEquals(Store.Type.LIST,restored.get("q").type());
    assertEquals(Store.Type.SET,restored.get("tags").type());}
  @Test void v1SnapshotStillLoads()throws Exception{
    // hand-build a v1 (MKS1) snapshot: one counter entry
    var bos=new java.io.ByteArrayOutputStream();
    bos.writeBytes(new byte[]{'M','K','S','1'});
    ByteBuffer head=ByteBuffer.allocate(12);head.putLong(7);head.putInt(1);bos.writeBytes(head.array());
    byte[] k="n".getBytes(StandardCharsets.UTF_8),v="42".getBytes(StandardCharsets.UTF_8);
    ByteBuffer kh=ByteBuffer.allocate(2);kh.putShort((short)k.length);bos.writeBytes(kh.array());bos.writeBytes(k);
    ByteBuffer vh=ByteBuffer.allocate(4);vh.putInt(v.length);bos.writeBytes(vh.array());bos.writeBytes(v);
    ByteBuffer tail=ByteBuffer.allocate(9);tail.putLong(0);tail.put((byte)1);bos.writeBytes(tail.array());
    byte[] body=bos.toByteArray();CRC32 crc=new CRC32();crc.update(body);
    ByteBuffer foot=ByteBuffer.allocate(4);foot.putInt((int)crc.getValue());
    Path f=dir.resolve("snapshot-000007.snap");
    Files.write(f,body);Files.write(f,foot.array(),StandardOpenOption.APPEND);
    Store restored=new Store();
    assertEquals(7,Snapshotter.load(f,restored).lsn());
    assertEquals("42",restored.get("n").value());
    assertEquals(Store.Type.COUNTER,restored.get("n").type());}
}
