package dev.arif.minikv.client;

/**
 * Thrown for server error replies and for connection/protocol failures.
 *
 * <p>For a server error reply the {@linkplain #code() code} is the RESP error
 * code sent by the server (for example {@code ERR}, {@code NOAUTH},
 * {@code WRONGPASS}, {@code WRONGTYPE}, {@code MOVED}, {@code READONLY} or
 * {@code OOM}) and the message carries the full server error text. For local
 * failures (connect refused, timeout, malformed reply, use after close) the
 * code is {@code null} and the cause, when present, is the underlying
 * {@link java.io.IOException}.
 */
public class MinikvException extends RuntimeException {
  private final String code;

  public MinikvException(String message) {
    super(message);
    this.code = null;
  }

  public MinikvException(String message, Throwable cause) {
    super(message, cause);
    this.code = null;
  }

  /** Server error reply: {@code code} plus the server's message text. */
  public MinikvException(String code, String message) {
    super(code == null || code.isEmpty() ? message : code + " " + message);
    this.code = code;
  }

  /** RESP error code from the server, or {@code null} for local failures. */
  public String code() {
    return code;
  }

  /** Alias for {@link #code()}. */
  public String getCode() {
    return code;
  }
}
