package dev.arif.minikv.util;
/** Minimal JSON string escaping (the server has zero runtime dependencies). */
public final class Json{private Json(){}
  public static String esc(String s){StringBuilder b=new StringBuilder(s.length()+8);
    for(char c:s.toCharArray()){switch(c){case '"'->b.append("\\\"");case '\\'->b.append("\\\\");
      case '\n'->b.append("\\n");case '\r'->b.append("\\r");case '\t'->b.append("\\t");
      default->{if(c<0x20)b.append(String.format("\\u%04x",(int)c));else b.append(c);}}}
    return b.toString();}
  public static String str(String s){return "\""+esc(s)+"\"";}}
