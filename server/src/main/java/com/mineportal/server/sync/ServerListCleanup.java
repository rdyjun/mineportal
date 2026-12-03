package com.mineportal.server.sync;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Drops shares whose week has ended, including ones nobody fetched. */
@Component
public class ServerListCleanup {

  private final ServerListShareStore store;

  public ServerListCleanup(ServerListShareStore store) {
    this.store = store;
  }

  @Scheduled(fixedDelayString = "${MINEPORTAL_SHARE_PURGE_MS:3600000}")
  public void purge() {
    try {
      store.purgeExpired();
    } catch (Exception ignored) {
      // The next pass retries. A failed purge does not drop a live share early.
    }
  }
}
