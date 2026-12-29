package dev.arif.minikv.snap;
import dev.arif.minikv.core.Store;
import dev.arif.minikv.util.Log;
import dev.arif.minikv.wal.Manifest;
import dev.arif.minikv.wal.Payloads;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32;
/**
 * Full-state snapshot. v2 (current): magic MKS2 | lsn 8B | count 4B |
 * entries (keyLen 2B key type 1B expireAt 8B valLen 4B value) | crc32 4B.
 * Collection values are Payloads string lists (hash = field,value,...).
 * v1 (MKS1, string/counter only) snapshots still load — format is versioned.
 * Written to a temp file, fsynced, atomically renamed; manifest after.
 */
public final class Snapshotter{
  private static final byte[] MAGIC2={'M','K','S','2'},MAGIC1={'M','K','S','1'};
  public record Loaded(long lsn,int keys){}
  public static String snapshotName(long seq){return String.format("snapshot-%06d.snap",seq);}
  public static byte[] encode(Map<String,Store.Entry> state,long lsn){
    ByteArrayOutputStream bos=new ByteArrayOutputStream();
    bos.writeBytes(MAGIC2);
    ByteBuffer head=ByteBuffer.allocate(12);head.putLong(lsn);head.putInt(state.size());bos.writeBytes(head.array());
    for(var e:new TreeMap<>(state).entrySet()){
      byte[] k=e.getKey().getBytes(StandardCharsets.UTF_8);
      byte[] v=encodeValue(e.getValue());
      ByteBuffer h=ByteBuffer.allocate(2);h.putShort((short)k.length);bos.writeBytes(h.array());bos.writeBytes(k);
      bos.write(typeCode(e.getValue().type()));
      ByteBuffer tail=ByteBuffer.allocate(12);tail.putLong(e.getValue().expireAtMillis());tail.putInt(v.length);
      bos.writeBytes(tail.array());bos.writeBytes(v);}
    byte[] body=bos.toByteArray();CRC32 crc=new CRC32();crc.update(body);
    ByteBuffer f=ByteBuffer.allocate(4);f.putInt((int)crc.getValue());
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    out.writeBytes(body);out.writeBytes(f.array());return out.toByteArray();}
  public static Path write(Path dir,Map<String,Store.Entry> state,long lsn)throws IOException{
    Files.createDirectories(dir);
    byte[] bytes=encode(state,lsn);
    Path tmp=dir.resolve(snapshotName(lsn)+".tmp"),dst=dir.resolve(snapshotName(lsn));
    try(FileChannel ch=FileChannel.open(tmp,StandardOpenOption.CREATE,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING)){
      ch.write(ByteBuffer.wrap(bytes));ch.force(true);}
    Files.move(tmp,dst,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    Manifest.fsyncDir(dir);
    Log.info("snapshot","wrote "+dst.getFileName()+" lsn="+lsn+" keys="+state.size());
    return dst;}
  public static Loaded load(Path file,Store store)throws IOException{
    return decode(Files.readAllBytes(file),store,file.getFileName().toString());}
  /** Decode snapshot bytes into the store (also used for replica full sync). */
  public static Loaded decode(byte[] data,Store store,String name)throws IOException{
    if(data.length<4+12+4)throw new IOException("snapshot too small");
    CRC32 crc=new CRC32();crc.update(data,0,data.length-4);
    int stored=ByteBuffer.wrap(data,data.length-4,4).getInt();
    if((int)crc.getValue()!=stored)throw new IOException("snapshot crc mismatch: "+name);
    ByteBuffer b=ByteBuffer.wrap(data,0,data.length-4);
    byte[] magic=new byte[4];b.get(magic);
    boolean v2=Arrays.equals(magic,MAGIC2);
    if(!v2&&!Arrays.equals(magic,MAGIC1))throw new IOException("bad snapshot magic");
    long lsn=b.getLong();int count=b.getInt();long now=System.currentTimeMillis();int loaded=0;
    for(int i=0;i<count;i++){int kl=b.getShort()&0xFFFF;byte[] k=new byte[kl];b.get(k);
      String key=new String(k,StandardCharsets.UTF_8);
      if(v2){Store.Type type=typeFrom(b.get());long exp=b.getLong();
        int vl=b.getInt();byte[] v=new byte[vl];b.get(v);
        if(exp==0||exp>now){store.put(key,decodeValue(type,v),exp,type);loaded++;}}
      else{int vl=b.getInt();byte[] v=new byte[vl];b.get(v);long exp=b.getLong();byte t=b.get();
        if(exp==0||exp>now){store.put(key,new String(v,StandardCharsets.UTF_8),exp,
          t==1?Store.Type.COUNTER:Store.Type.STRING);loaded++;}}}
    return new Loaded(lsn,loaded);}
  private static byte typeCode(Store.Type t){return switch(t){
    case STRING->0;case COUNTER->1;case HASH->2;case LIST->3;case SET->4;};}
  private static Store.Type typeFrom(byte c){return switch(c){
    case 1->Store.Type.COUNTER;case 2->Store.Type.HASH;
    case 3->Store.Type.LIST;case 4->Store.Type.SET;default->Store.Type.STRING;};}
  @SuppressWarnings("unchecked")
  private static byte[] encodeValue(Store.Entry e){
    return switch(e.type()){
      case STRING,COUNTER->e.value().getBytes(StandardCharsets.UTF_8);
      case HASH->{List<String> flat=new ArrayList<>();
        ((Map<String,String>)e.raw()).forEach((f,v)->{flat.add(f);flat.add(v);});
        yield Payloads.strings(flat);}
      case LIST,SET->Payloads.strings(new ArrayList<>((Collection<String>)e.raw()));};}
  private static Object decodeValue(Store.Type type,byte[] v){
    return switch(type){
      case STRING,COUNTER->new String(v,StandardCharsets.UTF_8);
      case HASH->{Map<String,String> m=new LinkedHashMap<>();
        List<String> flat=Payloads.parseStrings(v);
        for(int i=0;i+1<flat.size();i+=2)m.put(flat.get(i),flat.get(i+1));yield m;}
      case LIST->new ArrayDeque<>(Payloads.parseStrings(v));
      case SET->new LinkedHashSet<>(Payloads.parseStrings(v));};}
  public static List<Path> snapshots(Path dir)throws IOException{
    if(!Files.isDirectory(dir))return List.of();
    try(var s=Files.list(dir)){return s.filter(p->p.getFileName().toString().matches("snapshot-\\d+\\.snap")).sorted().toList();}}
}
