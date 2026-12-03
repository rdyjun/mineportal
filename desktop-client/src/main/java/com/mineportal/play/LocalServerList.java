package com.mineportal.play;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Merges a downloaded list into the servers saved on this device. */
public final class LocalServerList {

  private LocalServerList() {}

  public record Outcome(List<PlayServer> servers, int added, int kept, int dropped) {}

  public static Outcome merge(List<PlayServer> current, List<ServerListMerge.Entry> incoming) {
    return combine(current, incoming, false);
  }

  public static Outcome replace(List<ServerListMerge.Entry> incoming) {
    return combine(List.of(), incoming, true);
  }

  private static Outcome combine(
      List<PlayServer> current, List<ServerListMerge.Entry> incoming, boolean replacing) {
    List<PlayServer> servers = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    int kept = 0;
    if (!replacing) {
      for (PlayServer server : current) {
        if (server.demo()) {
          continue;
        }
        if (seen.add(ServerListMerge.key(server.host(), server.port()))) {
          servers.add(server);
          kept++;
        }
      }
    }
    int added = 0;
    int dropped = 0;
    for (ServerListMerge.Entry entry : incoming) {
      ServerListMerge.Entry valid =
          entry == null
              ? null
              : ServerListMerge.checked(entry.label(), entry.host(), entry.port(), entry.version());
      if (valid == null || !seen.add(ServerListMerge.key(valid.host(), valid.port()))) {
        dropped++;
        continue;
      }
      servers.add(
          new PlayServer(
              UUID.randomUUID().toString(),
              valid.label(),
              valid.host(),
              valid.port(),
              valid.version(),
              false));
      added++;
    }
    return new Outcome(List.copyOf(servers), added, kept, dropped);
  }
}
