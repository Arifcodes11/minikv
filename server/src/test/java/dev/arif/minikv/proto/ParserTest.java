package dev.arif.minikv.proto;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
class ParserTest{
  private InputStream in(String s){return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));}
  @Test void respArray()throws Exception{
    assertEquals(List.of("SET","user:1","alice"),
      Parser.readCommand(in("*3\r\n$3\r\nSET\r\n$6\r\nuser:1\r\n$5\r\nalice\r\n")));}
  @Test void inlineAndQuoted()throws Exception{
    assertEquals(List.of("SET","k","hello world"),Parser.readCommand(in("SET k \"hello world\"\r\n")));
    assertEquals(List.of("PING"),Parser.readCommand(in("PING\n")));}
  @Test void pipelining()throws Exception{InputStream in=in("PING\r\n*2\r\n$3\r\nGET\r\n$1\r\nk\r\nINCR n\r\n");
    assertEquals(List.of("PING"),Parser.readCommand(in));
    assertEquals(List.of("GET","k"),Parser.readCommand(in));
    assertEquals(List.of("INCR","n"),Parser.readCommand(in));
    assertNull(Parser.readCommand(in));}
  @Test void oversizedBulkRejected(){
    assertThrows(Exception.class,()->Parser.readCommand(in("*2\r\n$3\r\nSET\r\n$99999999\r\n")));}
}
