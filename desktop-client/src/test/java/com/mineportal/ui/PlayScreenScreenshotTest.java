package com.mineportal.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mineportal.play.DemoCatalog;
import com.mineportal.play.DirectConnector;
import com.mineportal.play.PlayModel;
import com.mineportal.play.ServerListMerge;
import com.mineportal.play.ServerListStore;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Renders the native play screen. Skipped unless MINEPORTAL_SCREENSHOT=1. */
class PlayScreenScreenshotTest {

  @Test
  void renderSidebarSplitAndUnread(@TempDir Path dir) throws Exception {
    assumeTrue("1".equals(System.getenv("MINEPORTAL_SCREENSHOT")));
    System.setProperty("prism.order", "sw");
    startToolkit();
    Platform.setImplicitExit(false);
    AtomicReference<Throwable> failure = new AtomicReference<>();
    CountDownLatch done = new CountDownLatch(1);
    Platform.runLater(
        () -> {
          try {
            render(dir);
          } catch (Throwable ex) {
            failure.set(ex);
          } finally {
            done.countDown();
          }
        });
    assertTrue(done.await(90, TimeUnit.SECONDS), "play screenshot timed out");
    if (failure.get() != null) {
      throw new AssertionError(failure.get());
    }
    copy(dir);
    Platform.exit();
  }

  private static void render(Path dir) throws Exception {
    Holding connector = new Holding();
    PlayModel model =
        new PlayModel(
            new DemoCatalog("plaza=127.0.0.1:25565,survival=127.0.0.1:25566"),
            new ServerListStore(dir.resolve("servers.json")),
            connector);
    PlayPane pane = new PlayPane(model, UiText.forLanguage("ko"), () -> {});
    Stage stage = new Stage();
    Scene scene = new Scene(pane, 1280, 820);
    ChromeTheme.apply(scene);
    stage.setScene(scene);
    stage.show();
    write(scene.snapshot(null), dir.resolve("home-modes.png"));
    fire(scene, "체험하기");
    if (model.place() != PlayModel.Place.TRIAL) {
      throw new IllegalStateException("체험하기 did not open");
    }
    fire(scene, "홈");

    model.enterMulti();
    write(scene.snapshot(null), dir.resolve("login-gate.png"));

    pane.setAccountName("Tester");
    write(scene.snapshot(null), dir.resolve("empty-multi.png"));
    model.addReal("play.example.com:25570", "auto");
    write(scene.snapshot(null), dir.resolve("server-row.png"));
    String real =
        model.servers().stream().filter(server -> !server.demo()).findFirst().orElseThrow().id();
    model.renameReal(real, "아주 긴 서버 이름 ".repeat(8).trim());
    write(scene.snapshot(null), dir.resolve("long-name.png"));
    for (int i = 0; i < 49; i++) {
      model.addReal("s" + i + ".example", "auto");
    }
    write(scene.snapshot(null), dir.resolve("many-servers.png"));
    for (int i = 0; i < 49; i++) {
      String host = "s" + i + ".example";
      String id =
          model.servers().stream()
              .filter(server -> server.host().equals(host))
              .findFirst()
              .orElseThrow()
              .id();
      model.removeReal(id);
    }

    pane.showSyncForScreenshot(
        "7K2M-9Q4R-HX3P", List.of(new ServerListMerge.Entry("Sky", "sky.example", 25571, "auto")));
    write(scene.snapshot(null), dir.resolve("sync-dialog.png"));
    fire(scene, "닫기");

    model.enterTrial();
    model.connect("plaza");
    connector.listener.chat("<bot> 광장에 오신 것을 환영해요");
    model.refreshOnline((host, port) -> port == 25565);
    write(scene.snapshot(null), dir.resolve("play-unread.png"));

    model.setLayout(2);
    model.choose("plaza");
    write(scene.snapshot(null), dir.resolve("play-split-2.png"));
    model.setLayout(4);
    model.focus(1);
    model.choose("survival");
    model.focus(2);
    model.choose(real);
    model.connect("survival");
    connector.listener.connected();
    write(scene.snapshot(null), dir.resolve("play-split.png"));

    connector.listener.disconnected("connection failed");
    write(scene.snapshot(null), dir.resolve("reconnecting.png"));
    model.disconnect("survival");
    write(scene.snapshot(null), dir.resolve("disconnected.png"));

    stage.setWidth(720);
    pane.resize(720, 800);
    model.setNarrow(true);
    write(scene.snapshot(null), dir.resolve("narrow.png"));

    PlayModel emptyTrial =
        new PlayModel(
            new DemoCatalog(""), new ServerListStore(dir.resolve("empty.json")), connector);
    PlayPane emptyPane = new PlayPane(emptyTrial, UiText.forLanguage("ko"), () -> {});
    Scene emptyScene = new Scene(emptyPane, 1280, 820);
    ChromeTheme.apply(emptyScene);
    stage.setScene(emptyScene);
    stage.setWidth(1280);
    emptyTrial.enterTrial();
    write(emptyScene.snapshot(null), dir.resolve("empty-trial.png"));
    emptyPane.shutdown();
    pane.shutdown();
    stage.close();
  }

  private static void copy(Path dir) throws IOException {
    String output = System.getenv("MINEPORTAL_SCREENSHOT_DIR");
    if (output == null || output.isBlank()) {
      return;
    }
    Path dest = Path.of(output);
    Files.createDirectories(dest);
    for (String name :
        new String[] {
          "home-modes.png",
          "login-gate.png",
          "empty-multi.png",
          "empty-trial.png",
          "server-row.png",
          "long-name.png",
          "many-servers.png",
          "sync-dialog.png",
          "play-unread.png",
          "play-split-2.png",
          "play-split.png",
          "reconnecting.png",
          "disconnected.png",
          "narrow.png"
        }) {
      Files.copy(dir.resolve(name), dest.resolve(name), StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private static void write(WritableImage image, Path file) throws IOException {
    int width = (int) image.getWidth();
    int height = (int) image.getHeight();
    int[] pixels = new int[width * height];
    image
        .getPixelReader()
        .getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
    BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    buffered.setRGB(0, 0, width, height, pixels, 0, width);
    Files.createDirectories(file.getParent() == null ? Path.of(".") : file.getParent());
    ImageIO.write(buffered, "png", file.toFile());
  }

  private static void fire(Scene scene, String label) {
    for (javafx.scene.Node node : scene.getRoot().lookupAll(".button")) {
      if (node instanceof javafx.scene.control.Button button && label.equals(button.getText())) {
        button.fire();
        return;
      }
    }
    throw new IllegalStateException("missing button " + label);
  }

  private static void startToolkit() throws Exception {
    try {
      CountDownLatch started = new CountDownLatch(1);
      Platform.startup(started::countDown);
      assertTrue(started.await(20, TimeUnit.SECONDS));
    } catch (IllegalStateException alreadyStarted) {
      // Another test already brought the toolkit up.
    }
  }

  private static final class Holding implements DirectConnector {
    private Listener listener =
        new Listener() {
          @Override
          public void connected() {
            // The screenshot drives connected() itself.
          }

          @Override
          public void chat(String line) {
            // The screenshot drives chat() itself.
          }

          @Override
          public void disconnected(String reason) {
            // The screenshot does not model a disconnect.
          }
        };

    @Override
    public void connect(String serverId, String host, int port, Listener listener) {
      this.listener = listener;
    }

    @Override
    public void disconnect(String serverId) {
      // Screenshot connector keeps no socket.
    }

    @Override
    public void disconnectAll() {
      // Screenshot connector keeps no socket.
    }

    @Override
    public void chat(String serverId, String message) {
      // Screenshot connector does not deliver chat.
    }
  }
}
