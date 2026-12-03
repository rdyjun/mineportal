package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

class ServerListSyncTest {

  @Test
  void codesAreGroupedAndForgiving() {
    String code = ShareCode.generate(new SecureRandom());
    assertEquals(14, code.length());
    assertEquals(code, ShareCode.format(ShareCode.canonical(code.toLowerCase())));
    assertEquals(ShareCode.canonical("oooo-iiii-llll"), ShareCode.canonical("0000-1111-1111"));
    assertNull(ShareCode.canonical("short"));
    assertNull(ShareCode.canonical("0123456789AB!"));
  }

  @Test
  void checkedRowDropsSecretsAndSchemes() {
    assertNull(ServerListMerge.checked("ok", "https://evil.example", 25565, "auto"));
    assertNull(ServerListMerge.checked("ok", "bad host", 25565, "auto"));
    assertNull(ServerListMerge.checked("x".repeat(260), "play.example.com", 25565, "auto"));
    assertEquals(
        "play.example.com",
        ServerListMerge.checked("Hive", "play.example.com", 25565, "auto").host());
  }
}
