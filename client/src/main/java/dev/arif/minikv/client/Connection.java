package dev.arif.minikv.client;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Duration;
import java.util.Objects;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** One TCP (optionally TLS) connection to a MiniKV server. Package-private. */
final class Connection implements AutoCloseable {
  private final Socket socket;
  private final InputStream in;
  private final OutputStream out;
  private volatile boolean closed;

  private Connection(Socket socket) throws IOException {
    this.socket = socket;
    this.in = new BufferedInputStream(socket.getInputStream());
    this.out = new BufferedOutputStream(socket.getOutputStream());
  }

  static Connection open(String host, int port, SSLSocketFactory tlsFactory,
                         Duration connectTimeout, Duration readTimeout) {
    Objects.requireNonNull(host, "host");
    Socket socket = null;
    try {
      socket = tlsFactory != null ? tlsFactory.createSocket() : new Socket();
      socket.setTcpNoDelay(true);
      if (readTimeout != null && !readTimeout.isZero() && !readTimeout.isNegative())
        socket.setSoTimeout((int) Math.min(readTimeout.toMillis(), Integer.MAX_VALUE));
      int connectMs = connectTimeout == null ? 0
          : (int) Math.min(Math.max(connectTimeout.toMillis(), 0), Integer.MAX_VALUE);
      socket.connect(new InetSocketAddress(host, port), connectMs);
      if (socket instanceof SSLSocket ssl) ssl.startHandshake();
      return new Connection(socket);
    } catch (IOException e) {
      if (socket != null) {
        try { socket.close(); } catch (IOException ignored) {}
      }
      throw new MinikvException(
          "could not connect to MiniKV at " + host + ":" + port + ": " + e.getMessage(), e);
    }
  }

  void send(String... args) throws IOException {
    out.write(RespCodec.encodeCommand(args));
    out.flush();
  }

  Object readReply() throws IOException {
    return RespCodec.readReply(in);
  }

  /** Send a command and read its reply, throwing on a server error reply. */
  Object request(String... args) throws IOException {
    send(args);
    Object reply = readReply();
    if (reply instanceof RespCodec.RespError error) throw error.toException();
    return reply;
  }

  boolean isClosed() {
    return closed || socket.isClosed();
  }

  @Override
  public void close() {
    closed = true;
    try { socket.close(); } catch (IOException ignored) {}
  }
}
