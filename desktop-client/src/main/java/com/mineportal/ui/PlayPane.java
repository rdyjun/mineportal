package com.mineportal.ui;

import com.mineportal.play.ChatRooms;
import com.mineportal.play.LocalServerList;
import com.mineportal.play.MinecraftReachability;
import com.mineportal.play.PlayModel;
import com.mineportal.play.PlayServer;
import com.mineportal.play.ServerListMerge;
import com.mineportal.play.ServerListTransport;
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
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Desktop play screen. Home shows trial and multi together. Connection work stays in {@link
 * PlayModel}, so a later mobile shell can reuse the same places.
 */
public final class PlayPane extends BorderPane {

  private final PlayModel model;
  private final UiText text;
  private final Runnable onLogin;
  private final ServerListTransport transport;
  private final VBox serverRows = new VBox(6);
  private final GridPane grid = new GridPane();
  private final Label accountLabel = new Label();
  private final Button addButton = new Button();
  private final Button syncButton = new Button();
  private final StackPane stage = new StackPane();
  private final HBox playBody;
  private final VBox homeLayer;
  private final VBox gateLayer;
  private final VBox syncLayer = new VBox(10);
  private final Label syncStatus = new Label();
  private final TextField issuedCode = new TextField();
  private final TextField importCode = new TextField();
  private final HBox confirmRow = new HBox(8);
  private final Map<Integer, SlotWidgets> slots = new HashMap<>();
  private List<ServerListMerge.Entry> pendingImport = List.of();
  private String pendingTrial;
  private String signature = "";
  private Thread probe;

  public PlayPane(PlayModel model, UiText text, Runnable onLogin) {
    this(model, text, onLogin, null);
  }

  public PlayPane(PlayModel model, UiText text, Runnable onLogin, ServerListTransport transport) {
    this.model = model;
    this.text = text == null ? UiText.system() : text;
    this.onLogin = onLogin == null ? () -> {} : onLogin;
    this.transport = transport;
    getStyleClass().add("play-root");
    homeLayer = home();
    gateLayer = gate();
    playBody = body();
    syncSheet();
    stage.getChildren().addAll(playBody, homeLayer, gateLayer, syncLayer);
    setTop(header());
    setCenter(stage);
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
    boolean wasGate = model.loginGate();
    boolean signedIn = name != null && !name.isBlank();
    accountLabel.setText(signedIn ? name : (text.korean() ? "로그인 안 됨" : "Signed out"));
    model.setSignedIn(signedIn);
    if (!signedIn) {
      pendingTrial = null;
      return;
    }
    if (pendingTrial != null && !wasGate) {
      String serverId = pendingTrial;
      pendingTrial = null;
      model.connect(serverId);
    }
  }

  public void shutdown() {
    if (probe != null) {
      probe.interrupt();
    }
    model.disconnectAll();
  }

  void showSyncForScreenshot(String code, List<ServerListMerge.Entry> pending) {
    issuedCode.setText(code);
    syncStatus.setText(text.korean() ? "이 코드는 일주일 동안 쓸 수 있어요." : "This code lasts one week.");
    pendingImport = pending == null ? List.of() : pending;
    confirmRow.setVisible(!pendingImport.isEmpty());
    confirmRow.setManaged(!pendingImport.isEmpty());
    syncLayer.setVisible(true);
    syncLayer.setManaged(true);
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
    updatePlaces();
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

  private void updatePlaces() {
    boolean gate = model.loginGate();
    boolean home = model.place() == PlayModel.Place.HOME && !gate;
    boolean playing = !home && !gate;
    show(homeLayer, home);
    show(gateLayer, gate);
    show(playBody, playing);
    boolean multi = model.place() == PlayModel.Place.MULTI && model.signedIn();
    show(addButton, multi);
    show(syncButton, multi);
  }

  private static void show(javafx.scene.Node node, boolean visible) {
    node.setVisible(visible);
    node.setManaged(visible);
  }

  private String signatureOf() {
    StringBuilder builder = new StringBuilder();
    builder.append(model.place()).append('|').append(model.loginGate()).append('|');
    builder.append(model.layout()).append('|').append(model.focused()).append('|');
    for (PlayServer server : model.visibleServers()) {
      builder.append(server.id()).append(',');
    }
    builder.append('|');
    for (String slot : model.slots()) {
      builder.append(slot).append(',');
    }
    return builder.toString();
  }

  private FlowPane header() {
    Label title = new Label(text.korean() ? "마인포탈" : "MinePortal");
    title.getStyleClass().add("play-title");
    accountLabel.getStyleClass().add("play-account");
    setAccountName(null);
    Button home = new Button(text.korean() ? "홈" : "Home");
    home.getStyleClass().add("play-button");
    home.setOnAction(event -> model.showHome());
    Button trial = new Button(text.korean() ? "체험하기" : "Try it");
    trial.getStyleClass().add("play-button");
    trial.setOnAction(event -> model.enterTrial());
    Button multi = new Button(text.korean() ? "멀티" : "Multi");
    multi.getStyleClass().add("play-button");
    multi.setOnAction(event -> model.enterMulti());
    Button login = new Button(text.korean() ? "로그인" : "Log in");
    login.getStyleClass().add("play-button");
    login.setOnAction(event -> onLogin.run());
    addButton.setText(text.korean() ? "+ 서버 추가" : "+ Add server");
    addButton.getStyleClass().add("play-button");
    addButton.setOnAction(event -> addServer());
    syncButton.setText(text.korean() ? "동기화" : "Sync");
    syncButton.getStyleClass().add("play-button");
    syncButton.setOnAction(event -> openSync());
    HBox layouts = new HBox(6);
    for (int count : new int[] {1, 2, 4}) {
      Button button = new Button(String.valueOf(count));
      button.getStyleClass().add("play-layout");
      button.setOnAction(event -> model.setLayout(count));
      layouts.getChildren().add(button);
    }
    FlowPane bar =
        new FlowPane(
            10, 8, title, home, trial, multi, layouts, accountLabel, login, syncButton, addButton);
    bar.setAlignment(Pos.CENTER_LEFT);
    bar.setPadding(new Insets(12, 16, 12, 16));
    bar.getStyleClass().add("play-header");
    return bar;
  }

  private VBox home() {
    VBox trialCard =
        modeCard(
            text.korean() ? "체험하기" : "Try it",
            text.korean()
                ? "로그인 없이 광장, 생존, 야생, 미니게임을 엽니다."
                : "Open Plaza, Survival, Wild, and Minigame without logging in.",
            text.korean() ? "들어가기" : "Enter",
            model::enterTrial);
    VBox multiCard =
        modeCard(
            text.korean() ? "멀티" : "Multi",
            text.korean()
                ? "이 PC에 저장한 서버입니다. 로그인하지 않았다면 먼저 로그인 화면으로 안내합니다."
                : "Servers saved on this PC. Signed-out players are asked to log in first.",
            text.korean() ? "들어가기" : "Enter",
            model::enterMulti);
    HBox cards = new HBox(16, trialCard, multiCard);
    cards.setAlignment(Pos.CENTER);
    HBox.setHgrow(trialCard, Priority.ALWAYS);
    HBox.setHgrow(multiCard, Priority.ALWAYS);
    VBox layer = new VBox(cards);
    layer.setAlignment(Pos.CENTER);
    layer.setPadding(new Insets(32));
    layer.getStyleClass().add("play-home");
    return layer;
  }

  private VBox modeCard(String title, String body, String action, Runnable enter) {
    Label heading = new Label(title);
    heading.getStyleClass().add("play-card-title");
    Label copy = new Label(body);
    copy.setWrapText(true);
    copy.getStyleClass().add("play-card-copy");
    Button button = new Button(action);
    button.getStyleClass().add("play-button");
    button.setOnAction(event -> enter.run());
    VBox card = new VBox(12, heading, copy, button);
    card.setAlignment(Pos.TOP_LEFT);
    card.setPadding(new Insets(20));
    card.getStyleClass().add("play-mode-card");
    card.setMaxWidth(360);
    card.setPrefWidth(320);
    return card;
  }

  private VBox gate() {
    Label heading = new Label(text.korean() ? "멀티는 로그인이 필요해요" : "Multi needs a login");
    heading.getStyleClass().add("play-card-title");
    Label copy =
        new Label(
            text.korean()
                ? "Microsoft 계정으로 로그인하면 이 PC의 서버 목록으로 이어집니다."
                : "Log in with Microsoft and you will continue into your server list.");
    copy.setWrapText(true);
    copy.getStyleClass().add("play-card-copy");
    Button login = new Button(text.korean() ? "로그인" : "Log in");
    login.getStyleClass().add("play-button");
    login.setOnAction(event -> onLogin.run());
    Button back = new Button(text.korean() ? "홈으로" : "Back home");
    back.getStyleClass().add("play-button");
    back.setOnAction(event -> model.showHome());
    VBox card = new VBox(12, heading, copy, new HBox(8, login, back));
    card.setAlignment(Pos.CENTER_LEFT);
    card.setPadding(new Insets(24));
    card.setMaxWidth(460);
    card.getStyleClass().add("play-mode-card");
    VBox layer = new VBox(card);
    layer.setAlignment(Pos.CENTER);
    layer.setPadding(new Insets(32));
    layer.getStyleClass().add("play-home");
    return layer;
  }

  private void syncSheet() {
    Label heading = new Label(text.korean() ? "동기화" : "Sync");
    heading.getStyleClass().add("play-card-title");
    Label copy =
        new Label(
            text.korean()
                ? "이 PC의 서버 목록을 일주일짜리 코드로 올립니다. 다른 기기에서 그 코드를 입력하면 가져옵니다. 계정 토큰은 포함되지 않습니다."
                : "Upload this PC's server list as a one-week code. Another device can type that code. Account tokens are not included.");
    copy.setWrapText(true);
    copy.getStyleClass().add("play-card-copy");
    Button create = new Button(text.korean() ? "코드 만들기" : "Create code");
    create.getStyleClass().add("play-button");
    create.setOnAction(event -> uploadList());
    issuedCode.setEditable(false);
    issuedCode.setPromptText(text.korean() ? "만든 코드" : "Issued code");
    importCode.setPromptText(text.korean() ? "다른 기기의 코드" : "Code from another device");
    Button fetch = new Button(text.korean() ? "가져오기" : "Import");
    fetch.getStyleClass().add("play-button");
    fetch.setOnAction(event -> downloadList());
    Button merge = new Button(text.korean() ? "합치기" : "Merge");
    merge.getStyleClass().add("play-button");
    merge.setOnAction(event -> applyImport(false));
    Button replace = new Button(text.korean() ? "이 목록으로 바꾸기" : "Replace");
    replace.getStyleClass().add("play-button");
    replace.setOnAction(event -> applyImport(true));
    Button cancel = new Button(text.korean() ? "취소" : "Cancel");
    cancel.getStyleClass().add("play-button");
    cancel.setOnAction(event -> showConfirm(false));
    confirmRow.getChildren().addAll(merge, replace, cancel);
    confirmRow.setVisible(false);
    confirmRow.setManaged(false);
    Button close = new Button(text.korean() ? "닫기" : "Close");
    close.getStyleClass().add("play-button");
    close.setOnAction(event -> show(syncLayer, false));
    syncStatus.getStyleClass().add("play-card-copy");
    syncStatus.setWrapText(true);
    syncLayer
        .getChildren()
        .addAll(
            heading, copy, create, issuedCode, syncStatus, importCode, fetch, confirmRow, close);
    syncLayer.setAlignment(Pos.TOP_LEFT);
    syncLayer.setPadding(new Insets(20));
    syncLayer.setMaxWidth(480);
    syncLayer.setMaxHeight(520);
    syncLayer.getStyleClass().add("play-mode-card");
    StackPane.setAlignment(syncLayer, Pos.CENTER);
    show(syncLayer, false);
  }

  private void openSync() {
    pendingImport = List.of();
    showConfirm(false);
    issuedCode.clear();
    importCode.clear();
    syncStatus.setText(
        model.realCount() == 0
            ? (text.korean() ? "이 PC에 저장된 서버가 아직 없어요." : "This PC has no saved servers yet.")
            : "");
    show(syncLayer, true);
  }

  private void uploadList() {
    if (transport == null) {
      syncStatus.setText(text.korean() ? "동기화 서버에 연결할 수 없어요." : "Sync is unavailable.");
      return;
    }
    if (model.realCount() == 0) {
      syncStatus.setText(text.korean() ? "올릴 서버가 없어요." : "There is nothing to upload.");
      return;
    }
    List<ServerListMerge.Entry> entries = model.realEntries();
    syncStatus.setText(text.korean() ? "올리는 중이에요." : "Uploading.");
    Thread worker =
        new Thread(
            () -> {
              try {
                ServerListTransport.Uploaded uploaded = transport.upload(entries);
                Platform.runLater(
                    () -> {
                      issuedCode.setText(uploaded.code());
                      syncStatus.setText(
                          text.korean()
                              ? "이 코드는 " + uploaded.expiresAt() + " 까지 쓸 수 있어요."
                              : "This code works until " + uploaded.expiresAt() + ".");
                    });
              } catch (Exception failure) {
                Platform.runLater(() -> syncStatus.setText(message(failure)));
              }
            },
            "mineportal-sync-upload");
    worker.setDaemon(true);
    worker.start();
  }

  private void downloadList() {
    if (transport == null) {
      syncStatus.setText(text.korean() ? "동기화 서버에 연결할 수 없어요." : "Sync is unavailable.");
      return;
    }
    String code = importCode.getText();
    syncStatus.setText(text.korean() ? "가져오는 중이에요." : "Downloading.");
    Thread worker =
        new Thread(
            () -> {
              try {
                List<ServerListMerge.Entry> entries = transport.download(code);
                Platform.runLater(() -> offerImport(entries));
              } catch (Exception failure) {
                Platform.runLater(() -> syncStatus.setText(message(failure)));
              }
            },
            "mineportal-sync-download");
    worker.setDaemon(true);
    worker.start();
  }

  private void offerImport(List<ServerListMerge.Entry> entries) {
    if (entries.isEmpty()) {
      syncStatus.setText(text.korean() ? "가져온 목록이 비어 있어요." : "That list is empty.");
      return;
    }
    if (model.realCount() == 0) {
      pendingImport = entries;
      applyImport(false);
      return;
    }
    pendingImport = entries;
    syncStatus.setText(
        text.korean()
            ? "이 PC에 서버가 " + model.realCount() + "개 있어요. 같은 주소는 한 번만 남기고 합치거나, 가져온 목록으로 바꿀 수 있어요."
            : "This PC already has "
                + model.realCount()
                + " servers. Merge keeps one row per address, or replace the list.");
    showConfirm(true);
  }

  private void applyImport(boolean replace) {
    if (pendingImport.isEmpty()) {
      return;
    }
    LocalServerList.Outcome outcome =
        replace ? model.replaceImported(pendingImport) : model.mergeImported(pendingImport);
    pendingImport = List.of();
    showConfirm(false);
    syncStatus.setText(
        text.korean()
            ? "추가 "
                + outcome.added()
                + "개, 유지 "
                + outcome.kept()
                + "개, 버린 "
                + outcome.dropped()
                + "개."
            : "Added "
                + outcome.added()
                + ", kept "
                + outcome.kept()
                + ", dropped "
                + outcome.dropped()
                + ".");
  }

  private void showConfirm(boolean visible) {
    confirmRow.setVisible(visible);
    confirmRow.setManaged(visible);
  }

  private static String message(Exception failure) {
    String text = failure.getMessage();
    return text == null || text.isBlank() ? failure.getClass().getSimpleName() : text;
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
    if (model.visibleServers().isEmpty()) {
      String empty =
          model.place() == PlayModel.Place.MULTI
              ? (text.korean()
                  ? "저장된 서버가 없어요. + 서버 추가로 넣으세요."
                  : "No saved servers yet. Use + Add server.")
              : (text.korean() ? "체험 서버가 없어요." : "No trial servers.");
      Label label = new Label(empty);
      label.setWrapText(true);
      label.getStyleClass().add("play-card-copy");
      serverRows.getChildren().add(label);
      return;
    }
    for (PlayServer server : model.visibleServers()) {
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
    if (!server.demo()) {
      Button rename = new Button(text.korean() ? "이름" : "Rename");
      rename.getStyleClass().add("play-button");
      rename.setOnAction(event -> renameServer(server));
      Button remove = new Button(text.korean() ? "삭제" : "Delete");
      remove.getStyleClass().add("play-button");
      remove.setOnAction(
          event -> {
            if (!"confirm".equals(remove.getUserData())) {
              remove.setUserData("confirm");
              remove.setText(text.korean() ? "정말 삭제" : "Confirm delete");
              return;
            }
            model.removeReal(server.id());
          });
      HBox actions = new HBox(6, rename, remove);
      actions.getStyleClass().add("play-row-actions");
      row.getChildren().add(actions);
    }
    row.getStyleClass().add("play-server-row");
    row.setOnMouseClicked(event -> model.choose(server.id()));
    return row;
  }

  private void renameServer(PlayServer server) {
    TextInputDialog dialog = new TextInputDialog(server.label());
    dialog.setTitle(text.korean() ? "이름 바꾸기" : "Rename");
    dialog.setHeaderText(text.korean() ? "서버 이름" : "Server name");
    dialog
        .showAndWait()
        .ifPresent(
            value -> {
              try {
                model.renameReal(server.id(), value);
              } catch (IllegalArgumentException invalid) {
                new Alert(
                        Alert.AlertType.WARNING,
                        text.korean() ? "그 이름은 쓸 수 없어요." : "That name cannot be used.")
                    .showAndWait();
              }
            });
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
    Label status = new Label();
    status.getStyleClass().add("play-connection");
    HBox head = new HBox(8, title, status, connect);
    head.setAlignment(Pos.CENTER_LEFT);
    HBox.setHgrow(title, Priority.ALWAYS);
    TextArea log = new TextArea();
    log.setEditable(false);
    log.setWrapText(true);
    log.getStyleClass().add("play-log");
    VBox.setVgrow(log, Priority.ALWAYS);
    TextField input = new TextField();
    input.setPromptText(text.korean() ? "메시지" : "Message");
    Label note = new Label();
    note.getStyleClass().add("play-card-copy");
    note.setWrapText(true);
    input.setOnAction(event -> send(serverId, input, note));
    Button send = new Button(text.korean() ? "보내기" : "Send");
    send.getStyleClass().add("play-button");
    send.setOnAction(event -> send(serverId, input, note));
    HBox composer = new HBox(8, input, send);
    HBox.setHgrow(input, Priority.ALWAYS);
    VBox root = new VBox(8, head, log, composer, note);
    root.getStyleClass().add("play-slot");
    root.setPadding(new Insets(8));
    root.setOnMouseClicked(event -> model.focus(index));
    SlotWidgets widgets = new SlotWidgets(serverId, root, log, connect, status);
    fillLog(widgets);
    paintConnect(widgets);
    return widgets;
  }

  private void toggle(String serverId) {
    if (serverId == null) {
      return;
    }
    PlayServer server = server(serverId);
    if (server != null && !model.signedIn()) {
      if (server.demo()) {
        pendingTrial = serverId;
        onLogin.run();
      } else {
        model.enterMulti();
      }
      return;
    }
    PlayModel.Link link = model.link(serverId);
    if (link != null && (link.connected() || "active".equals(link.phase()))) {
      model.disconnect(serverId);
    } else {
      model.connect(serverId);
    }
  }

  private PlayServer server(String serverId) {
    for (PlayServer candidate : model.servers()) {
      if (candidate.id().equals(serverId)) {
        return candidate;
      }
    }
    return null;
  }

  private void send(String serverId, TextField input, Label note) {
    if (serverId == null) {
      return;
    }
    String message = input.getText();
    if (message == null || message.isBlank()) {
      return;
    }
    if (!model.sendChat(serverId, message.trim())) {
      note.setText(text.korean() ? "메시지는 256자까지예요." : "Messages can be at most 256 characters.");
      return;
    }
    note.setText("");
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
    widgets.status.setText(connectionText(link));
    widgets.connect.setText(
        live ? (text.korean() ? "연결 해제" : "Disconnect") : (text.korean() ? "연결" : "Connect"));
  }

  private String titleOf(String serverId) {
    PlayServer server = server(serverId);
    return server == null ? serverId : server.label();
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
                new Alert(Alert.AlertType.WARNING, explainAdd(text.korean(), invalid.getMessage()))
                    .showAndWait();
              }
            });
  }

  static String explainAdd(boolean korean, String code) {
    if ("duplicate".equals(code)) {
      return korean ? "이미 있는 주소예요." : "That address is already in the list.";
    }
    return korean
        ? "주소 형식이 아니에요. 예: play.example.com:25565"
        : "Use a host and optional port, such as play.example.com:25565.";
  }

  private record SlotWidgets(
      String serverId, VBox root, TextArea log, Button connect, Label status) {}
}
