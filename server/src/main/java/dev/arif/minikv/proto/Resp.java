package dev.arif.minikv.proto;
import java.nio.charset.StandardCharsets;
import java.util.List;
/** RESP reply values + encoding. */
public sealed interface Resp{
  byte[] encode();
  record Simple(String s)implements Resp{public byte[] encode(){return ("+"+s+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  record Error(String s)implements Resp{public byte[] encode(){return ("-ERR "+s+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  record Int(long n)implements Resp{public byte[] encode(){return (":"+n+"\r\n").getBytes(StandardCharsets.UTF_8);}}
  record Bulk(String s)implements Resp{public byte[] encode(){
    if(s==null)return "$-1\r\n".getBytes(StandardCharsets.UTF_8);
    byte[] v=s.getBytes(StandardCharsets.UTF_8);
    byte[] head=("$"+v.length+"\r\n").getBytes(StandardCharsets.UTF_8);
    byte[] out=new byte[head.length+v.length+2];
    System.arraycopy(head,0,out,0,head.length);System.arraycopy(v,0,out,head.length,v.length);
    out[out.length-2]='\r';out[out.length-1]='\n';return out;}}
  record Arr(List<String> items)implements Resp{public byte[] encode(){
    StringBuilder b=new StringBuilder("*"+items.size()+"\r\n");
    for(String i:items)b.append(new String(new Bulk(i).encode(),StandardCharsets.UTF_8));
    return b.toString().getBytes(StandardCharsets.UTF_8);}}
  static Resp ok(){return new Simple("OK");}
  static Resp err(String s){return new Error(s);}
}
