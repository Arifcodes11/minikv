package dev.arif.minikv.client;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.net.ssl.SSLSocketFactory;

/**
 * Java client for MiniKV. Zero runtime dependencies; speaks RESP over TCP
 * (optionally TLS).
 *
 * <pre>{@code
 * try (MinikvClient client = new MinikvClient("localhost", 6380)) {
 *   client.set("greeting", "hello");
 *   String value = client.get("greeting");
 * }
 * }</pre>
 *
 * <p><b>Thread-safety:</b> command methods are safe to call from multiple
 * threads — each request/response pair is synchronized on the single
 * connection, so replies can never be crossed. Throughput is therefore one
 * in-flight command per client; use several clients for parallelism.
 * {@link #subscribe(String...)} opens a dedicated connection and returns a
 * {@link Subscription}, which itself is <b>not</b> thread-safe (one consumer
 * thread per subscription).
 *
 * <p>Server error replies (for example {@code WRONGTYPE} or {@code NOAUTH})
 * throw {@link MinikvException} carrying the server error code and text.
 * Connection failures also throw {@link MinikvException} and leave the client
 * unusable; create a new client to reconnect (there is no automatic
 * reconnection or retry, so a failed write is never silently replayed).
 */
public final class MinikvClient implements AutoCloseable {
  private final String host;
  private final int port;
  private final SSLSocketFactory tlsFactory;
  private final Duration connectTimeout;
  private final Duration readTimeout;
  private final Connection connection;
  private final Object lock = new Object();
  private volatile String password;
  private volatile boolean closed;

  /** Connect to a server without authentication. */
  public MinikvClient(String host, int port) {
    this(builder().host(host).port(port));
  }

  /** Connect and authenticate with {@code AUTH password} (when non-null). */
  public MinikvClient(String host, int port, String password) {
    this(builder().host(host).port(port).password(password));
  }

  private MinikvClient(Builder builder) {
    this.host = Objects.requireNonNull(builder.host, "host");
    if (builder.port < 1 || builder.port > 65535)
      throw new IllegalArgumentException("port out of range: " + builder.port);
    this.port = builder.port;
    this.tlsFactory = builder.tlsFactory;
    this.connectTimeout = builder.connectTimeout;
    this.readTimeout = builder.readTimeout;
    this.password = builder.password;
    this.connection = Connection.open(host, port, tlsFactory, connectTimeout, readTimeout);
    if (password != null) {
      try {
        auth(password);
      } catch (RuntimeException e) {
        connection.close();
        closed = true;
        throw e;
      }
    }
  }

  public static Builder builder() {
    return new Builder();
  }

  /** Builder for TLS, timeouts and other connection options. */
  public static final class Builder {
    private String host = "localhost";
    private int port = 6380;
    private String password;
    private SSLSocketFactory tlsFactory;
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration readTimeout = Duration.ofSeconds(10);

    private Builder() {}

    public Builder host(String host) { this.host = host; return this; }
    public Builder port(int port) { this.port = port; return this; }
    public Builder password(String password) { this.password = password; return this; }

    /**
     * Connect over TLS using the given socket factory, e.g.
     * {@code (SSLSocketFactory) SSLSocketFactory.getDefault()} or one built
     * from a custom truststore for a self-signed server certificate.
     */
    public Builder withTls(SSLSocketFactory factory) {
      this.tlsFactory = Objects.requireNonNull(factory, "factory");
      return this;
    }

    /** Alias for {@link #withTls(SSLSocketFactory)}. */
    public Builder tls(SSLSocketFactory factory) { return withTls(factory); }

    public Builder connectTimeout(Duration timeout) {
      this.connectTimeout = timeout;
      return this;
    }

    /** Socket read timeout for command replies; {@code null}/zero disables it. */
    public Builder readTimeout(Duration timeout) {
      this.readTimeout = timeout;
      return this;
    }

    public MinikvClient build() {
      return new MinikvClient(this);
    }
  }

  // ---- generic execution ---------------------------------------------------

  /**
   * Send any command and return the decoded reply: {@link String} for simple
   * and bulk strings, {@link Long} for integers, {@code List<Object>} for
   * arrays (elements decoded the same way, nesting supported), {@code null}
   * for null bulk/array replies.
   *
   * @throws MinikvException on a server error reply or connection failure
   */
  public Object execute(String... args) {
    Objects.requireNonNull(args, "args");
    if (args.length == 0) throw new IllegalArgumentException("command must not be empty");
    for (String arg : args) Objects.requireNonNull(arg, "command argument");
    synchronized (lock) {
      if (closed) throw new MinikvException("client is closed");
      try {
        return connection.request(args);
      } catch (IOException e) {
        closed = true;
        connection.close();
        throw new MinikvException(
            "connection to MiniKV at " + host + ":" + port + " failed: " + e.getMessage(), e);
      }
    }
  }

  // ---- connection / server -------------------------------------------------

  /** {@code PING} — returns {@code "PONG"}. */
  public String ping() {
    return asString(execute("PING"));
  }

  /** {@code PING message} — the server echoes the message back. */
  public String ping(String message) {
    return asString(execute("PING", Objects.requireNonNull(message, "message")));
  }

  /** {@code AUTH password}. Also remembered for later {@link #subscribe} calls. */
  public String auth(String password) {
    String reply = asString(execute("AUTH", Objects.requireNonNull(password, "password")));
    this.password = password;
    return reply;
  }

  /** {@code INFO} — server statistics as text. */
  public String info() {
    return asString(execute("INFO"));
  }

  /** {@code SNAPSHOT} — trigger a snapshot; returns {@code "OK"}. */
  public String snapshot() {
    return asString(execute("SNAPSHOT"));
  }

  /** {@code BGREWRITEAOF} — rewrite the AOF/WAL; returns {@code "OK"}. */
  public String bgrewriteaof() {
    return asString(execute("BGREWRITEAOF"));
  }

  /** {@code FLUSHALL} — delete every key; returns {@code "OK"}. */
  public String flushAll() {
    return asString(execute("FLUSHALL"));
  }

  /** {@code CLUSTER KEYSLOT key} — the cluster slot (0–16383) for a key. */
  public long clusterKeyslot(String key) {
    return asLong(execute("CLUSTER", "KEYSLOT", requireKey(key)));
  }

  /** {@code REPLICAOF host port} — make this node replicate from a leader. */
  public String replicaOf(String host, int port) {
    Objects.requireNonNull(host, "host");
    return asString(execute("REPLICAOF", host, Integer.toString(port)));
  }

  /** {@code REPLICAOF NO ONE} — promote this node to a standalone leader. */
  public String replicaOfNoOne() {
    return asString(execute("REPLICAOF", "NO", "ONE"));
  }

  // ---- strings / keys ------------------------------------------------------

  /** {@code SET key value}; returns {@code "OK"}. */
  public String set(String key, String value) {
    return asString(execute("SET", requireKey(key), requireValue(value)));
  }

  /** {@code SET key value EX seconds}; returns {@code "OK"}. */
  public String set(String key, String value, long exSeconds) {
    if (exSeconds <= 0) throw new IllegalArgumentException("EX seconds must be positive");
    return asString(execute("SET", requireKey(key), requireValue(value),
        "EX", Long.toString(exSeconds)));
  }

  /** {@code GET key}; {@code null} when the key does not exist. */
  public String get(String key) {
    return asString(execute("GET", requireKey(key)));
  }

  /** {@code DEL key [key ...]} — number of keys actually removed. */
  public long del(String... keys) {
    return asLong(execute(prepend("DEL", requireAll(keys, "keys"))));
  }

  /** {@code INCR key} — the value after incrementing (starts from 0). */
  public long incr(String key) {
    return asLong(execute("INCR", requireKey(key)));
  }

  /** {@code EXPIRE key seconds} — true when the timeout was set. */
  public boolean expire(String key, long seconds) {
    return asLong(execute("EXPIRE", requireKey(key), Long.toString(seconds))) == 1;
  }

  /** {@code TTL key} — seconds left, {@code -1} no expiry, {@code -2} no key. */
  public long ttl(String key) {
    return asLong(execute("TTL", requireKey(key)));
  }

  /** {@code TYPE key} — {@code string}/{@code counter}/{@code hash}/{@code list}/{@code set}/{@code none}. */
  public String type(String key) {
    return asString(execute("TYPE", requireKey(key)));
  }

  /** {@code KEYS pattern} — keys matching a glob pattern (server-capped). */
  public List<String> keys(String pattern) {
    return asStringList(execute("KEYS", Objects.requireNonNull(pattern, "pattern")));
  }

  /**
   * {@code SCAN cursor MATCH pattern COUNT count} — one page of keys.
   * Start with cursor {@code "0"} and repeat with the returned cursor until
   * it is {@code "0"} again.
   */
  public ScanResult scan(String cursor, String pattern, int count) {
    Objects.requireNonNull(cursor, "cursor");
    Objects.requireNonNull(pattern, "pattern");
    if (count <= 0) throw new IllegalArgumentException("count must be positive");
    Object reply = execute("SCAN", cursor, "MATCH", pattern, "COUNT", Integer.toString(count));
    if (!(reply instanceof List<?> parts) || parts.size() != 2)
      throw new MinikvException("protocol error: unexpected SCAN reply: " + reply);
    return new ScanResult(asString(parts.get(0)), asStringList(parts.get(1)));
  }

  /** {@code SCAN cursor} with pattern {@code *} and count 10. */
  public ScanResult scan(String cursor) {
    return scan(cursor, "*", 10);
  }

  // ---- hashes --------------------------------------------------------------

  /** {@code HSET key field value} — 1 if the field is new, 0 if updated. */
  public long hset(String key, String field, String value) {
    return asLong(execute("HSET", requireKey(key),
        Objects.requireNonNull(field, "field"), requireValue(value)));
  }

  /** {@code HSET key field value [field value ...]} — number of new fields. */
  public long hset(String key, Map<String, String> fields) {
    Objects.requireNonNull(fields, "fields");
    if (fields.isEmpty()) throw new IllegalArgumentException("fields must not be empty");
    List<String> args = new ArrayList<>();
    args.add("HSET");
    args.add(requireKey(key));
    fields.forEach((field, value) -> {
      args.add(Objects.requireNonNull(field, "field"));
      args.add(requireValue(value));
    });
    return asLong(execute(args.toArray(String[]::new)));
  }

  /** {@code HGET key field}; {@code null} when key/field does not exist. */
  public String hget(String key, String field) {
    return asString(execute("HGET", requireKey(key), Objects.requireNonNull(field, "field")));
  }

  /** {@code HDEL key field [field ...]} — number of fields removed. */
  public long hdel(String key, String... fields) {
    return asLong(execute(prepend2("HDEL", requireKey(key), requireAll(fields, "fields"))));
  }

  /** {@code HGETALL key} — all field/value pairs (empty map if no such key). */
  public Map<String, String> hgetAll(String key) {
    List<String> flat = asStringList(execute("HGETALL", requireKey(key)));
    Map<String, String> out = new LinkedHashMap<>();
    for (int i = 0; i + 1 < flat.size(); i += 2) out.put(flat.get(i), flat.get(i + 1));
    return out;
  }

  /** {@code HLEN key} — number of fields in the hash. */
  public long hlen(String key) {
    return asLong(execute("HLEN", requireKey(key)));
  }

  // ---- lists ---------------------------------------------------------------

  /** {@code LPUSH key value [value ...]} — list length after the push. */
  public long lpush(String key, String... values) {
    return asLong(execute(prepend2("LPUSH", requireKey(key), requireAll(values, "values"))));
  }

  /** {@code RPUSH key value [value ...]} — list length after the push. */
  public long rpush(String key, String... values) {
    return asLong(execute(prepend2("RPUSH", requireKey(key), requireAll(values, "values"))));
  }

  /** {@code LPOP key}; {@code null} when the list is empty/missing. */
  public String lpop(String key) {
    return asString(execute("LPOP", requireKey(key)));
  }

  /** {@code RPOP key}; {@code null} when the list is empty/missing. */
  public String rpop(String key) {
    return asString(execute("RPOP", requireKey(key)));
  }

  /** {@code LRANGE key start stop} — inclusive range, negative indexes count from the tail. */
  public List<String> lrange(String key, long start, long stop) {
    return asStringList(execute("LRANGE", requireKey(key),
        Long.toString(start), Long.toString(stop)));
  }

  /** {@code LLEN key} — list length. */
  public long llen(String key) {
    return asLong(execute("LLEN", requireKey(key)));
  }

  // ---- sets ----------------------------------------------------------------

  /** {@code SADD key member [member ...]} — number of members added. */
  public long sadd(String key, String... members) {
    return asLong(execute(prepend2("SADD", requireKey(key), requireAll(members, "members"))));
  }

  /** {@code SREM key member [member ...]} — number of members removed. */
  public long srem(String key, String... members) {
    return asLong(execute(prepend2("SREM", requireKey(key), requireAll(members, "members"))));
  }

  /** {@code SMEMBERS key} — all members (empty set if no such key). */
  public Set<String> smembers(String key) {
    return new LinkedHashSet<>(asStringList(execute("SMEMBERS", requireKey(key))));
  }

  /** {@code SCARD key} — number of members in the set. */
  public long scard(String key) {
    return asLong(execute("SCARD", requireKey(key)));
  }

  /** {@code SISMEMBER key member}. */
  public boolean sismember(String key, String member) {
    return asLong(execute("SISMEMBER", requireKey(key),
        Objects.requireNonNull(member, "member"))) == 1;
  }

  // ---- pub/sub -------------------------------------------------------------

  /** {@code PUBLISH channel message} — number of subscribers that received it. */
  public long publish(String channel, String message) {
    return asLong(execute("PUBLISH", Objects.requireNonNull(channel, "channel"),
        requireValue(message)));
  }

  /**
   * Subscribe to channels on a <b>dedicated connection</b> (the main
   * connection stays free for commands). Blocks until the server confirms
   * every channel. The returned {@link Subscription} is not thread-safe —
   * consume it from one thread — and must be closed when done.
   */
  public Subscription subscribe(String... channels) {
    requireAll(channels, "channels");
    if (closed) throw new MinikvException("client is closed");
    // No read timeout on the subscription connection: poll/take manage waiting.
    Connection subConnection = Connection.open(host, port, tlsFactory, connectTimeout, null);
    try {
      if (password != null) subConnection.request("AUTH", password);
      return new Subscription(subConnection, channels);
    } catch (IOException e) {
      subConnection.close();
      throw new MinikvException("subscribe failed: " + e.getMessage(), e);
    } catch (RuntimeException e) {
      subConnection.close();
      throw e;
    }
  }

  // ---- lifecycle -----------------------------------------------------------

  public boolean isClosed() {
    return closed;
  }

  /** Close the connection. Idempotent. Open subscriptions are unaffected. */
  @Override
  public void close() {
    synchronized (lock) {
      closed = true;
      connection.close();
    }
  }

  // ---- reply conversion / validation helpers -------------------------------

  private static String asString(Object reply) {
    if (reply == null || reply instanceof String) return (String) reply;
    throw new MinikvException("protocol error: expected string reply, got: " + reply);
  }

  private static long asLong(Object reply) {
    if (reply instanceof Long n) return n;
    throw new MinikvException("protocol error: expected integer reply, got: " + reply);
  }

  private static List<String> asStringList(Object reply) {
    if (reply == null) return List.of();
    if (!(reply instanceof List<?> items))
      throw new MinikvException("protocol error: expected array reply, got: " + reply);
    List<String> out = new ArrayList<>(items.size());
    for (Object item : items) out.add(item == null ? null : asString(item));
    return out;
  }

  private static String requireKey(String key) {
    return Objects.requireNonNull(key, "key");
  }

  private static String requireValue(String value) {
    return Objects.requireNonNull(value, "value");
  }

  private static String[] requireAll(String[] values, String name) {
    Objects.requireNonNull(values, name);
    if (values.length == 0) throw new IllegalArgumentException(name + " must not be empty");
    for (String value : values) Objects.requireNonNull(value, name + " element");
    return values;
  }

  private static String[] prepend(String command, String[] rest) {
    String[] args = new String[rest.length + 1];
    args[0] = command;
    System.arraycopy(rest, 0, args, 1, rest.length);
    return args;
  }

  private static String[] prepend2(String command, String key, String[] rest) {
    String[] args = new String[rest.length + 2];
    args[0] = command;
    args[1] = key;
    System.arraycopy(rest, 0, args, 2, rest.length);
    return args;
  }
}
