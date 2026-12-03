package com.mineportal.server.connection;

/**
 * 웹 체험은 {@code key}만 보낸다. host/port는 데스크톱 앱이 예전에 백엔드로 넘기던 주소이고, 릴레이 접속에서는 받으면 거절한다. 서버는 이 값을 목록으로
 * 저장하지 않는다.
 */
public record ConnectTarget(String key, String host, Integer port, String version) {

  public boolean namesAHost() {
    return (host != null && !host.isBlank()) || port != null;
  }
}
