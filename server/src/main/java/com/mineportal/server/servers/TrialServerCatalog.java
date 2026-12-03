package com.mineportal.server.servers;

import com.mineportal.protocol.DemoServerKey;
import com.mineportal.server.status.PingResult;
import com.mineportal.server.status.PingService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** 웹 체험이 고를 수 있는 서버. 출처는 설정의 키→주소이고, 사용자별 저장 목록은 만들지 않는다. 접속 상태만 계정별로 메모리에 둔다. */
@Component
public class TrialServerCatalog {

  private final TrialServerAllowlist allowlist;
  private final PingService pingService;
  private final Map<String, Map<String, ServerConfig>> sessions = new ConcurrentHashMap<>();

  public TrialServerCatalog(TrialServerAllowlist allowlist, PingService pingService) {
    this.allowlist = allowlist;
    this.pingService = pingService;
  }

  /** userId가 null이면 로그인 전 미리보기라 접속 상태를 만들지 않는다. */
  public List<TrialServerView> list(String userId) {
    List<AllowedAddress> allowed = allowedAddresses();
    if (userId == null) {
      return allowed.stream().map(row -> preview(row, probe(row))).toList();
    }
    Map<String, ServerConfig> mine =
        sessions.computeIfAbsent(userId, id -> new ConcurrentHashMap<>());
    List<TrialServerView> views = new ArrayList<>();
    synchronized (mine) {
      for (AllowedAddress row : allowed) {
        String id = row.key().wire();
        ServerConfig config =
            mine.computeIfAbsent(id, key -> new ServerConfig(key, row.host(), row.port(), "auto"));
        views.add(view(config, row.key(), probe(row)));
      }
    }
    return views;
  }

  /** 이 계정의 체험 접속을 키로 연다. 주소는 allowlist에 있는 값만 쓴다. */
  public Optional<ServerConfig> open(String userId, String keyWire) {
    DemoServerKey key = DemoServerKey.fromWire(keyWire);
    if (userId == null || key == null) {
      return Optional.empty();
    }
    TrialServerAllowlist.Entry entry = allowlist.byKey(key);
    if (entry == null) {
      return Optional.empty();
    }
    Map<String, ServerConfig> mine =
        sessions.computeIfAbsent(userId, id -> new ConcurrentHashMap<>());
    String id = key.wire();
    ServerConfig config =
        mine.computeIfAbsent(
            id, ignored -> new ServerConfig(id, entry.host(), entry.port(), "auto"));
    return Optional.of(config);
  }

  public Optional<ServerConfig> find(String userId, String id) {
    if (userId == null || id == null) {
      return Optional.empty();
    }
    Map<String, ServerConfig> mine = sessions.get(userId);
    if (mine == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(mine.get(id));
  }

  /** 로그아웃·세션 종료 때 끊어야 하는, 이 계정의 체험 접속 전체. */
  public List<ServerConfig> live(String userId) {
    Map<String, ServerConfig> mine = sessions.get(userId);
    if (mine == null) {
      return List.of();
    }
    return List.copyOf(mine.values());
  }

  public void forget(String userId) {
    if (userId != null) {
      sessions.remove(userId);
    }
  }

  /** MOTD의 첫 줄에서 이름만 고른다. 데모 서버는 "광장 — 채팅 체험 …" 형태다. 없으면 주소. */
  static String displayName(String motd, String host, int port) {
    String plain = plainMotd(motd);
    if (plain == null) {
      return host + ":" + port;
    }
    String line = plain.split("\\R", 2)[0].trim();
    int split = separator(line);
    String name = split > 0 ? line.substring(0, split).trim() : line;
    if (name.isEmpty()) {
      name = line;
    }
    if (name.codePointCount(0, name.length()) > 32) {
      name = name.substring(0, name.offsetByCodePoints(0, 32)).trim();
    }
    return name.isEmpty() ? host + ":" + port : name;
  }

  private List<AllowedAddress> allowedAddresses() {
    List<AllowedAddress> allowed = new ArrayList<>();
    for (TrialServerAllowlist.Entry row : allowlist.entries()) {
      allowed.add(new AllowedAddress(row.key(), row.host(), row.port()));
    }
    return List.copyOf(allowed);
  }

  private PingResult probe(AllowedAddress row) {
    try {
      return pingService.observePublic(row.host(), row.port()).result();
    } catch (Exception failure) {
      return PingResult.offline("unavailable");
    }
  }

  private static TrialServerView preview(AllowedAddress row, PingResult ping) {
    return new TrialServerView(
        row.key().wire(),
        row.key().wire(),
        "auto",
        "idle",
        "idle",
        false,
        shownName(row.key(), ping.motd(), row.host(), row.port()),
        plainMotd(ping.motd()),
        ping.online(),
        ping.playersOnline(),
        ping.playersMax());
  }

  private static TrialServerView view(ServerConfig config, DemoServerKey key, PingResult ping) {
    return new TrialServerView(
        config.id,
        key.wire(),
        config.version,
        config.status,
        config.phase(),
        config.connected(),
        shownName(key, ping.motd(), config.host, config.port),
        plainMotd(ping.motd()),
        ping.online(),
        ping.playersOnline(),
        ping.playersMax());
  }

  /** 모트가 없으면 내부 주소 대신 키의 표시 이름을 쓴다. 응답에 host를 넣지 않기 위해서다. */
  private static String shownName(DemoServerKey key, String motd, String host, int port) {
    String fromMotd = displayName(motd, host, port);
    if ((host + ":" + port).equals(fromMotd)) {
      return key.label();
    }
    return fromMotd;
  }

  private static String plainMotd(String motd) {
    if (motd == null) {
      return null;
    }
    String stripped = motd.replaceAll("(?i)§.", "").replace('\u0000', ' ').trim();
    return stripped.isEmpty() ? null : stripped;
  }

  private static int separator(String line) {
    int em = line.indexOf(" — ");
    if (em > 0) {
      return em;
    }
    int hyphen = line.indexOf(" - ");
    return hyphen > 0 ? hyphen : -1;
  }

  private record AllowedAddress(DemoServerKey key, String host, int port) {}

  /** 테스트에서 허용 목록이 비었는지 구분하려고 둔 조회. 외부 응답에는 쓰지 않는다. */
  Set<String> sessionIds(String userId) {
    Map<String, ServerConfig> mine = sessions.get(userId);
    return mine == null ? Set.of() : Set.copyOf(mine.keySet());
  }
}
