package com.mineportal.server.servers;

import com.mineportal.protocol.DemoServerDirectory;
import com.mineportal.protocol.DemoServerKey;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 웹 체험 릴레이가 접속할 수 있는 데모 서버. 브라우저가 보내는 값은 키뿐이고, 주소는 이 설정에서만 고른다. 설정이 비어 있으면 어떤 키도 열리지 않는다. */
@Component
public class TrialServerAllowlist {

  public static final String DEFAULT_SERVERS = DemoServerDirectory.DEFAULT_SERVERS;

  private final List<Entry> entries;

  public TrialServerAllowlist(
      @Value("${mineportal.trial-servers:" + DEFAULT_SERVERS + "}") String configured) {
    this.entries = List.copyOf(parse(configured));
  }

  public List<Entry> entries() {
    return entries;
  }

  public Entry byKey(DemoServerKey key) {
    if (key == null) {
      return null;
    }
    for (Entry entry : entries) {
      if (entry.key() == key) {
        return entry;
      }
    }
    return null;
  }

  public boolean isAllowed(String host, int port) {
    for (Entry entry : entries) {
      if (TrialServerAddress.matches(host, port, entry.host(), entry.port())) {
        return true;
      }
    }
    return false;
  }

  static List<Entry> parse(String raw) {
    List<Entry> parsed = new ArrayList<>();
    for (DemoServerDirectory.Endpoint endpoint : DemoServerDirectory.parse(raw)) {
      parsed.add(new Entry(endpoint.key(), endpoint.host(), endpoint.port()));
    }
    return parsed;
  }

  public record Entry(DemoServerKey key, String host, int port) {}
}
