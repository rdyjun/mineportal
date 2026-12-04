package com.mineportal.play;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Identifies the connect attempt that owns a server. Replacing or cancelling an attempt leaves the
 * next one in place, and a late callback can drop only its own token.
 */
final class SocketAttempts {

  private final AtomicInteger sequence = new AtomicInteger();
  private final ConcurrentHashMap<String, Integer> current = new ConcurrentHashMap<>();

  int begin(String serverId) {
    int token = sequence.incrementAndGet();
    current.put(serverId, token);
    return token;
  }

  boolean owns(String serverId, int token) {
    return Integer.valueOf(token).equals(current.get(serverId));
  }

  /** Removes the token when it is still the current one. A newer attempt stays. */
  boolean drop(String serverId, int token) {
    return current.remove(serverId, token);
  }

  void clear(String serverId) {
    current.remove(serverId);
  }

  void clearAll() {
    current.clear();
  }
}
