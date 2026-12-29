package dev.arif.minikv.client;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * RESP (REdis Serialization Protocol) encoding of commands and decoding of
 * replies, as spoken by the MiniKV server.
 *
 * <p>Decoded reply values are mapped to plain Java types:
 * <ul>
 *   <li>simple string ({@code +}) and bulk string ({@code $}) &rarr; {@link String}</li>
 *   <li>integer ({@code :}) &rarr; {@link Long}</li>
 *   <li>array ({@code *}) &rarr; {@code List<Object>} of decoded elements (nesting supported)</li>
 *   <li>null bulk / null array ({@code $-1} / {@code *-1}) &rarr; {@code null}</li>
 *   <li>error ({@code -}) &rarr; {@link RespError} (the caller decides whether
 *       to throw; this keeps errors nested inside arrays representable)</li>
 * </ul>
 */
final class RespCodec {
  private RespCodec() {}

  /** A decoded RESP error reply: code (first word) plus the remaining text. */
  record RespError(String code, String message) {
    MinikvException toException() {
      return new MinikvException(code, message);
    }
  }

  private static final int MAX_LINE_BYTES = 1 << 20;          // 1 MiB
  private static final int MAX_BULK_BYTES = 512 << 20;        // 512 MiB, like Redis
  private static final int MAX_ARRAY_ELEMENTS = 1 << 20;
  private static final int MAX_DEPTH = 128;

  /** Encode a command as a RESP array of bulk strings. */
  static byte[] encodeCommand(String... args) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.writeBytes(("*" + args.length + "\r\n").getBytes(StandardCharsets.UTF_8));
    for (String arg : args) {
      byte[] bytes = arg.getBytes(StandardCharsets.UTF_8);
      out.writeBytes(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.UTF_8));
      out.writeBytes(bytes);
      out.writeBytes(new byte[] {'\r', '\n'});
    }
    return out.toByteArray();
  }

  /** Read and decode one reply. Throws {@link EOFException} if the peer closed. */
  static Object readReply(InputStream in) throws IOException {
    return readReply(in, 0);
  }

  private static Object readReply(InputStream in, int depth) throws IOException {
    if (depth > MAX_DEPTH) throw new IOException("RESP reply nested too deeply");
    int type = in.read();
    if (type == -1) throw new EOFException("connection closed by server");
    return switch (type) {
      case '+' -> readLine(in);
      case '-' -> parseError(readLine(in));
      case ':' -> parseLong(readLine(in), "integer reply");
      case '$' -> {
        long len = parseLong(readLine(in), "bulk string length");
        if (len == -1) yield null;
        if (len < 0 || len > MAX_BULK_BYTES)
          throw new IOException("invalid bulk string length: " + len);
        byte[] data = readFully(in, (int) len);
        expectCrlf(in);
        yield new String(data, StandardCharsets.UTF_8);
      }
      case '*' -> {
        long count = parseLong(readLine(in), "array length");
        if (count == -1) yield null;
        if (count < 0 || count > MAX_ARRAY_ELEMENTS)
          throw new IOException("invalid array length: " + count);
        List<Object> items = new ArrayList<>((int) Math.min(count, 1024));
        for (long i = 0; i < count; i++) items.add(readReply(in, depth + 1));
        yield items;
      }
      default -> throw new IOException(
          "protocol error: unexpected RESP type byte 0x" + Integer.toHexString(type));
    };
  }

  private static RespError parseError(String line) {
    int space = line.indexOf(' ');
    if (space <= 0) return new RespError(line.isEmpty() ? "ERR" : line, "");
    return new RespError(line.substring(0, space), line.substring(space + 1));
  }

  private static long parseLong(String text, String what) throws IOException {
    try {
      return Long.parseLong(text.trim());
    } catch (NumberFormatException e) {
      throw new IOException("protocol error: invalid " + what + ": '" + text + "'", e);
    }
  }

  /** Read one CRLF-terminated line (a bare LF is also accepted). */
  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream(64);
    int prev = -1;
    while (true) {
      int b = in.read();
      if (b == -1) throw new EOFException("connection closed by server mid-reply");
      if (b == '\n' && prev == '\r') {
        byte[] bytes = buf.toByteArray();
        return new String(bytes, 0, bytes.length - 1, StandardCharsets.UTF_8);
      }
      if (b == '\n') return buf.toString(StandardCharsets.UTF_8);
      buf.write(b);
      if (buf.size() > MAX_LINE_BYTES)
        throw new IOException("protocol error: reply line too long");
      prev = b;
    }
  }

  private static byte[] readFully(InputStream in, int len) throws IOException {
    byte[] data = new byte[len];
    int offset = 0;
    while (offset < len) {
      int n = in.read(data, offset, len - offset);
      if (n == -1) throw new EOFException("connection closed by server mid-reply");
      offset += n;
    }
    return data;
  }

  private static void expectCrlf(InputStream in) throws IOException {
    int cr = in.read();
    int lf = in.read();
    if (cr != '\r' || lf != '\n')
      throw new IOException("protocol error: bulk string not terminated by CRLF");
  }
}
