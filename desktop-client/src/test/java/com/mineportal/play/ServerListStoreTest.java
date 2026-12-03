package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerListStoreTest {

  @Test
  void roundTripKeepsRealServersAndDropsDemoRows(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("nested/servers.json");
    ServerListStore store = new ServerListStore(file);
    store.save(
        List.of(
            new PlayServer("plaza", "광장", "demo-mc", 25565, "auto", true),
            new PlayServer(
                "abc", "play.example.com:25565", "play.example.com", 25565, "1.21", false)));

    List<PlayServer> loaded = store.load();
    assertEquals(1, loaded.size());
    assertEquals("abc", loaded.get(0).id());
    assertEquals("play.example.com", loaded.get(0).host());
    assertEquals(25565, loaded.get(0).port());
    assertEquals("1.21", loaded.get(0).version());
    assertTrue(loaded.get(0).label().contains("play.example.com"));
    assertTrue(Files.readString(file).contains("play.example.com"));
  }

  @Test
  void missingOrBrokenFileLoadsAsEmpty(@TempDir Path dir) throws Exception {
    ServerListStore store = new ServerListStore(dir.resolve("servers.json"));
    assertTrue(store.load().isEmpty());
    Files.writeString(dir.resolve("servers.json"), "{not json");
    assertTrue(store.load().isEmpty());
  }
}
