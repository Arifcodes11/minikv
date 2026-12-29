package dev.arif.minikv.client;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal in-process fake MiniKV server for client tests: speaks RESP on an
 * ephemeral port and implements the command surface the client exposes,
 * including AUTH, pub/sub push frames and coded errors.
 */
final class FakeRespServer implements AutoCloseable {
  private final ServerSocket serverSocket;
  private final String password; // null = auth disabled
  private final Map<String, Object> data = new ConcurrentHashMap<>();
  private final Map<String, Long> expiry = new ConcurrentHashMap<>();
  private final Map<String, Set<Handler>> subscribers = new ConcurrentHashMap<>();
  private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
  private volatile boolean running = true;

  FakeRespServer(String password) throws IOException {
    this.password = password;
    this.serverSocket = new ServerSocket(0);
    Thread acceptor = new Thread(this::acceptLoop, "fake-minikv-acceptor");
    acceptor.setDaemon(true);
    acceptor.start();
  }

  int port() {
    return serverSocket.getLocalPort();
  }

  private void acceptLoop() {
    while (running) {
      try {
        Socket socket = serverSocket.accept();
        sockets.add(socket);
        Thread handler = new Thread(new Handler(socket), "fake-minikv-handler");
        handler.setDaemon(true);
        handler.start();
      } catch (IOException e) {
        if (running) throw new IllegalStateException(e);
      }
    }
  }

  @Override
  public void close() {
    running = false;
    try { serverSocket.close(); } catch (IOException ignored) {}
    for (Socket socket : sockets) {
      try { socket.close(); } catch (IOException ignored) {}
    }
  }

  // ---- RESP reply encoding helpers -----------------------------------------

  private static byte[] simple(String s) { return bytes("+" + s + "\r\n"); }
  private static byte[] error(String code, String msg) { return bytes("-" + code + " " + msg + "\r\n"); }
  private static byte[] integer(long n) { return bytes(":" + n + "\r\n"); }
  private static byte[] bulk(String s) {
    if (s == null) return bytes("$-1\r\n");
    byte[] v = s.getBytes(StandardCharsets.UTF_8);
    return concat(bytes("$" + v.length + "\r\n"), v, bytes("\r\n"));
  }
  private static byte[] array(List<String> items) {
    List<byte[]> parts = new ArrayList<>();
    parts.add(bytes("*" + items.size() + "\r\n"));
    for (String item : items) parts.add(bulk(item));
    return concat(parts.toArray(byte[][]::new));
  }
  private static byte[] nested(byte[]... parts) {
    return concat(concat(bytes("*" + parts.length + "\r\n")), concat(parts));
  }
  private static byte[] bytes(String s) { return s.getBytes(StandardCharsets.UTF_8); }
  private static byte[] concat(byte[]... parts) {
    int len = 0;
    for (byte[] p : parts) len += p.length;
    byte[] out = new byte[len];
    int offset = 0;
    for (byte[] p : parts) {
      System.arraycopy(p, 0, out, offset, p.length);
      offset += p.length;
    }
    return out;
  }

  private static boolean glob(String pattern, String value) {
    StringBuilder regex = new StringBuilder();
    for (char c : pattern.toCharArray()) {
      switch (c) {
        case '*' -> regex.append(".*");
        case '?' -> regex.append('.');
        default -> regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
      }
    }
    return value.matches(regex.toString());
  }

  @SuppressWarnings("unchecked")
  private <T> T typed(String key, Class<T> type) {
    Object value = live(key);
    return type.isInstance(value) ? (T) value : null;
  }

  private Object live(String key) {
    Long at = expiry.get(key);
    if (at != null && at <= System.currentTimeMillis()) {
      data.remove(key);
      expiry.remove(key);
      return null;
    }
    return data.get(key);
  }

  private final class Handler implements Runnable {
    private final Socket socket;
    private final Set<String> channels = ConcurrentHashMap.newKeySet();
    private OutputStream out;
    private boolean authenticated;

    Handler(Socket socket) { this.socket = socket; }

    @Override
    public void run() {
      try (socket) {
        var in = new BufferedInputStream(socket.getInputStream());
        out = new BufferedOutputStream(socket.getOutputStream());
        while (running) {
          Object request = RespCodec.readReply(in);
          if (!(request instanceof List<?> raw)) return;
          List<String> args = new ArrayList<>();
          for (Object arg : raw) args.add(String.valueOf(arg));
          if (!args.isEmpty()) handle(args);
        }
      } catch (IOException ignored) {
        // client went away
      } finally {
        sockets.remove(socket);
        for (String channel : channels) {
          Set<Handler> set = subscribers.get(channel);
          if (set != null) set.remove(this);
        }
      }
    }

    private synchronized void write(byte[] reply) throws IOException {
      out.write(reply);
      out.flush();
    }

    private void handle(List<String> args) throws IOException {
      String cmd = args.get(0).toUpperCase();
      if (cmd.equals("AUTH")) {
        if (password == null) {
          write(error("ERR", "AUTH <password> called without any password configured"));
        } else if (args.size() == 2 && password.equals(args.get(1))) {
          authenticated = true;
          write(simple("OK"));
        } else {
          write(error("WRONGPASS", "invalid username-password pair or user is disabled."));
        }
        return;
      }
      if (password != null && !authenticated) {
        write(error("NOAUTH", "Authentication required."));
        return;
      }
      switch (cmd) {
        case "PING" -> write(simple(args.size() > 1 ? args.get(1) : "PONG"));
        case "SET" -> {
          data.put(args.get(1), args.get(2));
          expiry.remove(args.get(1));
          if (args.size() == 5 && args.get(3).equalsIgnoreCase("EX"))
            expiry.put(args.get(1),
                System.currentTimeMillis() + Long.parseLong(args.get(4)) * 1000);
          write(simple("OK"));
        }
        case "GET" -> {
          Object value = live(args.get(1));
          if (value != null && !(value instanceof String)) write(wrongType());
          else write(bulk((String) value));
        }
        case "DEL" -> {
          long removed = 0;
          for (int i = 1; i < args.size(); i++)
            if (data.remove(args.get(i)) != null) { expiry.remove(args.get(i)); removed++; }
          write(integer(removed));
        }
        case "INCR" -> {
          Object value = live(args.get(1));
          try {
            long next = (value == null ? 0 : Long.parseLong((String) value)) + 1;
            data.put(args.get(1), Long.toString(next));
            write(integer(next));
          } catch (NumberFormatException | ClassCastException e) {
            write(error("ERR", "value is not an integer or out of range"));
          }
        }
        case "EXPIRE" -> {
          if (live(args.get(1)) == null) write(integer(0));
          else {
            expiry.put(args.get(1),
                System.currentTimeMillis() + Long.parseLong(args.get(2)) * 1000);
            write(integer(1));
          }
        }
        case "TTL" -> {
          if (live(args.get(1)) == null) write(integer(-2));
          else {
            Long at = expiry.get(args.get(1));
            write(integer(at == null ? -1
                : Math.max(0, (at - System.currentTimeMillis()) / 1000)));
          }
        }
        case "TYPE" -> {
          Object value = live(args.get(1));
          write(simple(value == null ? "none"
              : value instanceof Map ? "hash"
              : value instanceof ArrayDeque ? "list"
              : value instanceof Set ? "set" : "string"));
        }
        case "KEYS" -> {
          List<String> keys = new ArrayList<>();
          for (String key : data.keySet())
            if (live(key) != null && glob(args.get(1), key)) keys.add(key);
          Collections.sort(keys);
          write(array(keys));
        }
        case "SCAN" -> {
          long cursor = Long.parseLong(args.get(1));
          String pattern = "*";
          int count = 10;
          for (int i = 2; i + 1 < args.size(); i += 2) {
            if (args.get(i).equalsIgnoreCase("MATCH")) pattern = args.get(i + 1);
            if (args.get(i).equalsIgnoreCase("COUNT")) count = Integer.parseInt(args.get(i + 1));
          }
          List<String> keys = new ArrayList<>(data.keySet());
          Collections.sort(keys);
          List<String> page = new ArrayList<>();
          long i = cursor;
          while (i < keys.size() && page.size() < count) {
            String key = keys.get((int) i++);
            if (glob(pattern, key)) page.add(key);
          }
          write(nested(bulk(Long.toString(i >= keys.size() ? 0 : i)), array(page)));
        }
        case "HSET" -> {
          Map<String, String> hash = typed(args.get(1), Map.class);
          if (hash == null && live(args.get(1)) != null) { write(wrongType()); break; }
          if (hash == null) {
            hash = new LinkedHashMap<>();
            data.put(args.get(1), hash);
          }
          long added = 0;
          synchronized (hash) {
            for (int i = 2; i + 1 < args.size(); i += 2)
              if (hash.put(args.get(i), args.get(i + 1)) == null) added++;
          }
          write(integer(added));
        }
        case "HGET" -> {
          Map<String, String> hash = typed(args.get(1), Map.class);
          if (hash == null && live(args.get(1)) != null) write(wrongType());
          else write(bulk(hash == null ? null : hash.get(args.get(2))));
        }
        case "HDEL" -> {
          Map<String, String> hash = typed(args.get(1), Map.class);
          long removed = 0;
          if (hash != null) {
            synchronized (hash) {
              for (int i = 2; i < args.size(); i++)
                if (hash.remove(args.get(i)) != null) removed++;
            }
          }
          write(integer(removed));
        }
        case "HGETALL" -> {
          Map<String, String> hash = typed(args.get(1), Map.class);
          List<String> flat = new ArrayList<>();
          if (hash != null) synchronized (hash) {
            hash.forEach((f, v) -> { flat.add(f); flat.add(v); });
          }
          write(array(flat));
        }
        case "HLEN" -> {
          Map<String, String> hash = typed(args.get(1), Map.class);
          write(integer(hash == null ? 0 : hash.size()));
        }
        case "LPUSH", "RPUSH" -> {
          ArrayDeque<String> list = typed(args.get(1), ArrayDeque.class);
          if (list == null && live(args.get(1)) != null) { write(wrongType()); break; }
          if (list == null) {
            list = new ArrayDeque<>();
            data.put(args.get(1), list);
          }
          synchronized (list) {
            for (int i = 2; i < args.size(); i++)
              if (cmd.equals("LPUSH")) list.addFirst(args.get(i));
              else list.addLast(args.get(i));
            write(integer(list.size()));
          }
        }
        case "LPOP", "RPOP" -> {
          ArrayDeque<String> list = typed(args.get(1), ArrayDeque.class);
          String value = null;
          if (list != null) synchronized (list) {
            value = cmd.equals("LPOP") ? list.pollFirst() : list.pollLast();
          }
          write(bulk(value));
        }
        case "LRANGE" -> {
          ArrayDeque<String> list = typed(args.get(1), ArrayDeque.class);
          List<String> all = list == null ? List.of() : new ArrayList<>(list);
          int start = Integer.parseInt(args.get(2));
          int stop = Integer.parseInt(args.get(3));
          int n = all.size();
          int s = Math.max(start < 0 ? n + start : start, 0);
          int t = Math.min(stop < 0 ? n + stop : stop, n - 1);
          write(array(s > t || s >= n ? List.of() : all.subList(s, t + 1)));
        }
        case "LLEN" -> {
          ArrayDeque<String> list = typed(args.get(1), ArrayDeque.class);
          write(integer(list == null ? 0 : list.size()));
        }
        case "SADD" -> {
          Set<String> set = typed(args.get(1), Set.class);
          if (set == null && live(args.get(1)) != null) { write(wrongType()); break; }
          if (set == null) {
            set = new LinkedHashSet<>();
            data.put(args.get(1), set);
          }
          long added = 0;
          synchronized (set) {
            for (int i = 2; i < args.size(); i++) if (set.add(args.get(i))) added++;
          }
          write(integer(added));
        }
        case "SREM" -> {
          Set<String> set = typed(args.get(1), Set.class);
          long removed = 0;
          if (set != null) synchronized (set) {
            for (int i = 2; i < args.size(); i++) if (set.remove(args.get(i))) removed++;
          }
          write(integer(removed));
        }
        case "SMEMBERS" -> {
          Set<String> set = typed(args.get(1), Set.class);
          write(array(set == null ? List.of() : new ArrayList<>(set)));
        }
        case "SCARD" -> {
          Set<String> set = typed(args.get(1), Set.class);
          write(integer(set == null ? 0 : set.size()));
        }
        case "SISMEMBER" -> {
          Set<String> set = typed(args.get(1), Set.class);
          write(integer(set != null && set.contains(args.get(2)) ? 1 : 0));
        }
        case "SUBSCRIBE" -> {
          for (int i = 1; i < args.size(); i++) {
            String channel = args.get(i);
            channels.add(channel);
            subscribers.computeIfAbsent(channel, c -> ConcurrentHashMap.newKeySet()).add(this);
            write(nested(bulk("subscribe"), bulk(channel), integer(channels.size())));
          }
        }
        case "UNSUBSCRIBE" -> {
          List<String> targets = args.size() > 1
              ? args.subList(1, args.size()) : new ArrayList<>(channels);
          for (String channel : targets) {
            channels.remove(channel);
            Set<Handler> set = subscribers.get(channel);
            if (set != null) set.remove(this);
            write(nested(bulk("unsubscribe"), bulk(channel), integer(channels.size())));
          }
        }
        case "PUBLISH" -> {
          Set<Handler> set = subscribers.getOrDefault(args.get(1), Set.of());
          byte[] frame = nested(bulk("message"), bulk(args.get(1)), bulk(args.get(2)));
          int delivered = 0;
          for (Handler subscriber : set) {
            try { subscriber.write(frame); delivered++; }
            catch (IOException ignored) {}
          }
          write(integer(delivered));
        }
        case "INFO" -> write(bulk("# Server\r\nminikv_version:fake\r\nkeys:" + data.size() + "\r\n"));
        case "SNAPSHOT", "BGREWRITEAOF" -> write(simple("OK"));
        case "FLUSHALL" -> { data.clear(); expiry.clear(); write(simple("OK")); }
        case "CLUSTER" -> {
          if (args.size() == 3 && args.get(1).equalsIgnoreCase("KEYSLOT"))
            write(integer(Math.floorMod(args.get(2).hashCode(), 16384)));
          else write(error("ERR", "unknown CLUSTER subcommand"));
        }
        case "REPLICAOF" -> write(simple("OK"));
        default -> write(error("ERR", "unknown command '" + args.get(0) + "'"));
      }
    }

    private byte[] wrongType() {
      return error("WRONGTYPE",
          "Operation against a key holding the wrong kind of value");
    }
  }
}
