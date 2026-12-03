package com.mineportal.server.sync;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SyncConfiguration {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  SecureRandom secureRandom() {
    return new SecureRandom();
  }

  @Bean
  ShareRateLimiter shareRateLimiter(Clock clock) {
    return ShareRateLimiter.production(clock);
  }

  @Bean
  ServerListShareStore serverListShareStore(Clock clock) {
    String directory = System.getenv().getOrDefault("MINEPORTAL_DATA_DIR", "data");
    return new ServerListShareStore(Path.of(directory, "server-lists.db"), clock);
  }
}
