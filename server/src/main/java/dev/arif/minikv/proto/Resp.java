package dev.arif.minikv.proto;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
/** RESP reply values + encoding. */
public sealed interface Resp{
  byte[] encode();
  record Simple(String s)implements Resp{public byte[] encode(){return ("+"+s+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  record Error(String s)implements Resp{public byte[] encode(){return ("-ERR "+s+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  /** Error with its own code, e.g. NOAUTH / MOVED / READONLY / WRONGTYPE. */
  record CodedError(String code,String s)implements Resp{
    public byte[] encode(){return ("-"+code+" "+s+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  record Int(long n)implements Resp{public byte[] encode(){return (":"+n+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  record Bulk(String s)implements Resp{public byte[] encode(){
    if(s==null)return "$-1\r\n".getBytes(StandardCharsets.UTF_8);
    byte[] v=s.getBytes(StandardCharsets.UTF_8);
    byte[] head=("$"+v.length+"\r\n").getBytes(StandardCharsets.UTF_8);
    byte[] out=new byte[head.length+v.length+2];
    System.arraycopy(head,0,out,0,head.length);System.arraycopy(v,0,out,head.length,v.length);
    out[out.length-2]='\r';out[out.length-1]='\n';return out;}}
  record Arr(List<String> items)implements Resp{public byte[] encode(){
    ByteArrayOutputStream b=new ByteArrayOutputStream();
    b.writeBytes(("*"+items.size()+"\r\n").getBytes(StandardCharsets.UTF_8));
    for(String i:items)b.writeBytes(new Bulk(i).encode());
    return b.toByteArray();}}
  /** Nested array (SCAN cursor reply, pub/sub push messages). */
  record Nested(List<Resp> items)implements Resp{public byte[] encode(){
    ByteArrayOutputStream b=new ByteArrayOutputStream();
    b.writeBytes(("*"+items.size()+"\r\n").getBytes(StandardCharsets.UTF_8));
    for(Resp r:items)b.writeBytes(r.encode());
    return b.toByteArray();}}
  static Resp ok(){return new Simple("OK");}
  static Resp err(String s){return new Error(s);}
  static Resp coded(String code,String s){return new CodedError(code,s);}
}
