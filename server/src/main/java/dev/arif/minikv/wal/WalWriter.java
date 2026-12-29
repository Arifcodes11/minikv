package dev.arif.minikv.wal;
import dev.arif.minikv.config.Config.FsyncPolicy;
import dev.arif.minikv.core.Stats;
import dev.arif.minikv.util.Log;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
/**
 * Append-only WAL writer. The write path is serialized by CommandExecutor's
 * write lock, so LSNs are assigned in append order. With fsync=always the
 * record is forced to disk before append() returns — that return is the
 * crash-safe point; only then does the executor apply + acknowledge.
 */
public final class WalWriter implements AutoCloseable{
  private final Path dir;private final FsyncPolicy policy;private final long segmentMaxBytes;
  private final Stats stats;private FileChannel channel;private Path activeFile;
  private int segmentSeq;private long segmentSize,lastLsn;private volatile boolean dirty;
  private ScheduledExecutorService flusher;
  public WalWriter(Path dir,FsyncPolicy policy,long segmentMaxBytes,Stats stats,int startSeq,long lastLsn)throws IOException{
    this.dir=dir;this.policy=policy;this.segmentMaxBytes=segmentMaxBytes;this.stats=stats;this.lastLsn=lastLsn;
    Files.createDirectories(dir);openSegment(startSeq);
    if(policy==FsyncPolicy.EVERYSEC){flusher=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"wal-fsync");t.setDaemon(true);return t;});
      flusher.scheduleAtFixedRate(()->{if(dirty)try{force();}catch(IOException e){Log.warn("wal","everysec fsync failed: "+e.getMessage());}},1,1,TimeUnit.SECONDS);}}
  public static String segmentName(int seq){return String.format("wal-%06d.log",seq);}
  public static List<Path> segments(Path dir)throws IOException{
    if(!Files.isDirectory(dir))return List.of();
    try(var s=Files.list(dir)){return s.filter(p->p.getFileName().toString().matches("wal-\\d+\\.log")).sorted().toList();}}
  public static int seqOf(Path p){String n=p.getFileName().toString();return Integer.parseInt(n.substring(4,10));}
  private void openSegment(int seq)throws IOException{
    segmentSeq=seq;activeFile=dir.resolve(segmentName(seq));
    channel=FileChannel.open(activeFile,StandardOpenOption.CREATE,StandardOpenOption.WRITE,StandardOpenOption.APPEND);
    segmentSize=channel.size();Manifest.fsyncDir(dir);}
  public synchronized long append(WalRecord.Op op,String key,byte[] payload)throws IOException{
    WalRecord rec=new WalRecord(lastLsn+1,op,key,payload);
    byte[] bytes=rec.encode();
    if(segmentSize>0&&segmentSize+bytes.length>segmentMaxBytes)rotate();
    long t0=System.nanoTime();
    ByteBuffer buf=ByteBuffer.wrap(bytes);
    while(buf.hasRemaining())channel.write(buf);
    segmentSize+=bytes.length;dirty=true;
    if(policy==FsyncPolicy.ALWAYS)force();
    stats.fsync((System.nanoTime()-t0)/1e6);
    lastLsn=rec.lsn();return lastLsn;}
  private void force()throws IOException{channel.force(false);dirty=false;}
  public synchronized void rotate()throws IOException{
    force();channel.close();openSegment(segmentSeq+1);
    Log.info("wal","rotated to "+activeFile.getFileName());}
  public synchronized long lastLsn(){return lastLsn;}
  public synchronized int segmentSeq(){return segmentSeq;}
  public Path activeFile(){return activeFile;}
  public long totalBytes(){try{long n=0;for(Path p:segments(dir))n+=Files.size(p);return n;}catch(IOException e){return segmentSize;}}
  @Override public synchronized void close(){if(flusher!=null)flusher.shutdownNow();
    try{if(channel!=null&&channel.isOpen()){force();channel.close();}}catch(IOException ignored){}}
}
