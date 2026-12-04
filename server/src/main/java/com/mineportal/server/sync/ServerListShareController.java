package com.mineportal.server.sync;

import com.mineportal.play.ServerListMerge;
import com.mineportal.play.ShareCode;
import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * One-week server-list transfer. Login is not required: the code is the secret, and the other
 * device may not have a MinePortal session yet. The list holds names and addresses only.
 */
@RestController
public class ServerListShareController {

  static final Duration LIFETIME = Duration.ofDays(7);
  private static final Set<String> ENTRY_FIELDS = Set.of("label", "host", "port", "version");

  private final ServerListShareStore store;
  private final ShareRateLimiter limiter;
  private final SecureRandom random;
  private final Clock clock;
  private final ObjectMapper json = new ObjectMapper();

  public ServerListShareController(
      ServerListShareStore store, ShareRateLimiter limiter, SecureRandom random, Clock clock) {
    this.store = store;
    this.limiter = limiter;
    this.random = random;
    this.clock = clock;
  }

  @PostMapping("/api/server-lists")
  public ResponseEntity<?> create(
      @RequestBody(required = false) JsonNode body, HttpServletRequest request) {
    if (!limiter.allowCreate(peer(request))) {
      return limited();
    }
    List<ServerListMerge.Entry> entries = entriesOf(body);
    if (entries == null) {
      return invalid();
    }
    ArrayNode payload = json.createArrayNode();
    for (ServerListMerge.Entry entry : entries) {
      ObjectNode row = payload.addObject();
      row.put("label", entry.label());
      row.put("host", entry.host());
      row.put("port", entry.port());
      row.put("version", entry.version());
    }
    Instant expiresAt = clock.instant().plus(LIFETIME);
    try {
      store.purgeExpired();
      String code = insert(json.writeValueAsString(payload), expiresAt);
      return ResponseEntity.status(HttpStatus.CREATED)
          .body(Map.of("code", code, "expiresAt", expiresAt.toString()));
    } catch (Exception failure) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("error", "목록을 저장하지 못했어요.", "code", "share-unavailable"));
    }
  }

  @GetMapping("/api/server-lists/{code}")
  public ResponseEntity<?> fetch(@PathVariable String code, HttpServletRequest request) {
    if (!limiter.allowFetch(peer(request))) {
      return limited();
    }
    String canonical = ShareCode.canonical(code);
    if (canonical == null) {
      return ResponseEntity.badRequest()
          .body(Map.of("error", "코드 형식이 아니에요.", "code", "share-code-invalid"));
    }
    try {
      Optional<String> payload = store.findActive(canonical);
      if (payload.isEmpty()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("error", "코드를 찾을 수 없거나 일주일이 지났어요.", "code", "share-not-found"));
      }
      JsonNode stored = json.readTree(payload.get());
      ArrayNode servers = cleanRows(stored);
      if (servers.isEmpty()) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("error", "코드를 찾을 수 없거나 일주일이 지났어요.", "code", "share-not-found"));
      }
      return ResponseEntity.ok(Map.of("servers", servers));
    } catch (Exception failure) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("error", "목록을 읽지 못했어요.", "code", "share-unavailable"));
    }
  }

  private String insert(String payload, Instant expiresAt) throws SQLException {
    for (int attempt = 0; attempt < 5; attempt++) {
      String formatted = ShareCode.generate(random);
      String canonical = ShareCode.canonical(formatted);
      try {
        store.save(canonical, payload, expiresAt);
        return formatted;
      } catch (SQLException failure) {
        if (attempt == 4) {
          throw failure;
        }
      }
    }
    throw new SQLException("could not allocate a share code");
  }

  private static List<ServerListMerge.Entry> entriesOf(JsonNode body) {
    if (body == null || !body.isObject() || body.size() != 1 || !body.has("servers")) {
      return null;
    }
    JsonNode servers = body.get("servers");
    if (!servers.isArray()
        || servers.isEmpty()
        || servers.size() > ServerListMerge.MAX_SHARED_SERVERS) {
      return null;
    }
    List<ServerListMerge.Entry> entries = new ArrayList<>();
    for (JsonNode node : servers) {
      if (!node.isObject()) {
        return null;
      }
      for (String field : node.propertyNames()) {
        if (!ENTRY_FIELDS.contains(field)) {
          return null;
        }
      }
      if (!node.path("host").isTextual()) {
        return null;
      }
      String label = textField(node, "label");
      String version = textField(node, "version");
      Long port = portField(node);
      if (label == null || version == null || port == null) {
        return null;
      }
      ServerListMerge.Entry entry =
          ServerListMerge.checked(label, node.path("host").asText(""), port.intValue(), version);
      if (entry == null) {
        return null;
      }
      entries.add(entry);
    }
    return entries;
  }

  private ArrayNode cleanRows(JsonNode stored) {
    ArrayNode clean = json.createArrayNode();
    if (stored == null || !stored.isArray()) {
      return clean;
    }
    for (JsonNode node : stored) {
      if (!node.isObject() || !node.path("host").isTextual()) {
        continue;
      }
      String label = textField(node, "label");
      String version = textField(node, "version");
      Long port = portField(node);
      if (label == null || version == null || port == null) {
        continue;
      }
      ServerListMerge.Entry entry =
          ServerListMerge.checked(label, node.path("host").asText(""), port.intValue(), version);
      if (entry == null) {
        continue;
      }
      ObjectNode row = clean.addObject();
      row.put("label", entry.label());
      row.put("host", entry.host());
      row.put("port", entry.port());
      row.put("version", entry.version());
    }
    return clean;
  }

  private static String textField(JsonNode node, String field) {
    if (!node.has(field) || node.get(field).isNull()) {
      return "";
    }
    JsonNode value = node.get(field);
    if (!value.isTextual()) {
      return null;
    }
    return value.asText();
  }

  private static Long portField(JsonNode node) {
    JsonNode port = node.get("port");
    if (port == null || !port.isIntegralNumber()) {
      return null;
    }
    long value;
    try {
      value = port.asLong();
    } catch (RuntimeException ignored) {
      return null;
    }
    if (value < 1 || value > 65535) {
      return null;
    }
    return value;
  }

  private static ResponseEntity<Map<String, String>> invalid() {
    return ResponseEntity.badRequest()
        .body(Map.of("error", "서버 이름, 주소, 포트, 버전만 올릴 수 있어요.", "code", "share-invalid"));
  }

  private static ResponseEntity<Map<String, String>> limited() {
    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
        .header("Retry-After", "60")
        .body(Map.of("error", "요청이 너무 많아요. 잠시 뒤에 다시 시도해 주세요.", "code", "share-rate-limited"));
  }

  private static String peer(HttpServletRequest request) {
    String address = request.getRemoteAddr();
    return address == null || address.isBlank() ? "unknown" : address;
  }
}
