package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayModelTest {

  @Test
  void demoAndRealSessionsUseLocalAddressesAndOnlyRealServersAreSaved(@TempDir Path dir)
      throws Exception {
    Recording connector = new Recording();
    Path file = dir.resolve("servers.json");
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565,survival=survival.example:25566"),
            new ServerListStore(file),
            connector);

    model.connect("plaza");
    assertEquals("plaza", connector.id);
    assertEquals("demo.example", connector.host);
    assertEquals(25565, connector.port);

    model.addReal("play.example.com:25570", "1.21");
    PlayServer real =
        model.servers().stream().filter(server -> !server.demo()).findFirst().orElseThrow();
    model.connect(real.id());
    assertEquals("play.example.com", connector.host);
    assertEquals(25570, connector.port);
    assertEquals(real.id(), connector.id);

    String saved = Files.readString(file);
    assertTrue(saved.contains("play.example.com"));
    assertFalse(saved.contains("demo.example"));
    assertThrows(
        IllegalArgumentException.class, () -> model.addReal("play.example.com:25570", "auto"));
  }

  @Test
  void trialOpensWithoutLoginAndMultiContinuesAfterLogin(@TempDir Path dir) {
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("servers.json")),
            new Recording());
    assertEquals(PlayModel.Place.HOME, model.place());
    model.enterTrial();
    assertEquals(PlayModel.Place.TRIAL, model.place());
    assertFalse(model.loginGate());
    model.showHome();
    model.enterMulti();
    assertTrue(model.loginGate());
    assertEquals(PlayModel.Place.HOME, model.place());
    model.setSignedIn(true);
    assertEquals(PlayModel.Place.MULTI, model.place());
    assertFalse(model.loginGate());
    model.addReal("play.example.com:25565", "auto");
    model.mergeImported(
        java.util.List.of(
            new ServerListMerge.Entry("Hive", "play.example.com", 25565, "1.21"),
            new ServerListMerge.Entry("Sky", "sky.example", 25570, "auto")));
    assertEquals(2, model.realCount());
    model.replaceImported(
        java.util.List.of(new ServerListMerge.Entry("Only", "only.example", 25571, "auto")));
    assertEquals(1, model.realCount());
    assertEquals("only.example", model.realEntries().get(0).host());
    model.setSignedIn(false);
    assertEquals(PlayModel.Place.HOME, model.place());
    assertTrue(model.servers().stream().anyMatch(PlayServer::demo));
  }

  @Test
  void hiddenChatCountsUnreadAndANarrowWindowForcesOnePane(@TempDir Path dir) {
    Recording connector = new Recording();
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("servers.json")),
            connector);
    model.connect("plaza");
    connector.listener.chat("hello");
    assertEquals(1, model.room("plaza").unread());
    assertEquals("hello", model.room("plaza").lines().get(0));

    model.choose("plaza");
    assertEquals(0, model.room("plaza").unread());
    connector.listener.chat("there");
    assertEquals(0, model.room("plaza").unread());

    model.setLayout(4);
    assertEquals(4, model.slots().size());
    model.setNarrow(true);
    assertEquals(1, model.layout());
    assertEquals(1, model.slots().size());
    connector.listener.connected();
    assertEquals("connected", model.link("plaza").connectionKind());
  }

  private static final class Recording implements DirectConnector {
    private String id;
    private String host;
    private int port;
    private Listener listener;

    @Override
    public void connect(String serverId, String host, int port, Listener listener) {
      this.id = serverId;
      this.host = host;
      this.port = port;
      this.listener = listener;
    }

    @Override
    public void disconnect(String serverId) {
      // The recording connector has no socket to close.
    }

    @Override
    public void disconnectAll() {
      // The recording connector has no socket to close.
    }

    @Override
    public void chat(String serverId, String message) {
      // Chat delivery is not part of this recording.
    }
  }
}
