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
    assertTrue(done.await(40, TimeUnit.SECONDS), "play screenshot timed out");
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
    model.addReal("play.example.com:25570", "auto");
    PlayPane pane = new PlayPane(model, UiText.forLanguage("ko"), () -> {});
    Stage stage = new Stage();
    Scene scene = new Scene(pane, 1280, 820);
    ChromeTheme.apply(scene);
    stage.setScene(scene);
    stage.show();
    write(scene.snapshot(null), dir.resolve("home-modes.png"));

    model.enterMulti();
    write(scene.snapshot(null), dir.resolve("login-gate.png"));

    pane.setAccountName("Tester");
    pane.showSyncForScreenshot(
        "7K2M-9Q4R-HX3P", List.of(new ServerListMerge.Entry("Sky", "sky.example", 25571, "auto")));
    write(scene.snapshot(null), dir.resolve("sync-dialog.png"));

    model.enterTrial();
    model.connect("plaza");
    connector.listener.chat("<bot> 광장에 오신 것을 환영해요");
    model.refreshOnline((host, port) -> port == 25565);
    write(scene.snapshot(null), dir.resolve("play-unread.png"));

    model.setLayout(4);
    model.choose("plaza");
    model.focus(1);
    model.choose("survival");
    model.focus(2);
    String real =
        model.servers().stream().filter(server -> !server.demo()).findFirst().orElseThrow().id();
    model.choose(real);
    model.connect("survival");
    connector.listener.connected();
    write(scene.snapshot(null), dir.resolve("play-split.png"));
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
          "home-modes.png", "login-gate.png", "sync-dialog.png", "play-unread.png", "play-split.png"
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
