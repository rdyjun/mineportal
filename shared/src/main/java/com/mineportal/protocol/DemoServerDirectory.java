package com.mineportal.protocol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Maps the closed demo keys to Minecraft addresses. Explicit {@code key=host:port} entries win.
 * Bare {@code host:port} entries fill the remaining keys in enum order, lowest port first, so the
 * historical four-port list still means 광장, 생존, 야생, 미니게임. Unknown keys are dropped.
 */
public final class DemoServerDirectory {

  public static final String DEFAULT_SERVERS =
      "plaza=demo-mc:25565,survival=demo-mc:25566,wild=demo-mc:25567,minigame=demo-mc:25568";

  public static final int DEFAULT_PORT = 25565;

  private final List<Endpoint> endpoints;

  public DemoServerDirectory(String configured) {
    this.endpoints = List.copyOf(parse(configured));
  }

  public List<Endpoint> endpoints() {
    return endpoints;
  }

  public Endpoint get(DemoServerKey key) {
    if (key == null) {
      return null;
    }
    for (Endpoint endpoint : endpoints) {
      if (endpoint.key() == key) {
        return endpoint;
      }
    }
    return null;
  }

  public static List<Endpoint> parse(String raw) {
    if (raw == null || raw.isBlank()) {
      return List.of();
    }
    Map<DemoServerKey, Endpoint> keyed = new EnumMap<>(DemoServerKey.class);
    List<HostPort> positional = new ArrayList<>();
    for (String part : raw.split(",")) {
      String item = part.trim();
      if (item.isEmpty() || item.startsWith("#")) {
        continue;
      }
      int equals = item.indexOf('=');
      if (equals > 0) {
        DemoServerKey key = DemoServerKey.fromWire(item.substring(0, equals));
        HostPort address = hostPort(item.substring(equals + 1));
        if (key == null || address == null || keyed.containsKey(key)) {
          continue;
        }
        keyed.put(key, new Endpoint(key, address.host(), address.port()));
      } else {
        HostPort address = hostPort(item);
        if (address != null) {
          positional.add(address);
        }
      }
    }
    positional.sort(Comparator.comparingInt(HostPort::port).thenComparing(HostPort::host));
    int cursor = 0;
    for (DemoServerKey key : DemoServerKey.values()) {
      if (keyed.containsKey(key)) {
        continue;
      }
      if (cursor >= positional.size()) {
        break;
      }
      HostPort address = positional.get(cursor++);
      keyed.put(key, new Endpoint(key, address.host(), address.port()));
    }
    List<Endpoint> ordered = new ArrayList<>();
    for (DemoServerKey key : DemoServerKey.values()) {
      Endpoint endpoint = keyed.get(key);
      if (endpoint != null) {
        ordered.add(endpoint);
      }
    }
    return List.copyOf(ordered);
  }

  /** Joins non-comment lines so a properties file and the comma env var share one parser. */
  public static String flatten(String raw) {
    if (raw == null) {
      return "";
    }
    StringBuilder joined = new StringBuilder();
    for (String line : raw.split("\\R")) {
      String trimmed = line.trim();
      if (trimmed.isEmpty() || trimmed.startsWith("#")) {
        continue;
      }
      if (joined.length() > 0) {
        joined.append(',');
      }
      joined.append(trimmed);
    }
    return joined.toString();
  }

  static HostPort hostPort(String raw) {
    if (raw == null) {
      return null;
    }
    String text = raw.trim();
    int split = text.lastIndexOf(':');
    String hostPart = split <= 0 ? text : text.substring(0, split);
    int port = DEFAULT_PORT;
    if (split > 0) {
      try {
        port = Integer.parseInt(text.substring(split + 1).trim());
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    String host = normalizeHost(hostPart);
    if (host == null || port < 1 || port > 65535) {
      return null;
    }
    return new HostPort(host, port);
  }

  static String normalizeHost(String raw) {
    if (raw == null) {
      return null;
    }
    String host = raw.trim().toLowerCase(Locale.ROOT);
    if (host.startsWith("[") && host.endsWith("]") && host.length() >= 2) {
      host = host.substring(1, host.length() - 1).trim();
    }
    while (host.endsWith(".")) {
      host = host.substring(0, host.length() - 1);
    }
    if (host.isEmpty() || host.length() > 253 || host.indexOf('\0') >= 0 || host.indexOf(' ') >= 0) {
      return null;
    }
    return host;
  }

  public record Endpoint(DemoServerKey key, String host, int port) {}

  record HostPort(String host, int port) {}
}
