package com.mineportal.server.sync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;

/** Applies numbered SQL files from db/migration once, in order, on startup. */
final class SchemaMigrator {

  private SchemaMigrator() {}

  static void apply(Connection connection) throws SQLException, IOException {
    try (Statement statement = connection.createStatement()) {
      statement.execute(
          "CREATE TABLE IF NOT EXISTS schema_migration ("
              + "version INTEGER PRIMARY KEY, applied_at TEXT NOT NULL)");
    }
    Set<Integer> applied = new HashSet<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery("SELECT version FROM schema_migration")) {
      while (rows.next()) {
        applied.add(rows.getInt(1));
      }
    }
    String manifest =
        StreamUtils.copyToString(
            new ClassPathResource("db/migration/manifest.txt").getInputStream(),
            StandardCharsets.UTF_8);
    for (String line : manifest.split("\\R")) {
      String name = line.trim();
      if (name.isEmpty() || name.startsWith("#")) {
        continue;
      }
      int version = versionOf(name);
      if (applied.contains(version)) {
        continue;
      }
      String sql =
          StreamUtils.copyToString(
              new ClassPathResource("db/migration/" + name).getInputStream(),
              StandardCharsets.UTF_8);
      try (Statement statement = connection.createStatement()) {
        for (String part : sql.split(";")) {
          String command = part.trim();
          if (!command.isEmpty()) {
            statement.execute(command);
          }
        }
      }
      try (PreparedStatement insert =
          connection.prepareStatement(
              "INSERT INTO schema_migration (version, applied_at) VALUES (?, ?)")) {
        insert.setInt(1, version);
        insert.setString(2, Instant.now().toString());
        insert.executeUpdate();
      }
    }
  }

  private static int versionOf(String name) {
    int start = name.indexOf('V');
    int end = name.indexOf('_');
    if (start != 0 || end <= 1) {
      throw new IllegalStateException("migration name must look like V1__name.sql");
    }
    return Integer.parseInt(name.substring(1, end));
  }
}
