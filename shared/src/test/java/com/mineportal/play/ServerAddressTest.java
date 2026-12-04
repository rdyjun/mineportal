package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ServerAddressTest {

  @Test
  void hostWithoutAPortUsesTheMinecraftDefault() {
    ServerAddress parsed = ServerAddress.parse("  play.example  ");
    assertEquals("play.example", parsed.host());
    assertEquals(25565, parsed.port());
    ServerAddress explicit = ServerAddress.parse("sky.example:25570");
    assertEquals("sky.example", explicit.host());
    assertEquals(25570, explicit.port());
  }

  @Test
  void emptyUrlAndOutOfRangePortAreNotAddresses() {
    assertNull(ServerAddress.parse(null));
    assertNull(ServerAddress.parse("  "));
    assertNull(ServerAddress.parse("https://evil.example"));
    assertNull(ServerAddress.parse("play.example:0"));
    assertNull(ServerAddress.parse("play.example:99999"));
    ServerAddress leadingColon = ServerAddress.parse(":25565");
    assertEquals(":25565", leadingColon.host());
    assertNull(ServerListMerge.checked("row", leadingColon.host(), leadingColon.port(), "auto"));
  }
}
