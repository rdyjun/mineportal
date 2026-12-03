package com.mineportal.play;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Real servers saved on this PC. Demo rows are not written here. */
public final class ServerListStore {

  private final Path file;
  private final Gson gson = new Gson();

  public ServerListStore(Path file) {
    this.file = file;
  }

  public List<PlayServer> load() {
    try {
      if (!Files.isRegularFile(file)) {
        return List.of();
      }
      String json = Files.readString(file, StandardCharsets.UTF_8);
      List<Saved> parsed = gson.fromJson(json, new TypeToken<List<Saved>>() {}.getType());
      if (parsed == null) {
        return List.of();
      }
      List<PlayServer> servers = new ArrayList<>();
      for (Saved saved : parsed) {
        if (saved == null || saved.id == null || saved.id.isBlank() || saved.host == null) {
          continue;
        }
        int port = saved.port >= 1 && saved.port <= 65535 ? saved.port : 25565;
        String version = saved.version == null || saved.version.isBlank() ? "auto" : saved.version;
        String label =
            saved.label == null || saved.label.isBlank() ? saved.host + ":" + port : saved.label;
        servers.add(new PlayServer(saved.id, label, saved.host, port, version, false));
      }
      return List.copyOf(servers);
    } catch (Exception ignored) {
      return List.of();
    }
  }

  public void save(List<PlayServer> servers) {
    List<Saved> rows = new ArrayList<>();
    for (PlayServer server : servers) {
      if (server.demo()) {
        continue;
      }
      Saved saved = new Saved();
      saved.id = server.id();
      saved.label = server.label();
      saved.host = server.host();
      saved.port = server.port();
      saved.version = server.version();
      rows.add(saved);
    }
    Path temporary = null;
    try {
      Path parent = file.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      temporary = Files.createTempFile(parent == null ? Path.of(".") : parent, "servers", ".tmp");
      Files.writeString(temporary, gson.toJson(rows), StandardCharsets.UTF_8);
      try {
        Files.move(
            temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (AtomicMoveNotSupportedException ignored) {
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (Exception ignored) {
      // A failed write leaves the previous list in place.
    } finally {
      if (temporary != null) {
        try {
          Files.deleteIfExists(temporary);
        } catch (Exception ignored) {
        }
      }
    }
  }

  private static final class Saved {
    String id;
    String label;
    String host;
    int port;
    String version;
  }
}
