package com.mineportal.server.servers;

import com.mineportal.protocol.DemoServerKey;
import java.util.LinkedHashMap;
import java.util.Map;

public record ServerSummary(
    String id,
    String host,
    int port,
    String version,
    String status,
    String phase,
    boolean connected) {

  public static ServerSummary of(ServerConfig server) {
    return new ServerSummary(
        server.id,
        server.host,
        server.port,
        server.version,
        server.status,
        server.phase(),
        server.connected());
  }

  /** 브라우저로 나가는 요약. 체험 키의 주소는 설정에만 있고, 이 응답에는 넣지 않는다. 사용자가 이 PC에 적어 둔 서버는 그 주소를 그대로 돌려준다. */
  public static Object clientView(ServerConfig server) {
    if (DemoServerKey.fromWire(server.id) == null) {
      return of(server);
    }
    Map<String, Object> view = new LinkedHashMap<>();
    view.put("id", server.id);
    view.put("version", server.version);
    view.put("status", server.status);
    view.put("phase", server.phase());
    view.put("connected", server.connected());
    return view;
  }
}
