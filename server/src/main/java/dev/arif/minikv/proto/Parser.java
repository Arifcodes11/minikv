package dev.arif.minikv.proto;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/**
 * RESP-lite parser: RESP arrays of bulk strings (redis-cli) and inline
 * commands (nc), pipelining falls out of reading one frame at a time.
 * Limits: frame 64MiB, key 4KiB (enforced by executor), value 16MiB.
 */
public final class Parser{
  public static final int MAX_BULK=16*1024*1024,MAX_ARGS=1024,MAX_LINE=64*1024;
  public static class ProtocolException extends IOException{public ProtocolException(String m){super(m);}}
  /** Next command args, or null on clean EOF. */
  public static List<String> readCommand(InputStream in)throws IOException{
    int first=in.read();if(first==-1)return null;
    if(first=='*')return readArray(in);
    // inline: first byte is part of the line
    ByteArrayOutputStream line=new ByteArrayOutputStream();line.write(first);
    int c;while((c=in.read())!=-1){if(c=='\n')break;line.write(c);
      if(line.size()>MAX_LINE)throw new ProtocolException("inline command too long");}
    String s=line.toString(StandardCharsets.UTF_8).trim();
    if(s.isEmpty())return readCommand(in);
    return tokenize(s);}
  private static List<String> readArray(InputStream in)throws IOException{
    int n=Integer.parseInt(readLine(in).trim());
    if(n<=0||n>MAX_ARGS)throw new ProtocolException("invalid array length");
    List<String> args=new ArrayList<>(n);
    for(int i=0;i<n;i++){int t=in.read();
      if(t!='$')throw new ProtocolException("expected bulk string");
      int len=Integer.parseInt(readLine(in).trim());
      if(len<-1||len>MAX_BULK)throw new ProtocolException("bulk string too large");
      if(len==-1){args.add("");continue;}
      byte[] buf=in.readNBytes(len);
      if(buf.length<len)throw new EOFException("eof in bulk string");
      int cr=in.read(),lf=in.read();
      if(cr!='\r'||lf!='\n')throw new ProtocolException("bulk string not CRLF terminated");
      args.add(new String(buf,StandardCharsets.UTF_8));}
    return args;}
  private static String readLine(InputStream in)throws IOException{
    ByteArrayOutputStream b=new ByteArrayOutputStream();int c;
    while((c=in.read())!=-1){if(c=='\n')break;if(c!='\r')b.write(c);
      if(b.size()>MAX_LINE)throw new ProtocolException("line too long");}
    return b.toString(StandardCharsets.UTF_8);}
  /** Inline tokenizer with simple double/single quote support. */
  static List<String> tokenize(String s){List<String> out=new ArrayList<>();
    int i=0;while(i<s.length()){while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;
      if(i>=s.length())break;StringBuilder tok=new StringBuilder();
      char q=s.charAt(i);
      if(q=='"'||q=='\''){i++;while(i<s.length()&&s.charAt(i)!=q){
          if(s.charAt(i)=='\\'&&i+1<s.length())i++;tok.append(s.charAt(i++));}i++;}
      else while(i<s.length()&&!Character.isWhitespace(s.charAt(i)))tok.append(s.charAt(i++));
      out.add(tok.toString());}
    return out;}
}
