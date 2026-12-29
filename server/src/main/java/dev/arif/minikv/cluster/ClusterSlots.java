package dev.arif.minikv.cluster;
import java.nio.charset.StandardCharsets;
import java.util.*;
/**
 * Static hash-slot map (Redis Cluster slot math, no gossip/failover):
 * CRC16/XMODEM of the key (or its {hash-tag}) mod 16384.
 * Config: MINIKV_CLUSTER_NODES="id@host:port:0-8191,id2@host:port:8192-16383"
 * and MINIKV_CLUSTER_SELF=id. Keys outside the self range get -MOVED.
 */
public final class ClusterSlots{
  public record Node(String id,String host,int port,int start,int end){
    public boolean owns(int slot){return slot>=start&&slot<=end;}
    public String addr(){return host+":"+port;}}
  private final List<Node> nodes;private final Node self;
  private ClusterSlots(List<Node> nodes,Node self){this.nodes=nodes;this.self=self;}
  public static ClusterSlots parse(String spec,String selfId){
    if(spec==null||spec.isBlank())return null;
    List<Node> nodes=new ArrayList<>();Node self=null;
    for(String part:spec.split(",")){part=part.trim();if(part.isEmpty())continue;
      int at=part.indexOf('@');if(at<0)throw new IllegalArgumentException("cluster node must be id@host:port:start-end: "+part);
      String id=part.substring(0,at),rest=part.substring(at+1);
      String[] hp=rest.split(":");if(hp.length!=3)throw new IllegalArgumentException("cluster node must be id@host:port:start-end: "+part);
      String[] range=hp[2].split("-");if(range.length!=2)throw new IllegalArgumentException("bad slot range: "+part);
      Node n=new Node(id,hp[0],Integer.parseInt(hp[1]),
        Integer.parseInt(range[0]),Integer.parseInt(range[1]));
      if(n.start()<0||n.end()>16383||n.start()>n.end())
        throw new IllegalArgumentException("slot range out of bounds: "+part);
      nodes.add(n);if(id.equals(selfId))self=n;}
    if(self==null)throw new IllegalArgumentException(
      "MINIKV_CLUSTER_SELF must match a node id in MINIKV_CLUSTER_NODES");
    return new ClusterSlots(List.copyOf(nodes),self);}
  public List<Node> nodes(){return nodes;}
  public Node self(){return self;}
  public Node owner(int slot){for(Node n:nodes)if(n.owns(slot))return n;return null;}
  public static int keySlot(String key){
    int open=key.indexOf('{'),close=key.indexOf('}',open+1);
    String hashed=(open>=0&&close>open+1)?key.substring(open+1,close):key;
    return crc16(hashed.getBytes(StandardCharsets.UTF_8))%16384;}
  /** CRC16/XMODEM (poly 0x1021), same as Redis Cluster. */
  public static int crc16(byte[] data){
    int crc=0;
    for(byte b:data){crc^=(b&0xFF)<<8;
      for(int i=0;i<8;i++)crc=(crc&0x8000)!=0?((crc<<1)^0x1021):(crc<<1);
      crc&=0xFFFF;}
    return crc;}
}
