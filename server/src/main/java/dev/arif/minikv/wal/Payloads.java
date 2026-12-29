package dev.arif.minikv.wal;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Length-prefixed string lists — the payload format for collection ops. */
public final class Payloads{
  private Payloads(){}
  public static byte[] strings(List<String> items){
    ByteArrayOutputStream b=new ByteArrayOutputStream();
    for(String s:items){byte[] v=s.getBytes(StandardCharsets.UTF_8);
      b.write(v.length>>>24);b.write(v.length>>>16);b.write(v.length>>>8);b.write(v.length);
      b.writeBytes(v);}
    return b.toByteArray();}
  public static List<String> parseStrings(byte[] payload){
    List<String> out=new ArrayList<>();int off=0;
    while(off+4<=payload.length){
      int len=((payload[off]&0xFF)<<24)|((payload[off+1]&0xFF)<<16)
        |((payload[off+2]&0xFF)<<8)|(payload[off+3]&0xFF);off+=4;
      if(len<0||off+len>payload.length)break;
      out.add(new String(payload,off,len,StandardCharsets.UTF_8));off+=len;}
    return out;}
}
