package dev.arif.minikv.core;
import dev.arif.minikv.proto.Resp;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/**
 * Per-connection state: auth flag + pub/sub subscriptions + push channel.
 * The default session (unit tests, CLI, seed) is authenticated.
 */
public final class Session implements PubSub.Subscriber{
  private volatile boolean authenticated;
  private final Set<String> channels=ConcurrentHashMap.newKeySet();
  private volatile java.util.function.Consumer<Resp> pusher=r->{};
  public Session(boolean authenticated){this.authenticated=authenticated;}
  public static Session trusted(){return new Session(true);}
  public boolean authenticated(){return authenticated;}
  public void setAuthenticated(boolean a){authenticated=a;}
  public Set<String> channels(){return channels;}
  public void onPush(java.util.function.Consumer<Resp> p){pusher=p;}
  @Override public void push(Resp r){pusher.accept(r);}
}
