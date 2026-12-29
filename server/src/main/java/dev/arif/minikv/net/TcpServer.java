package dev.arif.minikv.net;
import dev.arif.minikv.core.*;
import dev.arif.minikv.proto.*;
import dev.arif.minikv.util.Log;
import java.io.*;
import java.net.*;
import java.util.List;
import java.util.concurrent.*;
/** RESP-lite TCP listener; one virtual thread per connection. */
public final class TcpServer implements AutoCloseable{
  private final int requestedPort;private final CommandExecutor executor;private final Stats stats;
  private ServerSocket socket;private ExecutorService pool;private volatile boolean running;
  public TcpServer(int port,CommandExecutor executor,Stats stats){requestedPort=port;this.executor=executor;this.stats=stats;}
  public void start()throws IOException{
    socket=new ServerSocket();socket.setReuseAddress(true);
    socket.bind(new InetSocketAddress(requestedPort));
    pool=Executors.newVirtualThreadPerTaskExecutor();running=true;
    Thread accept=new Thread(this::acceptLoop,"tcp-accept");accept.setDaemon(true);accept.start();
    Log.info("net","TCP listening on :"+port()+" (virtual thread per connection)");}
  public int port(){return socket.getLocalPort();}
  private void acceptLoop(){while(running){try{Socket s=socket.accept();pool.submit(()->handle(s));}
    catch(IOException e){if(running)Log.warn("net","accept failed: "+e.getMessage());}}}
  private void handle(Socket s){stats.connections.incrementAndGet();
    try(s){s.setTcpNoDelay(true);
      InputStream in=new BufferedInputStream(s.getInputStream());
      OutputStream out=new BufferedOutputStream(s.getOutputStream());
      List<String> args;
      while((args=Parser.readCommand(in))!=null){
        out.write(executor.execute(args).encode());out.flush();}
    }catch(Parser.ProtocolException e){
      try{OutputStream out=s.getOutputStream();out.write(Resp.err("protocol error: "+e.getMessage()).encode());out.flush();}catch(IOException ignored){}
    }catch(IOException ignored){/* client went away */}
    finally{stats.connections.decrementAndGet();}}
  @Override public void close(){running=false;
    try{if(socket!=null)socket.close();}catch(IOException ignored){}
    if(pool!=null)pool.shutdownNow();}
}
