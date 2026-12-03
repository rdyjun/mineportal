package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class DemoCatalogTest {

  @Test
  void keysStayClosedAndLegacyPortsFillTheRemainingWorldsInOrder() {
    DemoCatalog catalog =
        new DemoCatalog("wild=play.example:25570,nope=127.0.0.1:1,demo-mc:25566,demo-mc:25565");
    assertEquals(3, catalog.servers().size());
    assertEquals("plaza", catalog.servers().get(0).id());
    assertEquals("광장", catalog.servers().get(0).label());
    assertEquals("demo-mc", catalog.servers().get(0).host());
    assertEquals(25565, catalog.servers().get(0).port());
    assertEquals("survival", catalog.servers().get(1).id());
    assertEquals(25566, catalog.servers().get(1).port());
    assertEquals("wild", catalog.servers().get(2).id());
    assertEquals("play.example", catalog.servers().get(2).host());
    assertEquals(25570, catalog.servers().get(2).port());
    assertNull(
        catalog.servers().stream()
            .filter(server -> server.id().equals("minigame"))
            .findFirst()
            .orElse(null));
  }
}
