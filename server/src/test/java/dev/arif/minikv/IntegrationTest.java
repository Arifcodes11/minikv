package dev.arif.minikv;
import dev.arif.minikv.config.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
class IntegrationTest{
  @TempDir Path dir;
  private Config config(Path data,Config.FsyncPolicy fs){
    return new Config(0,0,data,fs,0,1<<20);}
  private String send(Socket s,String inline)throws IOException{
    s.getOutputStream().write((inline+"\r\n").getBytes(StandardCharsets.UTF_8));
    s.getOutputStream().flush();
    return readResp(new BufferedInputStream(s.getInputStream()));}
  // note: fresh buffered stream per call is fine for one-reply-at-a-time tests
  private String readResp(InputStream in)throws IOException{
    int t=in.read();String line=readLine(in);
    if(t=='$'){int n=Integer.parseInt(line.trim());if(n==-1)return "(nil)";
      byte[] b=in.readNBytes(n);in.read();in.read();return new String(b,StandardCharsets.UTF_8);}
    return line;}
  private String readLine(InputStream in)throws IOException{
    ByteArrayOutputStream b=new ByteArrayOutputStream();int c;
    while((c=in.read())!=-1){if(c=='\n')break;if(c!='\r')b.write(c);}
    return b.toString(StandardCharsets.UTF_8);}
  @Test void socketRoundTripHealthAndWebSocket()throws Exception{
    try(MiniKvServer server=new MiniKvServer(config(dir,Config.FsyncPolicy.ALWAYS))){
      server.start();
      try(Socket s=new Socket("127.0.0.1",server.tcpPort())){
        assertEquals("OK",send(s,"SET user:1 alice"));
        assertEquals("alice",send(s,"GET user:1"));
        assertEquals("1",send(s,"INCR n"));}
      HttpClient http=HttpClient.newHttpClient();
      var health=http.send(HttpRequest.newBuilder(
        URI.create("http://127.0.0.1:"+server.gatewayPort()+"/health")).build(),
        HttpResponse.BodyHandlers.ofString());
      assertEquals(200,health.statusCode());assertTrue(health.body().contains("\"status\":\"ok\""));
      // WebSocket push feed
      CompletableFuture<String> first=new CompletableFuture<>();
      WebSocket ws=http.newWebSocketBuilder().buildAsync(
        URI.create("ws://127.0.0.1:"+server.gatewayPort()+"/metrics"),new WebSocket.Listener(){
          public CompletionStage<?> onText(WebSocket w,CharSequence data,boolean last){
            first.complete(data.toString());w.request(1);return null;}}).get(5,TimeUnit.SECONDS);
      String state=first.get(5,TimeUnit.SECONDS);
      assertTrue(state.contains("\"type\":\"state\"")&&state.contains("user:1"),state);
      ws.sendClose(WebSocket.NORMAL_CLOSURE,"done").get(5,TimeUnit.SECONDS);}}
  @Test void killMinus9LosesNothingAcknowledged()throws Exception{
    Path data=dir.resolve("killdata");
    String cp=System.getProperty("java.class.path");
    String java=Path.of(System.getProperty("java.home"),"bin","java").toString();
    int tcp=freePort(),gw=freePort();
    Process p1=startServer(java,cp,data,tcp,gw);
    try{waitHealth(gw);
      try(Socket s=new Socket("127.0.0.1",tcp)){
        assertEquals("OK",send(s,"SET user:1 alice"));
        assertEquals("1",send(s,"INCR counter"));
        assertEquals("OK",send(s,"SET session:9f2 token EX 3600"));}}
    finally{p1.destroyForcibly();p1.waitFor();} // kill -9: no shutdown hook, no close
    Process p2=startServer(java,cp,data,tcp,gw);
    try{waitHealth(gw);
      try(Socket s=new Socket("127.0.0.1",tcp)){
        assertEquals("alice",send(s,"GET user:1"));
        assertEquals("1",send(s,"GET counter"));
        assertEquals("token",send(s,"GET session:9f2"));}}
    finally{p2.destroyForcibly();p2.waitFor();}}
  @Test void benchmarkSmoke()throws Exception{
    for(Config.FsyncPolicy fs:List.of(Config.FsyncPolicy.ALWAYS,Config.FsyncPolicy.NO)){
      Path data=dir.resolve("bench-"+fs);
      try(MiniKvServer server=new MiniKvServer(config(data,fs))){
        server.start();int ops=2000;long t0=System.nanoTime();
        try(Socket s=new Socket("127.0.0.1",server.tcpPort())){
          var out=new BufferedOutputStream(s.getOutputStream());
          var in=new BufferedInputStream(s.getInputStream());
          for(int i=0;i<ops;i++){out.write(("SET bench:"+i+" v"+i+"\r\n").getBytes(StandardCharsets.UTF_8));}
          out.flush();
          for(int i=0;i<ops;i++)assertEquals("OK",readResp(in));}
        double secs=(System.nanoTime()-t0)/1e9;
        System.out.printf("BENCH fsync=%s pipelined SET: %d ops in %.2fs = %.0f ops/sec%n",fs,ops,secs,ops/secs);
        assertTrue(ops/secs>100,"sanity floor");}}}
  private Process startServer(String java,String cp,Path data,int tcp,int gw)throws IOException{
    return new ProcessBuilder(java,"-cp",cp,"dev.arif.minikv.Main",
      "--port",String.valueOf(tcp),"--ws-port",String.valueOf(gw),
      "--data",data.toString(),"--fsync","always")
      .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();}
  private void waitHealth(int gw)throws Exception{
    HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    for(int i=0;i<100;i++){try{var r=http.send(HttpRequest.newBuilder(
        URI.create("http://127.0.0.1:"+gw+"/health")).build(),HttpResponse.BodyHandlers.ofString());
        if(r.statusCode()==200)return;}catch(Exception ignored){}
      Thread.sleep(100);}
    fail("server did not become healthy");}
  private int freePort()throws IOException{try(ServerSocket s=new ServerSocket(0)){return s.getLocalPort();}}
}
