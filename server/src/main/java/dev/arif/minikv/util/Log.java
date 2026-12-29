package dev.arif.minikv.util;
import java.time.Instant;
/** One-line structured logs to stdout: timestamp LEVEL component message. */
public final class Log{private Log(){}
  public static void info(String c,String m){print("INFO",c,m);}
  public static void warn(String c,String m){print("WARN",c,m);}
  public static void error(String c,String m){print("ERROR",c,m);}
  private static synchronized void print(String l,String c,String m){
    System.out.println(Instant.now()+" "+l+" ["+c+"] "+m);System.out.flush();}}
