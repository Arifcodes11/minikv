package dev.arif.minikv.core;
import dev.arif.minikv.proto.Resp;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/** In-memory pub/sub broker. Messages are not WAL-logged (like Redis). */
public final class PubSub{
  public interface Subscriber{void push(Resp r);}
  private final ConcurrentHashMap<String,Set<Subscriber>> channels=new ConcurrentHashMap<>();
  public int subscribe(Subscriber s,String channel){
    channels.computeIfAbsent(channel,c->ConcurrentHashMap.newKeySet()).add(s);
    return channelCountFor(s);}
  public int unsubscribe(Subscriber s,String channel){
    Set<Subscriber> set=channels.get(channel);
    if(set!=null){set.remove(s);if(set.isEmpty())channels.remove(channel,set);}
    return channelCountFor(s);}
  public void unsubscribeAll(Subscriber s){
    for(String c:List.copyOf(channels.keySet()))unsubscribe(s,c);}
  /** Deliver to all subscribers; returns receiver count. */
  public int publish(String channel,String message){
    Set<Subscriber> set=channels.get(channel);if(set==null||set.isEmpty())return 0;
    Resp msg=new Resp.Nested(List.of(new Resp.Bulk("message"),
      new Resp.Bulk(channel),new Resp.Bulk(message)));
    int n=0;for(Subscriber s:set){s.push(msg);n++;}
    return n;}
  public int channelCount(){return channels.size();}
  public int subscriberCount(String channel){
    Set<Subscriber> set=channels.get(channel);return set==null?0:set.size();}
  private int channelCountFor(Subscriber s){
    int n=0;for(Set<Subscriber> set:channels.values())if(set.contains(s))n++;return n;}
}
