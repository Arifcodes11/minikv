package dev.arif.minikv;
import dev.arif.minikv.config.Config;
import dev.arif.minikv.util.Log;
import java.util.concurrent.CountDownLatch;
public final class Main{
  public static void main(String[] args)throws Exception{
    Config config;
    try{config=Config.fromEnv(args);}
    catch(IllegalArgumentException e){System.err.println(e.getMessage());System.exit(2);return;}
    MiniKvServer server=new MiniKvServer(config);
    CountDownLatch stop=new CountDownLatch(1);
    Runtime.getRuntime().addShutdownHook(new Thread(()->{
      Log.info("minikv","shutdown signal — closing (WAL fsynced on close)");server.close();stop.countDown();}));
    server.start();
    stop.await();}
}
