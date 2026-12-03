package com.mineportal.server.sync;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/** SQLite table of server-list shares. A row is readable until expires_at, then it is deleted. */
public final class ServerListShareStore implements AutoCloseable {

  private final String url;
  private final Clock clock;

  public ServerListShareStore(Path database, Clock clock) {
    this.clock = clock;
    try {
      Path parent = database.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      url = "jdbc:sqlite:" + database.toAbsolutePath();
      try (Connection connection = open()) {
        SchemaMigrator.apply(connection);
        purgeExpired();
      }
    } catch (Exception failure) {
      throw new IllegalStateException("could not open the server-list database", failure);
    }
  }

  public void save(String code, String payload, Instant expiresAt) throws SQLException {
    long now = clock.millis();
    try (Connection connection = open();
        PreparedStatement insert =
            connection.prepareStatement(
                "INSERT INTO server_list_share (code, payload, created_at, expires_at)"
                    + " VALUES (?, ?, ?, ?)")) {
      insert.setString(1, code);
      insert.setString(2, payload);
      insert.setLong(3, now);
      insert.setLong(4, expiresAt.toEpochMilli());
      insert.executeUpdate();
    }
  }

  /** Present only while the row is still inside its week. An expired row is removed. */
  public Optional<String> findActive(String code) throws SQLException {
    try (Connection connection = open();
        PreparedStatement query =
            connection.prepareStatement(
                "SELECT payload, expires_at FROM server_list_share WHERE code = ?")) {
      query.setString(1, code);
      try (ResultSet rows = query.executeQuery()) {
        if (!rows.next()) {
          return Optional.empty();
        }
        long expiresAt = rows.getLong(2);
        if (expiresAt <= clock.millis()) {
          delete(connection, code);
          return Optional.empty();
        }
        return Optional.of(rows.getString(1));
      }
    }
  }

  public int purgeExpired() throws SQLException {
    try (Connection connection = open();
        PreparedStatement delete =
            connection.prepareStatement("DELETE FROM server_list_share WHERE expires_at <= ?")) {
      delete.setLong(1, clock.millis());
      return delete.executeUpdate();
    }
  }

  public int count() throws SQLException {
    try (Connection connection = open();
        PreparedStatement query =
            connection.prepareStatement("SELECT COUNT(*) FROM server_list_share");
        ResultSet rows = query.executeQuery()) {
      rows.next();
      return rows.getInt(1);
    }
  }

  public boolean exists(String code) throws SQLException {
    try (Connection connection = open();
        PreparedStatement query =
            connection.prepareStatement("SELECT 1 FROM server_list_share WHERE code = ?")) {
      query.setString(1, code);
      try (ResultSet rows = query.executeQuery()) {
        return rows.next();
      }
    }
  }

  @Override
  public void close() {
    // Each call opens its own connection.
  }

  private void delete(Connection connection, String code) throws SQLException {
    try (PreparedStatement delete =
        connection.prepareStatement("DELETE FROM server_list_share WHERE code = ?")) {
      delete.setString(1, code);
      delete.executeUpdate();
    }
  }

  private Connection open() throws SQLException {
    Connection connection = DriverManager.getConnection(url);
    try (java.sql.Statement pragma = connection.createStatement()) {
      pragma.execute("PRAGMA busy_timeout = 5000");
    }
    return connection;
  }
}
