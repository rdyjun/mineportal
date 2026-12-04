package com.mineportal.play;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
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

  @Test
  void savedAddressAcceptsAHostAndRejectsABadPort(@TempDir Path dir) throws Exception {
    Recording connector = new Recording();
    Path file = dir.resolve("servers.json");
    PlayModel model = new PlayModel(new DemoCatalog(""), new ServerListStore(file), connector);
    model.addReal("play.example.com", "auto");
    assertEquals(25565, model.realEntries().get(0).port());
    model.addReal("sky.example:25570", "1.21");
    assertEquals(2, model.realCount());
    for (int i = 0; i < 48; i++) {
      model.addReal("s" + i + ".example", "auto");
    }
    assertEquals(50, model.realCount());
    assertTrue(model.realCount() > ServerListMerge.MAX_SHARED_SERVERS);
    assertThrows(IllegalArgumentException.class, () -> model.addReal("s0.example", "auto"));
    assertThrows(
        IllegalArgumentException.class, () -> model.addReal("play.example.com:99999", "auto"));
    assertThrows(
        IllegalArgumentException.class, () -> model.addReal("https://evil.example", "auto"));
    assertThrows(IllegalArgumentException.class, () -> model.addReal("play.example.com:0", "auto"));
    assertThrows(IllegalArgumentException.class, () -> model.addReal("  ", "auto"));
    assertEquals(50, model.realCount());
    String saved = Files.readString(file);
    assertFalse(saved.contains("99999"));
    assertFalse(saved.contains("https"));

    PlayServer sky =
        model.servers().stream()
            .filter(server -> "sky.example".equals(server.host()))
            .findFirst()
            .orElseThrow();
    model.renameReal(sky.id(), "하늘");
    assertEquals(
        "하늘",
        model.servers().stream()
            .filter(server -> server.id().equals(sky.id()))
            .findFirst()
            .orElseThrow()
            .label());
    model.renameReal(sky.id(), " ");
    assertEquals(
        "sky.example:25570",
        model.servers().stream()
            .filter(server -> server.id().equals(sky.id()))
            .findFirst()
            .orElseThrow()
            .label());
    assertThrows(IllegalArgumentException.class, () -> model.renameReal(sky.id(), "x".repeat(260)));
    model.removeReal(sky.id());
    assertTrue(connector.disconnected.contains(sky.id()));
    assertEquals(49, model.realCount());
    assertFalse(Files.readString(file).contains("sky.example"));
    assertThrows(IllegalArgumentException.class, () -> model.removeReal(sky.id()));
  }

  @Test
  void localListStoresOnePastTheShareCapAndStillRejectsADuplicate(@TempDir Path dir) {
    PlayModel model =
        new PlayModel(
            new DemoCatalog(""), new ServerListStore(dir.resolve("servers.json")), new Recording());
    int pastShareCap = ServerListMerge.MAX_SHARED_SERVERS + 1;
    for (int i = 0; i < pastShareCap; i++) {
      model.addReal("s" + i + ".example", "auto");
    }
    assertEquals(pastShareCap, model.realCount());
    assertThrows(IllegalArgumentException.class, () -> model.addReal("s0.example", "auto"));
    assertThrows(
        IllegalArgumentException.class,
        () -> model.addReal("s" + pastShareCap + ".example:0", "auto"));
    assertEquals(pastShareCap, model.realCount());
  }

  @Test
  void chatStaysBoundedAndAnOverlongMessageIsRefused(@TempDir Path dir) {
    Recording connector = new Recording();
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("servers.json")),
            connector);
    model.connect("plaza");
    for (int i = 0; i < 600; i++) {
      connector.listener.chat("line " + i);
    }
    assertEquals(500, model.room("plaza").lines().size());
    assertEquals("line 100", model.room("plaza").lines().get(0));
    assertFalse(model.sendChat("plaza", "x".repeat(257)));
    assertTrue(connector.sent.isEmpty());
    assertTrue(model.sendChat("plaza", "x".repeat(PlayLimits.MAX_CHAT)));
    assertEquals(PlayLimits.MAX_CHAT, connector.sent.get(0).length());
    assertTrue(model.sendChat("plaza", "hello"));
    assertEquals("hello", connector.sent.get(1));
    assertFalse(model.sendChat("plaza", " "));
  }

  @Test
  void droppedSocketRetriesAndThenStops(@TempDir Path dir) throws Exception {
    Counting connector = new Counting();
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("servers.json")),
            connector);
    model.retryDelay(0);
    model.retryInline();
    model.connect("plaza");
    assertTrue(connector.opened.await(2, TimeUnit.SECONDS));
    connector.listener.disconnected("reset");
    assertEquals(2, connector.calls.get());
    connector.listener.connected();
    assertEquals("connected", model.link("plaza").connectionKind());

    Counting failing = new Counting();
    PlayModel again =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("again.json")),
            failing);
    again.retryDelay(0);
    again.retryInline();
    again.connect("plaza");
    assertTrue(failing.opened.await(2, TimeUnit.SECONDS));
    for (int i = 0; i < 4; i++) {
      failing.listener.disconnected("connection failed");
    }
    assertEquals(4, failing.calls.get());
    assertEquals("error", again.link("plaza").connectionKind());
    Thread.sleep(50);
    assertEquals(
        0,
        Thread.getAllStackTraces().keySet().stream()
            .filter(thread -> thread.isAlive() && "mineportal-reconnect".equals(thread.getName()))
            .count());

    Counting held = new Counting();
    PlayModel stopped =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("stopped.json")),
            held);
    stopped.retryDelay(300);
    stopped.connect("plaza");
    held.listener.disconnected("reset");
    stopped.disconnect("plaza");
    stopped.connect("plaza");
    Thread.sleep(500);
    assertEquals(2, held.calls.get());
    assertEquals("connecting", stopped.link("plaza").connectionKind());
  }

  @Test
  void disconnectRejectsTheOpenAttemptAndANewConnectAcceptsIt(@TempDir Path dir) {
    Counting connector = new Counting();
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=demo.example:25565"),
            new ServerListStore(dir.resolve("servers.json")),
            connector);
    model.connect("plaza");
    assertTrue(connector.listener.accept());
    model.disconnect("plaza");
    assertFalse(connector.listener.accept());
    connector.listener.connected();
    assertEquals("disconnected", model.link("plaza").connectionKind());
    model.connect("plaza");
    assertTrue(connector.listener.accept());
  }

  private static final class Recording implements DirectConnector {
    private String id;
    private String host;
    private int port;
    private Listener listener;
    private final java.util.List<String> disconnected = new java.util.ArrayList<>();
    private final java.util.List<String> sent = new java.util.ArrayList<>();

    @Override
    public void connect(String serverId, String host, int port, Listener listener) {
      this.id = serverId;
      this.host = host;
      this.port = port;
      this.listener = listener;
    }

    @Override
    public void disconnect(String serverId) {
      disconnected.add(serverId);
    }

    @Override
    public void disconnectAll() {
      // The recording connector has no socket to close.
    }

    @Override
    public void chat(String serverId, String message) {
      sent.add(message);
    }
  }

  private static final class Counting implements DirectConnector {
    private final AtomicInteger calls = new AtomicInteger();
    private final CountDownLatch opened = new CountDownLatch(1);
    private final CountDownLatch retried = new CountDownLatch(1);
    private volatile Listener listener;

    @Override
    public void connect(String serverId, String host, int port, Listener listener) {
      this.listener = listener;
      if (calls.incrementAndGet() == 1) {
        opened.countDown();
      } else {
        retried.countDown();
      }
    }

    @Override
    public void disconnect(String serverId) {
      // No socket.
    }

    @Override
    public void disconnectAll() {
      // No socket.
    }

    @Override
    public void chat(String serverId, String message) {
      // No socket.
    }
  }
}
