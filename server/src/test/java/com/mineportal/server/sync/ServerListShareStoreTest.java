package com.mineportal.server.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerListShareStoreTest {

  @Test
  void concurrentWritesAllRemainAndADuplicateCodeIsRejected(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("lists.db");
    ServerListShareStore store = new ServerListShareStore(file, Clock.systemUTC());
    Instant expires = Instant.now().plusSeconds(3600);
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Future<?>> writes = new ArrayList<>();
      for (int i = 0; i < 40; i++) {
        String code = String.format("%012d", i);
        writes.add(
            pool.submit(
                () -> {
                  try {
                    store.save(code, "[]", expires);
                  } catch (SQLException failure) {
                    throw new IllegalStateException(failure);
                  }
                }));
      }
      for (Future<?> write : writes) {
        write.get();
      }
    } finally {
      pool.shutdownNow();
    }
    assertEquals(40, store.count());
    assertThrows(SQLException.class, () -> store.save("000000000000", "[]", expires));
    assertEquals(40, store.count());
    ServerListShareStore reopened = new ServerListShareStore(file, Clock.systemUTC());
    assertEquals(40, reopened.count());
    assertTrue(reopened.findActive("000000000001").isPresent());
  }

  @Test
  void corruptFileDoesNotOpen(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("lists.db");
    Files.writeString(file, "this is not a sqlite database");
    IllegalStateException failure =
        assertThrows(
            IllegalStateException.class, () -> new ServerListShareStore(file, Clock.systemUTC()));
    assertTrue(failure.getMessage().contains("could not open"));
  }
}
