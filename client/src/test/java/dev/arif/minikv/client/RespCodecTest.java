package dev.arif.minikv.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESP parser/encoder tests over fake in-memory streams (no sockets). */
class RespCodecTest {

  private static Object parse(String wire) throws IOException {
    return RespCodec.readReply(new ByteArrayInputStream(wire.getBytes(StandardCharsets.UTF_8)));
  }

  @Test
  void encodesCommandAsRespArrayOfBulkStrings() {
    assertEquals("*2\r\n$3\r\nGET\r\n$3\r\nfoo\r\n",
        new String(RespCodec.encodeCommand("GET", "foo"), StandardCharsets.UTF_8));
    // Byte length (not char length) for multi-byte UTF-8.
    assertEquals("*3\r\n$3\r\nSET\r\n$1\r\nk\r\n$2\r\né\r\n",
        new String(RespCodec.encodeCommand("SET", "k", "é"), StandardCharsets.UTF_8));
    // Values containing CRLF are length-prefixed, so they survive verbatim.
    assertEquals("*3\r\n$3\r\nSET\r\n$1\r\nk\r\n$4\r\na\r\nb\r\n",
        new String(RespCodec.encodeCommand("SET", "k", "a\r\nb"), StandardCharsets.UTF_8));
  }

  @Test
  void parsesSimpleString() throws IOException {
    assertEquals("OK", parse("+OK\r\n"));
    assertEquals("PONG", parse("+PONG\r\n"));
  }

  @Test
  void parsesCodedError() throws IOException {
    Object reply = parse("-WRONGTYPE Operation against a key holding the wrong kind of value\r\n");
    assertTrue(reply instanceof RespCodec.RespError);
    RespCodec.RespError error = (RespCodec.RespError) reply;
    assertEquals("WRONGTYPE", error.code());
    assertEquals("Operation against a key holding the wrong kind of value", error.message());
    MinikvException ex = error.toException();
    assertEquals("WRONGTYPE", ex.code());
    assertTrue(ex.getMessage().contains("WRONGTYPE"));
    assertTrue(ex.getMessage().contains("wrong kind of value"));
  }

  @Test
  void parsesPlainErrorAndMoved() throws IOException {
    RespCodec.RespError err = (RespCodec.RespError) parse("-ERR unknown command 'FOO'\r\n");
    assertEquals("ERR", err.code());
    assertEquals("unknown command 'FOO'", err.message());

    RespCodec.RespError moved = (RespCodec.RespError) parse("-MOVED 3999 127.0.0.1:6381\r\n");
    assertEquals("MOVED", moved.code());
    assertEquals("3999 127.0.0.1:6381", moved.message());
  }

  @Test
  void parsesIntegers() throws IOException {
    assertEquals(42L, parse(":42\r\n"));
    assertEquals(-2L, parse(":-2\r\n"));
    assertEquals(0L, parse(":0\r\n"));
  }

  @Test
  void parsesBulkStringsIncludingCrlfAndUnicode() throws IOException {
    assertEquals("hello", parse("$5\r\nhello\r\n"));
    assertEquals("", parse("$0\r\n\r\n"));
    assertEquals("a\r\nb", parse("$4\r\na\r\nb\r\n"));
    assertEquals("héllo", parse("$6\r\nhéllo\r\n"));
  }

  @Test
  void parsesNullBulkAndNullArray() throws IOException {
    assertNull(parse("$-1\r\n"));
    assertNull(parse("*-1\r\n"));
  }

  @Test
  void parsesArrays() throws IOException {
    assertEquals(List.of(), parse("*0\r\n"));
    assertEquals(List.of("a", "b"), parse("*2\r\n$1\r\na\r\n$1\r\nb\r\n"));
    // Mixed element types and a null element.
    assertEquals(java.util.Arrays.asList("subscribe", "news", 1L, null),
        parse("*4\r\n$9\r\nsubscribe\r\n$4\r\nnews\r\n:1\r\n$-1\r\n"));
  }

  @Test
  void parsesNestedArraysLikeScanReply() throws IOException {
    Object reply = parse("*2\r\n$1\r\n3\r\n*2\r\n$1\r\na\r\n$1\r\nb\r\n");
    assertEquals(List.of("3", List.of("a", "b")), reply);
  }

  @Test
  void parsesErrorNestedInArray() throws IOException {
    Object reply = parse("*2\r\n+OK\r\n-NOAUTH Authentication required.\r\n");
    List<?> items = (List<?>) reply;
    assertEquals("OK", items.get(0));
    assertEquals("NOAUTH", ((RespCodec.RespError) items.get(1)).code());
  }

  @Test
  void parsesSequentialRepliesFromOneStream() throws IOException {
    ByteArrayInputStream in = new ByteArrayInputStream(
        "+PONG\r\n:7\r\n$3\r\nfoo\r\n".getBytes(StandardCharsets.UTF_8));
    assertEquals("PONG", RespCodec.readReply(in));
    assertEquals(7L, RespCodec.readReply(in));
    assertEquals("foo", RespCodec.readReply(in));
  }

  @Test
  void rejectsMalformedReplies() {
    assertThrows(EOFException.class, () -> parse(""));
    assertThrows(IOException.class, () -> parse("!bogus\r\n"));
    assertThrows(IOException.class, () -> parse(":notanumber\r\n"));
    assertThrows(IOException.class, () -> parse("$5\r\nabc"));       // truncated bulk
    assertThrows(IOException.class, () -> parse("$3\r\nabcXX"));     // missing CRLF
    assertThrows(IOException.class, () -> parse("$-2\r\n"));         // invalid length
    assertThrows(IOException.class, () -> parse("*2\r\n$1\r\na\r\n")); // truncated array
  }
}
