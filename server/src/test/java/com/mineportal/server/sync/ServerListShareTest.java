package com.mineportal.server.sync;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.mineportal.play.ServerListMerge;
import com.mineportal.play.ShareCode;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

class ServerListShareTest {

  @Test
  void weekLongShareRoundTripAndCleanup(@TempDir Path dir) throws Exception {
    ManualClock clock = new ManualClock(Instant.parse("2026-12-03T00:00:00Z"));
    ServerListShareStore store = new ServerListShareStore(dir.resolve("lists.db"), clock);
    new ServerListShareStore(dir.resolve("lists.db"), clock);
    MockMvc mvc =
        mvc(
            store,
            clock,
            new ShareRateLimiter(10, Duration.ofHours(1), 10, Duration.ofMinutes(10), clock));

    MvcResult created =
        mvc.perform(
                post("/api/server-lists")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"servers\":[{\"label\":\"Hive\",\"host\":\"play.example.com\",\"port\":25565,\"version\":\"1.21\"}]}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").exists())
            .andExpect(jsonPath("$.expiresAt").value("2026-12-10T00:00:00Z"))
            .andReturn();
    String code =
        new ObjectMapper()
            .readTree(created.getResponse().getContentAsString())
            .get("code")
            .asText();
    String canonical = ShareCode.canonical(code);

    mvc.perform(get("/api/server-lists/" + code.toLowerCase()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.servers[0].host").value("play.example.com"))
        .andExpect(jsonPath("$.servers[0].accessToken").doesNotExist());

    clock.advance(Duration.ofDays(7));
    mvc.perform(get("/api/server-lists/" + canonical))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("share-not-found"));
    org.junit.jupiter.api.Assertions.assertEquals(0, store.count());
    org.junit.jupiter.api.Assertions.assertEquals(0, store.purgeExpired());
  }

  @Test
  void invalidCodesPayloadsAndRateLimit(@TempDir Path dir) throws Exception {
    ManualClock clock = new ManualClock(Instant.parse("2026-12-03T00:00:00Z"));
    ServerListShareStore store = new ServerListShareStore(dir.resolve("lists.db"), clock);
    MockMvc mvc =
        mvc(
            store,
            clock,
            new ShareRateLimiter(5, Duration.ofHours(1), 2, Duration.ofMinutes(10), clock));

    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"servers\":[{\"host\":\"play.example.com\",\"port\":25565,\"accessToken\":\"secret\"}]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("share-invalid"));
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"servers\":[{\"host\":\"https://play.example.com\",\"port\":25565}]}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"servers\":[{\"host\":\"play.example.com\",\"port\":0}]}"))
        .andExpect(status().isBadRequest());
    mvc.perform(get("/api/server-lists/nope")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/server-lists/0123456789AB")).andExpect(status().isNotFound());
    org.junit.jupiter.api.Assertions.assertEquals(0, store.count());

    String body =
        "{\"servers\":[{\"host\":\"alpha.example\",\"port\":25565},{\"host\":\"beta.example\",\"port\":25566}]}";
    mvc.perform(post("/api/server-lists").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated());
    mvc.perform(post("/api/server-lists").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isCreated());
    mvc.perform(post("/api/server-lists").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().string("Retry-After", "60"))
        .andExpect(jsonPath("$.code").value("share-rate-limited"));
    org.junit.jupiter.api.Assertions.assertEquals(2, store.count());

    mvc.perform(get("/api/server-lists/0123456789CD")).andExpect(status().isTooManyRequests());
  }

  @Test
  void typedFieldsAndLongDesktopLabels(@TempDir Path dir) throws Exception {
    ManualClock clock = new ManualClock(Instant.parse("2026-12-03T00:00:00Z"));
    ServerListShareStore store = new ServerListShareStore(dir.resolve("lists.db"), clock);
    MockMvc mvc = mvc(store, clock, ShareRateLimiter.production(clock));
    String longHost = "a".repeat(43) + ".example.com";
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"servers\":[{\"label\":\""
                        + longHost
                        + ":25565\",\"host\":\""
                        + longHost
                        + "\",\"port\":25565}]}"))
        .andExpect(status().isCreated());
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"servers\":[{\"host\":\"play.example.com\",\"port\":25565,\"version\":{\"accessToken\":\"secret\"}}]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("share-invalid"));
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"servers\":[{\"host\":\"play.example.com\",\"port\":4294992861}]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("share-invalid"));
    String canonical = ShareCode.canonical("0123456789AB");
    store.save(
        canonical,
        "[{\"label\":\"x\",\"host\":\"play.example.com\",\"port\":25565,\"version\":\"auto\",\"extra\":\"bad\"}]",
        clock.instant().plus(Duration.ofDays(7)));
    mvc.perform(get("/api/server-lists/" + canonical))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.servers[0].host").value("play.example.com"))
        .andExpect(jsonPath("$.servers[0].extra").doesNotExist());
  }

  @Test
  void shareCapIsStoredAndOnePastItIsRefused(@TempDir Path dir) throws Exception {
    ManualClock clock = new ManualClock(Instant.parse("2026-12-03T00:00:00Z"));
    ServerListShareStore store = new ServerListShareStore(dir.resolve("lists.db"), clock);
    MockMvc mvc = mvc(store, clock, ShareRateLimiter.production(clock));
    StringBuilder body = new StringBuilder("{\"servers\":[");
    for (int i = 0; i < ServerListMerge.MAX_SHARED_SERVERS; i++) {
      if (i > 0) {
        body.append(',');
      }
      body.append("{\"host\":\"s").append(i).append(".example\",\"port\":25565}");
    }
    body.append("]}");
    String forty = body.toString();
    MvcResult created =
        mvc.perform(
                post("/api/server-lists")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.toString()))
            .andExpect(status().isCreated())
            .andReturn();
    String code =
        new ObjectMapper()
            .readTree(created.getResponse().getContentAsString())
            .get("code")
            .asText();
    clock.advance(Duration.ofDays(6));
    mvc.perform(get("/api/server-lists/" + code))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.servers.length()").value(ServerListMerge.MAX_SHARED_SERVERS));
    clock.advance(Duration.ofDays(1));
    mvc.perform(get("/api/server-lists/" + ShareCode.canonical(code)))
        .andExpect(status().isNotFound());
    String tooMany = forty.replace("]}", ",{\"host\":\"extra.example\",\"port\":25565}]}");
    mvc.perform(post("/api/server-lists").contentType(MediaType.APPLICATION_JSON).content(tooMany))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("share-invalid"));
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"servers\":[]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("share-invalid"));
  }

  @Test
  void oversizedBodyIsRefused(@TempDir Path dir) throws Exception {
    ManualClock clock = new ManualClock(Instant.parse("2026-12-03T00:00:00Z"));
    ServerListShareStore store = new ServerListShareStore(dir.resolve("lists.db"), clock);
    MockMvc mvc = mvc(store, clock, ShareRateLimiter.production(clock));
    String padding = "A".repeat(ShareBodyLimiter.MAX_BYTES);
    mvc.perform(
            post("/api/server-lists")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"servers\":[{\"host\":\"" + padding + "\",\"port\":25565}]}"))
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.code").value("share-too-large"));
    org.junit.jupiter.api.Assertions.assertEquals(0, store.count());
  }

  private static MockMvc mvc(ServerListShareStore store, Clock clock, ShareRateLimiter limiter) {
    return MockMvcBuilders.standaloneSetup(
            new ServerListShareController(store, limiter, new SecureRandom(), clock))
        .addFilters(new ShareBodyLimiter())
        .build();
  }

  private static final class ManualClock extends Clock {
    private Instant now;

    ManualClock(Instant now) {
      this.now = now;
    }

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public java.time.ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
