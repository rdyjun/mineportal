package com.mineportal.ui;

import com.mineportal.net.BackendClient;
import com.mineportal.net.HttpServerListTransport;
import com.mineportal.play.DemoCatalog;
import com.mineportal.play.LocalMinecraftConnector;
import com.mineportal.play.PlayModel;
import com.mineportal.play.ServerListStore;
import com.mineportal.util.AppPaths;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

/** Native play window. Minecraft sessions open on this PC and are not commanded by the website. */
public final class DesktopApp extends Application {
  private static BackendClient backend;
  private DesktopChrome chrome;
  private PlayPane play;

  public static void open(BackendClient client) {
    backend = client;
    launch(DesktopApp.class);
  }

  @Override
  public void start(Stage stage) {
    PlayModel model =
        new PlayModel(
            DemoCatalog.load(),
            new ServerListStore(AppPaths.serversFile()),
            new LocalMinecraftConnector(() -> backend.account()));
    play =
        new PlayPane(
            model,
            UiText.system(),
            () -> LoginWindow.open(stage, backend, getHostServices()::showDocument),
            HttpServerListTransport.fromEnvironment());
    backend.addAccountListener(
        account ->
            Platform.runLater(
                () -> {
                  play.setAccountName(account == null ? null : account.name);
                  if (account == null) {
                    model.disconnectAll();
                  } else {
                    LoginWindow.close();
                  }
                }));
    BorderPane root = new BorderPane(play);
    stage.setTitle("마인포탈 · MinePortal");
    stage.setMinWidth(900);
    stage.setMinHeight(600);
    try {
      chrome = DesktopChrome.install(root, stage, getHostServices()::showDocument);
    } catch (RuntimeException ignored) {
      chrome = null;
    }
    Scene scene = new Scene(chrome == null ? root : chrome.root(), 1280, 820);
    ChromeTheme.apply(scene);
    stage.setScene(scene);
    stage.show();
    if (chrome != null) {
      chrome.start();
    }
  }

  @Override
  public void stop() {
    if (play != null) {
      play.shutdown();
    }
    if (chrome != null) {
      chrome.shutdown();
    }
    System.exit(0);
  }
}
