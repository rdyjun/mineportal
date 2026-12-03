package com.mineportal.net;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mineportal.auth.Account;
import com.mineportal.pair.SingleInstance;
import com.mineportal.util.AppPaths;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Account and pairing channel. Minecraft sockets are opened by the play model on this PC and are
 * not started from messages on this socket. Shared by the desktop window and --headless mode.
 */
public final class BackendClient {

  private static final String DEFAULT_URL = "wss://mineportal.kr/app-ws";
  private static final Duration RECONNECT_DELAY = Duration.ofSeconds(5);

  private final String wsUrl = System.getenv().getOrDefault("MINEPORTAL_WS_URL", DEFAULT_URL);
  private final Gson gson = new Gson();
  private final HttpClient httpClient = HttpClient.newHttpClient();
  private final ScheduledExecutorService scheduler =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "mineportal-backend-client");
            t.setDaemon(true);
            return t;
          });

  private final List<Consumer<Account>> accountListeners = new CopyOnWriteArrayList<>();
  private volatile Account account;
  private volatile WebSocket webSocket;
  private volatile String pendingPairCode;

  public Account account() {
    return account;
  }

  /**
   * Notified on the WebSocket thread. The listener is called once immediately with the current
   * account.
   */
  public void addAccountListener(Consumer<Account> listener) {
    accountListeners.add(listener);
    listener.accept(account);
  }

  public interface StatusListener {
    void onConnectionStateChanged(boolean connectedToBackend);
  }

  private final StatusListener statusListener;

  public BackendClient(StatusListener statusListener) {
    this.statusListener = statusListener;
  }

  public void start() {
    openSocket();
    // mineportal:// 링크를 다시 클릭했을 때 SingleInstance가 파일로 넘겨주는 코드를
    // 주워온다 — 이 프로세스가 이미 떠있는 상태에서 페어링 링크가 또 눌린 경우.
    scheduler.scheduleWithFixedDelay(this::checkPendingPairHandoff, 2, 2, TimeUnit.SECONDS);
  }

  /** mineportal:// 링크로 앱이 (재)실행됐을 때 호출된다 — 다이얼로그 없이 바로 페어링한다. */
  public void pairImmediately(String code) {
    if (code == null || code.isBlank()) {
      return;
    }
    pendingPairCode = code.trim().toUpperCase();
    trySendPendingPair();
  }

  private void checkPendingPairHandoff() {
    String code = SingleInstance.consumePendingPairCode();
    if (code != null) {
      pairImmediately(code);
    }
  }

  private void trySendPendingPair() {
    String code = pendingPairCode;
    if (code == null || webSocket == null) {
      return;
    }
    send(Map.of("type", "pair", "code", code));
    pendingPairCode = null;
  }

  private void openSocket() {
    WebSocket.Builder builder =
        httpClient.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
    builder
        .buildAsync(URI.create(wsUrl), new Listener())
        .exceptionally(
            ex -> {
              scheduleReconnect();
              return null;
            });
  }

  private void scheduleReconnect() {
    statusListener.onConnectionStateChanged(false);
    scheduler.schedule(this::openSocket, RECONNECT_DELAY.toSeconds(), TimeUnit.SECONDS);
  }

  private void send(Map<String, Object> payload) {
    WebSocket ws = webSocket;
    if (ws == null) {
      return;
    }
    ws.sendText(gson.toJson(payload), true);
  }

  private void authenticate() {
    if (pendingPairCode != null) {
      trySendPendingPair();
      return;
    }
    String deviceToken = readDeviceToken();
    if (deviceToken != null) {
      send(Map.of("type", "resume", "deviceToken", deviceToken));
    }
    // 페어링된 적이 없으면 그냥 대기한다 — 사용자는 웹의 "데스크톱 앱 연동" 버튼을 눌러
    // mineportal:// 링크로 코드를 보내야 한다. 앱 쪽에서 뭘 물어보는 화면은 없다.
  }

  private String readDeviceToken() {
    try {
      return Files.readString(AppPaths.deviceFile(), StandardCharsets.UTF_8).trim();
    } catch (Exception e) {
      return null;
    }
  }

  private void saveDeviceToken(String token) {
    Path temporary = null;
    try {
      temporary = Files.createTempFile(AppPaths.dir(), "device", ".tmp");
      Files.writeString(temporary, token, StandardCharsets.UTF_8);
      try {
        Files.move(
            temporary,
            AppPaths.deviceFile(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temporary, AppPaths.deviceFile(), StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (Exception ignored) {
    } finally {
      if (temporary != null) {
        try {
          Files.deleteIfExists(temporary);
        } catch (Exception ignored) {
        }
      }
    }
  }

  private void handleMessage(String json) {
    JsonObject obj;
    try {
      obj = gson.fromJson(json, JsonObject.class);
    } catch (Exception e) {
      return;
    }
    String type = obj.has("type") ? obj.get("type").getAsString() : "";
    switch (type) {
      case "paired" -> saveDeviceToken(obj.get("deviceToken").getAsString());
      case "pair-required" -> clearPairing();
      case "pair-failed" -> {
        /* 대기 — 웹에서 새 링크를 다시 보내주길 기다린다 */
      }
      case "token" ->
          setAccount(
              new Account(
                  UUID.fromString(obj.get("uuid").getAsString()),
                  obj.get("name").getAsString(),
                  obj.get("accessToken").getAsString(),
                  parseSigningCert(obj)));
      case "clear-account" -> clearAccount();
      case "unpaired" -> clearPairing();
      case "connect", "disconnect", "send-chat" -> {
        // The website must not open a Minecraft socket through this app.
      }
      default -> {
        /* 알 수 없는 메시지 타입은 무시 */
      }
    }
  }

  /**
   * 백엔드가 로그인 시 발급된 채팅 서명 인증서를 함께 보내주면(있고 만료 전이면) 파싱해서 채팅/명령어 서명에 쓴다 — 없으면 무서명으로 보내고, secure-chat을
   * 강제하는 서버는 조용히 거부한다(McConnectionManager와 동일한 동작).
   */
  private Account.SigningCert parseSigningCert(JsonObject obj) {
    if (!obj.has("certPrivateKey") || !obj.has("certPublicKey")) {
      return null;
    }
    try {
      KeyFactory rsa = KeyFactory.getInstance("RSA");
      PrivateKey privateKey =
          rsa.generatePrivate(
              new PKCS8EncodedKeySpec(
                  Base64.getDecoder().decode(obj.get("certPrivateKey").getAsString())));
      PublicKey publicKey =
          rsa.generatePublic(
              new X509EncodedKeySpec(
                  Base64.getDecoder().decode(obj.get("certPublicKey").getAsString())));
      byte[] signature =
          Base64.getDecoder().decode(obj.get("certPublicKeySignature").getAsString());
      long expiresAt = obj.get("certExpiresAt").getAsLong();
      return new Account.SigningCert(privateKey, publicKey, signature, expiresAt);
    } catch (Exception e) {
      return null;
    }
  }

  private void setAccount(Account next) {
    account = next;
    for (Consumer<Account> listener : accountListeners) {
      try {
        listener.accept(next);
      } catch (RuntimeException ignored) {
        // A listener must not break pairing or token delivery.
      }
    }
  }

  private void clearAccount() {
    setAccount(null);
  }

  private void clearPairing() {
    clearAccount();
    try {
      Files.deleteIfExists(AppPaths.deviceFile());
    } catch (Exception ignored) {
    }
  }

  /** Visible to tests in this package. Production messages arrive on the WebSocket. */
  void deliverForTest(String json) {
    handleMessage(json);
  }

  private final class Listener implements WebSocket.Listener {
    private final StringBuilder buffer = new StringBuilder();

    @Override
    public void onOpen(WebSocket ws) {
      webSocket = ws;
      statusListener.onConnectionStateChanged(true);
      authenticate();
      ws.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
      buffer.append(data);
      ws.request(1);
      if (last) {
        String message = buffer.toString();
        buffer.setLength(0);
        handleMessage(message);
      }
      return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
      webSocket = null;
      clearAccount();
      scheduleReconnect();
      return CompletableFuture.completedFuture(null);
    }

    @Override
    public void onError(WebSocket ws, Throwable error) {
      webSocket = null;
      clearAccount();
      scheduleReconnect();
    }
  }
}
