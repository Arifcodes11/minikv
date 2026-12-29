package dev.arif.minikv.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Client tests against an in-process fake RESP server on an ephemeral port. */
class MinikvClientTest {
  private FakeRespServer server;
  private MinikvClient client;

  @BeforeEach
  void setUp() throws IOException {
    server = new FakeRespServer(null);
    client = new MinikvClient("127.0.0.1", server.port());
  }

  @AfterEach
  void tearDown() {
    client.close();
    server.close();
  }

  @Test
  void pingSetGetDel() {
    assertEquals("PONG", client.ping());
    assertEquals("hello", client.ping("hello"));
    assertEquals("OK", client.set("greeting", "hello world"));
    assertEquals("hello world", client.get("greeting"));
    assertNull(client.get("missing"));
    assertEquals(1, client.del("greeting", "missing"));
    assertNull(client.get("greeting"));
  }

  @Test
  void setWithExpiryAndTtlExpireType() {
    client.set("session", "abc", 60);
    long ttl = client.ttl("session");
    assertTrue(ttl > 0 && ttl <= 60, "ttl=" + ttl);
    assertEquals("string", client.type("session"));
    assertEquals("none", client.type("missing"));
    assertEquals(-2, client.ttl("missing"));

    client.set("plain", "v");
    assertEquals(-1, client.ttl("plain"));
    assertTrue(client.expire("plain", 30));
    assertFalse(client.expire("missing", 30));
  }

  @Test
  void incr() {
    assertEquals(1, client.incr("counter"));
    assertEquals(2, client.incr("counter"));
    client.set("not-a-number", "abc");
    MinikvException ex = assertThrows(MinikvException.class, () -> client.incr("not-a-number"));
    assertEquals("ERR", ex.code());
  }

  @Test
  void keysAndScanPagination() {
    for (int i = 0; i < 5; i++) client.set("user:" + i, "v" + i);
    client.set("other", "x");
    assertEquals(5, client.keys("user:*").size());

    List<String> seen = new ArrayList<>();
    String cursor = "0";
    do {
      ScanResult page = client.scan(cursor, "user:*", 2);
      seen.addAll(page.keys());
      cursor = page.cursor();
    } while (!"0".equals(cursor));
    assertEquals(Set.of("user:0", "user:1", "user:2", "user:3", "user:4"), Set.copyOf(seen));
  }

  @Test
  void hashCommands() {
    assertEquals(1, client.hset("user:1", "name", "Arif"));
    assertEquals(0, client.hset("user:1", "name", "Mohd Arif"));
    assertEquals(2, client.hset("user:1", Map.of("role", "dev", "city", "Tumkur")));
    assertEquals("Mohd Arif", client.hget("user:1", "name"));
    assertNull(client.hget("user:1", "missing"));
    assertEquals(3, client.hlen("user:1"));
    assertEquals(Map.of("name", "Mohd Arif", "role", "dev", "city", "Tumkur"),
        client.hgetAll("user:1"));
    assertEquals(1, client.hdel("user:1", "city", "missing"));
    assertEquals(2, client.hlen("user:1"));
    assertEquals("hash", client.type("user:1"));
    assertTrue(client.hgetAll("missing").isEmpty());
  }

  @Test
  void listCommands() {
    assertEquals(2, client.rpush("queue", "a", "b"));
    assertEquals(3, client.lpush("queue", "z"));
    assertEquals(List.of("z", "a", "b"), client.lrange("queue", 0, -1));
    assertEquals(List.of("a", "b"), client.lrange("queue", -2, -1));
    assertEquals(3, client.llen("queue"));
    assertEquals("z", client.lpop("queue"));
    assertEquals("b", client.rpop("queue"));
    assertEquals("a", client.lpop("queue"));
    assertNull(client.lpop("queue"));
    assertEquals(0, client.llen("missing"));
  }

  @Test
  void setCommands() {
    assertEquals(3, client.sadd("tags", "java", "redis", "java", "wal"));
    assertEquals(3, client.scard("tags"));
    assertTrue(client.sismember("tags", "java"));
    assertFalse(client.sismember("tags", "python"));
    assertEquals(Set.of("java", "redis", "wal"), client.smembers("tags"));
    assertEquals(1, client.srem("tags", "wal", "missing"));
    assertEquals(2, client.scard("tags"));
    assertTrue(client.smembers("missing").isEmpty());
  }

  @Test
  void wrongTypeCarriesServerErrorCode() {
    client.hset("h", "f", "v");
    MinikvException ex = assertThrows(MinikvException.class, () -> client.get("h"));
    assertEquals("WRONGTYPE", ex.code());
    assertTrue(ex.getMessage().contains("wrong kind of value"));
  }

  @Test
  void serverCommandsAndGenericExecute() {
    assertTrue(client.info().contains("minikv_version"));
    assertEquals("OK", client.snapshot());
    assertEquals("OK", client.bgrewriteaof());
    assertEquals("OK", client.replicaOf("127.0.0.1", 6381));
    assertEquals("OK", client.replicaOfNoOne());
    long slot = client.clusterKeyslot("some-key");
    assertTrue(slot >= 0 && slot < 16384, "slot=" + slot);

    client.set("k", "v");
    assertEquals("v", client.execute("GET", "k"));
    assertEquals(List.of("k"), client.execute("KEYS", "*"));
    assertEquals("OK", client.flushAll());
    assertNull(client.get("k"));

    MinikvException ex = assertThrows(MinikvException.class, () -> client.execute("NOPE"));
    assertEquals("ERR", ex.code());
    assertTrue(ex.getMessage().contains("unknown command"));
  }

  @Test
  void publishSubscribePollAndTake() {
    try (Subscription sub = client.subscribe("news", "alerts")) {
      assertEquals(Set.of("news", "alerts"), sub.channels());
      assertNull(sub.poll(Duration.ofMillis(50)));

      assertEquals(1, client.publish("news", "hello"));
      Message first = sub.poll(Duration.ofSeconds(5));
      assertEquals(new Message("news", "hello"), first);

      assertEquals(1, client.publish("alerts", "wake up"));
      assertEquals(new Message("alerts", "wake up"), sub.take());

      sub.unsubscribe("alerts");
      assertEquals(Set.of("news"), sub.channels());
      assertEquals(0, client.publish("alerts", "nobody listening"));
    }
  }

  @Test
  void authSuccessAndFailure() throws IOException {
    try (FakeRespServer secured = new FakeRespServer("secret")) {
      // No password: commands are rejected with NOAUTH.
      try (MinikvClient anon = new MinikvClient("127.0.0.1", secured.port())) {
        MinikvException ex = assertThrows(MinikvException.class, anon::ping);
        assertEquals("NOAUTH", ex.code());
        assertEquals("OK", anon.auth("secret"));
        assertEquals("PONG", anon.ping());
      }
      // Wrong password fails fast in the constructor.
      MinikvException ex = assertThrows(MinikvException.class,
          () -> new MinikvClient("127.0.0.1", secured.port(), "wrong"));
      assertEquals("WRONGPASS", ex.code());
      // Correct password, including on the dedicated subscribe connection.
      try (MinikvClient authed = MinikvClient.builder()
              .host("127.0.0.1").port(secured.port()).password("secret").build();
           Subscription sub = authed.subscribe("chan")) {
        assertEquals(1, authed.publish("chan", "hi"));
        assertEquals(new Message("chan", "hi"), sub.poll(Duration.ofSeconds(5)));
      }
    }
  }

  @Test
  void closedClientRejectsCommands() {
    MinikvClient c = new MinikvClient("127.0.0.1", server.port());
    c.close();
    c.close(); // idempotent
    assertTrue(c.isClosed());
    assertThrows(MinikvException.class, c::ping);
  }

  @Test
  void builderDefaultsAndValidation() {
    try (MinikvClient c = MinikvClient.builder()
        .host("127.0.0.1").port(server.port())
        .connectTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .build()) {
      assertEquals("PONG", c.ping());
    }
    assertThrows(IllegalArgumentException.class,
        () -> MinikvClient.builder().port(0).build());
    assertThrows(IllegalArgumentException.class, () -> client.set("k", "v", 0));
    assertThrows(IllegalArgumentException.class, () -> client.del());
    assertThrows(IllegalArgumentException.class, () -> client.execute());
  }
}
