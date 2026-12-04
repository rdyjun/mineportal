package com.mineportal.server.connection;

import com.mineportal.play.PlayLimits;
import com.mineportal.protocol.DemoServerKey;
import com.mineportal.server.account.AccountSessionManager;
import com.mineportal.server.account.AccountState;
import com.mineportal.server.desktop.DesktopConnectionManager;
import com.mineportal.server.servers.ServerConfig;
import com.mineportal.server.servers.ServerRegistry;
import com.mineportal.server.servers.TrialServerAddress;
import com.mineportal.server.servers.TrialServerAllowlist;
import com.mineportal.server.servers.TrialServerDenial;
import com.mineportal.server.status.PingResult;
import com.mineportal.server.status.PingService;
import com.mineportal.server.status.PingService.PingObservation;
import com.mineportal.server.ws.EventBroadcaster;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/servers")
public class ConnectionController {

  private final ServerRegistry registry;
  private final EventBroadcaster broadcaster;
  private final AccountSessionManager accountSessions;
  private final McConnectionManager mcConnections;
  private final PingService pingService;
  private final DesktopConnectionManager desktopConnections;
  private final TrialServerAllowlist trialAllowlist;

  public ConnectionController(
      ServerRegistry registry,
      EventBroadcaster broadcaster,
      AccountSessionManager accountSessions,
      McConnectionManager mcConnections,
      PingService pingService,
      DesktopConnectionManager desktopConnections,
      TrialServerAllowlist trialAllowlist) {
    this.registry = registry;
    this.broadcaster = broadcaster;
    this.accountSessions = accountSessions;
    this.mcConnections = mcConnections;
    this.pingService = pingService;
    this.desktopConnections = desktopConnections;
    this.trialAllowlist = trialAllowlist;
  }

  /**
   * 소유자 id는 언제나 로그인된 마인크래프트 프로필 id다. 서버가 이 세션의 AccountState에서 계산하며, 클라이언트가 보내는 값은 쓰지 않는다. null이면 이
   * 브라우저 세션은 로그인하지 않았다는 뜻이다.
   */
  private String ownerId(String sid) {
    var profile = accountSessions.get(sid).profile;
    return profile != null ? profile.id() : null;
  }

  @PostMapping("/{id}/connect")
  public ResponseEntity<?> connect(
      @RequestAttribute("sid") String sid,
      @PathVariable String id,
      @RequestBody(required = false) ConnectTarget target,
      @RequestParam(defaultValue = "false") boolean desktopOnly) {
    String ownerId = ownerId(sid);
    if (ownerId == null) {
      return ResponseEntity.status(409)
          .body(
              Map.of(
                  "error",
                  "Log in with a Microsoft account before connecting to a server",
                  "code",
                  "not-logged-in"));
    }
    boolean viaDesktop = desktopConnections.isConnected(ownerId);
    // Desktop mode must never silently fall back to the public relay when the local
    // application is starting, reconnecting, or has lost its control channel.
    if (desktopOnly && !viaDesktop) {
      return ResponseEntity.status(HttpStatus.CONFLICT)
          .body(Map.of("error", "desktop app is not connected", "code", "desktop-offline"));
    }
    ServerConfig server;
    // 웹 체험은 앱이 붙어 있어도 릴레이로만 연다. 주소는 키의 설정값이고, 요청에 host/port가 있으면 거절한다.
    if (!desktopOnly) {
      if (target != null && target.namesAHost()) {
        return ResponseEntity.badRequest()
            .body(Map.of("error", "웹 체험 접속은 데모 서버 키만 받을 수 있어요.", "code", "trial-target-rejected"));
      }
      if (target != null && target.key() != null && !target.key().isBlank()) {
        DemoServerKey bodyKey = DemoServerKey.fromWire(target.key());
        DemoServerKey pathKey = DemoServerKey.fromWire(id);
        if (bodyKey == null || bodyKey != pathKey) {
          return TrialServerDenial.response();
        }
      }
      server = registry.openTrial(ownerId, id).orElse(null);
      if (server == null || !trialAllowlist.isAllowed(server.host, server.port)) {
        return TrialServerDenial.response();
      }
    } else {
      server = registry.getServer(id, ownerId).orElse(null);
      if (server == null) {
        server = openRememberedServer(ownerId, id, target);
        if (server == null) {
          return ResponseEntity.status(HttpStatus.NOT_FOUND)
              .body(Map.of("error", "server not found"));
        }
      }
    }
    if (server.isActive()) {
      if (desktopOnly && !desktopConnections.isRouted(server.id)) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(
                Map.of(
                    "error",
                    "Disconnect the existing web connection before connecting from this PC",
                    "code",
                    "web-connection-active"));
      }
      return ResponseEntity.ok(Map.of("ok", true));
    }
    AccountState account = accountSessions.get(sid);
    PingObservation observation = null;
    PingResult ping;
    if (desktopOnly) {
      // The user's own agent may intentionally reach a LAN address. The public backend
      // status probe can fail there; the desktop resolves and connects locally.
      ping = pingService.ping(server.host, server.port);
    } else {
      try {
        observation = pingService.observePublic(server.host, server.port);
        ping = observation.result();
      } catch (java.net.UnknownHostException e) {
        return ResponseEntity.badRequest()
            .body(Map.of("error", "cannot connect to private/internal or unresolved hosts"));
      }
    }
    long attemptId = server.beginConnection();
    if (attemptId == 0) {
      return ResponseEntity.ok(Map.of("ok", true));
    }
    broadcaster.setStatus(server, "connecting", true);

    // desktopOnly일 때만 예전 제어 채널로 앱에 접속을 맡긴다. 웹 체험은 항상 이 서버의 릴레이다.
    // 지금 데스크톱 앱은 이 명령을 쓰지 않고 PC에서 직접 접속한다.
    if (desktopOnly) {
      desktopConnections.markRouted(server.id, attemptId);
      boolean dispatched =
          desktopConnections.send(
              ownerId,
              Map.of(
                  "type",
                  "connect",
                  "serverId",
                  server.id,
                  "attemptId",
                  attemptId,
                  "host",
                  server.host,
                  "port",
                  server.port,
                  // 모르면 0 / -1 — 데스크톱 앱은 번역 없이, Forge 표식 없이 접속한다.
                  "protocol",
                  ping.protocol() != null ? ping.protocol() : 0,
                  "forgeNetVersion",
                  ping.forgeNetVersion() != null ? ping.forgeNetVersion() : -1));
      if (!dispatched) {
        desktopConnections.unmarkRouted(server.id, attemptId);
        server.markFailed(attemptId);
        broadcaster.setStatus(server, "desktop app disconnected before connection started", true);
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(Map.of("error", "desktop app is no longer connected", "code", "desktop-offline"));
      }
    } else {
      mcConnections.connect(server, account, ping, observation.endpoint(), attemptId);
    }
    return ResponseEntity.ok(Map.of("ok", true));
  }

  /**
   * desktopOnly 요청에서, 이 PC에 저장된 서버는 목록에 없다. 접속 요청에 주소가 있으면 그 세션 동안만 연결 상태를 붙든다. 웹 체험은 이 경로를 쓰지 않는다.
   */
  private ServerConfig openRememberedServer(String ownerId, String id, ConnectTarget target) {
    if (target == null || target.host() == null || target.host().isBlank()) {
      return null;
    }
    int port = target.port() == null ? TrialServerAddress.DEFAULT_PORT : target.port();
    try {
      return registry.openSession(ownerId, id, target.host(), port, target.version());
    } catch (IllegalArgumentException invalid) {
      return null;
    }
  }

  @PostMapping("/{id}/disconnect")
  public ResponseEntity<?> disconnect(
      @RequestAttribute("sid") String sid, @PathVariable String id) {
    String ownerId = ownerId(sid);
    if (ownerId == null) {
      return ResponseEntity.status(409)
          .body(
              Map.of(
                  "error",
                  "Log in with a Microsoft account before disconnecting from a server",
                  "code",
                  "not-logged-in"));
    }
    ServerConfig server = registry.getServer(id, ownerId).orElse(null);
    if (server == null) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "server not found"));
    }
    if (server.isActive()) {
      long attemptId = server.currentAttemptId();
      if (server.markClosed(attemptId)) {
        broadcaster.setStatus(server, "disconnected", true);
      }
      if (desktopConnections.isRouted(server.id)) {
        desktopConnections.send(ownerId, Map.of("type", "disconnect", "serverId", server.id));
        desktopConnections.unmarkRouted(server.id);
      } else {
        mcConnections.disconnect(server.id);
      }
    }
    return ResponseEntity.ok(Map.of("ok", true));
  }

  @PostMapping("/{id}/chat")
  public ResponseEntity<?> chat(
      @RequestAttribute("sid") String sid,
      @PathVariable String id,
      @RequestBody Map<String, String> body) {
    String ownerId = ownerId(sid);
    if (ownerId == null || registry.getServer(id, ownerId).isEmpty()) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "server not found"));
    }
    String message = body.get("message");
    if (message == null || message.isEmpty() || message.length() > PlayLimits.MAX_CHAT) {
      return ResponseEntity.badRequest()
          .body(
              Map.of("error", "message must contain 1 to " + PlayLimits.MAX_CHAT + " characters"));
    }
    if (desktopConnections.isRouted(id)) {
      desktopConnections.send(
          ownerId, Map.of("type", "send-chat", "serverId", id, "message", message));
      return ResponseEntity.ok(Map.of("ok", true));
    }
    try {
      mcConnections.sendChat(id, message);
      return ResponseEntity.ok(Map.of("ok", true));
    } catch (NotConnectedException e) {
      return ResponseEntity.status(409)
          .body(Map.of("error", e.getMessage(), "code", "not-connected"));
    }
  }
}
