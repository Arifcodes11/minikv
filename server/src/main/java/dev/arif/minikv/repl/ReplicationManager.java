package dev.arif.minikv.repl;
import dev.arif.minikv.core.CommandExecutor;
import dev.arif.minikv.proto.Resp;
import dev.arif.minikv.util.Log;
import dev.arif.minikv.wal.WalRecord;
import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
/**
 * Leader/follower replication over the WAL.
 * Follower connects, sends PSYNC: leader replies +FULLRESYNC <lsn>,
 * a length-prefixed snapshot, then streams every new WAL record as a
 * length-prefixed frame. Follower applies records (appending to its own
 * WAL), is read-only for client writes, and ACKs its offset.
 * Reconnects with backoff and re-syncs from a fresh snapshot.
 * Honest scope: single leader, async (no quorum), no automatic failover.
 */
public final class ReplicationManager implements CommandExecutor.ReplicationControl,AutoCloseable{
  private final CommandExecutor executor;
  private volatile String password;
  private final Set<Follower> followers=ConcurrentHashMap.newKeySet();
  private volatile String leaderHost;private volatile int leaderPort;
  private volatile long offset;private volatile boolean running=true;
  private Thread replicaThread;private volatile Socket replicaSocket;
  public ReplicationManager(CommandExecutor executor){
    this.executor=executor;
    executor.onRecord(this::broadcast);}
  public void setPassword(String p){password=p;}
  @Override public String role(){return leaderHost==null?"master":"replica";}
  @Override public long offset(){return leaderHost==null?executor.currentLsn():offset;}
  @Override public String leader(){return leaderHost==null?null:leaderHost+":"+leaderPort;}
  public int followerCount(){return followers.size();}

  @Override public synchronized Resp replicaOf(String host,int port){
    stopReplica();
    if(host==null){Log.info("repl","REPLICAOF NO ONE — now master");return Resp.ok();}
    leaderHost=host;leaderPort=port;offset=0;
    replicaThread=new Thread(this::replicaLoop,"replica-sync");
    replicaThread.setDaemon(true);replicaThread.start();
    Log.info("repl","replicating from "+host+":"+port);
    return Resp.ok();}
  private synchronized void stopReplica(){
    leaderHost=null;
    try{if(replicaSocket!=null)replicaSocket.close();}catch(IOException ignored){}
    if(replicaThread!=null)replicaThread.interrupt();}
  private void replicaLoop(){
    long backoff=500;
    while(running&&leaderHost!=null){
      try{syncOnce();backoff=500;}
      catch(Exception e){
        if(leaderHost==null||!running)break;
        Log.warn("repl","sync with "+leader()+" failed: "+e.getMessage()
          +" — retry in "+backoff+"ms");
        try{Thread.sleep(backoff);}catch(InterruptedException ie){break;}
        backoff=Math.min(backoff*2,10000);}}}
  private void syncOnce()throws IOException{
    String host=leaderHost;int port=leaderPort;
    try(Socket s=new Socket(host,port)){
      replicaSocket=s;s.setTcpNoDelay(true);
      InputStream in=new BufferedInputStream(s.getInputStream());
      OutputStream out=new BufferedOutputStream(s.getOutputStream());
      if(password!=null&&!password.isEmpty()){
        sendInline(out,"AUTH "+password);
        String r=readLine(in);
        if(r==null||!r.startsWith("+OK"))throw new IOException("leader AUTH failed");}
      sendInline(out,"PSYNC");
      String head=readLine(in);
      if(head==null||!head.startsWith("+FULLRESYNC"))
        throw new IOException("unexpected PSYNC reply: "+head);
      int snapLen=readInt(in);
      byte[] snap=in.readNBytes(snapLen);
      if(snap.length<snapLen)throw new EOFException("snapshot truncated");
      offset=executor.loadSnapshotBytes(snap);
      Log.info("repl","full sync complete at lsn="+offset+", streaming");
      while(running&&leaderHost!=null){
        int len=readInt(in);
        if(len<=0||len>WalRecord.MAX_RECORD)throw new IOException("bad frame length "+len);
        byte[] frame=in.readNBytes(len);
        if(frame.length<len)throw new EOFException("record truncated");
        WalRecord rec=WalRecord.decode(frame,0,frame.length);
        if(rec==null)throw new IOException("corrupt replication frame");
        if(rec.lsn()>offset){executor.applyReplicated(rec);offset=rec.lsn();}
        sendInline(out,"REPLCONF ACK "+offset);}}}

  /** Leader side: serve one follower socket until it disconnects. */
  public void handlePsync(Socket s,InputStream in,OutputStream out)throws IOException{
    Follower f=new Follower(out);
    followers.add(f); // buffer records from now; snapshot taken next
    try{
      byte[] snap=executor.snapshotBytes();
      long snapLsn=ByteBuffer.wrap(snap,4,8).getLong();
      synchronized(f.out){
        f.out.write(("+FULLRESYNC "+snapLsn+"\r\n").getBytes(StandardCharsets.UTF_8));
        writeInt(f.out,snap.length);f.out.write(snap);f.out.flush();
        f.live=true;
        for(WalRecord r:f.buffer)if(r.lsn()>snapLsn)f.send(r);
        f.buffer.clear();}
      Log.info("repl","follower synced at lsn="+snapLsn+" ("+followers.size()+" attached)");
      String line;
      while((line=readLine(in))!=null){
        if(line.toUpperCase(Locale.ROOT).startsWith("REPLCONF ACK")){
          try{f.ack=Long.parseLong(line.trim().split("\\s+")[2]);}
          catch(Exception ignored){}}}
    }finally{followers.remove(f);
      Log.info("repl","follower disconnected ("+followers.size()+" attached)");}}
  private void broadcast(WalRecord rec){
    for(Follower f:followers){
      synchronized(f.out){
        if(!f.live){f.buffer.add(rec);continue;}
        try{f.send(rec);}
        catch(IOException e){followers.remove(f);
          Log.warn("repl","dropping follower: "+e.getMessage());}}}}
  private static final class Follower{
    final OutputStream out;final List<WalRecord> buffer=new ArrayList<>();
    volatile boolean live;volatile long ack;
    Follower(OutputStream out){this.out=out;}
    void send(WalRecord r)throws IOException{
      byte[] bytes=r.encode();writeInt(out,bytes.length);out.write(bytes);out.flush();}}
  private static void writeInt(OutputStream out,int v)throws IOException{
    out.write(v>>>24);out.write(v>>>16);out.write(v>>>8);out.write(v);}
  private static int readInt(InputStream in)throws IOException{
    byte[] b=in.readNBytes(4);
    if(b.length<4)throw new EOFException("eof reading frame length");
    return ByteBuffer.wrap(b).getInt();}
  private static void sendInline(OutputStream out,String cmd)throws IOException{
    out.write((cmd+"\r\n").getBytes(StandardCharsets.UTF_8));out.flush();}
  private static String readLine(InputStream in)throws IOException{
    ByteArrayOutputStream b=new ByteArrayOutputStream();int c;
    while((c=in.read())!=-1){if(c=='\n')break;if(c!='\r')b.write(c);
      if(b.size()>65536)throw new IOException("line too long");}
    if(c==-1&&b.size()==0)return null;
    return b.toString(StandardCharsets.UTF_8);}
  @Override public void close(){running=false;stopReplica();}
}
