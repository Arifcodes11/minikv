# MiniKV Java Client

Zero-dependency Java 21 client library for [MiniKV](../README.md). It speaks
RESP over TCP (optionally TLS) and mirrors the server's command set.

```xml
<dependency>
  <groupId>dev.arif</groupId>
  <artifactId>minikv-client</artifactId>
  <version>0.2.0</version>
</dependency>
```

## Usage

```java
import dev.arif.minikv.client.*;

try (MinikvClient client = new MinikvClient("localhost", 6380)) {
  client.set("greeting", "hello");
  client.set("session", "abc", 60);          // SET ... EX 60
  String value = client.get("greeting");     // "hello"
  long visits = client.incr("visits");

  client.hset("user:1", "name", "Arif");
  client.rpush("queue", "job-1", "job-2");
  client.sadd("tags", "java", "wal");

  String cursor = "0";
  do {
    ScanResult page = client.scan(cursor, "user:*", 100);
    page.keys().forEach(System.out::println);
    cursor = page.cursor();
  } while (!page.isComplete());
}
```

With authentication, TLS and timeouts:

```java
import javax.net.ssl.SSLSocketFactory;
import java.time.Duration;

try (MinikvClient client = MinikvClient.builder()
        .host("localhost").port(6380)
        .password("secret")
        .withTls((SSLSocketFactory) SSLSocketFactory.getDefault())
        .connectTimeout(Duration.ofSeconds(5))
        .readTimeout(Duration.ofSeconds(10))
        .build()) {
  // ...
}
```

Pub/sub uses a dedicated connection; the main client stays free for commands:

```java
try (Subscription sub = client.subscribe("news")) {
  client.publish("news", "hello");
  Message message = sub.poll(Duration.ofSeconds(5)); // or sub.take() to block
  System.out.println(message.channel() + ": " + message.message());
}
```

## API notes

- Commands: `ping`, `auth`, `set` (plain and `EX`), `get`, `del`, `incr`,
  `expire`, `ttl`, `type`, `keys`, `scan`, hash (`hset`/`hget`/`hdel`/
  `hgetAll`/`hlen`), list (`lpush`/`rpush`/`lpop`/`rpop`/`lrange`/`llen`),
  set (`sadd`/`srem`/`smembers`/`scard`/`sismember`), `publish`/`subscribe`,
  `info`, `snapshot`, `bgrewriteaof`, `flushAll`, `clusterKeyslot`,
  `replicaOf`/`replicaOfNoOne`, plus `execute(String...)` for anything else
  (returns `String` / `Long` / `List<Object>` / `null`).
- Server errors throw `MinikvException` carrying the server error code
  (`ex.code()`, e.g. `WRONGTYPE`, `NOAUTH`, `MOVED`) and message text.
- **Thread-safety:** command methods on one client are safe to call from many
  threads (request/response is synchronized on the single connection). A
  `Subscription` is not thread-safe — consume it from one thread.
- No automatic reconnection or retries: after a connection failure the client
  is unusable and a new one must be created, so writes are never replayed
  silently.

## Build & test

```sh
sh ./mvnw test
```
