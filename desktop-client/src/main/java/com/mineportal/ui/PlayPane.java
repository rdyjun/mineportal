package com.mineportal.ui;

import com.mineportal.play.ChatRooms;
import com.mineportal.play.MinecraftReachability;
import com.mineportal.play.PlayModel;
import com.mineportal.play.PlayServer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.VBox;

/**
 * Desktop play screen: server sidebar, 1/2/4 chat panes, online versus connection indicators, and
 * unread badges. Connection work stays in {@link PlayModel}.
 */
public final class PlayPane extends BorderPane {

  private final PlayModel model;
  private final UiText text;
  private final Runnable onLogin;
  private final VBox serverRows = new VBox(6);
  private final GridPane grid = new GridPane();
  private final Label accountLabel = new Label();
  private final Map<Integer, SlotWidgets> slots = new HashMap<>();
  private String signature = "";
  private Thread probe;

  public PlayPane(PlayModel model, UiText text, Runnable onLogin) {
    this.model = model;
    this.text = text == null ? UiText.system() : text;
    this.onLogin = onLogin == null ? () -> {} : onLogin;
    getStyleClass().add("play-root");
    setTop(header());
    setCenter(body());
    model.setListener(this::onModel);
    widthProperty()
        .addListener(
            (obs, previous, width) ->
                model.setNarrow(width.doubleValue() > 0 && width.doubleValue() < 860));
    apply(PlayModel.Change.STRUCTURE, null);
    probe = new Thread(this::probeLoop, "mineportal-reachability");
    probe.setDaemon(true);
    probe.start();
  }

  public void setAccountName(String name) {
    boolean signedIn = name != null && !name.isBlank();
    accountLabel.setText(signedIn ? name : (text.korean() ? "로그인 안 됨" : "Signed out"));
  }

  public void shutdown() {
    if (probe != null) {
      probe.interrupt();
    }
    model.disconnectAll();
  }

  private void probeLoop() {
    MinecraftReachability reachability = new MinecraftReachability();
    while (!Thread.currentThread().isInterrupted()) {
      model.refreshOnline(reachability);
      try {
        Thread.sleep(15_000);
      } catch (InterruptedException stopped) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  private void onModel(PlayModel.Change change, String serverId) {
    if (Platform.isFxApplicationThread()) {
      apply(change, serverId);
    } else {
      Platform.runLater(() -> apply(change, serverId));
    }
  }

  private void apply(PlayModel.Change change, String serverId) {
    String next = signatureOf();
    if (!next.equals(signature) || change == PlayModel.Change.STRUCTURE) {
      signature = next;
      rebuildSidebar();
      rebuildGrid();
      return;
    }
    rebuildSidebar();
    if (change == PlayModel.Change.CHAT) {
      appendLogs(serverId);
    } else {
      refreshSlotChrome();
    }
  }

  private String signatureOf() {
    StringBuilder builder = new StringBuilder();
    builder.append(model.layout()).append('|').append(model.focused()).append('|');
    for (PlayServer server : model.servers()) {
      builder.append(server.id()).append(',');
    }
    builder.append('|');
    for (String slot : model.slots()) {
      builder.append(slot).append(',');
    }
    return builder.toString();
  }

  private HBox header() {
    Label title = new Label(text.korean() ? "마인포탈" : "MinePortal");
    title.getStyleClass().add("play-title");
    accountLabel.getStyleClass().add("play-account");
    setAccountName(null);
    Button login = new Button(text.korean() ? "로그인" : "Log in");
    login.getStyleClass().add("play-button");
    login.setOnAction(event -> onLogin.run());
    Button add = new Button(text.korean() ? "+ 서버 추가" : "+ Add server");
    add.getStyleClass().add("play-button");
    add.setOnAction(event -> addServer());
    HBox layouts = new HBox(6);
    for (int count : new int[] {1, 2, 4}) {
      Button button = new Button(String.valueOf(count));
      button.getStyleClass().add("play-layout");
      button.setOnAction(event -> model.setLayout(count));
      layouts.getChildren().add(button);
    }
    HBox bar = new HBox(10, title, layouts, accountLabel, login, add);
    bar.setAlignment(Pos.CENTER_LEFT);
    bar.setPadding(new Insets(12, 16, 12, 16));
    bar.getStyleClass().add("play-header");
    HBox.setHgrow(accountLabel, Priority.ALWAYS);
    return bar;
  }

  private HBox body() {
    Label heading = new Label(text.korean() ? "서버 목록" : "Servers");
    heading.getStyleClass().add("play-heading");
    ScrollPane scroll = new ScrollPane(serverRows);
    scroll.setFitToWidth(true);
    scroll.getStyleClass().add("play-sidebar-scroll");
    VBox sidebar = new VBox(8, heading, scroll);
    sidebar.setPadding(new Insets(12));
    sidebar.getStyleClass().add("play-sidebar");
    sidebar.setPrefWidth(280);
    VBox.setVgrow(scroll, Priority.ALWAYS);
    grid.getStyleClass().add("play-grid");
    grid.setPadding(new Insets(12));
    grid.setHgap(8);
    grid.setVgap(8);
    HBox split = new HBox(sidebar, grid);
    HBox.setHgrow(grid, Priority.ALWAYS);
    return split;
  }

  private void rebuildSidebar() {
    serverRows.getChildren().clear();
    for (PlayServer server : model.servers()) {
      serverRows.getChildren().add(serverRow(server));
    }
  }

  private VBox serverRow(PlayServer server) {
    Label name = new Label(server.label());
    name.getStyleClass().add("play-server-name");
    Label address = new Label(server.host() + ":" + server.port());
    address.getStyleClass().add("play-server-address");
    PlayModel.Link link = model.link(server.id());
    Label online = new Label(onlineText(link));
    online.getStyleClass().addAll("play-online", onlineClass(link));
    Label connection = new Label(connectionText(link));
    connection.getStyleClass().add("play-connection");
    ChatRooms.Room room = model.room(server.id());
    int unread = room == null ? 0 : room.unread();
    Label badge = new Label(unread > 99 ? "99+" : String.valueOf(unread));
    badge.getStyleClass().add("play-unread");
    badge.setVisible(unread > 0);
    badge.setManaged(unread > 0);
    HBox indicators = new HBox(8, online, connection, badge);
    indicators.setAlignment(Pos.CENTER_LEFT);
    VBox row = new VBox(2, name, address, indicators);
    row.getStyleClass().add("play-server-row");
    row.setOnMouseClicked(event -> model.choose(server.id()));
    return row;
  }

  private void rebuildGrid() {
    grid.getChildren().clear();
    grid.getColumnConstraints().clear();
    grid.getRowConstraints().clear();
    slots.clear();
    List<String> current = model.slots();
    int columns = current.size() == 4 ? 2 : Math.max(current.size(), 1);
    int rows = current.size() == 4 ? 2 : 1;
    for (int i = 0; i < columns; i++) {
      ColumnConstraints column = new ColumnConstraints();
      column.setPercentWidth(100.0 / columns);
      grid.getColumnConstraints().add(column);
    }
    for (int i = 0; i < rows; i++) {
      RowConstraints row = new RowConstraints();
      row.setPercentHeight(100.0 / rows);
      grid.getRowConstraints().add(row);
    }
    for (int i = 0; i < current.size(); i++) {
      SlotWidgets widgets = slot(i, current.get(i));
      slots.put(i, widgets);
      grid.add(widgets.root, i % columns, i / columns);
    }
  }

  private SlotWidgets slot(int index, String serverId) {
    Label title =
        new Label(serverId == null ? (text.korean() ? "빈 창" : "Empty") : titleOf(serverId));
    title.getStyleClass().add("play-slot-title");
    Button connect = new Button(text.korean() ? "연결" : "Connect");
    connect.getStyleClass().add("play-button");
    connect.setOnAction(event -> toggle(serverId));
    HBox head = new HBox(8, title, connect);
    head.setAlignment(Pos.CENTER_LEFT);
    HBox.setHgrow(title, Priority.ALWAYS);
    TextArea log = new TextArea();
    log.setEditable(false);
    log.setWrapText(true);
    log.getStyleClass().add("play-log");
    VBox.setVgrow(log, Priority.ALWAYS);
    TextField input = new TextField();
    input.setPromptText(text.korean() ? "메시지" : "Message");
    input.setOnAction(event -> send(serverId, input));
    Button send = new Button(text.korean() ? "보내기" : "Send");
    send.getStyleClass().add("play-button");
    send.setOnAction(event -> send(serverId, input));
    HBox composer = new HBox(8, input, send);
    HBox.setHgrow(input, Priority.ALWAYS);
    VBox root = new VBox(8, head, log, composer);
    root.getStyleClass().add("play-slot");
    root.setPadding(new Insets(8));
    root.setOnMouseClicked(event -> model.focus(index));
    SlotWidgets widgets = new SlotWidgets(serverId, root, log, connect);
    fillLog(widgets);
    paintConnect(widgets);
    return widgets;
  }

  private void toggle(String serverId) {
    if (serverId == null) {
      return;
    }
    PlayModel.Link link = model.link(serverId);
    if (link != null && (link.connected() || "active".equals(link.phase()))) {
      model.disconnect(serverId);
    } else {
      model.connect(serverId);
    }
  }

  private void send(String serverId, TextField input) {
    if (serverId == null) {
      return;
    }
    String message = input.getText();
    if (message == null || message.isBlank()) {
      return;
    }
    model.sendChat(serverId, message.trim());
    input.clear();
  }

  private void appendLogs(String serverId) {
    for (SlotWidgets widgets : slots.values()) {
      if (serverId != null && serverId.equals(widgets.serverId)) {
        fillLog(widgets);
      }
    }
    rebuildSidebar();
  }

  private void refreshSlotChrome() {
    rebuildSidebar();
    for (SlotWidgets widgets : slots.values()) {
      paintConnect(widgets);
    }
  }

  private void fillLog(SlotWidgets widgets) {
    if (widgets.serverId == null) {
      widgets.log.clear();
      return;
    }
    ChatRooms.Room room = model.room(widgets.serverId);
    if (room == null) {
      return;
    }
    String joined = String.join("\n", room.lines());
    if (!joined.equals(widgets.log.getText())) {
      widgets.log.setText(joined);
      widgets.log.positionCaret(joined.length());
    }
  }

  private void paintConnect(SlotWidgets widgets) {
    PlayModel.Link link = widgets.serverId == null ? null : model.link(widgets.serverId);
    boolean live = link != null && (link.connected() || "active".equals(link.phase()));
    widgets.connect.setText(
        live ? (text.korean() ? "연결 해제" : "Disconnect") : (text.korean() ? "연결" : "Connect"));
  }

  private String titleOf(String serverId) {
    for (PlayServer server : model.servers()) {
      if (server.id().equals(serverId)) {
        return server.label();
      }
    }
    return serverId;
  }

  private String onlineText(PlayModel.Link link) {
    if (link == null || !link.onlineKnown()) {
      return text.korean() ? "확인 중" : "Checking";
    }
    return link.online()
        ? (text.korean() ? "온라인" : "Online")
        : (text.korean() ? "오프라인" : "Offline");
  }

  private String onlineClass(PlayModel.Link link) {
    if (link == null || !link.onlineKnown()) {
      return "checking";
    }
    return link.online() ? "online" : "offline";
  }

  private String connectionText(PlayModel.Link link) {
    String kind = link == null ? null : link.connectionKind();
    if (kind == null) {
      return "";
    }
    if (text.korean()) {
      return switch (kind) {
        case "connecting" -> "연결 중";
        case "reconnecting" -> "재연결 중";
        case "connected" -> "연결됨";
        case "error" -> "오류";
        default -> "연결 끊김";
      };
    }
    return switch (kind) {
      case "connecting" -> "Connecting";
      case "reconnecting" -> "Reconnecting";
      case "connected" -> "Connected";
      case "error" -> "Error";
      default -> "Disconnected";
    };
  }

  private void addServer() {
    TextInputDialog address = new TextInputDialog();
    address.setHeaderText(text.korean() ? "서버 주소 (예: play.example.com:25565)" : "Server address");
    address.setTitle(text.korean() ? "서버 추가" : "Add server");
    address
        .showAndWait()
        .ifPresent(
            value -> {
              try {
                model.addReal(value, "auto");
              } catch (IllegalArgumentException invalid) {
                new Alert(
                        Alert.AlertType.WARNING,
                        text.korean() ? "서버를 추가하지 못했어요" : "Could not add that server")
                    .showAndWait();
              }
            });
  }

  private record SlotWidgets(String serverId, VBox root, TextArea log, Button connect) {}
}
