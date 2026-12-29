package dev.arif.minikv.core;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/** In-memory store: ConcurrentHashMap + TTL index, lazy expiry on read. */
public final class Store{
  public enum Type{STRING,COUNTER}
  public record Entry(String value,long expireAtMillis,Type type){
    public boolean expired(long now){return expireAtMillis>0&&expireAtMillis<=now;}
    public long ttlSeconds(long now){return expireAtMillis==0?-1:Math.max(0,(expireAtMillis-now+999)/1000);}}
  private final ConcurrentHashMap<String,Entry> map=new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String,Long> ttlIndex=new ConcurrentHashMap<>();
  public Entry get(String key){Entry e=map.get(key);if(e==null)return null;
    if(e.expired(System.currentTimeMillis())){remove(key,e);return null;}return e;}
  public void put(String key,String value,long expireAt,Type type){
    map.put(key,new Entry(value,expireAt,type));
    if(expireAt>0)ttlIndex.put(key,expireAt);else ttlIndex.remove(key);}
  public boolean remove(String key){ttlIndex.remove(key);return map.remove(key)!=null;}
  private void remove(String key,Entry e){if(map.remove(key,e))ttlIndex.remove(key);}
  public boolean expire(String key,long expireAt){Entry e=get(key);if(e==null)return false;
    put(key,e.value(),expireAt,e.type());return true;}
  public void clear(){map.clear();ttlIndex.clear();}
  public int size(){return map.size();}
  /** Evict expired keys; returns count. Called by the sweeper every 100ms. */
  public int sweepExpired(){long now=System.currentTimeMillis();int n=0;
    for(var en:ttlIndex.entrySet())if(en.getValue()<=now){Entry e=map.get(en.getKey());
      if(e!=null&&e.expired(now)){remove(en.getKey(),e);n++;}else ttlIndex.remove(en.getKey(),en.getValue());}
    return n;}
  public Map<String,Entry> snapshotView(){long now=System.currentTimeMillis();Map<String,Entry> out=new HashMap<>();
    map.forEach((k,e)->{if(!e.expired(now))out.put(k,e);});return out;}
  public List<String> keysMatching(String glob,int limit){long now=System.currentTimeMillis();List<String> out=new ArrayList<>();
    for(var en:map.entrySet()){if(out.size()>=limit)break;
      if(!en.getValue().expired(now)&&globMatch(glob,en.getKey()))out.add(en.getKey());}
    Collections.sort(out);return out;}
  static boolean globMatch(String p,String s){int pi=0,si=0,star=-1,mark=0;
    while(si<s.length()){if(pi<p.length()&&(p.charAt(pi)=='?'||p.charAt(pi)==s.charAt(si))){pi++;si++;}
      else if(pi<p.length()&&p.charAt(pi)=='*'){star=pi++;mark=si;}
      else if(star>=0){pi=star+1;si=++mark;}else return false;}
    while(pi<p.length()&&p.charAt(pi)=='*')pi++;return pi==p.length();}
}
