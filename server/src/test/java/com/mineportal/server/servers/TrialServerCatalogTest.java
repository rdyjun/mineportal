package com.mineportal.server.servers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mineportal.server.status.PingResult;
import com.mineportal.server.status.PingService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TrialServerCatalogTest {

  private final PingService ping = mock(PingService.class);

  @BeforeEach
  void setup() throws Exception {
    when(ping.observePublic(
            org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt()))
        .thenReturn(new PingService.PingObservation(PingResult.offline("down"), null));
  }

  @Test
  void emptyAllowlistStaysEmpty() {
    TrialServerCatalog catalog = catalog("");

    assertTrue(catalog.list(null).isEmpty());
    assertTrue(catalog.list("user-a").isEmpty());
    assertTrue(catalog.sessionIds("user-a").isEmpty());
  }

  @Test
  void namesComeFromTheMotdAndOnlyFourLowestPortsAreShown() throws Exception {
    TrialServerCatalog catalog =
        catalog("Demo-MC.:25568,demo-mc:25569,demo-mc:25565,demo-mc:25567,demo-mc:25566");
    when(ping.observePublic("demo-mc", 25565))
        .thenReturn(observation("광장 — 채팅 체험 (최대 16명)", 2, 16));
    when(ping.observePublic("demo-mc", 25566)).thenReturn(observation("§a생존§r - 채팅", 0, 16));

    List<TrialServerView> listed = catalog.list(null);

    assertEquals(
        List.of("plaza", "survival", "wild", "minigame"),
        listed.stream().map(TrialServerView::key).toList());
    assertTrue(catalog.sessionIds("user-a").isEmpty());
    assertEquals(25565, catalog.open("user-a", "plaza").orElseThrow().port);
    assertEquals(25566, catalog.open("user-a", "survival").orElseThrow().port);
    assertEquals(25567, catalog.open("user-a", "wild").orElseThrow().port);
    assertEquals(25568, catalog.open("user-a", "minigame").orElseThrow().port);
    assertEquals("광장", listed.get(0).displayName());
    assertEquals("광장 — 채팅 체험 (최대 16명)", listed.get(0).motd());
    assertEquals(2, listed.get(0).playersOnline());
    assertTrue(listed.get(0).online());
    assertEquals("생존", listed.get(1).displayName());
    assertEquals("야생", listed.get(2).displayName());
    assertEquals("plaza", listed.get(0).key());
    assertEquals("plaza", listed.get(0).id());
  }

  @Test
  void loggedInListReusesOneInMemoryServerPerAddress() {
    TrialServerCatalog catalog = catalog("demo-mc:25565");

    TrialServerView first = catalog.list("user-a").get(0);
    TrialServerView second = catalog.list("user-a").get(0);
    TrialServerView other = catalog.list("user-b").get(0);

    assertEquals(first.id(), second.id());
    assertEquals("plaza", first.id());
    assertEquals(first.key(), other.key());
    Optional<ServerConfig> found = catalog.find("user-a", first.id());
    assertTrue(found.isPresent());
    assertEquals("demo-mc", found.get().host);
    assertEquals(25565, found.get().port);
    Optional<ServerConfig> otherServer = catalog.find("user-b", first.id());
    assertTrue(otherServer.isPresent());
    assertNotSame(found.get(), otherServer.get());
    assertTrue(catalog.find(null, first.id()).isEmpty());
    assertTrue(catalog.open("user-a", "nope").isEmpty());
    assertTrue(catalog.open(null, "plaza").isEmpty());
  }

  @Test
  void displayNameFallsBackToTheAddress() {
    assertEquals("demo-mc:25565", TrialServerCatalog.displayName(null, "demo-mc", 25565));
    assertEquals("demo-mc:25565", TrialServerCatalog.displayName("   ", "demo-mc", 25565));
    assertEquals("광장", TrialServerCatalog.displayName("광장 — 채팅 체험", "demo-mc", 25565));
  }

  private TrialServerCatalog catalog(String configured) {
    return new TrialServerCatalog(new TrialServerAllowlist(configured), ping);
  }

  private static PingService.PingObservation observation(String motd, int online, int max) {
    return new PingService.PingObservation(
        PingResult.online(online, max, motd, "demo", 0, null), null);
  }
}
