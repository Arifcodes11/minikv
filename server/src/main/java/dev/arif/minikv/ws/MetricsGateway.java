package dev.arif.minikv.ws;
import dev.arif.minikv.core.*;
import dev.arif.minikv.snap.Snapshotter;
import dev.arif.minikv.util.*;
import dev.arif.minikv.wal.WalWriter;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
/**
 * Metrics gateway on one port: HTTP GET /health + /metrics (JSON) and a
 * WebSocket push feed (RFC 6455, hand-rolled — zero runtime deps) that the
 * dashboard subscribes to. Pushes a full state snapshot every 500ms and a
 * wal event per write. Accepts {"type":"snapshot"} from the dashboard.
 * This is the port Render exposes via $PORT; TCP :6380 stays internal there.
 */
public final class MetricsGateway implements AutoCloseable{
  public record RecoveryState(String status,long replayed,long total,int percent){}
  private final int requestedPort;private final Store store;private final CommandExecutor executor;
  private final Stats stats;private final Path dataDir;
  private ServerSocket socket;private ExecutorService pool;private ScheduledExecutorService ticker;
  private final Set<WsClient> clients=ConcurrentHashMap.newKeySet();
  private final ArrayDeque<String> walTail=new ArrayDeque<>();
  private volatile RecoveryState recovery=new RecoveryState("starting",0,0,0);
  private volatile boolean running;private volatile String password;
  public void setPassword(String p){password=(p==null||p.isEmpty())?null:p;}
  public MetricsGateway(int port,Store store,CommandExecutor executor,Stats stats,Path dataDir){
    requestedPort=port;this.store=store;this.executor=executor;this.stats=stats;this.dataDir=dataDir;
    executor.onWalEvent(e->{String json="{\"type\":\"wal\",\"lsn\":"+e.lsn()+",\"op\":"+Json.str(e.op())
      +",\"key\":"+Json.str(e.key())+",\"detail\":"+Json.str(e.detail())
      +",\"crcOk\":true,\"fsyncMs\":"+String.format(Locale.ROOT,"%.3f",e.fsyncMs())+"}";
      synchronized(walTail){walTail.addLast(json);while(walTail.size()>50)walTail.removeFirst();}
      broadcast(json);});
    executor.onSnapshot(()->broadcast(stateJson()));}
  public void setRecovery(RecoveryState r){recovery=r;broadcast(stateJson());}
  public void start()throws IOException{
    socket=new ServerSocket();socket.setReuseAddress(true);
    socket.bind(new InetSocketAddress(requestedPort));
    pool=Executors.newVirtualThreadPerTaskExecutor();running=true;
    Thread accept=new Thread(this::acceptLoop,"gateway-accept");accept.setDaemon(true);accept.start();
    ticker=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"gateway-tick");t.setDaemon(true);return t;});
    ticker.scheduleAtFixedRate(()->{if(!clients.isEmpty())broadcast(stateJson());},500,500,TimeUnit.MILLISECONDS);
    Log.info("gateway","HTTP+WebSocket listening on :"+port()+" (/health /metrics /metrics-ws)");}
  public int port(){return socket.getLocalPort();}
  private void acceptLoop(){while(running){try{Socket s=socket.accept();pool.submit(()->handle(s));}
    catch(IOException e){if(running)Log.warn("gateway","accept failed: "+e.getMessage());}}}
  private void handle(Socket s){
    try{InputStream in=new BufferedInputStream(s.getInputStream());
      String head=readHead(in);if(head==null){s.close();return;}
      String[] lines=head.split("\r\n");String[] req=lines[0].split(" ");
      Map<String,String> h=new HashMap<>();
      for(int i=1;i<lines.length;i++){int c=lines[i].indexOf(':');
        if(c>0)h.put(lines[i].substring(0,c).trim().toLowerCase(Locale.ROOT),lines[i].substring(c+1).trim());}
      String path=req.length>1?req[1]:"/";
      if("websocket".equalsIgnoreCase(h.getOrDefault("upgrade","")))wsSession(s,in,h,path);
      else http(s,path);
    }catch(Exception e){try{s.close();}catch(IOException ignored){}}}
  private String readHead(InputStream in)throws IOException{
    ByteArrayOutputStream b=new ByteArrayOutputStream();int matched=0,c;
    while((c=in.read())!=-1){b.write(c);
      matched=(c=="\r\n\r\n".charAt(matched))?matched+1:(c=='\r'?1:0);
      if(matched==4)break;if(b.size()>16384)return null;}
    return b.size()==0?null:b.toString(StandardCharsets.UTF_8);}
  private void http(Socket s,String path)throws IOException{
    String body;int code=200;
    if(path.startsWith("/health"))body="{\"status\":\"ok\",\"keys\":"+store.size()
      +",\"lsn\":"+executor.currentLsn()+",\"recovery\":"+Json.str(recovery.status())+"}";
    else if(path.startsWith("/metrics"))body=stateJson();
    else if(path.startsWith("/"))body="{\"service\":\"minikv\",\"health\":\"/health\",\"metrics\":\"/metrics\",\"websocket\":\"connect with Upgrade: websocket\"}";
    else{code=404;body="{\"error\":\"not found\"}";}
    byte[] payload=body.getBytes(StandardCharsets.UTF_8);
    OutputStream out=s.getOutputStream();
    out.write(("HTTP/1.1 "+code+" OK\r\nContent-Type: application/json\r\nContent-Length: "+payload.length
      +"\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
    out.write(payload);out.flush();s.close();}
  // ---- WebSocket (RFC 6455 subset: text, ping/pong, close) ----
  private void wsSession(Socket s,InputStream in,Map<String,String> h,String path)throws Exception{
    String key=h.get("sec-websocket-key");
    if(key==null){s.close();return;}
    String accept=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
      .digest((key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.UTF_8)));
    OutputStream out=new BufferedOutputStream(s.getOutputStream());
    out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
      +accept+"\r\nAccess-Control-Allow-Origin: *\r\n\r\n").getBytes(StandardCharsets.UTF_8));out.flush();
    WsClient client=new WsClient(s,out);clients.add(client);
    client.send(stateJson());
    try{while(running){Frame f=readFrame(in);if(f==null)break;
        switch(f.opcode){case 8->{return;}case 9->client.sendFrame(10,f.payload);
          case 1->{String msg=new String(f.payload,StandardCharsets.UTF_8);
            if(msg.contains("\"snapshot\"")&&snapshotAllowed(path,h,msg)){
              try{executor.execute(List.of("SNAPSHOT"));}catch(Exception ignored){}}}
          default->{}}}}
    finally{clients.remove(client);try{s.close();}catch(IOException ignored){}}}
  /** Snapshot action is gated when MINIKV_PASSWORD is set: token via
   *  ?token= query, x-minikv-token header, or {"token":"..."} in the message. */
  private boolean snapshotAllowed(String path,Map<String,String> h,String msg){
    if(password==null)return true;
    if(path.contains("token="+password))return true;
    if(password.equals(h.get("x-minikv-token")))return true;
    return msg.contains("\"token\":\""+password+"\"");}
  private record Frame(int opcode,byte[] payload){}
  private Frame readFrame(InputStream in)throws IOException{
    int b0=in.read();if(b0==-1)return null;int b1=in.read();if(b1==-1)return null;
    int opcode=b0&0x0F;boolean masked=(b1&0x80)!=0;long len=b1&0x7F;
    if(len==126)len=(in.read()<<8)|in.read();
    else if(len==127){len=0;for(int i=0;i<8;i++)len=(len<<8)|in.read();}
    if(len>1024*1024)throw new IOException("ws frame too large");
    byte[] mask=masked?in.readNBytes(4):new byte[4];
    byte[] payload=in.readNBytes((int)len);
    if(payload.length<len)return null;
    if(masked)for(int i=0;i<payload.length;i++)payload[i]^=mask[i%4];
    return new Frame(opcode,payload);}
  private final class WsClient{
    private final Socket socket;private final OutputStream out;
    WsClient(Socket s,OutputStream o){socket=s;out=o;}
    void send(String text){sendFrame(1,text.getBytes(StandardCharsets.UTF_8));}
    synchronized void sendFrame(int opcode,byte[] payload){
      try{ByteArrayOutputStream b=new ByteArrayOutputStream();
        b.write(0x80|opcode);
        if(payload.length<126)b.write(payload.length);
        else if(payload.length<65536){b.write(126);b.write(payload.length>>8);b.write(payload.length);}
        else{b.write(127);for(int i=7;i>=0;i--)b.write((int)(payload.length>>(8*i))&0xFF);}
        b.write(payload);out.write(b.toByteArray());out.flush();
      }catch(IOException e){clients.remove(this);try{socket.close();}catch(IOException ignored){}}}}
  private void broadcast(String json){for(WsClient c:clients)c.send(json);}
  // ---- state JSON (shape consumed by dashboard/src/lib/ws-engine.ts) ----
  public String stateJson(){
    long now=System.currentTimeMillis();
    StringBuilder b=new StringBuilder();
    b.append("{\"type\":\"state\",\"status\":").append(Json.str(recovery.status().equals("online")?"online":"replaying"));
    b.append(",\"stats\":{\"opsPerSec\":").append(stats.opsPerSec())
     .append(",\"keyCount\":").append(store.size())
     .append(",\"walSizeMb\":").append(String.format(Locale.ROOT,"%.3f",walBytes()/1048576.0))
     .append(",\"snapshotLsn\":").append(executor.snapshotLsn())
     .append(",\"currentLsn\":").append(executor.currentLsn())
     .append(",\"uptimeSeconds\":").append(stats.uptimeSeconds())
     .append(",\"connections\":").append(stats.connections.get())
     .append(",\"memoryMb\":").append(stats.memoryMb())
     .append(",\"fsyncP50Ms\":").append(String.format(Locale.ROOT,"%.3f",stats.fsyncP50()))
     .append(",\"evictions\":").append(stats.evictions.get())
     .append(",\"role\":").append(Json.str(executor.isReplica()?"replica":"master"))
     .append(",\"opsHistory\":[");
    List<Long> hist=stats.opsHistory();
    for(int i=0;i<hist.size();i++){if(i>0)b.append(',');b.append(hist.get(i));}
    b.append("]},\"keys\":[");
    int n=0;for(var e:new TreeMap<>(store.snapshotView()).entrySet()){
      if(n++>=200)break;if(n>1)b.append(',');
      long ttl=e.getValue().ttlSeconds(now);
      b.append("{\"key\":").append(Json.str(e.getKey()))
       .append(",\"value\":").append(Json.str(truncate(e.getValue().value(),200)))
       .append(",\"ttlSeconds\":").append(ttl<0?"null":ttl)
       .append(",\"type\":").append(Json.str(e.getValue().type().wire())).append('}');}
    b.append("],\"walTail\":[");
    synchronized(walTail){b.append(String.join(",",walTail));}
    b.append("],\"snapshots\":[");
    try{List<Path> snaps=Snapshotter.snapshots(dataDir);int i=0;
      for(Path p:snaps){if(i++>0)b.append(',');
        boolean current=p.getFileName().toString().equals(executor.snapshotFile());
        b.append("{\"file\":").append(Json.str(p.getFileName().toString()))
         .append(",\"lsn\":").append(current?executor.snapshotLsn():0)
         .append(",\"sizeMb\":").append(String.format(Locale.ROOT,"%.3f",Files.size(p)/1048576.0))
         .append(",\"createdAt\":").append(Json.str(java.time.Instant.ofEpochMilli(Files.getLastModifiedTime(p).toMillis()).toString()))
         .append(",\"state\":").append(Json.str(current?"current":"sealed")).append('}');}
    }catch(IOException ignored){}
    b.append("],\"replay\":{\"progress\":").append(recovery.percent())
     .append(",\"recordsReplayed\":").append(recovery.replayed())
     .append(",\"recordsTotal\":").append(recovery.total())
     .append(",\"activeStep\":").append(recovery.status().equals("online")?3:1)
     .append("}}");
    return b.toString();}
  private long walBytes(){try{long n=0;for(Path p:WalWriter.segments(dataDir))n+=Files.size(p);return n;}catch(IOException e){return 0;}}
  private static String truncate(String s,int max){return s.length()<=max?s:s.substring(0,max)+"…";}
  @Override public void close(){running=false;
    if(ticker!=null)ticker.shutdownNow();
    try{if(socket!=null)socket.close();}catch(IOException ignored){}
    if(pool!=null)pool.shutdownNow();}
}
