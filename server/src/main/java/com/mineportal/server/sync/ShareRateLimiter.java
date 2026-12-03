package com.mineportal.server.sync;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/** Fixed-window counter keyed by the TCP peer. Stops a scan of transfer codes. */
public final class ShareRateLimiter {

  private final int createLimit;
  private final Duration createWindow;
  private final int fetchLimit;
  private final Duration fetchWindow;
  private final Clock clock;
  private final ConcurrentHashMap<String, Deque<Instant>> creates = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<String, Deque<Instant>> fetches = new ConcurrentHashMap<>();

  public ShareRateLimiter(
      int createLimit, Duration createWindow, int fetchLimit, Duration fetchWindow, Clock clock) {
    this.createLimit = createLimit;
    this.createWindow = createWindow;
    this.fetchLimit = fetchLimit;
    this.fetchWindow = fetchWindow;
    this.clock = clock;
  }

  public static ShareRateLimiter production(Clock clock) {
    return new ShareRateLimiter(20, Duration.ofHours(1), 30, Duration.ofMinutes(10), clock);
  }

  public boolean allowCreate(String key) {
    return allow(creates, key, createLimit, createWindow);
  }

  public boolean allowFetch(String key) {
    return allow(fetches, key, fetchLimit, fetchWindow);
  }

  private boolean allow(
      ConcurrentHashMap<String, Deque<Instant>> buckets, String key, int limit, Duration window) {
    Instant now = clock.instant();
    Deque<Instant> hits = buckets.computeIfAbsent(key, ignored -> new ArrayDeque<>());
    synchronized (hits) {
      Instant cutoff = now.minus(window);
      while (!hits.isEmpty() && hits.peekFirst().isBefore(cutoff)) {
        hits.removeFirst();
      }
      if (hits.size() >= limit) {
        return false;
      }
      hits.addLast(now);
      return true;
    }
  }
}
