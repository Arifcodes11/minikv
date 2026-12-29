package dev.arif.minikv.wal;
import dev.arif.minikv.util.Json;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.regex.*;
/** manifest.json: latest snapshot file + covered LSN + next segment seq. */
public record Manifest(String snapshotFile,long snapshotLsn,int nextSegment){
  public static Manifest load(Path dir)throws IOException{
    Path f=dir.resolve("manifest.json");
    if(!Files.exists(f))return new Manifest(null,0,1);
    String s=Files.readString(f);
    String snap=null;Matcher m=Pattern.compile("\"snapshotFile\"\\s*:\\s*\"([^\"]+)\"").matcher(s);
    if(m.find())snap=m.group(1);
    return new Manifest(snap,num(s,"snapshotLsn",0),(int)num(s,"nextSegment",1));}
  private static long num(String s,String k,long d){
    Matcher m=Pattern.compile("\""+k+"\"\\s*:\\s*(\\d+)").matcher(s);
    return m.find()?Long.parseLong(m.group(1)):d;}
  public void save(Path dir)throws IOException{
    String json="{\"snapshotFile\":"+(snapshotFile==null?"null":Json.str(snapshotFile))
      +",\"snapshotLsn\":"+snapshotLsn+",\"nextSegment\":"+nextSegment+"}\n";
    Path tmp=dir.resolve("manifest.json.tmp");
    Files.writeString(tmp,json);
    try(FileChannel ch=FileChannel.open(tmp,StandardOpenOption.WRITE)){ch.force(true);}
    Files.move(tmp,dir.resolve("manifest.json"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    fsyncDir(dir);}
  public static void fsyncDir(Path dir){try(FileChannel ch=FileChannel.open(dir,StandardOpenOption.READ)){ch.force(true);}catch(Exception ignored){}}
}
