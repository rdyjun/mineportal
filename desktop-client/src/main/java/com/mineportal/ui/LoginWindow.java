package com.mineportal.ui;

import com.mineportal.net.BackendClient;
import com.mineportal.pair.ProtocolRegistrar;
import java.net.URI;
import java.util.function.Consumer;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Modality;
import javafx.stage.Stage;

/** Microsoft login and pairing only. The page cannot open a Minecraft socket in this process. */
public final class LoginWindow {

  private static final URI SITE = URI.create("https://mineportal.kr/");
  private static Stage stage;

  private LoginWindow() {}

  public static void open(Stage owner, BackendClient backend, Consumer<String> showDocument) {
    if (stage != null && stage.isShowing()) {
      stage.toFront();
      return;
    }
    WebView view = new WebView();
    WebEngine engine = view.getEngine();
    engine.setUserAgent(engine.getUserAgent() + " MinePortalDesktop/1.2");
    engine.setOnStatusChanged(
        event -> {
          if (!trusted(engine.getLocation())) {
            return;
          }
          String status = event.getData();
          if (status != null && status.matches("mineportal:login:[a-f0-9-]{36}")) {
            showDocument.accept(
                SITE.resolve("/api/account/desktop-login/" + status.substring(17)).toString());
            return;
          }
          String code = ProtocolRegistrar.extractPairCode(new String[] {event.getData()});
          if (code != null && code.matches("[A-Z0-9]{4,16}")) {
            backend.pairImmediately(code);
          }
        });
    engine.setOnAlert(
        event -> new Alert(Alert.AlertType.INFORMATION, event.getData()).showAndWait());
    engine.setConfirmHandler(
        message -> {
          Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message);
          return alert
              .showAndWait()
              .filter(button -> button == javafx.scene.control.ButtonType.OK)
              .isPresent();
        });
    engine.setCreatePopupHandler(
        features -> {
          WebEngine popup = new WebEngine();
          popup
              .locationProperty()
              .addListener(
                  (observable, oldUrl, url) -> {
                    if (url.startsWith("https://")) {
                      showDocument.accept(url);
                      popup.getLoadWorker().cancel();
                    }
                  });
          return popup;
        });
    BorderPane root = new BorderPane(view);
    root.setStyle("-fx-background-color: #111111;");
    Button back = new Button("뒤로");
    back.setOnAction(
        event -> {
          if (engine.getHistory().getCurrentIndex() > 0) {
            engine.getHistory().go(-1);
          }
        });
    Button reload = new Button("새로고침");
    reload.setOnAction(event -> engine.reload());
    Button returnToPortal = new Button("마인포탈로 돌아가기");
    returnToPortal.setOnAction(event -> engine.load(SITE.toString()));
    Label origin = new Label();
    origin.setStyle("-fx-text-fill: #dddddd;");
    HBox navigation = new HBox(12, back, reload, returnToPortal, origin);
    navigation.setStyle("-fx-padding: 10; -fx-alignment: center-left;");
    engine
        .locationProperty()
        .addListener(
            (observable, oldUrl, url) -> {
              root.setTop(trusted(url) ? null : navigation);
              try {
                URI destination = URI.create(url);
                origin.setText(
                    "https".equals(destination.getScheme()) ? destination.getHost() : "");
              } catch (IllegalArgumentException error) {
                origin.setText("");
              }
              if (!url.startsWith("mineportal:")) {
                return;
              }
              engine.getLoadWorker().cancel();
              if (trusted(oldUrl)) {
                String code = ProtocolRegistrar.extractPairCode(new String[] {url});
                if (code != null && code.matches("[A-Z0-9]{4,16}")) {
                  backend.pairImmediately(code);
                }
              }
            });
    engine
        .getLoadWorker()
        .stateProperty()
        .addListener(
            (observable, oldState, state) -> {
              if (state == Worker.State.SUCCEEDED) {
                root.setCenter(view);
              }
              if (state == Worker.State.FAILED && !engine.getLocation().startsWith("mineportal:")) {
                Button retry = new Button("다시 연결 / Retry");
                retry.setOnAction(
                    event -> {
                      root.setCenter(view);
                      engine.load(SITE.toString());
                    });
                VBox error = new VBox(16, new Label("마인포탈에 연결할 수 없어요. 인터넷 연결을 확인해주세요."), retry);
                error.setStyle("-fx-alignment: center; -fx-background-color: #eeeeee;");
                root.setCenter(error);
              }
            });
    Stage login = new Stage();
    login.initOwner(owner);
    login.initModality(Modality.NONE);
    login.setTitle("마인포탈 로그인");
    login.setScene(new Scene(root, 980, 720));
    ChromeTheme.apply(login.getScene());
    login.setOnHidden(event -> stage = null);
    stage = login;
    login.show();
    engine.load(SITE.toString());
  }

  public static void close() {
    if (stage != null) {
      stage.close();
    }
  }

  private static boolean trusted(String url) {
    try {
      URI uri = URI.create(url);
      return SITE.getScheme().equals(uri.getScheme())
          && SITE.getAuthority().equals(uri.getAuthority());
    } catch (IllegalArgumentException error) {
      return false;
    }
  }
}
