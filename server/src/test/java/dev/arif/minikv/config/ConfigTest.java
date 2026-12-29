package dev.arif.minikv.config;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
class ConfigTest{
  @Test void envParsing(){
    Config c=Config.from(Map.of(
      "MINIKV_PASSWORD","pw","MINIKV_MAXMEMORY","64mb",
      "MINIKV_EVICTION","allkeys-lfu",
      "MINIKV_TLS_KEYSTORE","/tmp/ks.p12","MINIKV_TLS_PASSWORD","kspw",
      "MINIKV_CLUSTER_NODES","a@h:6380:0-16383","MINIKV_CLUSTER_SELF","a",
      "MINIKV_REPLICAOF","leader:6380"),new String[0]);
    assertTrue(c.authEnabled());assertTrue(c.tlsEnabled());assertTrue(c.clusterEnabled());
    assertEquals(64L*1024*1024,c.maxMemory());
    assertEquals(Config.EvictionPolicy.ALLKEYS_LFU,c.eviction());
    assertEquals("leader:6380",c.replicaOf());}
  @Test void validation(){
    assertThrows(IllegalArgumentException.class,()->Config.from(
      Map.of("MINIKV_TLS_KEYSTORE","/tmp/ks.p12"),new String[0]));
    assertThrows(IllegalArgumentException.class,()->Config.from(
      Map.of("MINIKV_EVICTION","random"),new String[0]));
    Config d=Config.from(Map.of(),new String[0]);
    assertFalse(d.authEnabled());assertEquals(0,d.maxMemory());}
}
