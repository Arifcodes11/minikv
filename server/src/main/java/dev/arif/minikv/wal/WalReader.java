package dev.arif.minikv.wal;
import dev.arif.minikv.util.Log;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
/**
 * Replay: scan segments in order, verify crc32 per record, apply records
 * with lsn > afterLsn. First incomplete/corrupt record = torn tail:
 * truncate that segment at the last good offset and delete later segments.
 */
public final class WalReader{
  public record Result(long maxLsn,long replayed,long tornBytes,int lastSegmentSeq,Map<Integer,Long> segmentMaxLsn){}
  public static Result replay(Path dir,long afterLsn,Consumer<WalRecord> apply)throws IOException{
    long maxLsn=afterLsn,replayed=0,torn=0;int lastSeq=0;
    Map<Integer,Long> segMax=new TreeMap<>();
    List<Path> segs=WalWriter.segments(dir);
    for(int i=0;i<segs.size();i++){Path seg=segs.get(i);int seq=WalWriter.seqOf(seg);lastSeq=seq;
      byte[] data=Files.readAllBytes(seg);int off=0;long segLsn=0;boolean bad=false;
      while(off<data.length){
        WalRecord r=WalRecord.decode(data,off,data.length-off);
        if(r==null){bad=true;break;}
        segLsn=Math.max(segLsn,r.lsn());maxLsn=Math.max(maxLsn,r.lsn());
        if(r.lsn()>afterLsn){apply.accept(r);replayed++;}
        off+=r.encodedLength();}
      segMax.put(seq,segLsn);
      if(bad){torn=data.length-off;
        Log.warn("recovery","torn tail in "+seg.getFileName()+" at offset "+off+" ("+torn+" bytes) — truncating");
        try(FileChannel ch=FileChannel.open(seg,StandardOpenOption.WRITE)){ch.truncate(off);ch.force(true);}
        for(int j=i+1;j<segs.size();j++){Log.warn("recovery","deleting segment after torn tail: "+segs.get(j).getFileName());Files.deleteIfExists(segs.get(j));}
        break;}}
    return new Result(maxLsn,replayed,torn,lastSeq,segMax);}
  /** Max LSN per segment without applying (for covered-segment deletion). */
  public static Map<Integer,Long> segmentMaxLsn(Path dir)throws IOException{
    Map<Integer,Long> out=new TreeMap<>();
    for(Path seg:WalWriter.segments(dir)){byte[] data=Files.readAllBytes(seg);int off=0;long m=0;
      while(off<data.length){WalRecord r=WalRecord.decode(data,off,data.length-off);if(r==null)break;
        m=Math.max(m,r.lsn());off+=r.encodedLength();}
      out.put(WalWriter.seqOf(seg),m);}
    return out;}
}
