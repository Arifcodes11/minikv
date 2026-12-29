package dev.arif.minikv.cluster;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ClusterSlotsTest{
  @Test void knownRedisSlots(){
    // Redis Cluster reference values
    assertEquals(12182,ClusterSlots.keySlot("foo"));
    assertEquals(5061,ClusterSlots.keySlot("bar"));
    assertEquals(0x31C3,ClusterSlots.crc16("123456789".getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
  @Test void hashTagsColocate(){
    assertEquals(ClusterSlots.keySlot("{user1}.name"),
      ClusterSlots.keySlot("{user1}.age"));}
  @Test void parseAndOwnership(){
    ClusterSlots c=ClusterSlots.parse(
      "a@h1:6380:0-8191,b@h2:6381:8192-16383","b");
    assertEquals("b",c.self().id());
    assertEquals("a",c.owner(0).id());
    assertEquals("b",c.owner(16383).id());
    assertThrows(IllegalArgumentException.class,
      ()->ClusterSlots.parse("a@h1:6380:0-10","missing"));}
}
