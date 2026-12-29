package dev.arif.minikv.core;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/**
 * In-memory store: ConcurrentHashMap + TTL index, lazy expiry on read.
 * Values are String (STRING/COUNTER), LinkedHashMap (HASH),
 * ArrayDeque (LIST) or LinkedHashSet (SET). Collection mutation happens
 * under CommandExecutor's write lock; readers copy before iterating.
 * Access time/frequency are tracked for LRU/LFU eviction.
 */
public final class Store{
  public enum Type{STRING,COUNTER,HASH,LIST,SET;
    public String wire(){return name().toLowerCase(Locale.ROOT);}}
  public static final class Entry{
    private final Object value;private volatile long expireAtMillis;private final Type type;
    private volatile long lastAccess=System.currentTimeMillis();
    private volatile long accessCount=1;
    public Entry(Object value,long expireAtMillis,Type type){
      this.value=value;this.expireAtMillis=expireAtMillis;this.type=type;}
    /** String view: the value itself, or a compact summary for collections. */
    public String value(){
      if(value instanceof String s)return s;
      if(value instanceof Map<?,?> m)return m.size()+" fields";
      if(value instanceof Collection<?> c)return c.size()+" items";
      return String.valueOf(value);}
    public Object raw(){return value;}
    public long expireAtMillis(){return expireAtMillis;}
    public Type type(){return type;}
    public long lastAccess(){return lastAccess;}
    public long accessCount(){return accessCount;}
    void touch(){lastAccess=System.currentTimeMillis();accessCount++;}
    void setExpireAt(long e){expireAtMillis=e;}
    public boolean expired(long now){return expireAtMillis>0&&expireAtMillis<=now;}
    public long ttlSeconds(long now){return expireAtMillis==0?-1:Math.max(0,(expireAtMillis-now+999)/1000);}
    /** Rough heap estimate for maxmemory accounting (key + value + overhead). */
    public long approxBytes(String key){
      long n=64+key.getBytes(StandardCharsets.UTF_8).length;
      if(value instanceof String s)n+=s.getBytes(StandardCharsets.UTF_8).length;
      else if(value instanceof Map<?,?> m)for(var e:m.entrySet())
        n+=48+str(e.getKey())+str(e.getValue());
      else if(value instanceof Collection<?> c)for(Object o:c)n+=32+str(o);
      return n;}
    private static long str(Object o){return o==null?0:o.toString().getBytes(StandardCharsets.UTF_8).length;}
    Entry copy(){
      Object v=value;
      if(value instanceof Map<?,?> m)v=new LinkedHashMap<>(m);
      else if(value instanceof Deque<?> d)v=new ArrayDeque<>(d);
      else if(value instanceof Set<?> s)v=new LinkedHashSet<>(s);
      Entry e=new Entry(v,expireAtMillis,type);e.lastAccess=lastAccess;e.accessCount=accessCount;return e;}}
  private final ConcurrentHashMap<String,Entry> map=new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String,Long> ttlIndex=new ConcurrentHashMap<>();
  public Entry get(String key){Entry e=map.get(key);if(e==null)return null;
    if(e.expired(System.currentTimeMillis())){remove(key,e);return null;}
    e.touch();return e;}
  /** Like get, without touching access stats (eviction/snapshot scans). */
  public Entry peek(String key){Entry e=map.get(key);
    if(e==null||e.expired(System.currentTimeMillis()))return null;return e;}
  public void put(String key,Object value,long expireAt,Type type){
    map.put(key,new Entry(value,expireAt,type));
    if(expireAt>0)ttlIndex.put(key,expireAt);else ttlIndex.remove(key);}
  public boolean remove(String key){ttlIndex.remove(key);return map.remove(key)!=null;}
  private void remove(String key,Entry e){if(map.remove(key,e))ttlIndex.remove(key);}
  public boolean expire(String key,long expireAt){Entry e=peek(key);if(e==null)return false;
    e.setExpireAt(expireAt);
    if(expireAt>0)ttlIndex.put(key,expireAt);else ttlIndex.remove(key);return true;}
  public void clear(){map.clear();ttlIndex.clear();}
  public int size(){return map.size();}
  public long approxBytes(){long n=0;long now=System.currentTimeMillis();
    for(var e:map.entrySet())if(!e.getValue().expired(now))n+=e.getValue().approxBytes(e.getKey());
    return n;}
  /** Evict expired keys; returns count. Called by the sweeper every 100ms. */
  public int sweepExpired(){long now=System.currentTimeMillis();int n=0;
    for(var en:ttlIndex.entrySet())if(en.getValue()<=now){Entry e=map.get(en.getKey());
      if(e!=null&&e.expired(now)){remove(en.getKey(),e);n++;}else ttlIndex.remove(en.getKey(),en.getValue());}
    return n;}
  /** Deep-copied view of live entries (safe to iterate off-lock). */
  public Map<String,Entry> snapshotView(){long now=System.currentTimeMillis();Map<String,Entry> out=new HashMap<>();
    map.forEach((k,e)->{if(!e.expired(now))out.put(k,e.copy());});return out;}
  public List<String> keysMatching(String glob,int limit){
    List<String> out=new ArrayList<>();
    for(String k:sortedKeys()){if(out.size()>=limit)break;
      if(globMatch(glob,k))out.add(k);}
    return out;}
  /** All live keys, sorted — the stable order SCAN walks. */
  public List<String> sortedKeys(){long now=System.currentTimeMillis();List<String> out=new ArrayList<>();
    map.forEach((k,e)->{if(!e.expired(now))out.add(k);});
    Collections.sort(out);return out;}
  public static boolean globMatch(String p,String s){int pi=0,si=0,star=-1,mark=0;
    while(si<s.length()){if(pi<p.length()&&(p.charAt(pi)=='?'||p.charAt(pi)==s.charAt(si))){pi++;si++;}
      else if(pi<p.length()&&p.charAt(pi)=='*'){star=pi++;mark=si;}
      else if(star>=0){pi=star+1;si=++mark;}else return false;}
    while(pi<p.length()&&p.charAt(pi)=='*')pi++;return pi==p.length();}
}
