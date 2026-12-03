package com.mineportal.server.servers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mineportal.protocol.DemoServerKey;
import org.junit.jupiter.api.Test;

class TrialServerAllowlistTest {

  @Test
  void blankConfigurationDeniesEveryAddress() {
    TrialServerAllowlist allowlist = new TrialServerAllowlist("");

    assertFalse(allowlist.isAllowed("play.example.com", 25565));
    assertFalse(allowlist.isAllowed("play.example.com", 0));
    assertTrue(allowlist.entries().isEmpty());
  }

  @Test
  void defaultConfigurationIsTheFourDemoServers() {
    TrialServerAllowlist allowlist = new TrialServerAllowlist(TrialServerAllowlist.DEFAULT_SERVERS);

    assertEquals(4, allowlist.entries().size());
    assertEquals(DemoServerKey.PLAZA, allowlist.entries().get(0).key());
    assertEquals(DemoServerKey.MINIGAME, allowlist.entries().get(3).key());
    assertTrue(allowlist.isAllowed("demo-mc", 25565));
    assertTrue(allowlist.isAllowed("DEMO-MC", 25566));
    assertTrue(allowlist.isAllowed("demo-mc", 25567));
    assertTrue(allowlist.isAllowed("demo-mc", 25568));
    assertFalse(allowlist.isAllowed("demo-mc", 25569));
    assertFalse(allowlist.isAllowed("play.example.com", 25565));
  }

  @Test
  void legacyPortListAssignsKeysInPortOrderAndDropsUnknownKeys() {
    TrialServerAllowlist allowlist =
        new TrialServerAllowlist(
            "demo-mc:25568,nope=10.0.0.1:80,demo-mc:25565,demo-mc:25569,demo-mc:25571,demo-mc:25572,evil=127.0.0.1:1");

    assertEquals(25565, allowlist.byKey(DemoServerKey.PLAZA).port());
    assertEquals(25568, allowlist.byKey(DemoServerKey.SURVIVAL).port());
    assertEquals(25569, allowlist.byKey(DemoServerKey.WILD).port());
    assertEquals(25571, allowlist.byKey(DemoServerKey.MINIGAME).port());
    assertFalse(allowlist.isAllowed("10.0.0.1", 80));
    assertFalse(allowlist.isAllowed("127.0.0.1", 1));
    assertFalse(allowlist.isAllowed("demo-mc", 25572));
  }

  @Test
  void explicitKeyWinsOverAPositionalAddress() {
    TrialServerAllowlist allowlist =
        new TrialServerAllowlist("wild=play.example.com:25570,demo-mc:25565");

    assertEquals("play.example.com", allowlist.byKey(DemoServerKey.WILD).host());
    assertEquals(25570, allowlist.byKey(DemoServerKey.WILD).port());
    assertEquals(25565, allowlist.byKey(DemoServerKey.PLAZA).port());
    assertEquals(null, allowlist.byKey(DemoServerKey.SURVIVAL));
  }

  @Test
  void listedHostMatchesIgnoringCaseAndDefaultPort() {
    TrialServerAllowlist allowlist =
        new TrialServerAllowlist("Play.Example.com.:25565, other.test:25566");

    assertTrue(allowlist.isAllowed("play.example.com", 25565));
    assertTrue(allowlist.isAllowed("PLAY.EXAMPLE.COM", 0));
    assertFalse(allowlist.isAllowed("edge.example.net", 25565));
    assertFalse(allowlist.isAllowed("other.test", 25565));
    assertTrue(allowlist.isAllowed("other.test", 25566));
  }
}
