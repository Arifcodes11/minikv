package dev.arif.minikv.config;
import java.nio.file.Path;
import java.util.Map;
/**
 * Runtime configuration: env vars, overridable by --flags.
 * Secrets (password, TLS keystore password) come from env only, never code.
 */
public record Config(int port,int wsPort,Path dataDir,FsyncPolicy fsync,long snapshotOps,
    long segmentMaxBytes,String password,long maxMemory,EvictionPolicy eviction,
    String tlsKeystore,String tlsPassword,String clusterNodes,String clusterSelf,String replicaOf){
  public enum FsyncPolicy{ALWAYS,EVERYSEC,NO;
    static FsyncPolicy parse(String s){return switch(s.trim().toLowerCase()){case "always"->ALWAYS;case "everysec"->EVERYSEC;case "no"->NO;default->throw new IllegalArgumentException("MINIKV_FSYNC must be always|everysec|no");};}}
  public enum EvictionPolicy{NOEVICTION,ALLKEYS_LRU,ALLKEYS_LFU,VOLATILE_TTL;
    static EvictionPolicy parse(String s){return switch(s.trim().toLowerCase()){
      case "noeviction"->NOEVICTION;case "allkeys-lru"->ALLKEYS_LRU;
      case "allkeys-lfu"->ALLKEYS_LFU;case "volatile-ttl"->VOLATILE_TTL;
      default->throw new IllegalArgumentException(
        "MINIKV_EVICTION must be noeviction|allkeys-lru|allkeys-lfu|volatile-ttl");};}}
  /** Defaults for tests / embedding (auth off, no eviction cap, no TLS/cluster). */
  public Config(int port,int wsPort,Path dataDir,FsyncPolicy fsync,long snapshotOps,long segmentMaxBytes){
    this(port,wsPort,dataDir,fsync,snapshotOps,segmentMaxBytes,null,0,
      EvictionPolicy.ALLKEYS_LRU,null,null,null,null,null);}
  public boolean authEnabled(){return password!=null&&!password.isEmpty();}
  public boolean tlsEnabled(){return tlsKeystore!=null&&!tlsKeystore.isBlank();}
  public boolean clusterEnabled(){return clusterNodes!=null&&!clusterNodes.isBlank();}
  public static Config fromEnv(String[] args){return from(System.getenv(),args);}
  public static Config from(Map<String,String> env,String[] args){
    int port=Integer.parseInt(env.getOrDefault("MINIKV_PORT","6380"));
    // Render (and similar PaaS) inject PORT: the HTTP/WebSocket gateway must bind it.
    int ws=Integer.parseInt(env.getOrDefault("MINIKV_WS_PORT",env.getOrDefault("PORT","8080")));
    Path data=Path.of(env.getOrDefault("MINIKV_DATA_DIR","./data"));
    FsyncPolicy fs=FsyncPolicy.parse(env.getOrDefault("MINIKV_FSYNC","always"));
    long snap=Long.parseLong(env.getOrDefault("MINIKV_SNAPSHOT_OPS","10000"));
    long seg=Long.parseLong(env.getOrDefault("MINIKV_SEGMENT_BYTES","16777216"));
    String password=env.get("MINIKV_PASSWORD");
    long maxMem=parseBytes(env.getOrDefault("MINIKV_MAXMEMORY","0"));
    EvictionPolicy ev=EvictionPolicy.parse(env.getOrDefault("MINIKV_EVICTION","allkeys-lru"));
    String tlsKs=env.get("MINIKV_TLS_KEYSTORE"),tlsPw=env.get("MINIKV_TLS_PASSWORD");
    String clusterNodes=env.get("MINIKV_CLUSTER_NODES"),clusterSelf=env.get("MINIKV_CLUSTER_SELF");
    String replicaOf=env.get("MINIKV_REPLICAOF");
    for(int i=0;i<args.length;i++){String a=args[i];
      String v=i+1<args.length?args[i+1]:null;
      switch(a){case "--port"->{port=Integer.parseInt(req(a,v));i++;}
        case "--ws-port"->{ws=Integer.parseInt(req(a,v));i++;}
        case "--data"->{data=Path.of(req(a,v));i++;}
        case "--fsync"->{fs=FsyncPolicy.parse(req(a,v));i++;}
        case "--snapshot-ops"->{snap=Long.parseLong(req(a,v));i++;}
        case "--segment-bytes"->{seg=Long.parseLong(req(a,v));i++;}
        case "--maxmemory"->{maxMem=parseBytes(req(a,v));i++;}
        case "--eviction"->{ev=EvictionPolicy.parse(req(a,v));i++;}
        case "--replicaof"->{replicaOf=req(a,v);i++;}
        case "--help"->throw new IllegalArgumentException("usage: minikv [--port 6380] [--ws-port 8080] [--data ./data] [--fsync always|everysec|no] [--snapshot-ops 10000] [--segment-bytes N] [--maxmemory BYTES] [--eviction POLICY] [--replicaof host:port]  (password/TLS/cluster via MINIKV_* env)");
        default->throw new IllegalArgumentException("unknown argument: "+a);}}
    if(port<0||port>65535||ws<0||ws>65535)throw new IllegalArgumentException("port out of range");
    if(snap<0||seg<4096)throw new IllegalArgumentException("snapshot-ops>=0 and segment-bytes>=4096 required");
    if(maxMem<0)throw new IllegalArgumentException("MINIKV_MAXMEMORY must be >= 0");
    if(tlsKs!=null&&!tlsKs.isBlank()&&(tlsPw==null||tlsPw.isEmpty()))
      throw new IllegalArgumentException("MINIKV_TLS_PASSWORD is required with MINIKV_TLS_KEYSTORE");
    if(clusterNodes!=null&&!clusterNodes.isBlank()&&(clusterSelf==null||clusterSelf.isBlank()))
      throw new IllegalArgumentException("MINIKV_CLUSTER_SELF is required with MINIKV_CLUSTER_NODES");
    return new Config(port,ws,data,fs,snap,seg,password,maxMem,ev,tlsKs,tlsPw,clusterNodes,clusterSelf,replicaOf);}
  /** Bytes, optionally suffixed kb/mb/gb (1024-based). */
  static long parseBytes(String s){
    s=s.trim().toLowerCase();long mult=1;
    if(s.endsWith("kb")){mult=1024;s=s.substring(0,s.length()-2);}
    else if(s.endsWith("mb")){mult=1024*1024;s=s.substring(0,s.length()-2);}
    else if(s.endsWith("gb")){mult=1024L*1024*1024;s=s.substring(0,s.length()-2);}
    return Long.parseLong(s.trim())*mult;}
  private static String req(String a,String v){if(v==null)throw new IllegalArgumentException(a+" needs a value");return v;}
}
