package dev.arif.minikv.core;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class StoreTest{
  @Test void putGetRemove(){Store s=new Store();s.put("a","1",0,Store.Type.STRING);
    assertEquals("1",s.get("a").value());assertTrue(s.remove("a"));assertNull(s.get("a"));}
  @Test void lazyExpiryAndSweep()throws Exception{Store s=new Store();
    s.put("x","v",System.currentTimeMillis()+30,Store.Type.STRING);
    Thread.sleep(60);assertNull(s.get("x"));
    s.put("y","v",System.currentTimeMillis()-1,Store.Type.STRING);
    assertEquals(1,s.sweepExpired());assertEquals(0,s.size());}
  @Test void globKeys(){Store s=new Store();
    s.put("user:1","a",0,Store.Type.STRING);s.put("user:2","b",0,Store.Type.STRING);s.put("cart:1","c",0,Store.Type.STRING);
    assertEquals(java.util.List.of("user:1","user:2"),s.keysMatching("user:*",100));
    assertEquals(3,s.keysMatching("*",100).size());}
}
