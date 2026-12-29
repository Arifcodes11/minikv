package dev.arif.minikv.client;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
/**
 * minikv-cli: java -cp minikv-server.jar dev.arif.minikv.client.MinikvCli
 *   [--host localhost] [--port 6380] [COMMAND args...]
 * No command = interactive line mode. Sends RESP arrays, prints replies.
 */
public final class MinikvCli{
  public static void main(String[] args)throws Exception{
    String host="localhost";int port=6380;List<String> cmd=new ArrayList<>();
    for(int i=0;i<args.length;i++){
      if(args[i].equals("--host"))host=args[++i];
      else if(args[i].equals("--port"))port=Integer.parseInt(args[++i]);
      else cmd.add(args[i]);}
    try(Socket s=new Socket(host,port)){
      InputStream in=new BufferedInputStream(s.getInputStream());
      OutputStream out=new BufferedOutputStream(s.getOutputStream());
      if(!cmd.isEmpty()){send(out,cmd);System.out.println(readReply(in));return;}
      BufferedReader stdin=new BufferedReader(new InputStreamReader(System.in));
      System.out.print("minikv> ");String line;
      while((line=stdin.readLine())!=null){if(line.isBlank()){System.out.print("minikv> ");continue;}
        if(line.equals("quit")||line.equals("exit"))break;
        send(out,Arrays.asList(line.trim().split("\\s+")));
        System.out.println(readReply(in));System.out.print("minikv> ");}}}
  private static void send(OutputStream out,List<String> args)throws IOException{
    StringBuilder b=new StringBuilder("*"+args.size()+"\r\n");
    for(String a:args)b.append("$").append(a.getBytes(StandardCharsets.UTF_8).length).append("\r\n").append(a).append("\r\n");
    out.write(b.toString().getBytes(StandardCharsets.UTF_8));out.flush();}
  private static String readReply(InputStream in)throws IOException{
    int t=in.read();if(t==-1)return "(closed)";
    String line=readLine(in);
    return switch((char)t){
      case '+','-'->line;case ':'->"(integer) "+line;
      case '$'->{int n=Integer.parseInt(line.trim());
        if(n==-1)yield "(nil)";
        byte[] buf=in.readNBytes(n);in.read();in.read();
        yield "\""+new String(buf,StandardCharsets.UTF_8)+"\"";}
      case '*'->{int n=Integer.parseInt(line.trim());StringBuilder b=new StringBuilder();
        for(int i=0;i<n;i++){if(i>0)b.append("\n");b.append(i+1).append(") ").append(readReply(in));}
        yield b.toString();}
      default->line;};}
  private static String readLine(InputStream in)throws IOException{
    ByteArrayOutputStream b=new ByteArrayOutputStream();int c;
    while((c=in.read())!=-1){if(c=='\n')break;if(c!='\r')b.write(c);}
    return b.toString(StandardCharsets.UTF_8);}
}
