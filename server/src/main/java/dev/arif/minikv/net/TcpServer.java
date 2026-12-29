package dev.arif.minikv.net;
import dev.arif.minikv.core.*;
import dev.arif.minikv.proto.*;
import dev.arif.minikv.repl.ReplicationManager;
import dev.arif.minikv.util.Log;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.*;
import javax.net.ssl.*;
/**
 * RESP-lite TCP listener; one virtual thread per connection.
 * Per-connection Session carries auth + pub/sub state. Optional TLS via
 * a PKCS12/JKS keystore (MINIKV_TLS_KEYSTORE + MINIKV_TLS_PASSWORD).
 * PSYNC hands the socket to the replication manager (leader side).
 */
public final class TcpServer implements AutoCloseable{
  private final int requestedPort;private final CommandExecutor executor;private final Stats stats;
  private ServerSocket socket;private ExecutorService pool;private volatile boolean running;
  private String tlsKeystore,tlsPassword;
  private volatile ReplicationManager replication;
  public TcpServer(int port,CommandExecutor executor,Stats stats){requestedPort=port;this.executor=executor;this.stats=stats;}
  public void setTls(String keystore,String password){tlsKeystore=keystore;tlsPassword=password;}
  public void setReplication(ReplicationManager r){replication=r;}
  public void start()throws IOException{
    socket=tlsKeystore!=null?tlsSocket():new ServerSocket();
    socket.setReuseAddress(true);
    socket.bind(new InetSocketAddress(requestedPort));
    pool=Executors.newVirtualThreadPerTaskExecutor();running=true;
    Thread accept=new Thread(this::acceptLoop,"tcp-accept");accept.setDaemon(true);accept.start();
    Log.info("net","TCP listening on :"+port()+(tlsKeystore!=null?" (TLS)":"")
      +" (virtual thread per connection)");}
  private ServerSocket tlsSocket()throws IOException{
    try{
      char[] pw=tlsPassword.toCharArray();
      KeyStore ks=loadKeyStore(Path.of(tlsKeystore),pw);
      KeyManagerFactory kmf=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
      kmf.init(ks,pw);
      SSLContext ctx=SSLContext.getInstance("TLS");
      ctx.init(kmf.getKeyManagers(),null,null);
      return ctx.getServerSocketFactory().createServerSocket();
    }catch(IOException e){throw e;}
    catch(Exception e){throw new IOException("TLS setup failed: "+e.getMessage(),e);}}
  static KeyStore loadKeyStore(Path file,char[] pw)throws Exception{
    for(String type:List.of("PKCS12","JKS")){
      try{KeyStore ks=KeyStore.getInstance(type);
        try(InputStream in=Files.newInputStream(file)){ks.load(in,pw);}
        return ks;
      }catch(Exception ignored){/* try next format */}}
    throw new IOException("cannot load keystore (PKCS12 or JKS expected): "+file);}
  public int port(){return socket.getLocalPort();}
  private void acceptLoop(){while(running){try{Socket s=socket.accept();pool.submit(()->handle(s));}
    catch(IOException e){if(running)Log.warn("net","accept failed: "+e.getMessage());}}}
  private void handle(Socket s){stats.connections.incrementAndGet();
    Session session=new Session(!executor.authEnabled());
    try(s){s.setTcpNoDelay(true);
      InputStream in=new BufferedInputStream(s.getInputStream());
      OutputStream rawOut=new BufferedOutputStream(s.getOutputStream());
      Object writeMu=new Object();
      java.util.function.Consumer<Resp> writer=r->{
        synchronized(writeMu){try{rawOut.write(r.encode());rawOut.flush();}
          catch(IOException ignored){}}};
      session.onPush(writer);
      List<String> args;
      while((args=Parser.readCommand(in))!=null){
        if(!args.isEmpty()&&args.get(0).equalsIgnoreCase("PSYNC")){
          if(executor.authEnabled()&&!session.authenticated()){
            writer.accept(Resp.coded("NOAUTH","Authentication required."));continue;}
          if(replication==null){writer.accept(Resp.err("replication not available"));continue;}
          synchronized(writeMu){replication.handlePsync(s,in,rawOut);}
          break;}
        writer.accept(executor.execute(args,session));}
    }catch(Parser.ProtocolException e){
      try{OutputStream out=s.getOutputStream();
        out.write(Resp.err("protocol error: "+e.getMessage()).encode());out.flush();}
      catch(IOException ignored){}
    }catch(IOException ignored){/* client went away */}
    finally{executor.pubSub().unsubscribeAll(session);
      stats.connections.decrementAndGet();}}
  @Override public void close(){running=false;
    try{if(socket!=null)socket.close();}catch(IOException ignored){}
    if(pool!=null)pool.shutdownNow();}
}
