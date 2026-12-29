package dev.arif.minikv.snap;
import dev.arif.minikv.core.Store;
import dev.arif.minikv.util.Log;
import dev.arif.minikv.wal.Manifest;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32;
/**
 * Full-state snapshot: magic MKS1 | lsn 8B | count 4B | entries
 * (keyLen 2B key valLen 4B value expireAt 8B type 1B) | crc32 4B footer.
 * Written to a temp file, fsynced, atomically renamed; manifest updated
 * after. A snapshot that fails crc on load is ignored (WAL still covers it
 * unless segments were deleted — deletion only happens after manifest save).
 */
public final class Snapshotter{
  private static final byte[] MAGIC={'M','K','S','1'};
  public record Loaded(long lsn,int keys){}
  public static String snapshotName(long seq){return String.format("snapshot-%06d.snap",seq);}
  public static Path write(Path dir,Map<String,Store.Entry> state,long lsn)throws IOException{
    Files.createDirectories(dir);
    ByteArrayOutputStream bos=new ByteArrayOutputStream();
    bos.write(MAGIC);ByteBuffer head=ByteBuffer.allocate(12);head.putLong(lsn);head.putInt(state.size());bos.write(head.array());
    for(var e:new TreeMap<>(state).entrySet()){
      byte[] k=e.getKey().getBytes(StandardCharsets.UTF_8),v=e.getValue().value().getBytes(StandardCharsets.UTF_8);
      ByteBuffer h=ByteBuffer.allocate(2);h.putShort((short)k.length);bos.write(h.array());bos.write(k);
      ByteBuffer h2=ByteBuffer.allocate(4+8+1);h2.putInt(v.length);bos.write(h2.array(),0,4);bos.write(v);
      ByteBuffer tail=ByteBuffer.allocate(9);tail.putLong(e.getValue().expireAtMillis());
      tail.put((byte)(e.getValue().type()==Store.Type.COUNTER?1:0));bos.write(tail.array());}
    byte[] body=bos.toByteArray();CRC32 crc=new CRC32();crc.update(body);
    Path tmp=dir.resolve(snapshotName(lsn)+".tmp"),dst=dir.resolve(snapshotName(lsn));
    try(FileChannel ch=FileChannel.open(tmp,StandardOpenOption.CREATE,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING)){
      ch.write(ByteBuffer.wrap(body));
      ByteBuffer f=ByteBuffer.allocate(4);f.putInt((int)crc.getValue());f.flip();ch.write(f);ch.force(true);}
    Files.move(tmp,dst,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    Manifest.fsyncDir(dir);
    Log.info("snapshot","wrote "+dst.getFileName()+" lsn="+lsn+" keys="+state.size());
    return dst;}
  public static Loaded load(Path file,Store store)throws IOException{
    byte[] data=Files.readAllBytes(file);
    if(data.length<4+12+4)throw new IOException("snapshot too small");
    CRC32 crc=new CRC32();crc.update(data,0,data.length-4);
    int stored=ByteBuffer.wrap(data,data.length-4,4).getInt();
    if((int)crc.getValue()!=stored)throw new IOException("snapshot crc mismatch: "+file.getFileName());
    ByteBuffer b=ByteBuffer.wrap(data,0,data.length-4);
    byte[] magic=new byte[4];b.get(magic);
    if(!Arrays.equals(magic,MAGIC))throw new IOException("bad snapshot magic");
    long lsn=b.getLong();int count=b.getInt();long now=System.currentTimeMillis();int loaded=0;
    for(int i=0;i<count;i++){int kl=b.getShort()&0xFFFF;byte[] k=new byte[kl];b.get(k);
      int vl=b.getInt();byte[] v=new byte[vl];b.get(v);long exp=b.getLong();byte t=b.get();
      if(exp==0||exp>now){store.put(new String(k,StandardCharsets.UTF_8),new String(v,StandardCharsets.UTF_8),exp,
        t==1?Store.Type.COUNTER:Store.Type.STRING);loaded++;}}
    return new Loaded(lsn,loaded);}
  public static List<Path> snapshots(Path dir)throws IOException{
    if(!Files.isDirectory(dir))return List.of();
    try(var s=Files.list(dir)){return s.filter(p->p.getFileName().toString().matches("snapshot-\\d+\\.snap")).sorted().toList();}}
}
