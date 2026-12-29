package dev.arif.minikv.config;
import java.nio.file.Path;
import java.util.Map;
/** Runtime configuration: env vars, overridable by --flags. No secrets. */
public record Config(int port,int wsPort,Path dataDir,FsyncPolicy fsync,long snapshotOps,long segmentMaxBytes){
  public enum FsyncPolicy{ALWAYS,EVERYSEC,NO;
    static FsyncPolicy parse(String s){return switch(s.trim().toLowerCase()){case "always"->ALWAYS;case "everysec"->EVERYSEC;case "no"->NO;default->throw new IllegalArgumentException("MINIKV_FSYNC must be always|everysec|no");};}}
  public static Config fromEnv(String[] args){return from(System.getenv(),args);}
  public static Config from(Map<String,String> env,String[] args){
    int port=Integer.parseInt(env.getOrDefault("MINIKV_PORT","6380"));
    // Render (and similar PaaS) inject PORT: the HTTP/WebSocket gateway must bind it.
    int ws=Integer.parseInt(env.getOrDefault("MINIKV_WS_PORT",env.getOrDefault("PORT","8080")));
    Path data=Path.of(env.getOrDefault("MINIKV_DATA_DIR","./data"));
    FsyncPolicy fs=FsyncPolicy.parse(env.getOrDefault("MINIKV_FSYNC","always"));
    long snap=Long.parseLong(env.getOrDefault("MINIKV_SNAPSHOT_OPS","10000"));
    long seg=Long.parseLong(env.getOrDefault("MINIKV_SEGMENT_BYTES","16777216"));
    for(int i=0;i<args.length;i++){String a=args[i];
      String v=i+1<args.length?args[i+1]:null;
      switch(a){case "--port"->{port=Integer.parseInt(req(a,v));i++;}
        case "--ws-port"->{ws=Integer.parseInt(req(a,v));i++;}
        case "--data"->{data=Path.of(req(a,v));i++;}
        case "--fsync"->{fs=FsyncPolicy.parse(req(a,v));i++;}
        case "--snapshot-ops"->{snap=Long.parseLong(req(a,v));i++;}
        case "--segment-bytes"->{seg=Long.parseLong(req(a,v));i++;}
        case "--help"->throw new IllegalArgumentException("usage: minikv [--port 6380] [--ws-port 8080] [--data ./data] [--fsync always|everysec|no] [--snapshot-ops 10000] [--segment-bytes N]");
        default->throw new IllegalArgumentException("unknown argument: "+a);}}
    if(port<0||port>65535||ws<0||ws>65535)throw new IllegalArgumentException("port out of range");
    if(snap<0||seg<4096)throw new IllegalArgumentException("snapshot-ops>=0 and segment-bytes>=4096 required");
    return new Config(port,ws,data,fs,snap,seg);}
  private static String req(String a,String v){if(v==null)throw new IllegalArgumentException(a+" needs a value");return v;}
}
