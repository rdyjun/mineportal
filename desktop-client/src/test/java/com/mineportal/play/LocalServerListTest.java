package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class LocalServerListTest {

  @Test
  void mergeKeepsLocalRowsAndDropsDuplicateAddresses() {
    PlayServer local = new PlayServer("local-1", "Hive", "Play.Example.com", 25565, "auto", false);
    PlayServer demo = new PlayServer("plaza", "광장", "demo-mc", 25565, "auto", true);
    LocalServerList.Outcome merged =
        LocalServerList.merge(
            List.of(demo, local),
            List.of(
                new ServerListMerge.Entry("other", "play.example.com", 25565, "1.21"),
                new ServerListMerge.Entry("Wild", "wild.example", 25566, "auto"),
                new ServerListMerge.Entry("nope", "https://evil.example", 25565, "auto")));
    assertEquals(1, merged.kept());
    assertEquals(1, merged.added());
    assertEquals(2, merged.dropped());
    assertEquals("local-1", merged.servers().get(0).id());
    assertEquals("wild.example", merged.servers().get(1).host());
    assertTrue(merged.servers().stream().noneMatch(PlayServer::demo));
  }

  @Test
  void replaceDropsServersThatWereOnlyLocal() {
    PlayServer local = new PlayServer("local-1", "Hive", "play.example.com", 25565, "auto", false);
    LocalServerList.Outcome replaced =
        LocalServerList.replace(
            List.of(new ServerListMerge.Entry("Sky", "sky.example", 25570, "auto")));
    assertEquals(0, replaced.kept());
    assertEquals(1, replaced.added());
    assertNotEquals(local.id(), replaced.servers().get(0).id());
  }
}
