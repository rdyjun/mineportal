package com.mineportal.play;

import com.mineportal.protocol.DemoServerDirectory;
import com.mineportal.protocol.DemoServerKey;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Demo worlds the desktop opens directly. Addresses come from env or the bundled map, never from
 * the web relay.
 */
public final class DemoCatalog {

  private final List<PlayServer> servers;

  public DemoCatalog(String configured) {
    List<PlayServer> parsed = new ArrayList<>();
    for (DemoServerDirectory.Endpoint endpoint : DemoServerDirectory.parse(configured)) {
      DemoServerKey key = endpoint.key();
      parsed.add(
          new PlayServer(key.wire(), key.label(), endpoint.host(), endpoint.port(), "auto", true));
    }
    this.servers = List.copyOf(parsed);
  }

  public List<PlayServer> servers() {
    return servers;
  }

  public static DemoCatalog load() {
    String override = System.getenv("MINEPORTAL_DEMO_SERVERS");
    if (override != null && !override.isBlank()) {
      return new DemoCatalog(DemoServerDirectory.flatten(override));
    }
    return new DemoCatalog(DemoServerDirectory.flatten(bundled()));
  }

  private static String bundled() {
    try (InputStream in = DemoCatalog.class.getResourceAsStream("/demo-servers.properties")) {
      if (in == null) {
        return DemoServerDirectory.DEFAULT_SERVERS;
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (Exception ignored) {
      return DemoServerDirectory.DEFAULT_SERVERS;
    }
  }
}
